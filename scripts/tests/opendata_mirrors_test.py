"""Tests for scripts/opendata/mirrors.py: data.gouv.fr mirror of the open data manifest (GOU-2241)."""

from __future__ import annotations

import copy
import importlib.util
import io
import json
import sys
import unittest
import unittest.mock
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "opendata" / "mirrors.py"
spec = importlib.util.spec_from_file_location("opendata_mirrors", SCRIPT)
mirrors = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = mirrors
spec.loader.exec_module(mirrors)

API = mirrors.DATAGOUV_API
DATASET_URL = f"{API}/datasets/{mirrors.DATAGOUV_DATASET}/"

MANIFEST = {
    "schemaVersion": 1,
    "generatedAt": "2026-11-29T09:00:00Z",
    "datasets": [
        {"id": "gtin", "file": "gtin-open-data.zip", "url": "https://data.nudger.fr/gtin-open-data.zip",
         "bytes": 6338749778, "sha256": "a" * 64, "rows": 118775239, "generatedAt": "2026-11-29T08:59:00Z",
         "columns": [{"name": "gtin"}, {"name": "brand"}]},
        {"id": "isbn", "file": "isbn-open-data.zip", "url": "https://data.nudger.fr/isbn-open-data.zip",
         "bytes": 370647487, "sha256": "b" * 64, "rows": 10346567, "generatedAt": "2026-11-29T08:59:00Z",
         "columns": [{"name": "isbn"}, {"name": "title"}]},
        {"id": "impact-washing-machine", "file": "impact-washing-machine.zip",
         "url": "https://data.nudger.fr/impact-washing-machine.zip", "bytes": 634111, "sha256": "c" * 64,
         "rows": 9384, "generatedAt": "2026-11-29T08:59:00Z", "columns": [{"name": "gtin"}]},
    ],
}

# Shape of the data.gouv.fr dataset as read on 29/11/2026: two remote resources on static.nudger.fr.
DATASET_2025 = {
    "id": mirrors.DATAGOUV_DATASET,
    "frequency": "weekly",
    "description": "Ce jeu de données fourni par nudger.fr contient un grand nombre de codes barres.",
    "tags": ["code-barre", "ean", "gtin", "isbn"],
    "temporal_coverage": {"start": "2025-11-26", "end": "2025-11-26"},
    "resources": [
        {"id": "isbn-rid", "title": "Nudger.fr : Base de données de codes barres ISBN",
         "url": "https://static.nudger.fr/opendata/isbn-open-data.zip", "filetype": "remote", "type": "main",
         "format": "csv", "filesize": None, "checksum": None, "mime": None},
        {"id": "gtin-rid", "title": "Nudger.fr : Base de données de codes barres GTIN",
         "url": "https://static.nudger.fr/opendata/gtin-open-data.zip", "filetype": "remote", "type": "main",
         "format": "csv", "filesize": None, "checksum": None, "mime": None},
    ],
}


class FakeTransport:
    """Serves the manifest and the dataset, and records every request."""

    def __init__(self, dataset: dict, manifest: dict = MANIFEST) -> None:
        self.dataset = dataset
        self.manifest = manifest
        self.calls: list[tuple[str, str, dict, object]] = []

    def __call__(self, method, url, headers, data):
        payload = json.loads(data) if data else None
        self.calls.append((method, url, headers, payload))
        if method == "GET" and url == mirrors.MANIFEST_URL:
            return mirrors.Response(200, self.manifest)
        if method == "GET" and url == DATASET_URL:
            return mirrors.Response(200, self.dataset)
        if method in ("POST", "PUT"):
            return mirrors.Response(201 if method == "POST" else 200, payload)
        return mirrors.Response(404, None)

    def writes(self):
        return [call for call in self.calls if call[0] != "GET"]


def up_to_date_dataset() -> dict:
    """The dataset as it should be after a successful apply of MANIFEST."""
    resources = []
    for index, entry in enumerate(MANIFEST["datasets"]):
        resources.append({"id": f"rid-{index}", **mirrors.desired_resource(entry)})
    return {"id": mirrors.DATAGOUV_DATASET, "frequency": "weekly", "description": mirrors.DATAGOUV_DESCRIPTION,
            "resources": resources}


def run(argv, transport, env=None):
    out, err = io.StringIO(), io.StringIO()
    with unittest.mock.patch.dict("os.environ", env or {}, clear=True), redirect_stdout(out), redirect_stderr(err):
        code = mirrors.main(argv, transport)
    return code, out.getvalue(), err.getvalue()


