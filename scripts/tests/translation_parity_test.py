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

import yaml  # noqa: E402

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

    def test_typography_literals_are_free(self) -> None:
        source = "Aucun résultat pour {'\\u00AB\\u00A0'}{query}{'\\u00A0\\u00BB'}"
        self.assertEqual([], compare(source, "No results for “{query}”"))
        self.assertEqual([], compare("{count} produits{'\u00a0'}: x", "{count} products: x"))
        self.assertEqual(["missing placeholders: '@'"], compare("contact{'@'}nudger.fr", "contact"))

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

    def test_missing_catalogue_is_a_gap(self) -> None:
        self.assertEqual(
            ["frontend/i18n/locales/de-AT.json [de-AT]: catalogue not found"],
            [str(gap) for gap in parity.frontend_gaps(self.root, "de-AT")],
        )

    def test_overlay_is_checked_on_the_loaded_catalogue(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        self._json(locales / "fr-FR.json", {
            "home": {"title": "Bonjour {name}", "origin": "Fait en France", "index": "L'indice de réparabilité"},
            "lang": {"fr": "Français"},
            "policy": "Article D111-6 du Code de la consommation",
        })
        self._json(locales / "fr-BE.json", {
            "home": {"origin": "Fait en Europe", "index": "L'indice français"},
            "policy": "Article D111-6 du Code de la consommation français",
        })
        self.assertEqual([], parity.overlay_gaps(self.root, "fr-BE", ["lang.fr"]))

        self._json(locales / "fr-BE.json", {"home": {"title": "Bonjour", "origin": "Fait en France"}, "extra": "x"})
        self.assertEqual(
            [
                "extra [fr-BE]: key absent from French",
                "home.index [fr-BE]: the French text cites France: write its own version or an exception",
                "home.origin [fr-BE]: exception without use, to remove",
                "home.origin [fr-BE]: same text as French, to remove",
                "home.title [fr-BE]: missing placeholders: name",
                "lang.fr [fr-BE]: the French text cites France: write its own version or an exception",
                "old.key [fr-BE]: exception without use, to remove",
                "policy [fr-BE]: the French text cites France: write its own version or an exception",
            ],
            [
                str(gap).removeprefix("frontend/i18n/locales/fr-BE.json:")
                for gap in parity.overlay_gaps(self.root, "fr-BE", ["home.origin", "old.key"])
            ],
        )

    def test_the_french_flag_is_refused_in_the_loaded_overlay(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        self._json(locales / "fr-FR.json", {"title": "\U0001F1EB\U0001F1F7 Ouvert", "cta": "Voir"})
        self._json(locales / "fr-BE.json", {"title": "Ouvert"})
        self.assertEqual([], parity.overlay_gaps(self.root, "fr-BE", []))

        self._json(locales / "fr-BE.json", {"cta": "\U0001F1EB\U0001F1F7 Voir"})
        self.assertEqual(
            [
                "cta [fr-BE]: shows the French flag",
                "title [fr-BE]: the French text cites France: write its own version or an exception",
            ],
            self._overlay_gaps([]),
        )

    def test_an_overlay_copies_a_whole_list_to_change_one_item(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        items = [{"title": "Prix"}, {"title": "Fait en France"}, {"title": "Avis de l'ADEME"}]
        self._json(locales / "fr-FR.json", {"items": items})
        changed = [items[0], {"title": "Fait en Europe"}, items[2]]
        self._json(locales / "fr-BE.json", {"items": changed})
        # A copied item is not a version of its own: when it cites France, it still needs an exception.
        self.assertEqual(
            ["items[2].title [fr-BE]: the French text cites France: write its own version or an exception"],
            self._overlay_gaps([]),
        )
        self.assertEqual([], self._overlay_gaps(["items[2].title"]))

        self._json(locales / "fr-BE.json", {"items": items})
        self.assertEqual(
            [f"items[{index}].title [fr-BE]: same text as French, to remove" for index in range(3)],
            self._overlay_gaps([]),
        )

    def _overlay_gaps(self, exceptions: list[str]) -> list[str]:
        gaps = parity.overlay_gaps(self.root, "fr-BE", exceptions)
        return [str(gap).removeprefix("frontend/i18n/locales/fr-BE.json:") for gap in gaps]

    def test_an_overlay_blocks_without_being_counted_as_a_translation(self) -> None:
        locales = self.root / parity.FRONTEND_LOCALES
        self._json(locales / "fr-FR.json", {"home": {"origin": "Fait en France", "cta": "Voir"}})
        self._json(locales / "fr-BE.json", {})
        with mock.patch.object(parity, "load_managed", return_value=([], [])), \
                mock.patch.object(parity, "load_overlays", return_value={"fr-BE": []}), \
                redirect_stdout(io.StringIO()) as out:
            self.assertEqual(1, parity.main(["--root", str(self.root)]))
        self.assertIn("overlay fr-BE: 1 gap(s) (blocking)", out.getvalue())
        self.assertNotIn("frontend fr-BE", out.getvalue())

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

    def test_every_catalogue_the_frontend_can_load_is_managed_or_in_translation(self) -> None:
        wrappers = (parity.ROOT / parity.FRONTEND_LOCALES).glob("*.ts")
        loaded = {file.stem for file in wrappers if file.with_suffix(".json").exists()} - {parity.FRONTEND_SOURCE}
        self.assertIn("en-US", loaded)
        config = yaml.safe_load(parity.MANAGED_LOCALES.read_text(encoding="utf-8"))
        managed, in_translation = set(config["frontend"]), set(config["frontend_in_translation"])
        overlays = set(parity.load_overlays())
        self.assertEqual(loaded, managed | in_translation | overlays)
        self.assertEqual(set(), managed & in_translation | overlays & (managed | in_translation))

    def test_repository_managed_translations_are_at_parity(self) -> None:
        with redirect_stdout(io.StringIO()) as out:
            code = parity.main([])
        self.assertEqual(0, code, out.getvalue())


if __name__ == "__main__":
    unittest.main()
