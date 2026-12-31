"""Tests for scripts/opendata/mirrors.py: Zenodo and Hugging Face mirrors of the open data manifest (GOU-2241)."""

from __future__ import annotations

import copy
import datetime
import hashlib
import importlib.util
import io
import json
import sys
import tempfile
import threading
import types
import unittest
import unittest.mock
import zipfile
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "opendata" / "mirrors.py"
spec = importlib.util.spec_from_file_location("opendata_mirrors_uploads", SCRIPT)
mirrors = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = mirrors
spec.loader.exec_module(mirrors)

TODAY = datetime.date(2026, 11, 29)
GENERATED = "2026-11-29T09:00:00Z"
TOKEN = "tok-secret-1234"
API = mirrors.ZENODO_API
LATEST_URL = f"{API}/records/{mirrors.ZENODO_RECORD}/versions/latest"
HUB = mirrors.HF_ENDPOINT
REPO = "nudger/open-data"


def csv_zip(header: list[str], rows: list[list[str]], name: str = "data.csv") -> bytes:
    """A zip holding one CSV entry, as DatasetWriter writes it."""
    lines = [",".join(header)] + [",".join(row) for row in rows]
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr(name, "\n".join(lines) + "\n")
    return buffer.getvalue()


def entry(dataset_id: str, content: bytes, rows: int, columns: list[str]) -> dict:
    file = f"{dataset_id}-open-data.zip" if dataset_id in ("gtin", "isbn") else f"{dataset_id}.zip"
    return {"id": dataset_id, "file": file, "url": f"https://data.nudger.fr/{file}", "bytes": len(content),
            "sha256": hashlib.sha256(content).hexdigest(), "rows": rows, "generatedAt": GENERATED,
            "columns": [{"name": name, "fillRate": 0.5} for name in columns]}


GTIN_ZIP = csv_zip(["gtin", "brand", "offers_count", "min_price"], [["0012345678905", "ACME", "2", "9.99"]])
ISBN_ZIP = csv_zip(["isbn", "title", "nb_page"], [["9782070360024", "Livre", "environ 150"]])
TV_ZIP = csv_zip(["gtin", "classe_energy", "classe_energy_source"], [["3000000000017", "F", "eprel"]])
FILES = {
    "https://data.nudger.fr/gtin-open-data.zip": GTIN_ZIP,
    "https://data.nudger.fr/isbn-open-data.zip": ISBN_ZIP,
    "https://data.nudger.fr/impact-tv.zip": TV_ZIP,
    "https://data.nudger.fr/impact-all.zip": TV_ZIP,
}
MANIFEST = {
    "schemaVersion": 1,
    "generatedAt": GENERATED,
    "datasets": [
        entry("gtin", GTIN_ZIP, 1, ["gtin", "brand", "offers_count", "min_price"]),
        entry("isbn", ISBN_ZIP, 1, ["isbn", "title", "nb_page"]),
        entry("impact-tv", TV_ZIP, 1, ["gtin", "classe_energy", "classe_energy_source"]),
        {**entry("impact-all", TV_ZIP, 1, []), "file": "impact-all.zip"},
    ],
}


def md5(content: bytes) -> str:
    return hashlib.md5(content).hexdigest()


def rdm_record(published: str = "2024-11-04", version: str | None = None) -> dict:
    """Latest version as the public RDM JSON of Zenodo returns it (shape read on 29/11/2026)."""
    return {
        "id": "14035436", "created": f"{published}T14:29:30.320601+00:00", "parent": {"id": "14035435"},
        "metadata": {
            "title": "Products and books datasets", "publication_date": published, "version": version,
            "creators": [{"person_or_org": {"type": "personal", "name": "F, Goulven"},
                          "role": {"id": "datamanager"}}],
            "subjects": [{"subject": "isbn"}, {"subject": "gtin"}],
            "dates": [{"date": "2023-06-01", "type": {"id": "collected", "title": {"en": "Collected"}},
                       "description": "Start collection"}],
        },
    }


def legacy_draft(draft_id: int = 888) -> dict:
    """New version draft as the legacy deposit API serializes it: single dates lose their value there."""
    return {
        "id": draft_id, "conceptrecid": "14035435", "submitted": False, "state": "unsubmitted",
        "links": {"bucket": f"https://zenodo.org/api/files/bucket-{draft_id}"},
        "metadata": {
            "title": "Products and books datasets", "upload_type": "dataset", "access_right": "open",
            "license": "cc-by-4.0", "doi": "10.5281/zenodo.14035436", "prereserve_doi": {"doi": "x", "recid": 1},
            "creators": [{"name": "F, Goulven", "affiliation": None}], "keywords": ["isbn", "gtin"],
            "dates": [{"type": "collected", "description": "Start collection"}], "language": "fra",
            "custom": {"code:programmingLanguage": [{"id": "java", "title": {"en": "Java"}}],
                       "code:codeRepository": "https://github.com/open4good/open4goods"},
        },
    }


