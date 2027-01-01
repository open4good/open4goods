#!/usr/bin/env python3
"""Keep the open data mirrors in line with the public manifest of data.nudger.fr (GOU-2241, open data lot 4).

The weekly generation of the api publishes the zips and ``manifest.json`` on the R2 bucket served as
``data.nudger.fr``. This script reads that public manifest and updates each mirror only where it differs:

* ``datagouv``: the data.gouv.fr dataset "Base de codes barres, noms et categories produits". Every manifest dataset
  is a remote resource pointing at its ``data.nudger.fr`` URL, with size and sha256; the dataset keeps a weekly
  frequency and a description that links to the /opendata pages.
* ``zenodo``: a monthly new version of the Zenodo record of the GTIN and ISBN zips (concept DOI
  10.5281/zenodo.14035435), with the zips downloaded from ``data.nudger.fr`` and checked before any upload.
* ``huggingface``: a Hugging Face dataset repository holding every manifest dataset as Parquet, with a dataset card,
  one viewer configuration per dataset and no git history.
* ``check``: freshness of the manifest itself (GOU-4789). It fails when the manifest or a dataset is older than
  ``--max-age-days``, or when a dataset still listed on data.gouv.fr has disappeared from it (GOU-5226); ``alert``
  then posts the problems to the signed webhook of a Paperclip routine assigned to Ops.

The default mode only prints the plan and needs no credential. ``--apply`` writes, with the credential read from the
``DATAGOUV_API_KEY``, ``ZENODO_TOKEN`` or ``HF_TOKEN`` environment variable. Procedure:
``docs/operations/opendata-mirrors.md``.

Standard library only, so that the plan needs no install step. The Hugging Face conversion and upload import
``duckdb`` and ``huggingface_hub`` lazily (``scripts/opendata/requirements-huggingface.txt``).
"""

from __future__ import annotations

import argparse
import csv
import datetime
import hashlib
import hmac
import http.client
import json
import os
import shutil
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from contextlib import AbstractContextManager, suppress
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, BinaryIO, Callable

MANIFEST_URL = "https://data.nudger.fr/manifest.json"
SITE_URL = "https://nudger.fr"
DATAGOUV_API = "https://www.data.gouv.fr/api/1"
# data.gouv.fr dataset "base-de-codes-barres-noms-et-categories-produits" (organization open4good).
DATAGOUV_DATASET = "61a770901d3bb2a227b5a6d3"
DATAGOUV_FREQUENCY = "weekly"
# udata fills an absent TagField with [] and an absent DateRangeField with None on a dataset PUT: these fields go
# back as read, or the update would erase them.
DATAGOUV_PRESERVED_FIELDS = ("tags", "temporal_coverage")
# Columns removed from the ISBN export by commit 3596c0632 (26/03/2026); no mirror may serve them again.
FORBIDDEN_COLUMN_PREFIX = "classification_decitre"
TIMEOUT_SECONDS = 60
# A file upload waits for the server to store and checksum gigabytes before it answers.
UPLOAD_TIMEOUT_SECONDS = 1800
# Statuses that mean "absent" on a public read: Hugging Face answers 401 for a repository that does not exist.
MISSING_STATUSES = (401, 404)
# Environment variables that hold a credential; their values are masked in every error message.
SECRET_VARIABLES = ("DATAGOUV_API_KEY", "ZENODO_TOKEN", "HF_TOKEN", "OPENDATA_ALERT_WEBHOOK_URL",
                    "OPENDATA_ALERT_WEBHOOK_SECRET")
USER_AGENT = "open4goods-opendata-mirrors/1.0 (+https://nudger.fr/opendata)"

# French labels of the impact verticals, for the resource titles; an unknown vertical keeps its id.
VERTICAL_LABELS = {
    "air-conditioner": "climatiseurs",
    "dishwasher": "lave-vaisselle",
    "freezer": "congélateurs",
    "laptop": "ordinateurs portables",
    "monitor": "écrans d'ordinateur",
    "oven": "fours",
    "refrigerator": "réfrigérateurs",
    "smartphones": "smartphones",
    "tablet": "tablettes",
    "tv": "téléviseurs",
    "washing-machine": "lave-linge",
    "wine-cooler": "caves à vin",
}

DATAGOUV_DESCRIPTION = """Ce jeu de données de [Nudger](https://nudger.fr) est mis à jour chaque semaine. Les fichiers \
sont servis par [data.nudger.fr](https://data.nudger.fr/manifest.json), avec reprise du téléchargement.

- **GTIN** : codes-barres (EAN, UPC) des produits de consommation, avec marque, modèle, nom, catégorie et prix \
minimal relevé. Documentation : [nudger.fr/opendata/gtin](https://nudger.fr/opendata/gtin).
- **ISBN** : livres, avec titre, éditeur, format et prix minimal relevé. Documentation : \
[nudger.fr/opendata/isbn](https://nudger.fr/opendata/isbn).
- **Impact écologique** : un fichier par catégorie (téléviseurs, lave-linge, réfrigérateurs...) et un fichier \
global. Chaque critère d'impact y est donné avec sa source. Documentation : \
[nudger.fr/opendata/impact](https://nudger.fr/opendata/impact).

Chaque ressource indique sa taille et son empreinte sha256. Le manifest de data.nudger.fr donne aussi le nombre de \
lignes et les colonnes de chaque fichier.

Présentation de l'ensemble des données ouvertes : [nudger.fr/opendata](https://nudger.fr/opendata). Licence : ODbL."""


class MirrorError(Exception):
    """A mirror cannot be read or updated; the message never contains a credential."""

    def __init__(self, message: str, status: int | None = None) -> None:
        super().__init__(message)
        self.status = status  # HTTP status when the error is an HTTP answer


@dataclass(frozen=True)
class Response:
    """Status and decoded JSON body of an HTTP call (``None`` when the body is empty)."""

    status: int
    body: Any


# The body is JSON bytes, or an open file streamed as is (file uploads).
Transport = Callable[[str, str, dict[str, str], bytes | BinaryIO | None], Response]
# Opens a streamed download.
Fetch = Callable[[str], AbstractContextManager[BinaryIO]]


def urllib_transport(method: str, url: str, headers: dict[str, str], data: bytes | BinaryIO | None) -> Response:
    """Sends one request with urllib and decodes its JSON body; HTTP errors become a ``MirrorError``."""
    request = urllib.request.Request(url, data=data, method=method, headers={"User-Agent": USER_AGENT, **headers})
    timeout = UPLOAD_TIMEOUT_SECONDS if hasattr(data, "read") else TIMEOUT_SECONDS
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read()
            # A file:// URL (test manifest) has no status.
            return Response(response.status or 200, json.loads(raw) if raw else None)
    except urllib.error.HTTPError as error:
        excerpt = error.read(500).decode("utf-8", "replace")
        raise MirrorError(f"{method} {url} answered {error.code}: {excerpt}", error.code) from None
    except urllib.error.URLError as error:
        raise MirrorError(f"{method} {url} failed: {error.reason}") from None
    except (TimeoutError, OSError) as error:
        raise MirrorError(f"{method} {url} failed: {error}") from None
    except ValueError:
        raise MirrorError(f"{method} {url} did not answer JSON") from None


class Http:
    """JSON client over a transport, so that tests can replace the network."""

    def __init__(self, transport: Transport = urllib_transport, headers: dict[str, str] | None = None) -> None:
        self.transport = transport
        self.headers = headers or {}

    def call(self, method: str, url: str, payload: Any = None, missing_ok: bool = False) -> Any:
        """Sends a JSON request; with ``missing_ok``, an absent resource (401 or 404) returns ``None``."""
        headers = {"Accept": "application/json", **self.headers}
        data = None
        if payload is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(payload).encode("utf-8")
        return self._send(method, url, headers, data, missing_ok)

    def put_file(self, url: str, path: Path) -> Any:
        """Streams a local file as the body of a PUT, without loading it in memory."""
        headers = {"Accept": "application/json", **self.headers, "Content-Type": "application/octet-stream",
                   "Content-Length": str(path.stat().st_size)}
        with path.open("rb") as body:
            return self._send("PUT", url, headers, body, False)

    def _send(self, method: str, url: str, headers: dict[str, str], data: bytes | BinaryIO | None,
              missing_ok: bool) -> Any:
        try:
            response = self.transport(method, url, headers, data)
        except MirrorError as error:
            if missing_ok and error.status in MISSING_STATUSES:
                return None
            raise
        if response.status >= 400:
            if missing_ok and response.status in MISSING_STATUSES:
                return None
            raise MirrorError(f"{method} {url} answered {response.status}", response.status)
        return response.body


