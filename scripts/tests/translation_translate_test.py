"""Tests of the AI translation chain (GOU-4396), with scripted writer and reviewer,
of its agents path (GOU-4488) and of the YAML of the verticals (GOU-5198)."""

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

import yaml  # noqa: E402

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
        managed.write_text("frontend: []  # comment\nyaml: []\nfrontend_in_translation: [de-AT]\n", encoding="utf-8")
        with mock.patch.object(parity, "MANAGED_LOCALES", managed):
            _, written = translate.run(self.root, "de-AT", "de", [], writer({**GERMAN, "about": "Über uns"}),
                                       reviewer(True))
        self.assertEqual([self.target, managed], written)
        self.assertEqual('frontend: ["de-AT"]  # comment\nyaml: []\nfrontend_in_translation: []\n',
                         managed.read_text(encoding="utf-8"))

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
        self.assertEqual({**GERMAN, "home.title": "Hallo {nom}", "about": "Über"}, request["translation"])
        self.assertEqual({"about": ["key absent from French"]},
                         {key: issues for key, issues in request["template_issues"].items() if key != "home.title"})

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


# A list of objects, as impactScoreVersionsPage.entries.v2.changes (GOU-4506).
CARDS = {"hero": {"cards": [{"title": "Note {score}", "segments": [{"text": "Une note"}, {"text": "sur 20"}],
                             "rank": 1, "new": True},
                            {"title": "Prix", "segments": [{"text": "Les offres"}], "rank": 2, "new": None}],
                  "tags": ["Ouvert", "Libre"]}}
CARDS_DE = {"hero.cards[0].title": "Note {score}", "hero.cards[0].segments[0].text": "Eine Note",
            "hero.cards[0].segments[1].text": "von 20", "hero.cards[1].title": "Preis",
            "hero.cards[1].segments[0].text": "Die Angebote", "hero.tags": ["Offen", "Frei"]}


class ListOfObjectsTest(unittest.TestCase):
    """A list of objects is translated leaf by leaf and written back with the French structure (GOU-4506)."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.locales = self.root / parity.FRONTEND_LOCALES
        self.locales.mkdir(parents=True)
        (self.locales / "fr-FR.json").write_text(json.dumps(CARDS), encoding="utf-8")
        self.target = self.locales / "de-AT.json"
        self.work = self.root / "work"
        managed = self.root / "managed-locales.yml"
        managed.write_text("frontend: []\nyaml: []\n", encoding="utf-8")
        self.managed = mock.patch.object(parity, "MANAGED_LOCALES", managed)
        self.managed.start()

    def tearDown(self) -> None:
        self.managed.stop()
        self.tmp.cleanup()

    def _apply(self, draft: dict) -> tuple[int, str]:
        with redirect_stdout(io.StringIO()):
            translate.main(["--root", str(self.root), "prepare", "--locale", "de-AT", "--keys", "hero",
                            "--out", str(self.work)])
        (self.work / "draft.json").write_text(json.dumps({"texts": draft}), encoding="utf-8")
        (self.work / "verdict.json").write_text(json.dumps({"ok": True, "issues": [], "corrected": {}}),
                                                encoding="utf-8")
        out = io.StringIO()
        with redirect_stdout(out), redirect_stderr(io.StringIO()):
            code = translate.main(["--root", str(self.root), "apply", "--batch", str(self.work / "batch-001.json"),
                                   "--draft", str(self.work / "draft.json"),
                                   "--verdict", str(self.work / "verdict.json")])
        return code, out.getvalue()

    def test_leaves_walk_a_list_of_objects_like_parity(self) -> None:
        self.assertEqual(list(CARDS_DE), list(translate.leaves(CARDS)))
        self.assertEqual(set(parity.flatten(CARDS)) - {"hero.cards[0].rank", "hero.cards[0].new",
                                                       "hero.cards[1].rank", "hero.cards[1].new"},
                         set(translate.leaves(CARDS)))

    def test_the_french_catalogue_passes_as_its_own_translation(self) -> None:
        french = json.loads((parity.ROOT / parity.FRONTEND_LOCALES / "fr-FR.json").read_text(encoding="utf-8"))
        texts = translate.leaves(french)
        self.assertEqual({}, translate.template_issues(texts, texts))
        self.assertIn("impactScoreVersionsPage.entries.v2.changes[0].change", texts)
        self.assertEqual(french, translate.merge(french, {}, texts))

    def test_apply_writes_the_list_with_the_french_structure(self) -> None:
        code, out = self._apply(CARDS_DE)
        self.assertEqual(0, code, out)
        self.assertEqual({"hero": {"cards": [{"title": "Note {score}",
                                              "segments": [{"text": "Eine Note"}, {"text": "von 20"}],
                                              "rank": 1, "new": True},
                                             {"title": "Preis", "segments": [{"text": "Die Angebote"}],
                                              "rank": 2, "new": None}],
                                   "tags": ["Offen", "Frei"]}},
                         json.loads(self.target.read_text(encoding="utf-8")))

    def test_a_broken_structure_is_refused_key_by_key(self) -> None:
        for draft, key, issue in (
                ({k: v for k, v in CARDS_DE.items() if not k.startswith("hero.cards[1]")},
                 "hero.cards[1].title", "missing translation"),
                ({**CARDS_DE, "hero.cards[1].segments[1].text": "Mehr"}, "hero.cards[1].segments[1].text",
                 "key absent from French"),
                ({**CARDS_DE, "hero.cards[0].title": {"text": "Note"}}, "hero.cards[0].title", "must be a string"),
                ({k: v for k, v in CARDS_DE.items() if not k.startswith("hero.cards")}
                 | {"hero.cards": [{"title": "Note {score}"}]}, "hero.cards", "key absent from French")):
            with self.subTest(key=key):
                code, out = self._apply(draft)
                self.assertEqual(1, code)
                self.assertFalse(self.target.exists())
                self.assertEqual([issue], json.loads(out[:out.rindex("]") + 1])[0]["template_issues_after"][key])

    def test_merge_keeps_the_items_already_translated(self) -> None:
        target = {"hero": {"cards": [{"title": "Note {score}", "segments": [{"text": "Eine Note"}]}]}}
        self.assertEqual(["hero.cards[0].segments[1].text", "hero.cards[1].title", "hero.cards[1].segments[0].text",
                          "hero.tags"],
                         [key for key in translate.leaves(CARDS) if key not in translate.leaves(target)])
        merged = translate.merge(CARDS, target, {"hero.cards[1].title": "Preis"})
        self.assertEqual({"cards": [{"title": "Note {score}", "segments": [{"text": "Eine Note"}, {}],
                                     "rank": 1, "new": True},
                                    {"title": "Preis", "rank": 2, "new": None}]},
                         merged["hero"])
        self.assertEqual({}, translate.merge(CARDS, {}, {}))


# The YAML of the verticals (GOU-5198): comments, block scalars, a flow mapping, a repeated text, machine leaves.
TV_YAML = """# Televisions
id: tv
i18n:
  fr:
    url:
      prefix: "|| tv | téléviseur ||"  # ASCII
      attrs:
        - BRAND
    verticalHomeUrl: "televiseurs"
    text: |-
      Un écran.

      Voir [le guide](/televiseurs/guide).

  # English
  en:
    verticalHomeUrl: "tvs"
