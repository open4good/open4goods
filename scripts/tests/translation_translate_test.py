"""Tests of the AI translation chain (GOU-4396), with scripted writer and reviewer."""

from __future__ import annotations

import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr
from pathlib import Path
from unittest import mock

TOOL_DIR = Path(__file__).resolve().parents[1] / "translation"
sys.path.insert(0, str(TOOL_DIR))

import parity  # noqa: E402
import translate  # noqa: E402

FRENCH = {"home": {"title": "Bonjour {name}", "cta": "Voir", "steps": ["Choisir", "Comparer"]}, "about": "À propos"}
GERMAN = {"home.title": "Hallo {name}", "home.cta": "Ansehen", "home.steps": ["Wählen", "Vergleichen"]}


def writer(texts: dict) -> translate.Chat:
    return lambda system, user: {"texts": {key: texts[key] for key in json.loads(user)["texts"] if key in texts}}


def reviewer(ok: bool, corrected: dict | None = None, calls: list | None = None) -> translate.Chat:
    def chat(system: str, user: str) -> dict:
        if calls is not None:
            calls.append(json.loads(user))
        return {"ok": ok, "issues": [] if ok else ["home.cta: Sinn verfehlt"], "corrected": corrected or {}}
    return chat


class TranslateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.locales = self.root / parity.FRONTEND_LOCALES
        self.locales.mkdir(parents=True)
        (self.locales / "fr-FR.json").write_text(json.dumps(FRENCH), encoding="utf-8")
        self.target = self.locales / "de-AT.json"

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_accepted_translation_is_written_in_french_order(self) -> None:
        self.target.write_text(json.dumps({"home": {"cta": "Anschauen"}}), encoding="utf-8")
        verdicts, written = translate.run(self.root, "de-AT", "de", ["home"], writer(GERMAN), reviewer(True),
                                          batch_size=1)
        self.assertEqual([self.target], written)
        self.assertEqual(2, len(verdicts))
        self.assertTrue(all(verdict["accepted"] for verdict in verdicts))
        self.assertEqual({"home": {"title": "Hallo {name}", "cta": "Anschauen", "steps": ["Wählen", "Vergleichen"]}},
                         json.loads(self.target.read_text(encoding="utf-8")))

    def test_broken_template_is_refused(self) -> None:
        calls: list = []
        broken = {**GERMAN, "home.title": "Hallo {nom}"}
        verdicts, written = translate.run(self.root, "de-AT", "de", ["home"], writer(broken), reviewer(True, calls=calls))
        self.assertEqual([], written)
        self.assertFalse(self.target.exists())
        self.assertFalse(verdicts[0]["accepted"])
        self.assertEqual(["missing placeholders: name", "unknown placeholders: nom"],
                         verdicts[0]["template_issues_after"]["home.title"])
        self.assertEqual(verdicts[0]["template_issues_before"], calls[0]["template_issues"])

    def test_reviewer_correction_repairs_a_template(self) -> None:
        broken = {**GERMAN, "home.title": "Hallo {nom}"}
        verdicts, written = translate.run(self.root, "de-AT", "de", ["home"], writer(broken),
                                          reviewer(True, {"home.title": "Hallo {name}"}))
        self.assertTrue(verdicts[0]["accepted"])
        self.assertEqual("Hallo {name}", json.loads(self.target.read_text(encoding="utf-8"))["home"]["title"])

    def test_reviewer_refusal_stops_the_run(self) -> None:
        verdicts, written = translate.run(self.root, "de-AT", "de", [], writer(GERMAN), reviewer(False))
        self.assertEqual(([], False), (written, verdicts[0]["accepted"]))
        self.assertEqual(["home.cta: Sinn verfehlt"], verdicts[0]["issues"])

    def test_catalogue_at_parity_becomes_managed(self) -> None:
        managed = self.root / "managed-locales.yml"
        managed.write_text("frontend: []  # comment\nyaml: []\n", encoding="utf-8")
        with mock.patch.object(parity, "MANAGED_LOCALES", managed):
            _, written = translate.run(self.root, "de-AT", "de", [], writer({**GERMAN, "about": "Über uns"}),
                                       reviewer(True))
        self.assertEqual([self.target, managed], written)
        self.assertEqual('frontend: ["de-AT"]  # comment\nyaml: []\n', managed.read_text(encoding="utf-8"))

    def test_reviewer_must_be_another_provider(self) -> None:
        with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            translate.main(["--locale", "de-AT", "--writer", "openai", "--reviewer", "openai"])


if __name__ == "__main__":
    unittest.main()