def urllib_fetch(url: str) -> AbstractContextManager[BinaryIO]:
    """Opens a streamed GET of a public file; HTTP errors become a ``MirrorError``."""
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    try:
        return urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS)
    except urllib.error.HTTPError as error:
        raise MirrorError(f"GET {url} answered {error.code}", error.code) from None
    except (urllib.error.URLError, OSError) as error:
        raise MirrorError(f"GET {url} failed: {error}") from None


def redact(text: str) -> str:
    """Masks the value of every credential variable found in a text."""
    for name in SECRET_VARIABLES:
        secret = os.environ.get(name, "")
        if len(secret) >= 4:
            text = text.replace(secret, "***")
    return text


def load_manifest(http: Http, url: str = MANIFEST_URL) -> dict[str, Any]:
    """Reads the public manifest and checks the fields every mirror relies on."""
    manifest = http.call("GET", url)
    if not isinstance(manifest, dict) or manifest.get("schemaVersion") != 1:
        raise MirrorError(f"{url}: unsupported manifest (schemaVersion 1 expected)")
    datasets = manifest.get("datasets")
    if not isinstance(datasets, list) or not datasets:
        raise MirrorError(f"{url}: no dataset listed")
    for dataset in datasets:
        missing = [key for key in ("id", "file", "url", "bytes", "sha256") if not dataset.get(key)]
        if missing:
            raise MirrorError(f"{url}: dataset {dataset.get('id')!r} lacks {', '.join(missing)}")
    check_forbidden_columns(manifest)
    return manifest


def check_forbidden_columns(manifest: dict[str, Any]) -> None:
    """Refuses a manifest that announces a Decitre classification column (decision of 15/11/2026)."""
    for dataset in manifest["datasets"]:
        for column in dataset.get("columns") or []:
            name = column.get("name", "") if isinstance(column, dict) else str(column)
            if name.lower().startswith(FORBIDDEN_COLUMN_PREFIX):
                raise MirrorError(f"dataset {dataset['id']} announces the forbidden column {name}")


def page_url(dataset_id: str) -> str:
    """Public documentation page of a manifest dataset on nudger.fr."""
    if dataset_id == "impact-all":
        return f"{SITE_URL}/opendata/impact"
    if dataset_id.startswith("impact-"):
        return f"{SITE_URL}/opendata/impact/{dataset_id.removeprefix('impact-')}"
    return f"{SITE_URL}/opendata/{dataset_id}"


def resource_title(dataset_id: str) -> str:
    """Title of the data.gouv.fr resource; GTIN and ISBN keep the titles of their 2025 resources."""
    if dataset_id == "gtin":
        return "Nudger.fr : Base de données de codes barres GTIN"
    if dataset_id == "isbn":
        return "Nudger.fr : Base de données de codes barres ISBN"
    if dataset_id == "impact-all":
        return "Nudger.fr : critères d'impact écologique, toutes catégories"
    if not dataset_id.startswith("impact-"):
        return f"Nudger.fr : {dataset_id}"
    vertical = dataset_id.removeprefix("impact-")
    return f"Nudger.fr : critères d'impact écologique, {VERTICAL_LABELS.get(vertical, vertical)}"


def resource_description(dataset: dict[str, Any]) -> str:
    """Short description of a resource: rows, generation date, page and licence."""
    parts = []
    if dataset.get("rows"):
        parts.append(f"{dataset['rows']:,} lignes".replace(",", " "))
    if dataset.get("generatedAt"):
        parts.append(f"générées le {dataset['generatedAt'][:10]}")
    text = ", ".join(parts)
    text = f"{text[:1].upper()}{text[1:]}. " if text else ""
    return f"{text}CSV compressé en zip. Documentation : {page_url(dataset['id'])}. Licence : ODbL."


def desired_resource(dataset: dict[str, Any]) -> dict[str, Any]:
    """Fields of the data.gouv.fr resource that mirrors one manifest dataset."""
    return {
        "title": resource_title(dataset["id"]),
        "description": resource_description(dataset),
        "url": dataset["url"],
        "filetype": "remote",
        "type": "main",
        "format": "zip",
        "mime": "application/zip",
        "filesize": dataset["bytes"],
        "checksum": {"type": "sha256", "value": dataset["sha256"]},
    }


def file_name(url: str | None) -> str:
    """Last path segment of a URL, which identifies a resource across hosts (static.nudger.fr, data.nudger.fr)."""
    return (url or "").rstrip("/").rsplit("/", 1)[-1]


def resource_changes(current: dict[str, Any], desired: dict[str, Any]) -> list[str]:
    """Names of the managed fields that differ between a data.gouv.fr resource and its desired state."""
    return [key for key, value in desired.items() if current.get(key) != value]


@dataclass
class Plan:
    """Writes needed to align one mirror with the manifest; empty when the mirror is up to date."""

    actions: list[tuple[str, str, str, Any]] = field(default_factory=list)  # (method, url, summary, payload)
    notes: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)  # printed as GitHub annotations, since nobody reads the notes


def plan_datagouv(http: Http, manifest: dict[str, Any], api: str = DATAGOUV_API,
                  dataset_ref: str = DATAGOUV_DATASET) -> Plan:
    """Compares the data.gouv.fr dataset with the manifest; reads only public endpoints."""
    dataset = http.call("GET", f"{api}/datasets/{dataset_ref}/")
    plan = Plan()
    by_file = {}
    for resource in dataset.get("resources") or []:
        by_file.setdefault(file_name(resource.get("url")), resource)

    managed = set()
    for entry in manifest["datasets"]:
        desired = desired_resource(entry)
        current = by_file.get(entry["file"])
        if current is None:
            plan.actions.append(("POST", f"{api}/datasets/{dataset_ref}/resources/",
                                 f"create resource {entry['file']}", desired))
            continue
        managed.add(current["id"])
        changes = resource_changes(current, desired)
        if changes:
            plan.actions.append(("PUT", f"{api}/datasets/{dataset_ref}/resources/{current['id']}/",
                                 f"update resource {entry['file']} ({', '.join(changes)})", desired))
        else:
            plan.notes.append(f"resource {entry['file']} up to date")

    manifest_files = {entry["file"] for entry in manifest["datasets"]}
    for resource in dataset.get("resources") or []:
        if resource["id"] in managed:
            continue
        if file_name(resource.get("url")) in manifest_files:
            plan.warnings.append(f"resource {resource.get('title')!r} ({resource.get('url')}) duplicates a managed "
                                 "resource and keeps its URL: remove it by hand on data.gouv.fr")
        else:
            plan.notes.append(f"resource {resource.get('title')!r} ({resource.get('url')}) is not in the manifest, "
                              "left as is")

    metadata = {"description": DATAGOUV_DESCRIPTION, "frequency": DATAGOUV_FREQUENCY}
    changes = [key for key, value in metadata.items() if dataset.get(key) != value]
    if changes:
        payload = {key: metadata[key] for key in changes}
        payload.update({key: dataset[key] for key in DATAGOUV_PRESERVED_FIELDS if dataset.get(key) is not None})
        plan.actions.append(("PUT", f"{api}/datasets/{dataset_ref}/", f"update dataset ({', '.join(changes)})",
                             payload))
    else:
        plan.notes.append("dataset description and frequency up to date")
    return plan


def apply_plan(http: Http, plan: Plan) -> None:
    """Runs the writes of a plan in order; the first failure stops the run."""
    for method, url, summary, payload in plan.actions:
        http.call(method, url, payload)
        print(f"done: {summary}")


def print_plan(name: str, plan: Plan) -> None:
    for note in plan.notes:
        print(f"{name}: {note}")
    for warning in plan.warnings:
        print(f"::warning::{name}: {warning}")
    for _, _, summary, _ in plan.actions:
        print(f"{name}: to do: {summary}")
    if not plan.actions:
        print(f"{name}: nothing to write")


def read_manifest(args: argparse.Namespace, public: Http) -> dict[str, Any]:
    manifest = load_manifest(public, args.manifest_url)
    print(f"manifest {args.manifest_url}: generated {manifest.get('generatedAt')}, "
          f"{len(manifest['datasets'])} datasets")
    return manifest


def run_datagouv(args: argparse.Namespace, transport: Transport) -> int:
    public = Http(transport)
    manifest = read_manifest(args, public)
    plan = plan_datagouv(public, manifest, args.datagouv_api, args.datagouv_dataset)
    print_plan("data.gouv.fr", plan)
    write_needed(args, plan)
    if not args.apply or not plan.actions:
        return 0
    key = os.environ.get("DATAGOUV_API_KEY", "")
    if not key:
        raise MirrorError("--apply needs the DATAGOUV_API_KEY environment variable")
    apply_plan(Http(transport, {"X-API-KEY": key}), plan)
    return 0