def draft_file(name: str, content: bytes, file_id: str) -> dict:
    return {"id": file_id, "filename": name, "filesize": len(content), "checksum": md5(content),
            "links": {"self": f"{API}/deposit/depositions/888/files/{file_id}"}}


class FakeFetch:
    def __init__(self, files: dict[str, bytes] = FILES) -> None:
        self.files = files
        self.urls: list[str] = []

    def __call__(self, url: str):
        self.urls.append(url)
        return io.BytesIO(self.files[url])


class FakeZenodo:
    """Public record, legacy deposit API and Files-REST bucket of Zenodo; records every request."""

    def __init__(self, latest: dict | None = None, drafts: list | None = None, files: list | None = None,
                 newversion: dict | None = None, stored_md5: str | None = None) -> None:
        self.latest = latest or rdm_record()
        self.drafts = drafts or []
        self.files = files if files is not None else [draft_file("gtin-open-data.zip", b"old", "f1"),
                                                      draft_file("isbn-open-data.zip", b"old", "f2")]
        self.newversion = newversion or legacy_draft()
        self.stored_md5 = stored_md5
        self.calls: list[tuple[str, str, dict, object]] = []

    def __call__(self, method, url, headers, data):
        body = data.read() if hasattr(data, "read") else data
        payload = json.loads(body) if body and "json" in headers.get("Content-Type", "") else body
        self.calls.append((method, url, headers, payload))
        if method == "GET" and url == mirrors.MANIFEST_URL:
            return mirrors.Response(200, MANIFEST)
        if method == "GET" and url == LATEST_URL:
            return mirrors.Response(200, self.latest)
        if method == "GET" and url.startswith(f"{API}/deposit/depositions?"):
            return mirrors.Response(200, self.drafts)
        if method == "POST" and url.endswith("/actions/newversion"):
            return mirrors.Response(201, self.newversion)
        if method == "GET" and url.endswith("/files"):
            return mirrors.Response(200, self.files)
        if method == "GET" and url == "https://zenodo.org/api/deposit/depositions/888":
            return mirrors.Response(200, legacy_draft())
        if method == "GET" and url == f"{API}/records/888/draft":
            return mirrors.Response(200, {"id": "888", "metadata": {
                "title": "Products and books datasets",
                "creators": [{"person_or_org": {"type": "personal", "name": "F, Goulven"}}]}})
        if method == "DELETE":
            return mirrors.Response(204, None)
        if method == "PUT" and "/files/bucket-" in url:
            return mirrors.Response(201, {"key": url.rsplit("/", 1)[-1],
                                          "checksum": f"md5:{self.stored_md5 or md5(body)}"})
        if method == "PUT":
            return mirrors.Response(200, payload)
        if method == "POST" and url.endswith("/actions/publish"):
            return mirrors.Response(202, {"id": 999, "doi": "10.5281/zenodo.999", "submitted": True})
        return mirrors.Response(404, None)

    def writes(self) -> list[tuple[str, str, dict, object]]:
        return [call for call in self.calls if call[0] != "GET"]


def run(argv, transport, fetch=None, env=None):
    out, err = io.StringIO(), io.StringIO()
    with tempfile.TemporaryDirectory() as workdir, \
            unittest.mock.patch.dict("os.environ", {"OPENDATA_WORKDIR": workdir, **(env or {})}, clear=True), \
            redirect_stdout(out), redirect_stderr(err):
        code = mirrors.main(argv, transport, fetch or FakeFetch(), TODAY)
        leftovers = [path.name for path in Path(workdir).rglob("*.zip")]
    return code, out.getvalue(), err.getvalue(), leftovers


class HttpTest(unittest.TestCase):
    def test_missing_ok_returns_none_on_401_and_404_only(self) -> None:
        def raising(status):
            def transport(method, url, headers, data):
                raise mirrors.MirrorError(f"{method} {url} answered {status}", status)
            return transport

        self.assertIsNone(mirrors.Http(raising(401)).call("GET", "https://x", missing_ok=True))
        self.assertIsNone(mirrors.Http(lambda *args: mirrors.Response(404, None)).call("GET", "https://x",
                                                                                      missing_ok=True))
        with self.assertRaises(mirrors.MirrorError):
            mirrors.Http(raising(500)).call("GET", "https://x", missing_ok=True)
        with self.assertRaises(mirrors.MirrorError):
            mirrors.Http(raising(404)).call("GET", "https://x")


