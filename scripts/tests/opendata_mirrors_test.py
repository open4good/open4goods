"""Tests for scripts/opendata/mirrors.py: data.gouv.fr mirror (GOU-2241) and freshness check (GOU-4789)."""

from __future__ import annotations

import copy
import hashlib
import hmac
import importlib.util
import io
import json
import sys
import tempfile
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
        self.assertEqual("Nudger.fr : critères d'impact écologique, ordinateurs portables",
                         mirrors.resource_title("impact-laptop"))

    def test_every_open_category_has_a_french_title(self) -> None:
        verticals = SCRIPT.parents[2] / "verticals/src/main/resources/verticals"
        open_verticals = {path.stem for path in verticals.glob("*.yml")
                          if "enabled: true" in path.read_text(encoding="utf-8").splitlines()}
        self.assertIn("freezer", open_verticals)
        self.assertEqual(set(), open_verticals - mirrors.VERTICAL_LABELS.keys())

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


class CheckTest(unittest.TestCase):
    """Freshness check of the manifest: criteria C1 to C4 of GOU-4786."""

    FRESH_NOW = "2026-12-01T06:17:00Z"

    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.dir = Path(directory.name)
        self.summary = self.dir / "summary.md"

    def check(self, manifest=MANIFEST, now=FRESH_NOW, dataset=None, extra=()):
        argv = ["check", "--now", now, "--problems-output", str(self.dir / "problems.txt"), *extra]
        transport = FakeTransport(up_to_date_dataset() if dataset is None else dataset, manifest)
        result = run(argv, transport, {"GITHUB_STEP_SUMMARY": str(self.summary)})
        self.assertEqual([], transport.writes())
        return result

    @staticmethod
    def without(dataset_id: str) -> dict:
        return {**MANIFEST, "datasets": [entry for entry in MANIFEST["datasets"] if entry["id"] != dataset_id]}

    def test_c1_manifest_older_than_eight_days_fails_and_cites_the_age(self) -> None:
        code, out, _ = self.check(now="2026-12-08T09:00:01Z")
        self.assertEqual(1, code)
        self.assertIn("::error::open data freshness: manifest: generatedAt 2026-11-29T09:00:00Z is 9.0 days old "
                      "(limit 8 days)", out)
        self.assertIn("is 9.0 days old", (self.dir / "problems.txt").read_text())
        self.assertIn("❌ manifest", self.summary.read_text())

    def test_c1_stale_dataset_fails_even_with_a_fresh_manifest(self) -> None:
        manifest = copy.deepcopy(MANIFEST)
        manifest["datasets"][2]["generatedAt"] = "2026-11-20T08:00:00Z"
        code, out, _ = self.check(manifest)
        self.assertEqual(1, code)
        self.assertIn("::error::open data freshness: dataset impact-washing-machine: generatedAt", out)
        self.assertNotIn("dataset gtin", out)

    def test_dataset_without_date_fails(self) -> None:
        manifest = copy.deepcopy(MANIFEST)
        del manifest["datasets"][1]["generatedAt"]
        code, out, _ = self.check(manifest)
        self.assertEqual(1, code)
        self.assertIn("dataset isbn: no valid generatedAt", out)

    def test_max_age_days_moves_the_threshold(self) -> None:
        code, _, _ = self.check(extra=["--max-age-days", "1"])
        self.assertEqual(1, code)

    def test_c2_dataset_listed_on_datagouv_and_absent_from_the_manifest_fails_and_is_named(self) -> None:
        code, out, _ = self.check(self.without("impact-washing-machine"))
        self.assertEqual(1, code)
        self.assertEqual(1, out.count("::error::"))
        self.assertIn("::error::open data freshness: dataset file impact-washing-machine.zip has disappeared", out)
        self.assertIn("impact-washing-machine.zip has disappeared", (self.dir / "problems.txt").read_text())

    def test_c2_datagouv_mirror_keeps_the_reference_of_a_missing_dataset(self) -> None:
        plan = mirrors.plan_datagouv(mirrors.Http(FakeTransport(up_to_date_dataset())),
                                     self.without("impact-washing-machine"))
        self.assertEqual([], plan.actions)

    def test_c3_fresh_manifest_with_the_same_datasets_passes_silently(self) -> None:
        code, out, _ = self.check()
        self.assertEqual(0, code)
        self.assertNotIn("::", out)
        self.assertIn("compared with the 3 files", out)
        self.assertIn("✅ fresh, no dataset missing", self.summary.read_text())

    def test_c3_new_dataset_is_an_info_line(self) -> None:
        dataset = up_to_date_dataset()
        dataset["resources"].pop()
        code, out, _ = self.check(dataset=dataset)
        self.assertEqual(0, code)
        self.assertIn("new dataset file impact-washing-machine.zip", out)
        self.assertNotIn("::", out)

    def test_resource_of_another_host_is_not_a_reference(self) -> None:
        dataset = up_to_date_dataset()
        dataset["resources"].append({"id": "doc", "url": "https://example.org/notice.pdf"})
        code, out, _ = self.check(dataset=dataset)
        self.assertEqual(0, code)
        self.assertNotIn("::", out)

    def test_c4_unreadable_reference_warns_without_a_false_disappearance(self) -> None:
        for label, dataset in {"not an object": [], "no list": {"resources": None}, "empty": {"resources": []},
                               "2025 hosts only": DATASET_2025}.items():
            with self.subTest(label):
                self.summary.unlink(missing_ok=True)
                code, out, _ = self.check(dataset=dataset)
                self.assertEqual(0, code)
                self.assertIn("::warning::open data freshness: dataset list not compared", out)
                self.assertNotIn("disappeared", out)
                self.assertIn("⚠️ dataset list not compared", self.summary.read_text())
                self.assertNotIn("no dataset missing", self.summary.read_text())

    def test_c4_reference_in_http_error_warns_and_keeps_the_age_check(self) -> None:
        serve = FakeTransport({})

        def transport(method, url, headers, data):
            if url == DATASET_URL:
                raise mirrors.MirrorError(f"{method} {url} answered 503: <html>\nerror", 503)
            return serve(method, url, headers, data)

        code, out, _ = run(["check", "--now", self.FRESH_NOW], transport)
        self.assertEqual(0, code)
        self.assertIn("answered 503: <html> error\n", out)
        code, out, _ = run(["check", "--now", "2026-12-08T09:00:01Z"], transport)
        self.assertEqual(1, code)
        self.assertIn("::warning::", out)
        self.assertNotIn("disappeared", out)

    def test_unreadable_manifest_is_one_problem(self) -> None:
        code, out, _ = self.check(manifest={"schemaVersion": 2})
        self.assertEqual(1, code)
        self.assertEqual(1, out.count("::error::"))
        self.assertIn("manifest unreadable", out)

    def test_file_url_is_read_as_a_test_manifest(self) -> None:
        manifest = self.dir / "manifest.json"
        manifest.write_text(json.dumps(MANIFEST))
        serve = FakeTransport(up_to_date_dataset())
        code, out, _ = run(["--manifest-url", manifest.as_uri(), "check", "--now", self.FRESH_NOW],
                           lambda method, url, headers, data: (mirrors.urllib_transport if url.startswith("file:")
                                                               else serve)(method, url, headers, data))
        self.assertEqual(0, code, out)
        self.assertNotIn("::", out)


