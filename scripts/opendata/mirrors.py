#!/usr/bin/env python3
"""Keep the open data mirrors in line with the public manifest of data.nudger.fr (GOU-2241, open data lot 4).

The weekly generation of the api publishes the zips and ``manifest.json`` on the R2 bucket served as
``data.nudger.fr``. This script reads that public manifest and updates each mirror only where it differs:

* ``datagouv``: the data.gouv.fr dataset "Base de codes barres, noms et categories produits". Every manifest dataset
  is a remote resource pointing at its ``data.nudger.fr`` URL, with size and sha256; the dataset keeps a weekly
  frequency and a description that links to the /opendata pages.

The default mode only prints the plan and needs no credential. ``--apply`` writes, with the key read from the
``DATAGOUV_API_KEY`` environment variable. Procedure: ``docs/operations/opendata-mirrors.md``.

Standard library only, so that the workflow needs no install step.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from typing import Any, Callable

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
USER_AGENT = "open4goods-opendata-mirrors/1.0 (+https://nudger.fr/opendata)"

# French labels of the impact verticals, for the resource titles; an unknown vertical keeps its id.
VERTICAL_LABELS = {
    "air-conditioner": "climatiseurs",
    "dishwasher": "lave-vaisselle",
    "oven": "fours",
    "refrigerator": "réfrigérateurs",
    "smartphones": "smartphones",
    "tv": "téléviseurs",
    "washing-machine": "lave-linge",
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


@dataclass(frozen=True)
class Response:
    """Status and decoded JSON body of an HTTP call (``None`` when the body is empty)."""

    status: int
    body: Any


Transport = Callable[[str, str, dict[str, str], bytes | None], Response]


def urllib_transport(method: str, url: str, headers: dict[str, str], data: bytes | None) -> Response:
    """Sends one request with urllib and decodes its JSON body; HTTP errors become a ``MirrorError``."""
    request = urllib.request.Request(url, data=data, method=method, headers={"User-Agent": USER_AGENT, **headers})
    try:
        with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as response:
            raw = response.read()
            return Response(response.status, json.loads(raw) if raw else None)
    except urllib.error.HTTPError as error:
        excerpt = error.read(500).decode("utf-8", "replace")
        raise MirrorError(f"{method} {url} answered {error.code}: {excerpt}") from None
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

    def call(self, method: str, url: str, payload: Any = None) -> Any:
        headers = {"Accept": "application/json", **self.headers}
        data = None
        if payload is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(payload).encode("utf-8")
        response = self.transport(method, url, headers, data)
        if response.status >= 400:
            raise MirrorError(f"{method} {url} answered {response.status}")
        return response.body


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


def run_datagouv(args: argparse.Namespace, transport: Transport) -> int:
    public = Http(transport)
    manifest = load_manifest(public, args.manifest_url)
    print(f"manifest {args.manifest_url}: generated {manifest.get('generatedAt')}, "
          f"{len(manifest['datasets'])} datasets")
    plan = plan_datagouv(public, manifest, args.datagouv_api, args.datagouv_dataset)
    print_plan("data.gouv.fr", plan)
    if not args.apply or not plan.actions:
        return 0
    key = os.environ.get("DATAGOUV_API_KEY", "")
    if not key:
        raise MirrorError("--apply needs the DATAGOUV_API_KEY environment variable")
    apply_plan(Http(transport, {"X-API-KEY": key}), plan)
    return 0


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__.split("\n", 1)[0])
    parser.add_argument("--manifest-url", default=os.environ.get("OPENDATA_MANIFEST_URL", MANIFEST_URL))
    parser.add_argument("--apply", action="store_true", help="write to the mirror (default: print the plan only)")
    commands = parser.add_subparsers(dest="mirror", required=True)
    datagouv = commands.add_parser("datagouv", help="data.gouv.fr dataset")
    datagouv.add_argument("--datagouv-api", default=os.environ.get("DATAGOUV_API", DATAGOUV_API))
    datagouv.add_argument("--datagouv-dataset", default=os.environ.get("DATAGOUV_DATASET", DATAGOUV_DATASET))
    return parser.parse_args(argv)


def main(argv: list[str] | None = None, transport: Transport = urllib_transport) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    try:
        return run_datagouv(args, transport)
    except MirrorError as error:
        print(f"error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