class ZenodoPlanTest(unittest.TestCase):
    def plan(self, latest: dict, deposits: mirrors.Http | None = None) -> mirrors.ZenodoPlan:
        public = mirrors.Http(FakeZenodo(latest=latest))
        return mirrors.plan_zenodo(public, MANIFEST, TODAY, deposits=deposits)

    def test_version_younger_than_28_days_waits(self) -> None:
        plan = self.plan(rdm_record(published="2026-11-10", version="2026-11-08T09:00:00Z"))
        self.assertEqual([], plan.actions)
        self.assertTrue(any("19 days old" in note and "2026-12-08" in note for note in plan.notes), plan.notes)

    def test_version_holding_the_manifest_is_not_published_again(self) -> None:
        plan = self.plan(rdm_record(published="2026-09-01", version=GENERATED))
        self.assertEqual([], plan.actions)
        self.assertTrue(any("already holds" in note for note in plan.notes))

    def test_due_version_opens_a_new_version_of_the_latest_record(self) -> None:
        plan = self.plan(rdm_record())
        self.assertEqual(("POST", f"{API}/deposit/depositions/14035436/actions/newversion"), plan.actions[0][:2])
        self.assertEqual(["gtin", "isbn"], [entry["id"] for entry in plan.datasets])
        self.assertTrue(any("ZENODO_TOKEN" in note for note in plan.notes))
        self.assertIn("license odbl-1.0", plan.actions[3][2])

    def test_open_draft_of_the_concept_is_resumed(self) -> None:
        drafts = [{"id": 5, "conceptrecid": "1", "submitted": False},
                  {"id": 6, "conceptrecid": "14035435", "submitted": True},
                  {**legacy_draft(777), "metadata": {"version": "2026-11-22T09:00:00Z"}}]
        deposits = mirrors.Http(FakeZenodo(drafts=drafts), {"Authorization": f"Bearer {TOKEN}"})
        plan = self.plan(rdm_record(), deposits)
        self.assertEqual(777, plan.draft["id"])
        self.assertIn("resume the open draft 777 (version 2026-11-22T09:00:00Z)", plan.actions[0][2])

    def test_draft_files_already_uploaded_are_kept(self) -> None:
        local = {name: mirrors.LocalFile({"bytes": len(content)}, Path(name), md5(content), [])
                 for name, content in (("gtin-open-data.zip", GTIN_ZIP), ("isbn-open-data.zip", ISBN_ZIP))}
        current = [draft_file("gtin-open-data.zip", GTIN_ZIP, "f1"), draft_file("isbn-open-data.zip", b"old", "f2"),
                   draft_file("notes.txt", b"x", "f3")]
        stale, uploads = mirrors.draft_file_changes(current, local)
        self.assertEqual(["notes.txt"], [item["filename"] for item in stale])
        self.assertEqual(["isbn-open-data.zip"], uploads)

    def test_metadata_keeps_title_creators_keywords_and_dates(self) -> None:
        metadata = mirrors.zenodo_metadata(legacy_draft()["metadata"], rdm_record(), MANIFEST, TODAY)
        self.assertEqual("Products and books datasets", metadata["title"])
        self.assertEqual([{"name": "F, Goulven"}], metadata["creators"])
        self.assertEqual(["isbn", "gtin"], metadata["keywords"])
        self.assertEqual([{"start": "2023-06-01", "end": "2023-06-01", "type": "collected",
                           "description": "Start collection"}], metadata["dates"])
        self.assertEqual("odbl-1.0", metadata["license"])
        self.assertEqual(GENERATED, metadata["version"])
        self.assertEqual("2026-11-29", metadata["publication_date"])
        self.assertNotIn("doi", metadata)
        self.assertNotIn("prereserve_doi", metadata)
        self.assertEqual([{"id": "java"}], metadata["custom"]["code:programmingLanguage"])
        for link in ('href="https://nudger.fr/"', 'href="https://nudger.fr/opendata/gtin"',
                     'href="https://nudger.fr/opendata/isbn"', 'href="https://nudger.fr/opendata/impact"'):
            self.assertIn(link, metadata["description"])
        self.assertNotIn("nofollow", metadata["description"])


