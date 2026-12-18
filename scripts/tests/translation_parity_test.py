"""Tests of the translation parity check (GOU-4374)."""

from __future__ import annotations

import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

TOOL_DIR = Path(__file__).resolve().parents[1] / "translation"
sys.path.insert(0, str(TOOL_DIR))

import parity  # noqa: E402
from templates import compare  # noqa: E402

TV_ENERGY = (
    "||[[Avec {watts} en marche, ]]il consomme environ {kwh} par an[[ (classe {energyClass})]], soit {cost}"
    " | Comptez {kwh} par an[[ (classe {energyClass})]][[ pour {watts}]], soit {cost}||."
)


class TemplatesTest(unittest.TestCase):
    def test_intact_translation_passes(self) -> None:
        german = (
            "||[[Mit {watts} im Betrieb ]]verbraucht er etwa {kwh} pro Jahr[[ (Klasse {energyClass})]], also {cost}"
            " | Rechnen Sie mit {kwh} pro Jahr[[ (Klasse {energyClass})]], also {cost}"
            " | {kwh} pro Jahr[[ bei {watts}]], also {cost}||."
        )
        self.assertEqual([], compare(TV_ENERGY, german))

    def test_variant_count_is_free_but_groups_are_not(self) -> None:
        issues = compare(TV_ENERGY, "[[Mit {watts}, ]]verbraucht er {kwh}[[ (Klasse {energyClass})]], also {cost}.")
        self.assertEqual(["alternation groups ||...||: expected 1, got 0"], issues)

    def test_renamed_placeholder_is_refused(self) -> None:
        issues = compare("Bonjour {name}, {count} produits", "Hallo {nom}, {count} Produkte")
        self.assertIn("missing placeholders: name", issues)
        self.assertIn("unknown placeholders: nom", issues)

    def test_placeholder_moved_out_of_optional_segment_is_refused(self) -> None:
        issues = compare("Prix {price}[[ chez {merchant}]]", "Preis {price} bei {merchant}")
        self.assertEqual(
            ["placeholders of the optional segments [[...]] differ: expected merchant, got none"], issues
        )

    def test_broken_brackets_are_refused(self) -> None:
        issues = compare("Prix {price}[[ chez {merchant}]]", "Preis {price}[[ bei {merchant}]")
        self.assertIn("unbalanced optional segment [[...]]", issues)
        issues = compare("||a {x} | b {x}||", "||a {x} | b {x}|")
        self.assertIn("unbalanced alternation group ||...||", issues)
        self.assertIn("unbalanced braces {...}", compare("{count} produits", "{count Produkte"))

    def test_plural_forms_and_literal_pipe(self) -> None:
        source = "aucun produit | {n} produit | {n} produits"
        self.assertEqual([], compare(source, "keine Produkte | {n} Produkt | {n} Produkte"))
        self.assertEqual(
            ["plural forms (bare |): expected 3, got 2"], compare(source, "{n} Produkt | {n} Produkte")
        )
        self.assertEqual([], compare("Nudger {'|'} Comparer", "Nudger {'|'} Vergleichen"))
        self.assertEqual(
            ["missing placeholders: '|'", "plural forms (bare |): expected 1, got 2"],
            compare("Nudger {'|'} Comparer", "Nudger | Vergleichen"),
        )

    def test_linked_messages_must_be_kept(self) -> None:
        self.assertEqual([], compare("Voir @:common.more", "Siehe @:common.more"))
        self.assertEqual(
            ["linked messages @:key differ: expected common.more, got none"],
            compare("Voir @:common.more", "Siehe mehr"),
        )