def write_needed(args: argparse.Namespace, plan: Plan) -> None:
    """Tells the workflow whether the mirror needs a write (``needed=true``), so that it skips the heavy steps."""
    if args.needed_output:
        with open(args.needed_output, "a", encoding="utf-8") as output:
            output.write(f"needed={'true' if plan.actions else 'false'}\n")


# Files downloaded from data.nudger.fr (Zenodo and Hugging Face) ---------------------------------------------------

DOWNLOAD_BLOCK = 1 << 20
FREE_SPACE_MARGIN = 1 << 30


@dataclass(frozen=True)
class LocalFile:
    """A manifest zip downloaded and checked: size and sha256 as announced, CSV header without a forbidden column."""

    entry: dict[str, Any]
    path: Path
    md5: str  # Zenodo states the md5 of the files it stores
    header: list[str]

    @property
    def size(self) -> int:
        return self.entry["bytes"]


def gigabytes(size: int) -> str:
    return f"{size / 1e9:.1f} GB" if size >= 1e9 else f"{size / 1e6:.1f} MB"


def dataset_by_id(manifest: dict[str, Any], dataset_id: str) -> dict[str, Any]:
    for entry in manifest["datasets"]:
        if entry["id"] == dataset_id:
            return entry
    raise MirrorError(f"the manifest lists no {dataset_id} dataset")


def require_free_space(directory: Path, needed: int) -> None:
    """Stops before a download that the disk cannot hold, rather than in the middle of it."""
    directory.mkdir(parents=True, exist_ok=True)
    free = shutil.disk_usage(directory).free
    if free < needed:
        raise MirrorError(f"{directory}: {gigabytes(free)} free, {gigabytes(needed)} needed")


def zip_csv_entry(archive: zipfile.ZipFile, name: str) -> str:
    """Name of the single CSV entry of a manifest zip."""
    entries = [info.filename for info in archive.infolist() if not info.is_dir()]
    if len(entries) != 1 or not entries[0].endswith(".csv"):
        raise MirrorError(f"{name}: one CSV entry expected, found {entries}")
    return entries[0]


def zip_csv_header(path: Path) -> list[str]:
    """Column names of the CSV inside a zip, read from its first line only."""
    try:
        with zipfile.ZipFile(path) as archive, archive.open(zip_csv_entry(archive, path.name)) as entry:
            line = entry.readline(1 << 20)
    except zipfile.BadZipFile as error:
        raise MirrorError(f"{path.name}: unreadable zip ({error})") from None
    return next(csv.reader([line.decode("utf-8-sig")]), [])


def check_csv_header(entry: dict[str, Any], header: list[str]) -> None:
    """Refuses a CSV whose header is empty or carries a Decitre classification column."""
    if not header:
        raise MirrorError(f"{entry['file']}: empty CSV header")
    forbidden = [name for name in header if name.strip().lower().startswith(FORBIDDEN_COLUMN_PREFIX)]
    if forbidden:
        raise MirrorError(f"{entry['file']}: the CSV header carries the forbidden column {', '.join(forbidden)}")


def download(fetch: Fetch, entry: dict[str, Any], directory: Path) -> LocalFile:
    """Downloads a manifest zip and checks its size, sha256 and CSV header; a file that fails a check is deleted."""
    directory.mkdir(parents=True, exist_ok=True)
    path = directory / entry["file"]
    sha256, md5, size = hashlib.sha256(), hashlib.md5(usedforsecurity=False), 0
    try:
        try:
            with fetch(entry["url"]) as source, path.open("wb") as target:
                while block := source.read(DOWNLOAD_BLOCK):
                    sha256.update(block)
                    md5.update(block)
                    size += len(block)
                    target.write(block)
        except (OSError, http.client.HTTPException) as error:
            raise MirrorError(f"GET {entry['url']} failed: {error}") from None
        if size != entry["bytes"]:
            raise MirrorError(f"{entry['file']}: {size} bytes downloaded, the manifest announces {entry['bytes']}")
        if sha256.hexdigest() != entry["sha256"]:
            raise MirrorError(f"{entry['file']}: sha256 {sha256.hexdigest()} differs from the manifest "
                              f"({entry['sha256']})")
        header = zip_csv_header(path)
        check_csv_header(entry, header)
    except BaseException:
        path.unlink(missing_ok=True)
        raise
    print(f"checked {entry['file']}: {gigabytes(size)}, sha256 as in the manifest, {len(header)} columns")
    return LocalFile(entry, path, md5.hexdigest(), header)


# Zenodo -------------------------------------------------------------------------------------------------------------

ZENODO_API = "https://zenodo.org/api"
# Version of 04/11/2024 of the record "Products and books datasets". Its versions share the concept 14035435
# (DOI 10.5281/zenodo.14035435); the script follows the latest one.
ZENODO_RECORD = "14035436"
ZENODO_DATASETS = ("gtin", "isbn")  # the DOI covers these two datasets only
ZENODO_LICENSE = "odbl-1.0"
ZENODO_MIN_AGE_DAYS = 28  # about one version a month (at most 13 a year), from a weekly manifest
# A public read with this type returns the full record: the legacy API drops single dates and creator roles.
RDM_JSON = "application/vnd.inveniordm.v1+json"
# Custom field families that the legacy API does not take back in "custom".
LEGACY_CUSTOM_PREFIXES = ("legacy:", "thesis:", "imprint:", "meeting:", "journal:", "part_of:")


def row_count(entry: dict[str, Any], fallback: str) -> str:
    return f"{entry['rows']:,}" if entry.get("rows") else fallback


def zenodo_description(manifest: dict[str, Any]) -> str:
    """HTML description: the three links of the 2024 version, kept as they were, plus the impact datasets."""
    gtin, isbn = (dataset_by_id(manifest, dataset_id) for dataset_id in ZENODO_DATASETS)
    return (
        '<p>Nudger is a <a href="https://nudger.fr/">French ethical price comparator</a>, focused on environmental '
        'concerns. As part of our "IT for good" mindset, we provide 2 datasets of books and products, mainly focused '
        'on the French market.</p>\n<ol>\n'
        '<li><a href="https://nudger.fr/opendata/gtin" target="_new" rel="noopener"><strong>GTIN</strong>'
        f'<strong>&nbsp;Dataset</strong></a>: {row_count(gtin, "Millions of")} products identified by their '
        'GTIN/EAN13 barcodes, covering a wide range of categories.</li>\n'
        '<li><a href="https://nudger.fr/opendata/isbn" target="_new" rel="noopener"><strong>ISBN</strong>'
        f'<strong>&nbsp;Dataset</strong></a>: {row_count(isbn, "Millions of")} books identified by their ISBN '
        'numbers.</li>\n</ol>\n'
        '<p>Nudger also publishes <a href="https://nudger.fr/opendata/impact">impact datasets by product category</a>'
        ': the raw environmental criteria of each product, with their source.</p>\n'
        f'<p>This version holds the files generated on {manifest["generatedAt"][:10]}. A new version is published '
        'each month; the weekly files, with their size and sha256, are listed in the manifest of '
        '<a href="https://data.nudger.fr/manifest.json">data.nudger.fr</a>. License: ODbL 1.0.</p>'
    )


@dataclass
class ZenodoPlan(Plan):
    """Steps of a new Zenodo version; ``actions`` only describe them, ``apply_zenodo`` runs them."""

    latest: dict[str, Any] = field(default_factory=dict)  # latest published version, as RDM JSON
    datasets: list[dict[str, Any]] = field(default_factory=list)  # manifest entries to publish
    draft: dict[str, Any] | None = None  # open draft of a new version, found with the token


def publication_day(record: dict[str, Any]) -> datetime.date:
    """Day a version was published: its publication date, or its creation day when later."""
    days = [record.get("created") or "", (record.get("metadata") or {}).get("publication_date") or ""]
    parsed = [datetime.date.fromisoformat(day[:10]) for day in days if len(day) >= 10]
    if not parsed:
        raise MirrorError(f"Zenodo record {record.get('id')} has no publication date")
    return max(parsed)