class ZenodoApplyTest(unittest.TestCase):
    def test_new_version_is_filled_then_published(self) -> None:
        transport = FakeZenodo()
        code, out, err, leftovers = run(["--apply", "zenodo"], transport, env={"ZENODO_TOKEN": TOKEN})
        self.assertEqual(0, code, err)
        steps = [(method, url.split("?")[0]) for method, url, _, _ in transport.writes()]
        self.assertEqual([
            ("POST", f"{API}/deposit/depositions/14035436/actions/newversion"),
            ("PUT", "https://zenodo.org/api/files/bucket-888/gtin-open-data.zip"),
            ("PUT", "https://zenodo.org/api/files/bucket-888/isbn-open-data.zip"),
            ("PUT", f"{API}/deposit/depositions/888"),
            ("PUT", f"{API}/records/888/draft"),
            ("POST", f"{API}/deposit/depositions/888/actions/publish"),
        ], steps)
        draft_put = transport.writes()[4][3]
        self.assertEqual({"id": "datamanager"}, draft_put["metadata"]["creators"][0]["role"])
        self.assertEqual(GTIN_ZIP, transport.writes()[1][3])
        self.assertEqual("odbl-1.0", transport.writes()[3][3]["metadata"]["license"])
        self.assertTrue(all(call[2]["Authorization"] == f"Bearer {TOKEN}" for call in transport.writes()))
        self.assertTrue(all("Authorization" not in call[2] for call in transport.calls
                            if call[1] in (mirrors.MANIFEST_URL, LATEST_URL)))
        self.assertIn("published record 999, DOI 10.5281/zenodo.999", out)
        self.assertNotIn(TOKEN, out + err)
        self.assertEqual([], leftovers)

    def test_open_draft_is_resumed_without_newversion(self) -> None:
        draft = legacy_draft(888)
        transport = FakeZenodo(drafts=[draft], files=[draft_file("gtin-open-data.zip", GTIN_ZIP, "f1"),
                                                      draft_file("old.zip", b"x", "f9")])
        code, out, err, _ = run(["--apply", "zenodo"], transport, env={"ZENODO_TOKEN": TOKEN})
        self.assertEqual(0, code, err)
        steps = [(method, url) for method, url, _, _ in transport.writes()]
        self.assertEqual([
            ("DELETE", f"{API}/deposit/depositions/888/files/f9"),
            ("PUT", "https://zenodo.org/api/files/bucket-888/isbn-open-data.zip"),
            ("PUT", f"{API}/deposit/depositions/888"),
            ("PUT", f"{API}/records/888/draft"),
            ("POST", f"{API}/deposit/depositions/888/actions/publish"),
        ], steps)
        self.assertIn("already holds gtin-open-data.zip", out)
        self.assertIn(("GET", f"{API}/deposit/depositions/888"), [(call[0], call[1]) for call in transport.calls])

    def test_former_newversion_answer_follows_the_latest_draft_link(self) -> None:
        published = {"id": 14035436, "submitted": True,
                     "links": {"latest_draft": "https://zenodo.org/api/deposit/depositions/888"}}
        transport = FakeZenodo(newversion=published)
        code, _, err, _ = run(["--apply", "zenodo"], transport, env={"ZENODO_TOKEN": TOKEN})
        self.assertEqual(0, code, err)
        self.assertIn(("GET", "https://zenodo.org/api/deposit/depositions/888"),
                      [(call[0], call[1]) for call in transport.calls])

    def test_wrong_sha256_stops_before_any_write(self) -> None:
        fetch = FakeFetch({**FILES, "https://data.nudger.fr/isbn-open-data.zip": ISBN_ZIP + b"tampered"})
        transport = FakeZenodo()
        code, _, err, leftovers = run(["--apply", "zenodo"], transport, fetch, {"ZENODO_TOKEN": TOKEN})
        self.assertEqual(1, code)
        self.assertIn("isbn-open-data.zip", err)
        self.assertEqual([], transport.writes())
        self.assertEqual([], leftovers)

    def test_decitre_column_in_the_zip_stops_before_any_write(self) -> None:
        decitre = csv_zip(["isbn", "title", "classification_decitre_1"], [["9782070360024", "Livre", "x"]])
        manifest = copy.deepcopy(MANIFEST)
        manifest["datasets"][1] = entry("isbn", decitre, 1, ["isbn", "title"])
        transport = FakeZenodo()
        transport_manifest = lambda method, url, headers, data: (  # noqa: E731
            mirrors.Response(200, manifest) if url == mirrors.MANIFEST_URL else transport(method, url, headers, data))
        fetch = FakeFetch({**FILES, "https://data.nudger.fr/isbn-open-data.zip": decitre})
        code, _, err, leftovers = run(["--apply", "zenodo"], transport_manifest, fetch, {"ZENODO_TOKEN": TOKEN})
        self.assertEqual(1, code)
        self.assertIn("classification_decitre_1", err)
        self.assertEqual([], transport.writes())
        self.assertEqual([], leftovers)

    def test_apply_without_token_fails_before_any_request(self) -> None:
        transport, fetch = FakeZenodo(), FakeFetch()
        code, _, err, _ = run(["--apply", "zenodo"], transport, fetch)
        self.assertEqual(1, code)
        self.assertIn("ZENODO_TOKEN", err)
        self.assertEqual([], transport.calls)
        self.assertEqual([], fetch.urls)

    def test_default_mode_never_reads_the_token(self) -> None:
        transport, fetch = FakeZenodo(), FakeFetch()
        code, out, _, _ = run(["zenodo"], transport, fetch, {"ZENODO_TOKEN": TOKEN})
        self.assertEqual(0, code)
        self.assertEqual([], transport.writes())
        self.assertEqual([], fetch.urls)
        self.assertNotIn("Authorization", json.dumps([call[2] for call in transport.calls]))
        self.assertIn("to do: open the draft of a new version of record 14035436", out)

    def test_md5_mismatch_after_upload_stops_before_publish(self) -> None:
        transport = FakeZenodo(stored_md5="0" * 32)
        code, _, err, _ = run(["--apply", "zenodo"], transport, env={"ZENODO_TOKEN": TOKEN})
        self.assertEqual(1, code)
        self.assertIn("md5", err)
        self.assertFalse(any(url.endswith("/actions/publish") for _, url, _, _ in transport.calls))

    def test_token_echoed_by_a_server_error_is_masked(self) -> None:
        transport = FakeZenodo()

        def echoing(method, url, headers, data):
            if method == "POST":
                raise mirrors.MirrorError(f"{method} {url} answered 403: bad {headers.get('Authorization')}", 403)
            return transport(method, url, headers, data)

        code, out, err, _ = run(["--apply", "zenodo"], echoing, env={"ZENODO_TOKEN": TOKEN})
        self.assertEqual(1, code)
        self.assertIn("Bearer ***", err)
        self.assertNotIn(TOKEN, out + err)