class ParityTest(unittest.TestCase):
    def setUp(self) -> None:
        parity.yaml_trees.cache_clear()
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        locales = self.root / parity.FRONTEND_LOCALES
        locales.mkdir(parents=True)
        self._json(locales / "fr-FR.json", {"home": {"title": "Bonjour {name}", "cta": "Voir"}})
        resources = self.root / parity.YAML_RESOURCES / "verticals"
        resources.mkdir(parents=True)
        (resources / "tv.yml").write_text(
            "id: tv\n"
            "i18n:\n"
            "  fr:\n"
            "    title: \"Téléviseur {brand}[[ {model}]]\"\n"
            "    designation: [\"téléviseur\", \"TV\"]\n"
            "  de:\n"
            "    title: \"Fernseher {brand}[[ {model}]]\"\n"
            "    designation: [\"Fernseher\"]\n"
            "subsets:\n"
            "  - id: small\n"
            "    title:\n"
            "      fr: \"Petits écrans\"\n",
            encoding="utf-8",
        )

    def tearDown(self) -> None:
        self.tmp.cleanup()

    @staticmethod
    def _json(path: Path, data: dict) -> None:
        path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")

    def test_frontend_parity(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        self._json(locales / "de-AT.json", {"home": {"title": "Hallo {name}", "cta": "Ansehen"}})
        self.assertEqual([], parity.frontend_gaps(self.root, "de-AT"))

        self._json(locales / "de-AT.json", {"home": {"title": "Hallo {nom}"}, "extra": "x"})
        self.assertEqual(
            [
                "frontend/i18n/locales/de-AT.json:extra [de-AT]: key absent from French",
                "frontend/i18n/locales/de-AT.json:home.cta [de-AT]: missing translation",
                "frontend/i18n/locales/de-AT.json:home.title [de-AT]: missing placeholders: name",
                "frontend/i18n/locales/de-AT.json:home.title [de-AT]: unknown placeholders: nom",
            ],
            sorted(str(gap) for gap in parity.frontend_gaps(self.root, "de-AT")),
        )

    def test_list_of_objects_is_compared_item_by_item(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        items = [{"title": "Note {score}", "segments": [{"text": "Sur 20"}]}, {"title": "Prix", "segments": []}]
        self._json(locales / "fr-FR.json", {"hero": {"highlights": items}})
        self._json(locales / "de-AT.json", {"hero": {"highlights": [
            {"title": "Note {score}", "segments": [{"text": "Von 20"}]}, {"title": "Preise", "segments": []}]}})
        self.assertEqual([], parity.frontend_gaps(self.root, "de-AT"))

        self._json(locales / "de-AT.json", {"hero": {"highlights": [{"title": "Note", "segments": "Von 20"}]}})
        self.assertEqual(
            [
                "frontend/i18n/locales/de-AT.json:hero.highlights[0].segments [de-AT]: key absent from French",
                "frontend/i18n/locales/de-AT.json:hero.highlights[0].segments[0].text [de-AT]: missing translation",
                "frontend/i18n/locales/de-AT.json:hero.highlights[0].title [de-AT]: missing placeholders: score",
                "frontend/i18n/locales/de-AT.json:hero.highlights[1].segments [de-AT]: missing translation",
                "frontend/i18n/locales/de-AT.json:hero.highlights[1].title [de-AT]: missing translation",
            ],
            sorted(str(gap) for gap in parity.frontend_gaps(self.root, "de-AT")),
        )

    def test_missing_catalogue_is_a_gap(self) -> None:
        self.assertEqual(
            ["frontend/i18n/locales/de-AT.json [de-AT]: catalogue not found"],
            [str(gap) for gap in parity.frontend_gaps(self.root, "de-AT")],
        )

    def test_yaml_language_blocks(self) -> None:
        self.assertEqual(["de"], parity.yaml_languages(self.root))
        self.assertEqual(
            ["verticals/src/main/resources/verticals/tv.yml:subsets[0].title [de]: missing translation"],
            [str(gap) for gap in parity.yaml_gaps(self.root, "de")],
        )

    def test_localisable_with_default_is_a_language_block(self) -> None:
        (self.root / parity.YAML_RESOURCES / "attributes.yml").write_text(
            "power:\n  name:\n    default: \"Power\"\n    fr: \"Puissance\"\n", encoding="utf-8")
        self.assertEqual(["de"], parity.yaml_languages(self.root))
        self.assertIn(
            "verticals/src/main/resources/attributes.yml:power.name [de]: missing translation",
            [str(gap) for gap in parity.yaml_gaps(self.root, "de")],
        )

    def test_broken_yaml_template_is_refused(self) -> None:
        tv = self.root / parity.YAML_RESOURCES / "verticals" / "tv.yml"
        tv.write_text(tv.read_text(encoding="utf-8").replace("Fernseher {brand}[[ {model}]]", "Fernseher {brand} {model}"),
                      encoding="utf-8")
        self.assertIn(
            "verticals/src/main/resources/verticals/tv.yml:i18n.title [de]: "
            "placeholders of the optional segments [[...]] differ: expected model, got none",
            [str(gap) for gap in parity.yaml_gaps(self.root, "de")],
        )

    def test_only_managed_locales_block(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        self._json(locales / "en-US.json", {"home": {"title": "Hello"}})
        with mock.patch.object(parity, "load_managed", return_value=([], [])), redirect_stdout(io.StringIO()) as out:
            self.assertEqual(0, parity.main(["--root", str(self.root)]))
        self.assertIn("frontend en-US: 2 gap(s) (not managed)", out.getvalue())

        with mock.patch.object(parity, "load_managed", return_value=(["en-US"], [])), redirect_stdout(io.StringIO()):
            self.assertEqual(1, parity.main(["--root", str(self.root)]))
        with redirect_stdout(io.StringIO()):
            self.assertEqual(1, parity.main(["--root", str(self.root), "--yaml", "de"]))

    def test_repository_managed_translations_are_at_parity(self) -> None:
        with redirect_stdout(io.StringIO()) as out:
            code = parity.main([])
        self.assertEqual(0, code, out.getvalue())


if __name__ == "__main__":
    unittest.main()