def find_open_draft(deposits: Http, api: str, concept: str, plan: Plan) -> dict[str, Any] | None:
    """Unpublished new version of the concept left by an earlier run: Zenodo allows one, and ``newversion`` fails
    with "Please remove all files first" once it holds files."""
    query = urllib.parse.urlencode({"q": f"conceptrecid:{concept}", "status": "draft", "all_versions": "true",
                                    "sort": "mostrecent", "size": 20})
    found = deposits.call("GET", f"{api}/deposit/depositions?{query}") or []
    drafts = [item for item in found if str(item.get("conceptrecid")) == concept and not item.get("submitted")]
    if len(drafts) > 1:
        plan.warnings.append(f"{len(drafts)} open drafts for concept {concept}: the most recent one, "
                             f"{drafts[0].get('id')}, is resumed")
    return drafts[0] if drafts else None


def plan_zenodo(public: Http, manifest: dict[str, Any], today: datetime.date, api: str = ZENODO_API,
                record: str = ZENODO_RECORD, deposits: Http | None = None) -> ZenodoPlan:
    """Decides whether a new version is due: at most one a month, and never twice for the same manifest."""
    latest = public.call("GET", f"{api}/records/{record}/versions/latest")
    plan = ZenodoPlan(latest=latest)
    version = manifest["generatedAt"]
    current = (latest.get("metadata") or {}).get("version")
    published = publication_day(latest)
    plan.notes.append(f"latest version: record {latest['id']}, published {published}, version {current or 'unset'}")
    if current == version:
        plan.notes.append(f"the latest version already holds the manifest of {version}")
        return plan
    age = (today - published).days
    if age < ZENODO_MIN_AGE_DAYS:
        next_day = published + datetime.timedelta(days=ZENODO_MIN_AGE_DAYS)
        plan.notes.append(f"the latest version is {age} days old: next version from {next_day}")
        return plan

    plan.datasets = [dataset_by_id(manifest, dataset_id) for dataset_id in ZENODO_DATASETS]
    concept = str((latest.get("parent") or {}).get("id") or latest.get("conceptrecid") or "")
    if not concept:
        raise MirrorError(f"Zenodo record {latest['id']} has no concept id")
    newversion = ("POST", f"{api}/deposit/depositions/{latest['id']}/actions/newversion",
                  f"open the draft of a new version of record {latest['id']}", None)
    if deposits is None:
        plan.notes.append("open drafts are looked for with ZENODO_TOKEN, in apply mode only")
        plan.actions.append(newversion)
    else:
        plan.draft = find_open_draft(deposits, api, concept, plan)
        if plan.draft is None:
            plan.actions.append(newversion)
        else:
            draft_version = (plan.draft.get("metadata") or {}).get("version")
            plan.actions.append(("PUT", "", f"resume the open draft {plan.draft.get('id')} "
                                            f"(version {draft_version or 'unset'})", None))
    files = " and ".join(entry["file"] for entry in plan.datasets)
    size = sum(entry["bytes"] for entry in plan.datasets)
    plan.actions += [
        ("GET", "", f"download {files} ({gigabytes(size)}), check size, sha256 and CSV header", None),
        ("PUT", "", "upload to the draft the files that differ from it, delete the others", None),
        ("PUT", "", f"set version {version}, license {ZENODO_LICENSE}, publication date {today}, description "
                    "linking nudger.fr, /opendata/gtin, /opendata/isbn and /opendata/impact", None),
        ("PUT", "", "copy the creator roles (Data manager) of the published version onto the draft", None),
        ("POST", "", "publish the new version", None),
    ]
    return plan


def open_new_version(auth: Http, api: str, record_id: str) -> dict[str, Any]:
    """Opens the draft of a new version. Zenodo answers with the draft; the former API answered with the published
    version and a ``latest_draft`` link."""
    draft = auth.call("POST", f"{api}/deposit/depositions/{record_id}/actions/newversion") or {}
    latest_draft = (draft.get("links") or {}).get("latest_draft")
    if draft.get("submitted") and latest_draft:
        draft = auth.call("GET", latest_draft) or {}
    if draft.get("submitted") or not draft.get("id"):
        raise MirrorError(f"Zenodo opened no draft for a new version of record {record_id}")
    print(f"done: opened draft {draft['id']}")
    return draft


def draft_file_changes(current: list[dict[str, Any]],
                       files: dict[str, LocalFile]) -> tuple[list[dict[str, Any]], list[str]]:
    """Files of the draft to delete (not published any more) and file names to upload (missing or different).

    A file already uploaded by an interrupted run, with the same md5 and size, is kept."""
    stale = [item for item in current if item.get("filename") not in files]
    uploads = []
    for name, local in files.items():
        same = [item for item in current if item.get("filename") == name and item.get("filesize") == local.size
                and str(item.get("checksum", "")).removeprefix("md5:") == local.md5]
        if not same:
            uploads.append(name)
    return stale, uploads


def legacy_dates(latest: dict[str, Any]) -> list[dict[str, Any]]:
    """Dates of the latest version in the legacy form (start and end), read from its RDM JSON."""
    dates = []
    for item in (latest.get("metadata") or {}).get("dates") or []:
        start, _, end = (item.get("date") or "").partition("/")
        if not start and not end:
            continue
        legacy = {"start": start or end, "end": end or start, "type": (item.get("type") or {}).get("id", "other")}
        if item.get("description"):
            legacy["description"] = item["description"]
        dates.append(legacy)
    return dates


def vocabulary_ids(value: Any) -> Any:
    """Keeps only the id of a vocabulary entry: its localized title is not accepted back."""
    if isinstance(value, list):
        return [vocabulary_ids(item) for item in value]
    if isinstance(value, dict) and "id" in value:
        return {"id": value["id"]}
    return value


def zenodo_metadata(draft_metadata: dict[str, Any], latest: dict[str, Any], manifest: dict[str, Any],
                    today: datetime.date) -> dict[str, Any]:
    """Metadata of the new version. The legacy PUT replaces the whole metadata, so the draft metadata (copied by
    Zenodo from the previous version) goes back with the changed fields; title, creators and keywords stay."""
    previous = latest.get("metadata") or {}
    metadata = {key: value for key, value in draft_metadata.items() if key not in ("doi", "prereserve_doi")}
    creators = metadata.get("creators") or [{"name": (creator.get("person_or_org") or {}).get("name")}
                                            for creator in previous.get("creators") or []]
    metadata["creators"] = [{key: value for key, value in creator.items() if value is not None}
                            for creator in creators]
    metadata["title"] = metadata.get("title") or previous.get("title")
    metadata["keywords"] = metadata.get("keywords") or [subject["subject"] for subject in previous.get("subjects")
                                                        or [] if subject.get("subject")]
    dates = legacy_dates(latest)
    if dates:
        metadata["dates"] = dates
    else:
        metadata.pop("dates", None)
    custom = {key: vocabulary_ids(value) for key, value in (metadata.get("custom") or {}).items()
              if not key.startswith(LEGACY_CUSTOM_PREFIXES)}
    if custom:
        metadata["custom"] = custom
    else:
        metadata.pop("custom", None)
    metadata.update({
        "upload_type": metadata.get("upload_type") or "dataset",
        "access_right": "open",
        "license": ZENODO_LICENSE,
        "description": zenodo_description(manifest),
        "version": manifest["generatedAt"],
        "publication_date": today.isoformat(),
    })
    return metadata


def creator_key(creator: dict[str, Any]) -> Any:
    return ((creator.get("person_or_org") or {}).get("name") or creator.get("name") or "").strip().casefold()


def restore_creator_roles(auth: Http, api: str, draft_id: Any, latest: dict[str, Any]) -> None:
    """The legacy deposit API cannot carry the role of the creators: read the draft through the RDM API, copy the
    roles of the last published version (matched by name) and PUT it back, before the publication."""
    roles = {creator_key(creator): creator["role"] for creator in (latest.get("metadata") or {}).get("creators") or []
             if creator.get("role")}
    record = auth.call("GET", f"{api}/records/{draft_id}/draft") or {}
    metadata = record.get("metadata") or {}
    creators = metadata.get("creators") or []
    for creator in creators:
        role = roles.get(creator_key(creator))
        if role:
            creator["role"] = role
    if not creators or not roles:
        print(f"no creator role to restore on draft {draft_id}")
        return
    metadata["creators"] = creators
    record["metadata"] = metadata
    auth.call("PUT", f"{api}/records/{draft_id}/draft", record)
    print(f"done: creator roles of draft {draft_id} restored from the published version")