def hf_marker(manifest: dict = MANIFEST) -> dict:
    return mirrors.hf_marker(manifest, mirrors.hf_datasets(manifest), mirrors.MANIFEST_URL)


class FakeHub:
    """Public routes of the Hugging Face Hub: repository info and the marker file."""

    def __init__(self, exists: bool = True, marker: dict | None = None, commits: int = 1) -> None:
        self.exists = exists
        self.marker = marker
        self.commits = commits
        self.calls: list[tuple[str, str]] = []

    def __call__(self, method, url, headers, data):
        self.calls.append((method, url))
        if url == mirrors.MANIFEST_URL:
            return mirrors.Response(200, MANIFEST)
        if url == f"{HUB}/api/datasets/{REPO}":
            if not self.exists:
                raise mirrors.MirrorError(f"GET {url} answered 401: Repository not found", 401)
            return mirrors.Response(200, {"id": REPO})
        if url == f"{HUB}/api/datasets/{REPO}/commits/main":
            return mirrors.Response(200, [{"id": str(number)} for number in range(self.commits)])
        if url == f"{HUB}/datasets/{REPO}/resolve/main/{mirrors.HF_MARKER}" and self.marker is not None:
            return mirrors.Response(200, self.marker)
        raise mirrors.MirrorError(f"GET {url} answered 404", 404)


class FakeAdd:
    def __init__(self, path_in_repo, path_or_fileobj) -> None:
        self.path_in_repo, self.path_or_fileobj = path_in_repo, path_or_fileobj


class FakeDelete:
    def __init__(self, path_in_repo, is_folder=False) -> None:
        self.path_in_repo, self.is_folder = path_in_repo, is_folder


FAKE_HUB_MODULE = types.SimpleNamespace(CommitOperationAdd=FakeAdd, CommitOperationDelete=FakeDelete)


class RecordingApi:
    def __init__(self, fail_with: str | None = None, files: list[str] | None = None) -> None:
        self.calls: list[tuple[str, dict]] = []
        self.fail_with = fail_with
        self.files = [".gitattributes", "data/gtin/part-0.parquet"] if files is None else files
        self.readme = ""
        self.marker: dict = {}

    def create_repo(self, **kwargs):
        self.calls.append(("create_repo", kwargs))

    def list_repo_files(self, **kwargs):
        return self.files

    def create_commit(self, **kwargs):
        if self.fail_with:
            raise RuntimeError(self.fail_with)
        operations = kwargs["operations"]
        by_path = {operation.path_in_repo: operation for operation in operations
                   if isinstance(operation, FakeAdd)}
        self.readme = Path(by_path["README.md"].path_or_fileobj).read_text()
        self.marker = json.loads(Path(by_path[mirrors.HF_MARKER].path_or_fileobj).read_text())
        kwargs["files"] = sorted(by_path)
        self.calls.append(("create_commit", kwargs))

    def super_squash_history(self, **kwargs):
        self.calls.append(("super_squash_history", kwargs))


def fake_convert(local, target, temp) -> int:
    """Stands for DuckDB: one Parquet file per dataset, the row count of the manifest."""
    target.mkdir(parents=True, exist_ok=True)
    (target / "part-0.parquet").write_bytes(b"PAR1")
    return local.entry["rows"]