class AlertTest(unittest.TestCase):
    ENV = {"OPENDATA_ALERT_WEBHOOK_URL": "https://paperclip.example/api/routine-triggers/public/abc/fire",
           "OPENDATA_ALERT_WEBHOOK_SECRET": "s3cret-value"}

    def test_post_is_signed_like_a_paperclip_routine_webhook(self) -> None:
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False) as problems:
            problems.write("manifest: generatedAt 2026-11-29T09:00:00Z is 9.0 days old (limit 8 days)\n")
        self.addCleanup(Path(problems.name).unlink)
        sent = []

        def transport(method, url, headers, data):
            sent.append((method, url, headers, data))
            return mirrors.Response(202, {"status": "received"})

        with unittest.mock.patch.object(mirrors.time, "time", return_value=1767000000.5):
            code, out, _ = run(["alert", "--message-file", problems.name, "--run-url", "https://github.com/run/1"],
                               transport, self.ENV)
        self.assertEqual(0, code)
        method, url, headers, body = sent[0]
        self.assertEqual(("POST", self.ENV["OPENDATA_ALERT_WEBHOOK_URL"]), (method, url))
        self.assertEqual({"message": "manifest: generatedAt 2026-11-29T09:00:00Z is 9.0 days old (limit 8 days)",
                          "runUrl": "https://github.com/run/1"}, json.loads(body))
        self.assertEqual("1767000000", headers["X-Paperclip-Timestamp"])
        expected = hmac.new(b"s3cret-value", b"1767000000." + body, hashlib.sha256).hexdigest()
        self.assertEqual(f"sha256={expected}", headers["X-Paperclip-Signature"])
        self.assertEqual("application/json", headers["Content-Type"])
        self.assertNotIn("s3cret-value", out)

    def test_prefix_marks_a_trial_and_is_signed(self) -> None:
        sent = []

        def transport(method, url, headers, data):
            sent.append((headers, data))
            return mirrors.Response(202, {"status": "received"})

        with unittest.mock.patch.object(mirrors.time, "time", return_value=1767000000.5):
            code, _, _ = run(["alert", "--prefix", "[ESSAI] ", "--run-url", "https://github.com/run/1"],
                             transport, self.ENV)
        self.assertEqual(0, code)
        headers, body = sent[0]
        self.assertEqual({"message": "[ESSAI] freshness check failed", "runUrl": "https://github.com/run/1"},
                         json.loads(body))
        expected = hmac.new(b"s3cret-value", b"1767000000." + body, hashlib.sha256).hexdigest()
        self.assertEqual(f"sha256={expected}", headers["X-Paperclip-Signature"])

    def test_missing_secret_is_a_warning_and_sends_nothing(self) -> None:
        sent = []
        code, out, _ = run(["alert", "--run-url", "https://github.com/run/1"],
                           lambda *call: sent.append(call), {"OPENDATA_ALERT_WEBHOOK_URL": "https://x"})
        self.assertEqual(0, code)
        self.assertEqual([], sent)
        self.assertIn("::warning::open data alert not sent", out)

    def test_rejected_post_fails_without_leaking_the_url(self) -> None:
        def transport(method, url, headers, data):
            raise mirrors.MirrorError(f"{method} {url} answered 401: unauthorized", 401)

        code, _, err = run(["alert"], transport, self.ENV)
        self.assertEqual(1, code)
        self.assertIn("401", err)
        self.assertNotIn("routine-triggers", err)


if __name__ == "__main__":
    unittest.main()