def apply_zenodo(auth: Http, plan: ZenodoPlan, manifest: dict[str, Any], today: datetime.date, fetch: Fetch,
                 workdir: Path, api: str = ZENODO_API) -> None:
    """Downloads and checks both zips, then fills the draft and publishes it; nothing is written before the checks."""
    require_free_space(workdir, sum(entry["bytes"] for entry in plan.datasets) + FREE_SPACE_MARGIN)
    files: dict[str, LocalFile] = {}
    try:
        for entry in plan.datasets:
            files[entry["file"]] = download(fetch, entry, workdir)
        if plan.draft is None:
            draft = open_new_version(auth, api, str(plan.latest["id"]))
        else:  # read again: a search hit is not guaranteed to carry the links and metadata of the draft
            draft = auth.call("GET", f"{api}/deposit/depositions/{plan.draft['id']}") or {}
        draft_id = draft["id"]
        current = auth.call("GET", f"{api}/deposit/depositions/{draft_id}/files") or []
        stale, uploads = draft_file_changes(current, files)
        for item in stale:
            url = (item.get("links") or {}).get("self") or f"{api}/deposit/depositions/{draft_id}/files/{item['id']}"
            auth.call("DELETE", url)
            print(f"done: deleted {item.get('filename')} from draft {draft_id}")
        for name in files:
            if name not in uploads:
                print(f"draft {draft_id} already holds {name}")
        bucket = (draft.get("links") or {}).get("bucket")
        if uploads and not bucket:
            raise MirrorError(f"draft {draft_id} has no bucket link for the upload")
        for name in uploads:
            stored = auth.put_file(f"{bucket}/{urllib.parse.quote(name)}", files[name].path) or {}
            if str(stored.get("checksum", "")).removeprefix("md5:") != files[name].md5:
                raise MirrorError(f"{name}: Zenodo stored md5 {stored.get('checksum')}, {files[name].md5} sent")
            print(f"done: uploaded {name} to draft {draft_id}")
        metadata = zenodo_metadata(draft.get("metadata") or {}, plan.latest, manifest, today)
        auth.call("PUT", f"{api}/deposit/depositions/{draft_id}", {"metadata": metadata})
        print(f"done: metadata of draft {draft_id} (version {metadata['version']}, license {ZENODO_LICENSE})")
        restore_creator_roles(auth, api, draft_id, plan.latest)
        record = auth.call("POST", f"{api}/deposit/depositions/{draft_id}/actions/publish") or {}
        print(f"done: published record {record.get('id', draft_id)}, DOI {record.get('doi')}")
    finally:
        for local in files.values():
            local.path.unlink(missing_ok=True)


def run_zenodo(args: argparse.Namespace, transport: Transport, fetch: Fetch, today: datetime.date) -> int:
    token = os.environ.get("ZENODO_TOKEN", "") if args.apply else ""
    if args.apply and not token:
        raise MirrorError("--apply needs the ZENODO_TOKEN environment variable")
    manifest = read_manifest(args, Http(transport))
    auth = Http(transport, {"Authorization": f"Bearer {token}"}) if token else None
    plan = plan_zenodo(Http(transport, {"Accept": RDM_JSON}), manifest, today, args.zenodo_api, args.zenodo_record,
                       auth)
    print_plan("Zenodo", plan)
    write_needed(args, plan)
    if auth is not None and plan.actions:
        apply_zenodo(auth, plan, manifest, today, fetch, Path(args.workdir), args.zenodo_api)
    return 0


# Hugging Face -------------------------------------------------------------------------------------------------------

HF_ENDPOINT = "https://huggingface.co"
# Manifest entries the repository holds, written with each commit and read back to stay idempotent.
HF_MARKER = "nudger-manifest.json"
HF_LAYOUT = 1  # bump when the Parquet layout or the card changes, to republish an unchanged manifest
# Manifest datasets mirrored on Hugging Face. Empty means every dataset of the manifest except the bundles.
HF_DATASETS: tuple[str, ...] = ()
# Zips of several CSVs: impact-all holds the per-category files, already mirrored one by one.
HF_BUNDLES = ("impact-all",)
# Columns written by code as numbers. Every other column stays text, as in the CSV: a GTIN keeps its leading zero,
# and nb_page holds free text such as "environ 150".
PARQUET_TYPES = {"offers_count": "BIGINT", "min_price": "DOUBLE"}
PARQUET_TYPE_NAMES = {"BIGINT": "int64", "DOUBLE": "double"}
PARQUET_FILE_SIZE = "256MB"
DUCKDB_MEMORY_LIMIT = "4GB"
HF_SIZE_CATEGORIES = ((1_000, "n<1K"), (10_000, "1K<n<10K"), (100_000, "10K<n<100K"), (1_000_000, "100K<n<1M"),
                      (10_000_000, "1M<n<10M"), (100_000_000, "10M<n<100M"), (1_000_000_000, "100M<n<1B"))
# End of the manifest description of a column out of the score (``ImpactDataset.INFORMATION_NOTE``).
INFORMATION_NOTE = "n'entre pas dans l'ImpactScore"
HF_COLUMN_DESCRIPTIONS = {
    "gtin": "Global Trade Item Number (EAN-13, UPC), as text with its leading zeros.",
    "isbn": "International Standard Book Number.",
    "brand": "Brand declared or inferred for the product.",
    "model": "Manufacturer model or SKU reference when available.",
    "name": "Marketing name or product title.",
    "title": "Book title as provided by sources.",
    "last_updated": "UTC date or time (ISO 8601) of the latest update of the record.",
    "gs1_country": "Country code derived from the GS1 prefix.",
    "gtinType": "Type of barcode detected (EAN13, UPC, etc.).",
    "offers_count": "Number of commercial offers tracked.",
    "min_price": "Lowest observed price across all offers.",
    "currency": "Currency code of the lowest price.",
    "sources": "Sources that contributed to the record, separated by a vertical bar.",
    "vertical": "Nudger category id, empty outside the categories Nudger covers.",
    "editeur": "Publisher name.",
    "format": "Book format (paperback, digital, etc.).",
    "nb_page": "Number of pages, as given by the sources (text).",
    "souscategorie": "Primary subcategory assigned to the book.",
    "souscategorie2": "Secondary subcategory assigned to the book.",
    "nudger_url": "Product page on nudger.fr.",
    "eprel_registration_number": "Registration number in EPREL, the European product database for energy labelling.",
}


@dataclass
class HuggingFacePlan(Plan):
    """Steps of a Hugging Face refresh; ``actions`` only describe them, ``apply_huggingface`` runs them."""

    datasets: list[dict[str, Any]] = field(default_factory=list)  # manifest entries to convert
    marker: dict[str, Any] = field(default_factory=dict)  # content of HF_MARKER after the refresh
    squash_only: bool = False  # the content is up to date but the history still holds several commits


def hf_datasets(manifest: dict[str, Any]) -> list[dict[str, Any]]:
    if not HF_DATASETS:
        return [entry for entry in manifest["datasets"] if entry["id"] not in HF_BUNDLES]
    return [dataset_by_id(manifest, dataset_id) for dataset_id in HF_DATASETS]


def hf_marker(manifest: dict[str, Any], entries: list[dict[str, Any]], source: str) -> dict[str, Any]:
    return {
        "layout": HF_LAYOUT,
        "source": source,
        "generatedAt": manifest.get("generatedAt"),
        "datasets": [{key: entry.get(key) for key in ("id", "file", "sha256", "bytes", "rows")} for entry in entries],
    }


def marker_state(marker: Any) -> tuple[Any, ...] | None:
    """What makes two markers equivalent: the layout and the sha256 of each dataset."""
    if not isinstance(marker, dict) or not isinstance(marker.get("datasets"), list):
        return None
    datasets = sorted((str(item.get("id")), str(item.get("sha256"))) for item in marker["datasets"]
                      if isinstance(item, dict))
    return marker.get("layout"), tuple(datasets)