class HuggingFacePlanTest(unittest.TestCase):
    def test_missing_repository_is_created_with_every_dataset_but_the_bundle(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(exists=False)), MANIFEST, REPO)
        self.assertIn(f"create the public dataset repository {REPO}", plan.actions[0][2])
        self.assertEqual(["gtin", "isbn", "impact-tv"], [item["id"] for item in plan.datasets])
        self.assertIn("squash", plan.actions[-1][2])

    def test_repository_holding_the_manifest_needs_no_write(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=hf_marker())), MANIFEST, REPO)
        self.assertEqual([], plan.actions)

    def test_matching_marker_with_several_commits_only_squashes(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=hf_marker(), commits=3)), MANIFEST, REPO)
        self.assertTrue(plan.squash_only)
        self.assertEqual(1, len(plan.actions))
        self.assertIn("squash", plan.actions[0][2])

    def test_matching_marker_with_one_commit_does_not_squash(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=hf_marker(), commits=1)), MANIFEST, REPO)
        self.assertFalse(plan.squash_only)
        self.assertEqual([], plan.actions)

    def test_new_sha256_refreshes_the_repository(self) -> None:
        marker = hf_marker()
        marker["datasets"][1]["sha256"] = "0" * 64
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=marker)), MANIFEST, REPO)
        self.assertTrue(plan.actions)
        self.assertTrue(any(note.endswith("changed: isbn") for note in plan.notes), plan.notes)

    def test_layout_change_refreshes_the_repository(self) -> None:
        marker = {**hf_marker(), "layout": mirrors.HF_LAYOUT - 1}
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=marker)), MANIFEST, REPO)
        self.assertTrue(plan.actions)

    def test_repository_without_marker_is_refreshed(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=None)), MANIFEST, REPO)
        self.assertTrue(plan.actions)
        self.assertTrue(any("no readable" in note for note in plan.notes))

    def test_needed_output_tells_the_workflow(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "github_output"
            run(["--needed-output", str(output), "huggingface"], FakeHub(marker=hf_marker()),
                env={"HF_DATASET_REPO": REPO})
            run(["--needed-output", str(output), "huggingface"], FakeHub(exists=False),
                env={"HF_DATASET_REPO": REPO})
            self.assertEqual("needed=false\nneeded=true\n", output.read_text())

    def test_repository_variable_is_required(self) -> None:
        code, _, err, _ = run(["huggingface"], FakeHub())
        self.assertEqual(1, code)
        self.assertIn("HF_DATASET_REPO", err)

    def test_apply_without_token_fails_before_any_request(self) -> None:
        hub, fetch = FakeHub(exists=False), FakeFetch()
        code, _, err, _ = run(["--apply", "huggingface"], hub, fetch, {"HF_DATASET_REPO": REPO})
        self.assertEqual(1, code)
        self.assertIn("HF_TOKEN", err)
        self.assertEqual([], hub.calls)
        self.assertEqual([], fetch.urls)


class HuggingFaceApplyTest(unittest.TestCase):
    def apply(self, fetch: FakeFetch, api: RecordingApi, convert=fake_convert) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(exists=False)), MANIFEST, REPO)
        with tempfile.TemporaryDirectory() as workdir, redirect_stdout(io.StringIO()):
            mirrors.apply_huggingface(plan, REPO, fetch, Path(workdir), api, convert, FAKE_HUB_MODULE)

    def test_one_commit_then_a_squash(self) -> None:
        api = RecordingApi()
        self.apply(FakeFetch(), api)
        self.assertEqual(["create_repo", "create_commit", "super_squash_history"], [call[0] for call in api.calls])
        self.assertEqual({"repo_id": REPO, "repo_type": "dataset", "private": False, "exist_ok": True},
                         api.calls[0][1])
        upload = api.calls[1][1]
        deletes = [op for op in upload["operations"] if isinstance(op, FakeDelete)]
        self.assertEqual([("data/", True)], [(op.path_in_repo, op.is_folder) for op in deletes])
        self.assertIsInstance(upload["operations"][0], FakeDelete)
        self.assertEqual(["README.md", "data/gtin/part-0.parquet", "data/impact-tv/part-0.parquet",
                          "data/isbn/part-0.parquet", mirrors.HF_MARKER], upload["files"])
        self.assertEqual(mirrors.marker_state(hf_marker()), mirrors.marker_state(api.marker))

    def test_new_repository_deletes_nothing(self) -> None:
        # deleting a missing data/ folder makes the Hub refuse the whole commit (404, GOU-2912)
        api = RecordingApi(files=[".gitattributes"])
        self.apply(FakeFetch(), api)
        self.assertEqual(["create_repo", "create_commit", "super_squash_history"], [call[0] for call in api.calls])
        upload = api.calls[1][1]
        self.assertEqual([], [op for op in upload["operations"] if isinstance(op, FakeDelete)])
        self.assertIn("data/gtin/part-0.parquet", upload["files"])

    def test_squash_only_plan_converts_and_commits_nothing(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(marker=hf_marker(), commits=2)), MANIFEST, REPO)
        api, fetch = RecordingApi(), FakeFetch()
        with tempfile.TemporaryDirectory() as workdir, redirect_stdout(io.StringIO()):
            mirrors.apply_huggingface(plan, REPO, fetch, Path(workdir), api, fake_convert, FAKE_HUB_MODULE)
        self.assertEqual(["super_squash_history"], [call[0] for call in api.calls])
        self.assertEqual([], fetch.urls)

    def test_decitre_column_stops_before_the_first_upload(self) -> None:
        decitre = csv_zip(["isbn", "title", "classification_decitre_2"], [["9782070360024", "Livre", "x"]])
        manifest = copy.deepcopy(MANIFEST)
        manifest["datasets"][1] = entry("isbn", decitre, 1, ["isbn", "title"])
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(exists=False)), manifest, REPO)
        api = RecordingApi()
        fetch = FakeFetch({**FILES, "https://data.nudger.fr/isbn-open-data.zip": decitre})
        with tempfile.TemporaryDirectory() as workdir, redirect_stdout(io.StringIO()), \
                self.assertRaisesRegex(mirrors.MirrorError, "classification_decitre_2"):
            mirrors.apply_huggingface(plan, REPO, fetch, Path(workdir), api, fake_convert, FAKE_HUB_MODULE)
        self.assertEqual([], api.calls)

    def test_row_count_mismatch_stops_before_the_upload(self) -> None:
        api = RecordingApi()
        with self.assertRaisesRegex(mirrors.MirrorError, "rows converted"):
            self.apply(FakeFetch(), api, lambda local, target, temp: fake_convert(local, target, temp) + 1)
        self.assertEqual([], api.calls)

    def test_token_in_a_hub_error_is_masked(self) -> None:
        api = RecordingApi(fail_with=f"401 Unauthorized for token {TOKEN}")
        hub_module = types.SimpleNamespace(HfApi=lambda endpoint, token: api, CommitOperationAdd=FakeAdd,
                                           CommitOperationDelete=FakeDelete)
        with unittest.mock.patch.object(mirrors, "import_hf_modules", return_value=(None, hub_module)), \
                unittest.mock.patch.object(mirrors, "convert_to_parquet",
                                           lambda duckdb, local, target, temp: fake_convert(local, target, temp)):
            code, out, err, _ = run(["--apply", "huggingface"], FakeHub(exists=False),
                                    env={"HF_DATASET_REPO": REPO, "HF_TOKEN": TOKEN})
        self.assertEqual(1, code)
        self.assertIn("create_commit", err)
        self.assertNotIn(TOKEN, out + err)