subsets:
  - id: big
    title: { fr: "Grands écrans" }  # flow
    url:
      default: "big"
      fr: "grands-ecrans"
  - id: small
    title:
      fr: >-
        Grands
        écrans
    url:
      fr: "petits-ecrans"
"""
TV = "verticals/tv.yml:"
TV_DE = {f"{TV}i18n.url.prefix": "|| fernseher | tv ||", f"{TV}i18n.verticalHomeUrl": "fernseher",
         f"{TV}i18n.text": "Ein Bildschirm.\n\n" + "Ein langer Satz für die Breite der Zeile. " * 4 + "Ende.",
         f"{TV}subsets[0].title": "Große Bildschirme", f"{TV}subsets[0].url": "grosse-bildschirme",
         f"{TV}subsets[1].url": "kleine-bildschirme"}


class VerticalsYamlTest(unittest.TestCase):
    """The texts of the verticals: asked once, written in place, nothing else changed (GOU-5198)."""

    def setUp(self) -> None:
        parity.yaml_trees.cache_clear()
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        resources = self.root / parity.YAML_RESOURCES
        for directory in ("verticals", "attributes"):
            (resources / directory).mkdir(parents=True)
        self.tv = resources / "verticals" / "tv.yml"
        self.tv.write_text(TV_YAML, encoding="utf-8")
        (resources / "attributes" / "INDEX.yml").write_text('suffix:\n  fr: ""\n', encoding="utf-8")
        self.work = self.root / "work"
        managed = self.root / "managed-locales.yml"
        managed.write_text("frontend: []\nyaml: []  # comment\n", encoding="utf-8")
        patch = mock.patch.object(parity, "MANAGED_LOCALES", managed)
        patch.start()
        self.addCleanup(self.tmp.cleanup)
        self.addCleanup(patch.stop)
        self.managed = managed
        self.batch = self._prepare()

    def _prepare(self, *extra: str) -> dict:
        with redirect_stdout(io.StringIO()):
            translate.main(["--root", str(self.root), "prepare", "--source", "yaml", "--locale", "de-AT",
                            "--out", str(self.work), *extra])
        path = self.work / "batch-001.json"
        return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"texts": {}}

    def _apply(self, draft: dict) -> tuple[int, str]:
        (self.work / "draft.json").write_text(json.dumps({"texts": draft}), encoding="utf-8")
        (self.work / "verdict.json").write_text('{"ok": true, "issues": [], "corrected": {}}', encoding="utf-8")
        out = io.StringIO()
        with redirect_stdout(out), redirect_stderr(out):
            code = translate.main(["--root", str(self.root), "apply", "--batch", str(self.work / "batch-001.json"),
                                   "--draft", str(self.work / "draft.json"),
                                   "--verdict", str(self.work / "verdict.json")])
        return code, out.getvalue()

    def test_prepare_asks_a_repeated_text_once_and_no_machine_leaf(self) -> None:
        self.assertEqual(list(TV_DE), list(self.batch["texts"]))
        self.assertEqual(translate.prompts_for("de-AT", "de", "yaml")[0], self.batch["prompt"])
        self.assertIn("Texts of the verticals", self.batch["prompt"])
        self.assertEqual({f"{TV}subsets[1].url"}, set(self._prepare("--keys", f"{TV}subsets[1].url")["texts"]))

    def test_apply_only_adds_lines_and_reaches_parity(self) -> None:
        code, out = self._apply(TV_DE)
        self.assertEqual(0, code, out)
        text = self.tv.read_text(encoding="utf-8")
        flow = '{ fr: "Grands écrans", de: "Große Bildschirme" }'
        self.assertIn(flow, text)
        kept = iter(text.replace(flow, '{ fr: "Grands écrans" }').splitlines())
        self.assertTrue(all(line in kept for line in TV_YAML.splitlines()), "a former line moved or changed")
        tree = yaml.safe_load(text)
        self.assertEqual({"url": {"prefix": "|| fernseher | tv ||", "attrs": ["BRAND"]}, "verticalHomeUrl": "fernseher",
                          "text": TV_DE[f"{TV}i18n.text"]}, tree["i18n"]["de"])
        self.assertEqual("Große Bildschirme", tree["subsets"][1]["title"]["de"])
        self.assertEqual([], parity.yaml_gaps(self.root, "de"))
        self.assertEqual('frontend: []\nyaml: ["de"]  # comment\n', self.managed.read_text(encoding="utf-8"))
        self.assertEqual({}, self._prepare()["texts"])

    def test_a_new_french_text_completes_the_existing_translation(self) -> None:
        self._apply(TV_DE)
        self.tv.write_text(self.tv.read_text(encoding="utf-8").replace(
            '    verticalHomeUrl: "televiseurs"\n', '    verticalHomeUrl: "televiseurs"\n    title: "Téléviseurs"\n'),
            encoding="utf-8")
        parity.yaml_trees.cache_clear()
        self.assertEqual({f"{TV}i18n.title": "Téléviseurs"}, self._prepare()["texts"])
        self.assertEqual(0, self._apply({f"{TV}i18n.title": "Fernseher"})[0])
        german = yaml.safe_load(self.tv.read_text(encoding="utf-8"))["i18n"]["de"]
        self.assertEqual(("Fernseher", "fernseher"), (german["title"], german["verticalHomeUrl"]))

    def test_a_bad_slug_prefix_or_link_is_refused(self) -> None:
        for key, text, issue in (
                ("subsets[0].url", "große-bildschirme", "a slug is made of"),
                ("i18n.url.prefix", "|| kühlschrank ||", "a URL prefix holds"),
                ("i18n.text", "Siehe [Ratgeber](/televiseurs/guide).", "links to French pages: /televiseurs/guide"),
                ("subsets[1].url", "grosse-bildschirme", "slug grosse-bildschirme shared by several pages")):
            with self.subTest(key=key):
                code, out = self._apply({**TV_DE, f"{TV}{key}": text})
                self.assertNotEqual(0, code)
                self.assertIn(issue, out)
                self.assertEqual(TV_YAML, self.tv.read_text(encoding="utf-8"))

    def test_a_french_text_changed_since_the_batch_is_refused(self) -> None:
        self.tv.write_text(TV_YAML.replace("petits-ecrans", "mini-ecrans"), encoding="utf-8")
        parity.yaml_trees.cache_clear()
        code, out = self._apply(TV_DE)
        self.assertEqual(2, code)
        self.assertIn("French changed since the batch: verticals/tv.yml:subsets[1].url", out)


if __name__ == "__main__":
    unittest.main()