class PlanTest(unittest.TestCase):
    def test_dataset_of_2025_gets_new_urls_checksums_and_missing_resources(self) -> None:
        transport = FakeTransport(copy.deepcopy(DATASET_2025))
        plan = mirrors.plan_datagouv(mirrors.Http(transport), MANIFEST)
        summaries = [action[2] for action in plan.actions]

        self.assertEqual(4, len(plan.actions), summaries)
        gtin = next(action for action in plan.actions if "gtin-open-data.zip" in action[2])
        self.assertEqual(("PUT", f"{DATASET_URL}resources/gtin-rid/"), gtin[:2])
        self.assertEqual("https://data.nudger.fr/gtin-open-data.zip", gtin[3]["url"])
        self.assertEqual({"type": "sha256", "value": "a" * 64}, gtin[3]["checksum"])
        self.assertEqual(6338749778, gtin[3]["filesize"])
        self.assertEqual("Nudger.fr : Base de données de codes barres GTIN", gtin[3]["title"])
        created = next(action for action in plan.actions if action[0] == "POST")
        self.assertEqual(f"{DATASET_URL}resources/", created[1])
        self.assertEqual("Nudger.fr : critères d'impact écologique, lave-linge", created[3]["title"])
        self.assertIn("https://nudger.fr/opendata/impact/washing-machine", created[3]["description"])
        self.assertEqual("remote", created[3]["filetype"])
        metadata = plan.actions[-1]
        self.assertEqual(("PUT", DATASET_URL), metadata[:2])
        self.assertEqual({"description": mirrors.DATAGOUV_DESCRIPTION,
                          "tags": ["code-barre", "ean", "gtin", "isbn"],
                          "temporal_coverage": {"start": "2025-11-26", "end": "2025-11-26"}}, metadata[3])

    def test_dataset_update_without_tags_or_coverage_sends_neither(self) -> None:
        dataset = copy.deepcopy(DATASET_2025)
        del dataset["tags"]
        dataset["temporal_coverage"] = None
        plan = mirrors.plan_datagouv(mirrors.Http(FakeTransport(dataset)), MANIFEST)
        self.assertEqual({"description": mirrors.DATAGOUV_DESCRIPTION}, plan.actions[-1][3])

    def test_up_to_date_dataset_needs_no_write(self) -> None:
        transport = FakeTransport(up_to_date_dataset())
        plan = mirrors.plan_datagouv(mirrors.Http(transport), MANIFEST)
        self.assertEqual([], plan.actions)

    def test_new_sha256_updates_only_that_resource(self) -> None:
        manifest = copy.deepcopy(MANIFEST)
        manifest["datasets"][1]["sha256"] = "d" * 64
        transport = FakeTransport(up_to_date_dataset(), manifest)
        plan = mirrors.plan_datagouv(mirrors.Http(transport), manifest)
        self.assertEqual(["update resource isbn-open-data.zip (checksum)"], [action[2] for action in plan.actions])

    def test_resource_outside_the_manifest_is_left_alone(self) -> None:
        dataset = up_to_date_dataset()
        dataset["resources"].append({"id": "doc", "title": "Documentation", "url": "https://example.org/doc.pdf"})
        plan = mirrors.plan_datagouv(mirrors.Http(FakeTransport(dataset)), MANIFEST)
        self.assertEqual([], plan.actions)
        self.assertTrue(any("doc.pdf" in note and "not in the manifest" in note for note in plan.notes))

    def test_duplicate_of_a_managed_file_is_a_github_warning(self) -> None:
        dataset = up_to_date_dataset()
        dataset["resources"].append({"id": "old", "title": "Ancienne copie",
                                     "url": "https://static.nudger.fr/opendata/gtin-open-data.zip"})
        transport = FakeTransport(dataset)
        code, out, _ = run(["datagouv"], transport)
        self.assertEqual(0, code)
        self.assertIn("::warning::data.gouv.fr: resource 'Ancienne copie'", out)
        self.assertIn("nothing to write", out)

    def test_title_of_a_dataset_that_is_not_impact(self) -> None:
        self.assertEqual("Nudger.fr : ean-ranges", mirrors.resource_title("ean-ranges"))
        self.assertEqual("Nudger.fr : critères d'impact écologique, fours", mirrors.resource_title("impact-oven"))

    def test_description_links_every_opendata_page(self) -> None:
        for path in ("/opendata)", "/opendata/gtin)", "/opendata/isbn)", "/opendata/impact)"):
            self.assertIn(f"https://nudger.fr{path}", mirrors.DATAGOUV_DESCRIPTION)


