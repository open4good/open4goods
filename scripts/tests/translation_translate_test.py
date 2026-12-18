"""Tests of the AI translation chain (GOU-4396), with scripted writer and reviewer,
and of its agents path (GOU-4488)."""

from __future__ import annotations

import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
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


class AgentsPathTest(unittest.TestCase):
    """The agents path (GOU-4488): prepare, review-request and apply through files."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.locales = self.root / parity.FRONTEND_LOCALES
        self.locales.mkdir(parents=True)
        (self.locales / "fr-FR.json").write_text(json.dumps(FRENCH), encoding="utf-8")
        self.target = self.locales / "de-AT.json"
        self.work = self.root / "work"
        with redirect_stdout(io.StringIO()):
            self.assertEqual(0, translate.main(["--root", str(self.root), "prepare", "--locale", "de-AT",
                                                "--keys", "home", "--out", str(self.work)]))
        self.batch = self.work / "batch-001.json"

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _file(self, name: str, content: object) -> Path:
        path = self.work / name
        path.write_text(json.dumps(content, ensure_ascii=False), encoding="utf-8")
        return path

    def _apply(self, draft: dict, verdict: object, *extra: str) -> tuple[int, str]:
        out = io.StringIO()
        with redirect_stdout(out), redirect_stderr(io.StringIO()):
            code = translate.main(["--root", str(self.root), "apply", "--batch", str(self.batch),
                                   "--draft", str(self._file("draft.json", {"texts": draft})),
                                   "--verdict", str(self._file("verdict.json", verdict)), *extra])
        return code, out.getvalue()

    def test_prepare_writes_batches_with_the_writer_prompt(self) -> None:
        with redirect_stdout(io.StringIO()):
            translate.main(["--root", str(self.root), "prepare", "--locale", "de-AT", "--batch-size", "2",
                            "--out", str(self.work / "small")])
        batches = [json.loads(p.read_text(encoding="utf-8")) for p in sorted((self.work / "small").iterdir())]
        self.assertEqual([["home.title", "home.cta"], ["home.steps", "about"]], [list(b["texts"]) for b in batches])
        self.assertEqual(("de-AT", "de"), (batches[0]["locale"], batches[0]["language"]))
        self.assertEqual(translate.prompts_for("de-AT", "de")[0], batches[0]["prompt"])

    def test_review_request_holds_only_the_source_the_draft_and_the_template_issues(self) -> None:
        draft = self._file("draft.json", {"texts": {**GERMAN, "home.title": "Hallo {nom}", "about": "Über"},
                                          "notes": "writer reasoning"})
        with redirect_stdout(io.StringIO()):
            translate.main(["review-request", "--batch", str(self.batch), "--draft", str(draft),
                            "--out", str(self.work)])
        request = json.loads((self.work / "batch-001-review.json").read_text(encoding="utf-8"))
        self.assertEqual({"prompt", "source", "translation", "template_issues"}, set(request))
        self.assertEqual(translate.prompts_for("de-AT", "de")[1], request["prompt"])
        self.assertEqual({**GERMAN, "home.title": "Hallo {nom}"}, request["translation"])
        self.assertEqual(["home.title"], list(request["template_issues"]))

    def test_apply_writes_an_accepted_batch(self) -> None:
        code, out = self._apply(GERMAN, {"ok": True, "issues": [], "corrected": {"home.cta": "Anschauen"}})
        self.assertEqual(0, code, out)
        self.assertEqual({"home": {"title": "Hallo {name}", "cta": "Anschauen", "steps": ["Wählen", "Vergleichen"]}},
                         json.loads(self.target.read_text(encoding="utf-8")))

    def test_apply_refuses_a_reviewer_refusal(self) -> None:
        code, out = self._apply(GERMAN, {"ok": False, "issues": ["home.cta: Sinn verfehlt"], "corrected": {}})
        self.assertEqual(1, code)
        self.assertIn("REFUSED", out)
        self.assertFalse(self.target.exists())

    def test_apply_refuses_a_broken_correction_despite_ok(self) -> None:
        code, out = self._apply(GERMAN, {"ok": True, "issues": [], "corrected": {"home.title": "Hallo {nom}"}})
        self.assertEqual(1, code)
        self.assertFalse(self.target.exists())
        self.assertIn("unknown placeholders: nom", out)

    def test_apply_refuses_a_draft_missing_a_key(self) -> None:
        code, out = self._apply({k: v for k, v in GERMAN.items() if k != "home.cta"},
                                {"ok": True, "issues": [], "corrected": {}})
        self.assertEqual(1, code)
        self.assertFalse(self.target.exists())
        self.assertIn("missing translation", out)

    def test_apply_refuses_a_final_text_of_the_wrong_shape(self) -> None:
        for draft, corrected, issue in (
                (GERMAN, {"home.cta": None}, "must be a string"),
                ({**GERMAN, "home.cta": 123}, {}, "must be a string"),
                ({**GERMAN, "home.cta": " "}, {}, "empty translation"),
                ({**GERMAN, "home.steps": "Wählen\nVergleichen"}, {}, "must be a list of 2 strings"),
                ({**GERMAN, "home.steps": ["Wählen"]}, {}, "must be a list of 2 strings"),
                ({**GERMAN, "home.cta": ["Ansehen"]}, {}, "must be a string")):
            with self.subTest(draft=draft, corrected=corrected):
                code, out = self._apply(draft, {"ok": True, "issues": [], "corrected": corrected})
                self.assertEqual(1, code)
                self.assertFalse(self.target.exists())
                self.assertIn(issue, out)

    def test_prepare_refuses_a_batch_size_below_one_and_clears_old_batches(self) -> None:
        with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            translate.main(["prepare", "--locale", "de-AT", "--batch-size", "0", "--out", str(self.work)])
        stale = self._file("batch-009.json", {})
        with redirect_stdout(io.StringIO()):
            translate.main(["--root", str(self.root), "prepare", "--locale", "de-AT", "--out", str(self.work)])
        self.assertFalse(stale.exists())

    def test_a_key_prefix_named_like_a_subcommand_stays_on_the_provider_path(self) -> None:
        with mock.patch.object(translate, "agents_main") as agents, mock.patch.object(translate, "run",
                                                                                     return_value=([], [])):
            with redirect_stdout(io.StringIO()):
                translate.main(["--keys", "apply", "--locale", "de-AT"])
        agents.assert_not_called()

    def test_apply_refuses_a_verdict_out_of_shape(self) -> None:
        code, out = self._apply(GERMAN, {"ok": "yes", "issues": []})
        self.assertEqual(1, code)
        self.assertFalse(self.target.exists())
        self.assertIn("ok must be a boolean", out)

    def test_apply_with_pr_needs_the_reviewer_agent(self) -> None:
        with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            self._apply(GERMAN, {"ok": True, "issues": [], "corrected": {}}, "--pr")
        with mock.patch.object(translate, "open_pr") as open_pr:
            code, _ = self._apply(GERMAN, {"ok": True, "issues": [], "corrected": {}}, "--pr",
                                  "--reviewer-agent", "QA")
        self.assertEqual(0, code)
        self.assertIn("`QA`", open_pr.call_args.args[4])


HIGHLIGHTS = [{"title": "Note {score}", "segments": [{"text": "Sur 20"}, {"text": "Publiée"}]},
              {"title": "Prix", "segments": [{"text": "Justes"}]}]
HIGHLIGHTS_DE = {"hero.highlights.0.title": "Note {score}", "hero.highlights.0.segments.0.text": "Von 20",
                 "hero.highlights.0.segments.1.text": "Veröffentlicht", "hero.highlights.1.title": "Preise",
                 "hero.highlights.1.segments.0.text": "Fair"}


class ListOfObjectsTest(unittest.TestCase):
    """A list of objects, such as ``home.hero.highlightsCompact``, is translated leaf by leaf (GOU-4508)."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.locales = self.root / parity.FRONTEND_LOCALES
        self.locales.mkdir(parents=True)
        self.french = {"hero": {"title": "Bonjour", "highlights": HIGHLIGHTS, "steps": ["Un", "Deux"]}}
        (self.locales / "fr-FR.json").write_text(json.dumps(self.french), encoding="utf-8")
        self.target = self.locales / "de-AT.json"
        self.work = self.root / "work"
        managed = self.root / "managed-locales.yml"
        managed.write_text("frontend: []\nyaml: []\n", encoding="utf-8")
        patch = mock.patch.object(parity, "MANAGED_LOCALES", managed)
        patch.start()
        self.addCleanup(patch.stop)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _prepare(self, *extra: str) -> list[Path]:
        with redirect_stdout(io.StringIO()):
            translate.main(["--root", str(self.root), "prepare", "--locale", "de-AT", "--keys", "hero",
                            "--out", str(self.work), *extra])
        return sorted(self.work.glob("batch-*.json"))

    def _apply(self, batches: list[Path], draft: dict) -> tuple[int, str]:
        draft_file = self.work / "draft.json"
        draft_file.write_text(json.dumps({"texts": draft}, ensure_ascii=False), encoding="utf-8")
        verdict_file = self.work / "verdict.json"
        verdict_file.write_text(json.dumps({"ok": True, "issues": [], "corrected": {}}), encoding="utf-8")
        args = ["--root", str(self.root), "apply"]
        for batch in batches:
            args += ["--batch", str(batch), "--draft", str(draft_file), "--verdict", str(verdict_file)]
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = translate.main(args)
        return code, out.getvalue() + err.getvalue()

    def test_a_list_of_objects_is_prepared_as_string_leaves(self) -> None:
        texts = json.loads(self._prepare()[0].read_text(encoding="utf-8"))["texts"]
        self.assertEqual(["hero.title", *HIGHLIGHTS_DE, "hero.steps"], list(texts))
        self.assertEqual(["Un", "Deux"], texts["hero.steps"])
        self.assertEqual({}, translate.template_issues(texts, texts))

    def test_apply_writes_the_list_with_the_shape_of_french(self) -> None:
        code, out = self._apply(self._prepare("--batch-size", "2"),
                                {"hero.title": "Hallo", **HIGHLIGHTS_DE, "hero.steps": ["Eins", "Zwei"]})
        self.assertEqual(0, code, out)
        written = json.loads(self.target.read_text(encoding="utf-8"))
        self.assertEqual([{"title": "Note {score}", "segments": [{"text": "Von 20"}, {"text": "Veröffentlicht"}]},
                          {"title": "Preise", "segments": [{"text": "Fair"}]}], written["hero"]["highlights"])
        self.assertEqual(["Eins", "Zwei"], written["hero"]["steps"])
        self.assertEqual([], parity.frontend_gaps(self.root, "de-AT"))
        self.assertEqual("Nothing to translate", self._prepare_output())

    def _prepare_output(self) -> str:
        out = io.StringIO()
        with redirect_stdout(out):
            translate.main(["--root", str(self.root), "prepare", "--locale", "de-AT", "--out", str(self.work)])
        return out.getvalue().strip()

    def test_a_missing_or_misshaped_leaf_is_refused(self) -> None:
        batches = self._prepare()
        base = {"hero.title": "Hallo", **HIGHLIGHTS_DE, "hero.steps": ["Eins", "Zwei"]}
        for draft, issue in (
                ({k: v for k, v in base.items() if k != "hero.highlights.1.segments.0.text"}, "missing translation"),
                ({**base, "hero.highlights.0.title": {"text": "Note"}}, "must be a string"),
                ({**base, "hero.highlights.1.title": ["Preise"]}, "must be a string"),
                ({**base, "hero.highlights.0.title": "Note"}, "missing placeholders: score")):
            with self.subTest(issue=issue):
                code, out = self._apply(batches, draft)
                self.assertEqual(1, code)
                self.assertIn(issue, out)
                self.assertFalse(self.target.exists())

    def test_a_whole_list_under_its_parent_key_is_not_a_translation(self) -> None:
        code, out = self._apply(self._prepare(), {"hero.title": "Hallo", "hero.highlights": HIGHLIGHTS,
                                                  "hero.steps": ["Eins", "Zwei"]})
        self.assertEqual(1, code)
        self.assertIn("missing translation", out)
        self.assertFalse(self.target.exists())

    def test_a_list_of_objects_is_never_written_in_part(self) -> None:
        batches = self._prepare("--batch-size", "3")
        code, out = self._apply(batches[:1], {"hero.title": "Hallo", **HIGHLIGHTS_DE})
        self.assertEqual(2, code)
        self.assertIn("hero.highlights.0.segments: a list of objects is written whole", out)
        self.assertFalse(self.target.exists())

    def test_merge_keeps_the_translated_items_and_rebuilds_the_french_length(self) -> None:
        target = {"hero": {"highlights": [{"title": "Alt", "segments": [{"text": "A"}, {"text": "B"}]}]}}
        texts = {key: value for key, value in HIGHLIGHTS_DE.items() if key.startswith("hero.highlights.1.")}
        merged = translate.merge(self.french, target, texts)
        self.assertEqual([{"title": "Alt", "segments": [{"text": "A"}, {"text": "B"}]},
                          {"title": "Preise", "segments": [{"text": "Fair"}]}], merged["hero"]["highlights"])


if __name__ == "__main__":
    unittest.main()