def plan_huggingface(public: Http, manifest: dict[str, Any], repo: str, endpoint: str = HF_ENDPOINT,
                     source: str = MANIFEST_URL) -> HuggingFacePlan:
    """Compares the marker of the repository with the manifest; reads only public routes."""
    entries = hf_datasets(manifest)
    plan = HuggingFacePlan(datasets=entries, marker=hf_marker(manifest, entries, source))
    if public.call("GET", f"{endpoint}/api/datasets/{repo}", missing_ok=True) is None:
        plan.notes.append(f"dataset repository {repo} not found (absent or private)")
        plan.actions.append(("POST", f"{endpoint}/api/repos/create", f"create the public dataset repository {repo}",
                             None))
    else:
        current = public.call("GET", f"{endpoint}/datasets/{repo}/resolve/main/{HF_MARKER}", missing_ok=True)
        if marker_state(current) == marker_state(plan.marker):
            plan.notes.append(f"{repo} holds the manifest of {current.get('generatedAt')}")
            commits = public.call("GET", f"{endpoint}/api/datasets/{repo}/commits/main", missing_ok=True)
            if isinstance(commits, list) and len(commits) > 1:  # a former squash failed: it is not in the marker
                plan.notes.append(f"{repo} history holds {len(commits)} commits, the squash is run again")
                plan.squash_only = True
                plan.actions.append(("POST", f"{endpoint}/api/datasets/{repo}/super-squash/main",
                                     "squash the history into one commit", None))
            return plan
        if marker_state(current) is None:
            plan.notes.append(f"{repo} has no readable {HF_MARKER}")
        else:
            published = {str(item.get("id")): item.get("sha256") for item in current["datasets"]}
            changed = [entry["id"] for entry in entries if published.get(entry["id"]) != entry["sha256"]]
            plan.notes.append(f"{repo} holds the manifest of {current.get('generatedAt')}; changed: "
                              f"{', '.join(changed) or 'layout or dataset list'}")
    for entry in sorted(entries, key=lambda item: item["bytes"], reverse=True):
        plan.actions.append(("GET", entry["url"], f"convert {entry['file']} ({gigabytes(entry['bytes'])}, "
                                                  f"{row_count(entry, 'unknown')} rows) to Parquet after its checks",
                             None))
    plan.actions += [
        ("POST", f"{endpoint}/api/datasets/{repo}/commit/main",
         f"commit the Parquet files, README.md and {HF_MARKER} in one commit (create_commit), older Parquet files deleted", None),
        ("POST", f"{endpoint}/api/datasets/{repo}/super-squash/main", "squash the history into one commit", None),
    ]
    return plan