class ManifestTest(unittest.TestCase):
    def test_decitre_column_is_refused(self) -> None:
        manifest = copy.deepcopy(MANIFEST)
        manifest["datasets"][1]["columns"].append({"name": "classification_decitre_1"})
        with self.assertRaisesRegex(mirrors.MirrorError, "classification_decitre_1"):
            mirrors.load_manifest(mirrors.Http(FakeTransport(DATASET_2025, manifest)))

    def test_decitre_column_as_plain_string_is_refused(self) -> None:
        manifest = copy.deepcopy(MANIFEST)
        manifest["datasets"][1]["columns"] = ["isbn", "CLASSIFICATION_DECITRE_2"]
        with self.assertRaises(mirrors.MirrorError):
            mirrors.check_forbidden_columns(manifest)

    def test_unknown_schema_version_is_refused(self) -> None:
        manifest = {**MANIFEST, "schemaVersion": 2}
        with self.assertRaisesRegex(mirrors.MirrorError, "schemaVersion"):
            mirrors.load_manifest(mirrors.Http(FakeTransport(DATASET_2025, manifest)))

    def test_dataset_without_sha256_is_refused(self) -> None:
        manifest = copy.deepcopy(MANIFEST)
        del manifest["datasets"][0]["sha256"]
        with self.assertRaisesRegex(mirrors.MirrorError, "sha256"):
            mirrors.load_manifest(mirrors.Http(FakeTransport(DATASET_2025, manifest)))


class MainTest(unittest.TestCase):
    def test_default_mode_reads_only(self) -> None:
        transport = FakeTransport(copy.deepcopy(DATASET_2025))
        code, out, _ = run(["datagouv"], transport, {"DATAGOUV_API_KEY": "secret"})
        self.assertEqual(0, code)
        self.assertEqual([], transport.writes())
        self.assertIn("to do: create resource impact-washing-machine.zip", out)
        self.assertNotIn("X-API-KEY", json.dumps([call[2] for call in transport.calls]))

    def test_apply_without_key_fails_before_any_write(self) -> None:
        transport = FakeTransport(copy.deepcopy(DATASET_2025))
        code, _, err = run(["--apply", "datagouv"], transport)
        self.assertEqual(1, code)
        self.assertIn("DATAGOUV_API_KEY", err)
        self.assertEqual([], transport.writes())

    def test_apply_sends_the_key_on_writes_only(self) -> None:
        transport = FakeTransport(copy.deepcopy(DATASET_2025))
        code, out, _ = run(["--apply", "datagouv"], transport, {"DATAGOUV_API_KEY": "secret"})
        self.assertEqual(0, code)
        self.assertEqual(4, len(transport.writes()))
        self.assertTrue(all(call[2].get("X-API-KEY") == "secret" for call in transport.writes()))
        self.assertTrue(all("X-API-KEY" not in call[2] for call in transport.calls if call[0] == "GET"))
        self.assertNotIn("secret", out)

    def test_apply_on_up_to_date_mirror_writes_nothing(self) -> None:
        transport = FakeTransport(up_to_date_dataset())
        code, out, _ = run(["--apply", "datagouv"], transport, {"DATAGOUV_API_KEY": "secret"})
        self.assertEqual(0, code)
        self.assertEqual([], transport.writes())
        self.assertIn("nothing to write", out)

    def test_read_timeout_becomes_a_mirror_error(self) -> None:
        with unittest.mock.patch.object(mirrors.urllib.request, "urlopen", side_effect=TimeoutError("timed out")):
            with self.assertRaisesRegex(mirrors.MirrorError, "timed out"):
                mirrors.urllib_transport("GET", "https://example.org/x", {}, None)

    def test_non_json_answer_becomes_a_mirror_error(self) -> None:
        response = unittest.mock.MagicMock()
        response.__enter__.return_value.read.return_value = b"<html>maintenance</html>"
        response.__enter__.return_value.status = 200
        with unittest.mock.patch.object(mirrors.urllib.request, "urlopen", return_value=response):
            with self.assertRaisesRegex(mirrors.MirrorError, "did not answer JSON"):
                mirrors.urllib_transport("GET", "https://example.org/x", {}, None)

    def test_http_error_stops_the_run_with_status_one(self) -> None:
        def failing(method, url, headers, data):
            raise mirrors.MirrorError(f"{method} {url} answered 503: unavailable")

        code, _, err = run(["datagouv"], failing)
        self.assertEqual(1, code)
        self.assertIn("503", err)


if __name__ == "__main__":
    unittest.main()