class DatasetCardTest(unittest.TestCase):
    def setUp(self) -> None:
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(exists=False)), MANIFEST, REPO)
        headers = {"gtin": ["gtin", "brand", "offers_count", "min_price"], "isbn": ["isbn", "title", "nb_page"],
                   "impact-tv": ["gtin", "classe_energy", "classe_energy_source"]}
        self.card = mirrors.dataset_card(REPO, plan, headers)

    def test_yaml_header_declares_the_licence_and_one_config_per_dataset(self) -> None:
        header = self.card.split("---\n")[1]
        self.assertIn("license: odbl\n", header)
        self.assertIn('- config_name: "gtin"\n  default: true\n', header)
        for dataset_id in ("gtin", "isbn", "impact-tv"):
            self.assertIn(f'    path: "data/{dataset_id}/*.parquet"\n', header)
        self.assertNotIn("impact-all", header)

    def test_body_links_the_opendata_pages_and_describes_columns(self) -> None:
        for path in ("/opendata)", "/opendata/gtin)", "/opendata/isbn)", "/opendata/impact)"):
            self.assertIn(f"https://nudger.fr{path}", self.card)
        self.assertIn("| `gtin` | string |", self.card)
        self.assertIn("| `offers_count` | int64 |", self.card)
        self.assertIn("| `nb_page` | string |", self.card)
        self.assertIn("| `classe_energy_source` | string | Source of the classe_energy criterion. | 50% |", self.card)

    def test_a_column_out_of_the_score_is_not_described_as_a_criterion(self) -> None:
        note = " ; colonne d'information, n'entre pas dans l'ImpactScore"
        fridge = entry("impact-refrigerator", TV_ZIP, 1, [])
        fridge["columns"] = [
            {"name": "weight_kg", "fillRate": 0.5, "description": "Poids"},
            {"name": "energy_consumption_annual_kwh_year", "fillRate": 0.5, "description": "Consommation" + note},
            {"name": "energy_consumption_annual_source", "fillRate": 0.5, "description": "Sources" + note}]
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(exists=False)), {**MANIFEST, "datasets": [fridge]}, REPO)
        names = [column["name"] for column in fridge["columns"]]
        card = mirrors.dataset_card(REPO, plan, {"impact-refrigerator": names})
        self.assertIn("| `weight_kg` | string | Raw value of the criterion, unit in the column name. | 50% |", card)
        self.assertIn("| `energy_consumption_annual_kwh_year` | string | Raw value given for information, not part of "
                      "the ImpactScore, unit in the column name. | 50% |", card)
        self.assertIn("| `energy_consumption_annual_source` | string | Source of the energy_consumption_annual value, "
                      "given for information, not part of the ImpactScore. | 50% |", card)

    def test_the_columns_of_the_impactscore_are_not_described_as_raw_values(self) -> None:
        # GOU-5828: the dataset of a category in version 3 of the method
        names = ["classe_energy", "impact_score", "impact_score_coverage", "scale_revision", "classe_energy_score",
                 "brand_reliability_score"]
        tv = entry("impact-tv", TV_ZIP, 1, [])
        tv["columns"] = [{"name": name, "fillRate": 0.5, "description": "x"} for name in names]
        plan = mirrors.plan_huggingface(mirrors.Http(FakeHub(exists=False)), {**MANIFEST, "datasets": [tv]}, REPO)
        card = mirrors.dataset_card(REPO, plan, {"impact-tv": names})
        self.assertIn("| `classe_energy` | string | Raw value of the criterion, unit in the column name. | 50% |", card)
        self.assertIn("| `impact_score` | string | ImpactScore of the product, from 0 to 20; empty for a product that "
                      "is not rated. | 50% |", card)
        self.assertIn("| `scale_revision` | string | Fingerprint of the scale", card)
        self.assertIn("| `classe_energy_score` | string | Note of the classe_energy criterion in the ImpactScore, from 0 "
                      "to 5, 5 for the best; empty when the value is unknown or the criterion does not apply. | 50% |",
                      card)
        self.assertIn("| `brand_reliability_score` | string | Note of the brand_reliability criterion", card)
        self.assertEqual(4, card.count("Raw value of the criterion") + card.count("ImpactScore of the product")
                         + card.count("Note of the "))