def sql_string(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def sql_identifier(name: str) -> str:
    return '"' + name.replace('"', '""') + '"'


def parquet_copy_sql(header: list[str], source: Path, target: Path) -> str:
    """DuckDB statement that reads the CSV with the format of DatasetWriter (RFC 4180, comma, double quote, header
    line) with no type guessing, and writes Parquet files of about PARQUET_FILE_SIZE."""
    columns = ", ".join(f"{sql_string(name)}: 'VARCHAR'" for name in header)
    select = ", ".join(f"CAST({sql_identifier(name)} AS {PARQUET_TYPES[name]}) AS {sql_identifier(name)}"
                       if name in PARQUET_TYPES else sql_identifier(name) for name in header)
    return (f"COPY (SELECT {select} FROM read_csv({sql_string(str(source))}, header = true, auto_detect = false, "
            f"delim = ',', quote = '\"', escape = '\"', columns = {{{columns}}})) "
            f"TO {sql_string(str(target))} (FORMAT parquet, COMPRESSION zstd, "
            f"FILE_SIZE_BYTES {sql_string(PARQUET_FILE_SIZE)}, FILENAME_PATTERN 'part-{{i}}')")


def convert_to_parquet(duckdb: Any, local: LocalFile, target: Path, temp: Path) -> int:
    """Streams the CSV of a zip through a named pipe into DuckDB: the CSV is never written to disk, only the zip,
    the Parquet files and the DuckDB spill files take room. Returns the number of rows written."""
    target.mkdir(parents=True, exist_ok=True)
    temp.mkdir(parents=True, exist_ok=True)
    pipe = temp / "csv.fifo"
    pipe.unlink(missing_ok=True)
    os.mkfifo(pipe)
    failures: list[BaseException] = []

    def feed() -> None:
        opened = False
        try:
            with zipfile.ZipFile(local.path) as archive, \
                    archive.open(zip_csv_entry(archive, local.path.name)) as source:
                with pipe.open("wb") as sink:
                    opened = True
                    shutil.copyfileobj(source, sink, DOWNLOAD_BLOCK)
        except BaseException as error:  # reported by the converting thread
            failures.append(error)
            if not opened:
                # DuckDB waits on the read side of the pipe: opening and closing the write side gives it an end of
                # file, so that it stops at once instead of hanging until the job timeout.
                with suppress(OSError), pipe.open("wb"):
                    pass

    feeder = threading.Thread(target=feed, name=f"csv-{local.entry['id']}", daemon=True)
    feeder.start()
    connection = duckdb.connect()
    try:
        connection.execute(f"SET temp_directory = {sql_string(str(temp))}")
        connection.execute(f"SET memory_limit = {sql_string(DUCKDB_MEMORY_LIMIT)}")
        connection.execute("SET preserve_insertion_order = false")
        rows = connection.execute(parquet_copy_sql(local.header, pipe, target)).fetchone()[0]
    finally:
        connection.close()
    feeder.join(timeout=TIMEOUT_SECONDS)
    pipe.unlink(missing_ok=True)
    if failures:
        raise MirrorError(f"{local.path.name}: reading the CSV failed: {failures[0]}")
    return rows


def size_category(rows: int) -> str:
    for bound, label in HF_SIZE_CATEGORIES:
        if rows < bound:
            return label
    return "1B<n<10B"


# Columns of the ImpactScore (``ImpactDataset.SCORE_HEADER``): only in the dataset of a category in version 3 of the
# method (GOU-5828). No dataset published before holds one of these names, nor a column that ends with ``_score``.
IMPACT_SCORE_COLUMN_DESCRIPTIONS = {
    "impact_score": "ImpactScore of the product, from 0 to 20; empty for a product that is not rated.",
    "impact_score_position": "Rank among the ranked products of the category, 1 for the best; empty for a product "
                             "that is not ranked, such as a rated product without offers at the last computation.",
    "impact_score_rated_count": "Number of ranked products of the category when the score was computed; empty for a "
                                "product that is not ranked.",
    "impact_score_coverage": "Known share, from 0 to 1: weight of the criteria whose value is known over the weight of "
                             "the criteria that apply to the product.",
    "impact_score_status": "RATED or NOT_RATED.",
    "impact_score_reason": "Why a product is not rated: LOW_COVERAGE, FEW_CRITERIA or NO_REAL_CRITERIA.",
    "impact_score_not_applicable": "Criteria that do not apply to the product, separated by a vertical bar.",
    "methodology_version": "Version of the ImpactScore method the score was computed with.",
    "methodology_revision": "Fingerprint of the method: version, weights, value tables.",
    "scale_revision": "Fingerprint of the scale: bounds, low values, rules of the criteria that do not apply, "
                      "thresholds.",
    "scored_at": "UTC time (ISO 8601) the score was computed.",
}
CRITERION_SCORE_SUFFIX = "_score"


def column_description(name: str, manifest_description: str | None = None) -> str:
    if name in HF_COLUMN_DESCRIPTIONS:
        return HF_COLUMN_DESCRIPTIONS[name]
    if name in IMPACT_SCORE_COLUMN_DESCRIPTIONS:
        return IMPACT_SCORE_COLUMN_DESCRIPTIONS[name]
    if name.endswith(CRITERION_SCORE_SUFFIX):
        return (f"Note of the {name.removesuffix(CRITERION_SCORE_SUFFIX)} criterion in the ImpactScore, from 0 to 5, "
                "5 for the best; empty when the value is unknown or the criterion does not apply.")
    if (manifest_description or "").endswith(INFORMATION_NOTE):
        if name.endswith("_source"):
            return (f"Source of the {name.removesuffix('_source')} value, given for information, "
                    "not part of the ImpactScore.")
        return "Raw value given for information, not part of the ImpactScore, unit in the column name."
    if name.endswith("_source"):
        return f"Source of the {name.removesuffix('_source')} criterion."
    return "Raw value of the criterion, unit in the column name."


def dataset_card(repo: str, plan: HuggingFacePlan, headers: dict[str, list[str]]) -> str:
    """README.md of the repository: YAML header (licence, one viewer configuration per dataset) and column tables."""
    entries = [entry for entry in plan.datasets if entry["id"] in headers]
    default = "gtin" if "gtin" in headers else entries[0]["id"]
    rows = max((entry.get("rows") or 0) for entry in entries)
    yaml = ["---", "license: odbl", f"pretty_name: {json.dumps('Nudger open data')}", "language:", "- fr",
            "tags:", "- gtin", "- ean", "- isbn", "- products", "- books", "- environment",
            "size_categories:", f"- {size_category(rows)}", "configs:"]
    for entry in entries:
        yaml.append(f"- config_name: {json.dumps(entry['id'])}")
        if entry["id"] == default:
            yaml.append("  default: true")
        path = f"data/{entry['id']}/*.parquet"
        yaml += ["  data_files:", "  - split: train", f"    path: {json.dumps(path)}"]
    yaml.append("---")

    generated = plan.marker.get("generatedAt") or ""
    lines = [
        "# Nudger open data",
        "",
        f"Open data of [Nudger](https://nudger.fr), converted to Parquet from the CSV files listed in the manifest of "
        f"[data.nudger.fr](https://data.nudger.fr/manifest.json), generated on {generated[:10]}.",
        "",
        "- Presentation: [nudger.fr/opendata](https://nudger.fr/opendata)",
        "- GTIN dataset: [nudger.fr/opendata/gtin](https://nudger.fr/opendata/gtin)",
        "- ISBN dataset: [nudger.fr/opendata/isbn](https://nudger.fr/opendata/isbn)",
        "- Impact datasets by category: [nudger.fr/opendata/impact](https://nudger.fr/opendata/impact)",
        "",
        "License: ODbL 1.0. The files are refreshed each week; the repository keeps no history, each refresh "
        "replaces the previous files.",
        "",
        "## Configurations",
        "",
        "| Configuration | Rows | Source file (sha256) | Documentation |",
        "| --- | --- | --- | --- |",
    ]
    for entry in entries:
        lines.append(f"| `{entry['id']}` | {row_count(entry, '')} | [{entry['file']}]({entry['url']}) "
                     f"(`{entry['sha256'][:12]}`) | {page_url(entry['id'])} |")
    lines += [
        "",
        "## Usage",
        "",
        "```python",
        "from datasets import load_dataset",
        "",
        f"dataset = load_dataset({json.dumps(repo)}, {json.dumps(default)}, split=\"train\")",
        "```",
        "",
        "```sql",
        f"SELECT * FROM 'hf://datasets/{repo}/data/{default}/*.parquet' LIMIT 10;",
        "```",
        "",
        "## Columns",
        "",
        "Identifiers and text stay strings, as in the CSV. `offers_count` is an int64 and `min_price` a double. "
        "An empty CSV cell is a null value.",
    ]
    for entry in entries:
        columns = {column.get("name"): column for column in entry.get("columns") or [] if isinstance(column, dict)}
        lines += ["", f"### `{entry['id']}`", "", "| Column | Type | Description | Fill rate |",
                  "| --- | --- | --- | --- |"]
        for name in headers[entry["id"]]:
            kind = PARQUET_TYPE_NAMES.get(PARQUET_TYPES.get(name, ""), "string")
            column = columns.get(name, {})
            rate = f"{column['fillRate']:.0%}" if isinstance(column.get("fillRate"), (int, float)) else ""
            lines.append(f"| `{name}` | {kind} | {column_description(name, column.get('description'))} | {rate} |")
    return "\n".join(yaml + [""] + lines) + "\n"


def hub_call(step: str, function: Callable[..., Any], **kwargs: Any) -> Any:
    """Runs a huggingface_hub call; its errors become a ``MirrorError``."""
    try:
        return function(**kwargs)
    except Exception as error:  # huggingface_hub raises its own HTTP and validation errors
        raise MirrorError(f"Hugging Face {step}: {error}") from None


def squash_history(api: Any, repo: str, message: str) -> None:
    hub_call("super_squash_history", api.super_squash_history, repo_id=repo, repo_type="dataset",
             commit_message=message)
    print(f"done: squashed the history of {repo}")


def apply_huggingface(plan: HuggingFacePlan, repo: str, fetch: Fetch, workdir: Path, api: Any,
                      convert: Callable[[LocalFile, Path, Path], int], hub: Any = None) -> None:
    """Converts each dataset after its checks, largest first so that its zip leaves the disk early, then commits
    everything at once and squashes the history. Nothing reaches the repository before every dataset is converted."""
    message = f"Open data of {plan.marker.get('generatedAt')}"
    if plan.squash_only:
        squash_history(api, repo, message)
        return
    upload = workdir / "huggingface"
    shutil.rmtree(upload, ignore_errors=True)
    (upload / "data").mkdir(parents=True)
    headers: dict[str, list[str]] = {}
    for entry in sorted(plan.datasets, key=lambda item: item["bytes"], reverse=True):
        require_free_space(workdir, 2 * entry["bytes"] + FREE_SPACE_MARGIN)
        local = download(fetch, entry, workdir / "zips")
        try:
            rows = convert(local, upload / "data" / entry["id"], workdir / "duckdb")
        finally:
            local.path.unlink(missing_ok=True)
        if entry.get("rows") is not None and rows != entry["rows"]:
            raise MirrorError(f"{entry['file']}: {rows} rows converted, the manifest announces {entry['rows']}")
        parts = sorted((upload / "data" / entry["id"]).glob("*.parquet"))
        print(f"converted {entry['file']}: {rows:,} rows, {len(parts)} Parquet files, "
              f"{gigabytes(sum(part.stat().st_size for part in parts))}")
        headers[entry["id"]] = local.header
    (upload / "README.md").write_text(dataset_card(repo, plan, headers), encoding="utf-8")
    (upload / HF_MARKER).write_text(json.dumps(plan.marker, indent=2) + "\n", encoding="utf-8")
    hub_call("create_repo", api.create_repo, repo_id=repo, repo_type="dataset", private=False, exist_ok=True)
    hub = hub or import_hf_modules()[1]
    # one create_commit, not upload_folder: hf_xet may split a large folder into several commits.
    # Deleting a missing folder fails the whole commit, so a new repository (no data/ yet) deletes nothing.
    existing = hub_call("list_repo_files", api.list_repo_files, repo_id=repo, repo_type="dataset")
    operations = [hub.CommitOperationDelete(path_in_repo="data/", is_folder=True)] \
        if any(path.startswith("data/") for path in existing) else []
    operations += [hub.CommitOperationAdd(path_in_repo=path.relative_to(upload).as_posix(), path_or_fileobj=str(path))
                   for path in sorted(upload.rglob("*")) if path.is_file()]
    hub_call("create_commit", api.create_commit, repo_id=repo, repo_type="dataset", operations=operations,
             commit_message=message)
    print(f"done: committed {len(headers)} datasets to {repo}")
    squash_history(api, repo, message)
    shutil.rmtree(upload, ignore_errors=True)


def import_hf_modules() -> tuple[Any, Any]:
    """duckdb and huggingface_hub, installed by the workflow only for the Hugging Face upload."""
    try:
        import duckdb
        import huggingface_hub
    except ImportError as error:
        raise MirrorError(f"{error.name} is missing: pip install -r scripts/opendata/requirements-huggingface.txt") \
            from None
    return duckdb, huggingface_hub


def run_huggingface(args: argparse.Namespace, transport: Transport, fetch: Fetch) -> int:
    repo = (args.repo or "").strip()
    if not repo:
        raise MirrorError("set the dataset repository with HF_DATASET_REPO or --repo (for example open4good/open-data)")
    token = os.environ.get("HF_TOKEN", "") if args.apply else ""
    if args.apply and not token:
        raise MirrorError("--apply needs the HF_TOKEN environment variable")
    public = Http(transport)
    manifest = read_manifest(args, public)
    plan = plan_huggingface(public, manifest, repo, args.hf_endpoint, args.manifest_url)
    print_plan("Hugging Face", plan)
    write_needed(args, plan)
    if not token or not plan.actions:
        return 0
    duckdb, hub = import_hf_modules()
    apply_huggingface(plan, repo, fetch, Path(args.workdir), hub.HfApi(endpoint=args.hf_endpoint, token=token),
                      lambda local, target, temp: convert_to_parquet(duckdb, local, target, temp), hub)
    return 0

# Same threshold as front.opendata.max-age of front-api: the weekly generation leaves one day of margin.
MAX_AGE_DAYS = 8
# Longest message posted to the alert webhook; the run link gives the rest.
ALERT_MESSAGE_LIMIT = 1000


def parse_instant(value: Any) -> datetime.datetime | None:
    """Reads an ISO 8601 instant (``Z`` accepted); ``None`` when absent or invalid, UTC when without offset."""
    if not isinstance(value, str) or not value:
        return None
    try:
        instant = datetime.datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None
    return instant if instant.tzinfo else instant.replace(tzinfo=datetime.timezone.utc)


def age_problem(label: str, generated_at: Any, now: datetime.datetime, max_age: datetime.timedelta) -> str | None:
    instant = parse_instant(generated_at)
    if instant is None:
        return f"{label}: no valid generatedAt ({generated_at!r})"
    age = now - instant
    if age > max_age:
        return (f"{label}: generatedAt {generated_at} is {age.total_seconds() / 86400:.1f} days old "
                f"(limit {max_age.days} days)")
    return None


def freshness_problems(manifest: dict[str, Any], now: datetime.datetime, max_age_days: int) -> list[str]:
    """Problems of age: the manifest or a dataset generated more than ``max_age_days`` ago, or without a date."""
    max_age = datetime.timedelta(days=max_age_days)
    problems = [age_problem("manifest", manifest.get("generatedAt"), now, max_age)]
    problems += [age_problem(f"dataset {entry['id']}", entry.get("generatedAt"), now, max_age)
                 for entry in manifest["datasets"]]
    return [problem for problem in problems if problem]


def published_files(public: Http, api: str, dataset_ref: str) -> list[str]:
    """Files of data.nudger.fr listed on data.gouv.fr, the reference of the datasets the manifest must hold.

    The datagouv mirror adds and updates resources but never removes one, so a dataset lost by the manifest stays
    listed there until someone removes its resource by hand. The Hugging Face marker would not do: the mirror
    rewrites it as soon as a dataset is missing, and it leaves the bundles out."""
    url = f"{api}/datasets/{dataset_ref}/"
    dataset = public.call("GET", url)
    resources = dataset.get("resources") if isinstance(dataset, dict) else None
    if not isinstance(resources, list):
        raise MirrorError(f"{url}: no resource list")
    host = urllib.parse.urlsplit(MANIFEST_URL).netloc
    urls = [resource.get("url") or "" for resource in resources if isinstance(resource, dict)]
    files = sorted({file_name(value) for value in urls if urllib.parse.urlsplit(value).netloc == host})
    if not files:
        raise MirrorError(f"{url}: no resource served by {host}")
    return files


def write_summary(problems: list[str], warnings: list[str], notes: list[str]) -> None:
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if not summary:
        return
    lines = ["## Open data manifest freshness", ""]
    fresh = "- ✅ fresh" if warnings else "- ✅ fresh, no dataset missing"
    lines += [f"- ❌ {problem}" for problem in problems] or [fresh]
    lines += [f"- ⚠️ {warning}" for warning in warnings]
    lines += [f"- {note}" for note in notes]
    with open(summary, "a", encoding="utf-8") as output:
        output.write("\n".join(lines) + "\n")


def run_check(args: argparse.Namespace, transport: Transport) -> int:
    now = parse_instant(args.now) if args.now else datetime.datetime.now(datetime.timezone.utc)
    if now is None:
        raise MirrorError(f"--now {args.now!r} is not an ISO 8601 instant")
    problems: list[str] = []
    warnings: list[str] = []
    notes: list[str] = []
    files: list[str] = []
    public = Http(transport)
    try:
        manifest = load_manifest(public, args.manifest_url)
        files = [entry["file"] for entry in manifest["datasets"]]
        problems += freshness_problems(manifest, now, args.max_age_days)
        print(f"manifest {args.manifest_url}: generatedAt {manifest.get('generatedAt')}, {len(files)} datasets")
    except MirrorError as error:
        problems.append(f"manifest unreadable: {redact(str(error))}")
    if files:  # an unreadable manifest is one problem, not one disappearance per dataset
        try:
            published = published_files(public, args.datagouv_api, args.datagouv_dataset)
            problems += [f"dataset file {name} has disappeared from the manifest (still listed on data.gouv.fr)"
                         for name in published if name not in files]
            notes += [f"new dataset file {name}, not yet on data.gouv.fr" for name in files if name not in published]
            notes.append(f"dataset list compared with the {len(published)} files listed on data.gouv.fr")
        except MirrorError as error:  # the reference lasts: the next daily run still sees a missing dataset
            reason = " ".join(redact(str(error)).split())  # an annotation holds one line
            warnings.append(f"dataset list not compared, data.gouv.fr reference unreadable: {reason}")
    for note in notes:
        print(note)
    for problem in problems:
        print(f"::error::open data freshness: {problem}")
    for warning in warnings:
        print(f"::warning::open data freshness: {warning}")
    write_summary(problems, warnings, notes)
    if args.problems_output and problems:
        Path(args.problems_output).write_text("; ".join(problems), encoding="utf-8")
    if problems:
        return 1
    print("open data manifest is fresh")
    return 0


def signed_alert(secret: str, message: str, run_url: str, timestamp: int) -> tuple[bytes, dict[str, str]]:
    """Body and headers of a Paperclip routine webhook in HMAC mode: ``sha256=`` HMAC of ``<timestamp>.<body>``."""
    body = json.dumps({"message": message[:ALERT_MESSAGE_LIMIT], "runUrl": run_url}).encode("utf-8")
    signature = hmac.new(secret.encode("utf-8"), f"{timestamp}.".encode("ascii") + body, hashlib.sha256).hexdigest()
    return body, {"Content-Type": "application/json", "X-Paperclip-Timestamp": str(timestamp),
                  "X-Paperclip-Signature": f"sha256={signature}"}


def run_alert(args: argparse.Namespace, transport: Transport) -> int:
    url = os.environ.get("OPENDATA_ALERT_WEBHOOK_URL", "")
    secret = os.environ.get("OPENDATA_ALERT_WEBHOOK_SECRET", "")
    if not url or not secret:
        print("::warning::open data alert not sent: OPENDATA_ALERT_WEBHOOK_URL or OPENDATA_ALERT_WEBHOOK_SECRET "
              "is not set")
        return 0
    path = Path(args.message_file) if args.message_file else None
    message = path.read_text(encoding="utf-8").strip() if path and path.is_file() else ""
    message = args.prefix + (message or "freshness check failed")
    body, headers = signed_alert(secret, message, args.run_url, int(time.time()))
    Http(transport)._send("POST", url, {"Accept": "application/json", **headers}, body, False)
    print("open data alert sent to the Ops routine")
    return 0


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.split("\n", 1)[0])
    parser.add_argument("--manifest-url", default=os.environ.get("OPENDATA_MANIFEST_URL", MANIFEST_URL))
    parser.add_argument("--apply", action="store_true", help="write to the mirror (default: print the plan only)")
    parser.add_argument("--needed-output", help="file that receives needed=true|false, such as $GITHUB_OUTPUT")
    parser.add_argument("--workdir", default=os.environ.get("OPENDATA_WORKDIR")
                        or os.path.join(tempfile.gettempdir(), "opendata-mirrors"),
                        help="directory of the downloaded zips and of the Parquet files")
    commands = parser.add_subparsers(dest="mirror", required=True)
    datagouv = commands.add_parser("datagouv", help="data.gouv.fr dataset")
    datagouv.add_argument("--datagouv-api", default=os.environ.get("DATAGOUV_API", DATAGOUV_API))
    datagouv.add_argument("--datagouv-dataset", default=os.environ.get("DATAGOUV_DATASET", DATAGOUV_DATASET))
    zenodo = commands.add_parser("zenodo", help="monthly version of the Zenodo record of the GTIN and ISBN zips")
    zenodo.add_argument("--zenodo-api", default=os.environ.get("ZENODO_API") or ZENODO_API)
    zenodo.add_argument("--zenodo-record", default=os.environ.get("ZENODO_RECORD") or ZENODO_RECORD)
    huggingface = commands.add_parser("huggingface", help="Hugging Face dataset repository in Parquet")
    huggingface.add_argument("--repo", default=os.environ.get("HF_DATASET_REPO", ""))
    huggingface.add_argument("--hf-endpoint", default=os.environ.get("HF_ENDPOINT") or HF_ENDPOINT)
    check = commands.add_parser("check", help="age of the manifest and datasets that disappeared (no write)")
    check.add_argument("--max-age-days", type=int, default=MAX_AGE_DAYS)
    check.add_argument("--datagouv-api", default=os.environ.get("DATAGOUV_API", DATAGOUV_API))
    check.add_argument("--datagouv-dataset", default=os.environ.get("DATAGOUV_DATASET", DATAGOUV_DATASET))
    check.add_argument("--now", help="ISO 8601 instant used instead of the clock (tests)")
    check.add_argument("--problems-output", help="file that receives the problems, for the alert")
    alert = commands.add_parser("alert", help="post a failure to the Paperclip routine webhook of Ops")
    alert.add_argument("--message-file", help="file holding the problems (written by check --problems-output)")
    alert.add_argument("--run-url", default="")
    alert.add_argument("--prefix", default="", help="text put before the message, such as '[ESSAI] ' for a trial")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None, transport: Transport = urllib_transport, fetch: Fetch = urllib_fetch,
         today: datetime.date | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    try:
        if args.mirror == "zenodo":
            return run_zenodo(args, transport, fetch, today or datetime.datetime.now(datetime.timezone.utc).date())
        if args.mirror == "huggingface":
            return run_huggingface(args, transport, fetch)
        if args.mirror == "check":
            return run_check(args, transport)
        if args.mirror == "alert":
            return run_alert(args, transport)
        return run_datagouv(args, transport)
    except MirrorError as error:
        print(f"error: {redact(str(error))}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