class ParquetSqlTest(unittest.TestCase):
    def test_columns_are_declared_as_text_and_only_counters_are_cast(self) -> None:
        sql = mirrors.parquet_copy_sql(["gtin", "offers_count", "min_price", "nb_page", 'odd"name'],
                                       Path("/w/csv.fifo"), Path("/w/out"))
        self.assertIn("auto_detect = false", sql)
        self.assertIn("'gtin': 'VARCHAR'", sql)
        self.assertIn('CAST("offers_count" AS BIGINT)', sql)
        self.assertIn('CAST("min_price" AS DOUBLE)', sql)
        self.assertNotIn('CAST("nb_page"', sql)
        self.assertIn('"odd""name"', sql)
        self.assertIn("FILE_SIZE_BYTES '256MB'", sql)



class ConvertFailureTest(unittest.TestCase):
    def test_unreadable_zip_ends_the_conversion_instead_of_hanging(self) -> None:
        class FakeConnection:
            """Reads the named pipe like DuckDB's read_csv: the open blocks until a writer opens its side."""

            def __init__(self, pipe: Path) -> None:
                self.pipe = pipe

            def execute(self, sql: str):
                if sql.startswith("COPY"):
                    with self.pipe.open("rb") as source:
                        source.read()
                    return types.SimpleNamespace(fetchone=lambda: (0,))
                return self

            def close(self) -> None:
                pass

        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            broken = root / "isbn-open-data.zip"
            broken.write_bytes(b"not a zip")
            local = mirrors.LocalFile({"id": "isbn"}, broken, "0" * 32, ["isbn"])
            duckdb = types.SimpleNamespace(connect=lambda: FakeConnection(root / "temp" / "csv.fifo"))
            outcome: list[BaseException] = []

            def convert() -> None:
                try:
                    mirrors.convert_to_parquet(duckdb, local, root / "parquet", root / "temp")
                except BaseException as error:
                    outcome.append(error)

            worker = threading.Thread(target=convert, daemon=True)
            worker.start()
            worker.join(timeout=10)
            self.assertFalse(worker.is_alive(), "the conversion hung on the named pipe")
            self.assertEqual(1, len(outcome))
            self.assertIsInstance(outcome[0], mirrors.MirrorError)
            self.assertIn("reading the CSV failed", str(outcome[0]))


if __name__ == "__main__":
    unittest.main()
