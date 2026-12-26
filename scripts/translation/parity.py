#!/usr/bin/env python3
"""Parity of the translated texts with French (GOU-4374).

Compares every translation with its French source, key by key and template by template (see ``templates.py``):

- the frontend catalogues ``frontend/i18n/locales/<locale>.json`` with ``fr-FR.json``;
- the language blocks of the YAML under ``verticals/src/main/resources`` (a mapping keyed by languages, ``fr``
  included, such as ``i18n:`` or ``title:``) with their ``fr`` entry;
- the overlays, catalogues loaded after the French one for another market (``fr-BE``): parity is read on the loaded
  catalogue, and a French text that cites France needs its own version or a written exception.

A gap blocks for the languages listed in ``managed-locales.yml``, overlays included. The other translations are only counted, unless
``--all`` is passed.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from functools import cache
from pathlib import Path
from typing import Iterable

import yaml

sys.path.insert(0, str(Path(__file__).resolve().parent))

from templates import compare  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
FRONTEND_LOCALES = Path("frontend/i18n/locales")
FRONTEND_SOURCE = "fr-FR"
YAML_RESOURCES = Path("verticals/src/main/resources")
YAML_SOURCE = "fr"
MANAGED_LOCALES = Path(__file__).resolve().parent / "managed-locales.yml"
LANGUAGE_KEY = re.compile(r"^[a-z]{2}$")
# The fallback entry of a ``Localisable`` (attribute ``name:``, ``suffix:``): part of a block, not a language.
DEFAULT_KEY = "default"
# Leaves of a language block that are not texts: attribute keys, value codes, Open Graph type. Same in every language.
MACHINE_LEAF = re.compile(r"(?:^|\.)(?:url\.attrs|productMetaOpenGraphType|advice\[\d+\]\.(?:attribute|values))$")
SLUG_PATH = re.compile(r"[:.](?:slug|verticalHomeUrl|subsets\[\d+\]\.url)$")
SLUG = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*")
URL_PREFIX_PATH = re.compile(r"[:.]url\.prefix$")
URL_PREFIX = re.compile(r"[a-z0-9 |-]*")
INTERNAL_LINK = re.compile(r"\]\((/[^)\s]*)\)")
MISSING = "missing translation"
FRENCH_FLAG = "\U0001F1EB\U0001F1F7"
# What is true in France only: the country and its flag, its site, its public bodies and its schemes.
FRANCE = re.compile(
    r"\bfrance\b|\bfran[cç]ais|\bnudger\.fr\b|\bamazon\.fr\b|\bgouv\.fr\b"
    r"|\bindices? de (?:r[ée]parabilit|durabilit)|\bbonus r[ée]paration|\bqualir[ée]par"
    r"|\bcode de la consommation\b|\b(?:ADEME|AGEC|DGCCRF|CNIL)\b"
    rf"|{FRENCH_FLAG}",
    re.IGNORECASE,
)


@dataclass(frozen=True)
class Gap:
    """One parity defect: where, which language, what."""

    location: str
    language: str
    message: str

    def __str__(self) -> str:
        return f"{self.location} [{self.language}]: {self.message}"


def flatten(node: object, prefix: str = "") -> dict[str, str]:
    """Flattens a tree into ``path -> text``; a list of scalars is one text, its items joined by new lines."""
    if isinstance(node, dict):
        flat: dict[str, str] = {}
        for key, value in node.items():
            flat.update(flatten(value, f"{prefix}.{key}" if prefix else str(key)))
        return flat
    if isinstance(node, list):
        if all(not isinstance(item, (dict, list)) for item in node):
            return {prefix: "\n".join("" if item is None else str(item) for item in node)}
        flat = {}
        for index, item in enumerate(node):
            flat.update(flatten(item, f"{prefix}[{index}]"))
        return flat
    return {prefix: "" if node is None else str(node)}


def compare_trees(source: object, target: object, location: str, language: str) -> list[Gap]:
    """Compares a translated tree with its French source: same keys, intact templates."""
    expected = flatten(source)
    actual = flatten(target)
    gaps = [Gap(_join(location, key), language, MISSING) for key in expected if key not in actual]
    gaps += [Gap(_join(location, key), language, "key absent from French") for key in actual if key not in expected]
    for key in expected.keys() & actual.keys():
        gaps += [Gap(_join(location, key), language, issue) for issue in compare(expected[key], actual[key])]
    return sorted(gaps, key=str)


def _join(location: str, key: str) -> str:
    if not key or location.endswith(":") or key.startswith("["):
        return f"{location}{key}"
    return f"{location}.{key}"


def frontend_gaps(root: Path, locale: str) -> list[Gap]:
    """Parity of one frontend catalogue with ``fr-FR.json``."""
    directory = root / FRONTEND_LOCALES
    source = json.loads((directory / f"{FRONTEND_SOURCE}.json").read_text(encoding="utf-8"))
    target_file = directory / f"{locale}.json"
    if not target_file.exists():
        return [Gap(str(FRONTEND_LOCALES / target_file.name), locale, "catalogue not found")]
    target = json.loads(target_file.read_text(encoding="utf-8"))
    return compare_trees(source, target, f"{FRONTEND_LOCALES / target_file.name}:", locale)


def frontend_locales(root: Path) -> list[str]:
    """The frontend catalogues other than French."""
    return sorted(path.stem for path in (root / FRONTEND_LOCALES).glob("*.json") if path.stem != FRONTEND_SOURCE)


def merge(base: object, override: object) -> object:
    """The catalogue that the frontend loads: the French one, then the texts of the overlay."""
    if not (isinstance(base, dict) and isinstance(override, dict)):
        return override
    return {**base, **{key: merge(base[key], value) if key in base else value for key, value in override.items()}}


def _list_path(key: str) -> str | None:
    """The outermost list that holds a flattened text, if any."""
    path, bracket, _ = key.partition("[")
    return path if bracket else None


def overlay_gaps(root: Path, locale: str, exceptions: Iterable[str]) -> list[Gap]:
    """Parity of a catalogue loaded after the French one, and the texts of France that it lacks."""
    directory = root / FRONTEND_LOCALES
    location = f"{FRONTEND_LOCALES / locale}.json:"
    source = json.loads((directory / f"{FRONTEND_SOURCE}.json").read_text(encoding="utf-8"))
    overlay = json.loads((directory / f"{locale}.json").read_text(encoding="utf-8"))
    french, own, excepted = flatten(source), flatten(overlay), set(exceptions)
    gaps = compare_trees(source, merge(source, overlay), location, locale)
    same = {key for key in own if own[key] == french.get(key)}
    # The loaded catalogue takes a list whole: an overlay that changes one item copies the others from French.
    changed_lists = {_list_path(key) for key in own.keys() - same} - {None}
    copied = {key for key in same if _list_path(key) in changed_lists}
    gaps += [Gap(f"{location}{key}", locale, "same text as French, to remove") for key in same - copied]
    gaps += [Gap(f"{location}{key}", locale, "shows the French flag") for key in own if FRENCH_FLAG in own[key]]
    citing = {key for key, text in french.items() if FRANCE.search(text)}
    gaps += [Gap(f"{location}{key}", locale, "the French text cites France: write its own version or an exception")
             for key in citing - (own.keys() - copied) - excepted]
    gaps += [Gap(f"{location}{key}", locale, "exception without use, to remove")
             for key in excepted if key not in citing or key in own.keys() - copied]
    return sorted(gaps, key=str)


def is_language_block(node: object) -> bool:
    """A mapping keyed by languages only, French included, plus an optional ``default`` fallback."""
    return (
        isinstance(node, dict)
        and YAML_SOURCE in node
        and all(isinstance(key, str) and (key == DEFAULT_KEY or LANGUAGE_KEY.match(key)) for key in node)
    )


def language_blocks(node: object, path: str = "") -> list[tuple[str, dict]]:
    """Every language block of a YAML tree, with its path."""
    if is_language_block(node):
        return [(path, node)]
    blocks: list[tuple[str, dict]] = []
    if isinstance(node, dict):
        for key, value in node.items():
            blocks += language_blocks(value, f"{path}.{key}" if path else str(key))
    elif isinstance(node, list):
        for index, item in enumerate(node):
            blocks += language_blocks(item, f"{path}[{index}]")
    return blocks


@cache
def yaml_trees(root: Path) -> tuple[tuple[Path, object], ...]:
    """Every YAML under the resources, parsed once per run: ``(relative path, tree)``."""
    return tuple(
        (file.relative_to(root), yaml.safe_load(file.read_text(encoding="utf-8")))
        for file in sorted((root / YAML_RESOURCES).rglob("*.yml"))
    )


def is_text(path: str, text: object) -> bool:
    """Whether a leaf of a language block has something to translate."""
    return bool(text) and not MACHINE_LEAF.search(path)


def yaml_text_issues(location: str, source: str, target: str) -> list[str]:
    """The rules of the YAML texts on top of the templates: slugs, URL prefixes, links to French pages (GOU-5198)."""
    if ".yml:" not in location:
        return []
    issues = []
    if SLUG_PATH.search(location) and source and not SLUG.fullmatch(target):
        issues.append("a slug is made of lower case ASCII words joined by hyphens")
    if URL_PREFIX_PATH.search(location) and not URL_PREFIX.fullmatch(target):
        issues.append("a URL prefix holds lower case ASCII letters, digits, hyphens and | only")
    if french := set(INTERNAL_LINK.findall(source)) & set(INTERNAL_LINK.findall(target)):
        issues.append(f"links to French pages: {', '.join(sorted(french))}")
    if MACHINE_LEAF.search(location.split(":", 1)[1]) and source != target:
        issues.append("must stay as in French")
    return issues


def yaml_gaps(root: Path, language: str) -> list[Gap]:
    """Parity of the ``language`` entries of every YAML language block with their ``fr`` entry."""
    return yaml_tree_gaps(yaml_trees(root), language)


def yaml_tree_gaps(trees: Iterable[tuple[Path, object]], language: str) -> list[Gap]:
    """Parity of parsed YAML. A block without any text to translate may lack the language."""
    gaps: list[Gap] = []
    slugs: dict[tuple[str, str], dict[str, str]] = {}  # (scope, slug) -> {French slug: location}
    for relative, tree in trees:
        for path, block in language_blocks(tree):
            location = f"{relative}:{path}"
            source = flatten(block[YAML_SOURCE])
            if language not in block:
                if any(is_text(key, text) for key, text in source.items()):
                    gaps.append(Gap(location, language, MISSING))
                continue
            gaps += compare_trees(block[YAML_SOURCE], block[language], location, language)
            target = flatten(block[language])
            for key in source.keys() & target.keys():
                leaf = _join(location, key)
                gaps += [Gap(leaf, language, issue) for issue in yaml_text_issues(leaf, source[key], target[key])]
                if SLUG_PATH.search(leaf) and target[key]:
                    slugs.setdefault((_slug_scope(relative, leaf), target[key]), {})[source[key]] = leaf
    for (_, slug), pages in slugs.items():
        if len(pages) > 1:
            gaps += [Gap(leaf, language, f"slug {slug} shared by several pages") for leaf in pages.values()]
    return gaps


def _slug_scope(relative: Path, leaf: str) -> str:
    """Where a slug is unique: the site for a vertical, its vertical for a sub-category, its file for a subset."""
    if leaf.endswith("verticalHomeUrl"):
        return ""
    return str(relative.parent if leaf.endswith(":slug") else relative)


def yaml_languages(root: Path) -> list[str]:
    """The languages found in the YAML language blocks, French and the ``default`` fallback excepted."""
    languages: set[str] = set()
    for _, tree in yaml_trees(root):
        for _, block in language_blocks(tree):
            languages.update(block)
    languages.difference_update({YAML_SOURCE, DEFAULT_KEY})
    return sorted(languages)


def load_managed(path: Path = MANAGED_LOCALES) -> tuple[list[str], list[str]]:
    """The managed frontend locales and YAML languages, whose parity blocks."""
    config = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    return list(config.get("frontend") or []), list(config.get("yaml") or [])


def load_overlays(path: Path = MANAGED_LOCALES) -> dict[str, list[str]]:
    """The catalogues loaded after the French one, with the keys of their written exceptions."""
    config = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    return {
        locale: [key for entry in overlay["exceptions"] for key in entry["keys"]]
        for locale, overlay in (config.get("overlays") or {}).items()
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Check the parity of the translations with French.")
    parser.add_argument("--root", type=Path, default=ROOT, help="repository root")
    parser.add_argument("--frontend", action="append", default=None, metavar="LOCALE",
                        help="frontend locale to check strictly (default: managed-locales.yml)")
    parser.add_argument("--yaml", action="append", default=None, metavar="LANG",
                        help="YAML language to check strictly (default: managed-locales.yml)")
    parser.add_argument("--all", action="store_true", help="also list every gap of the unmanaged translations")
    args = parser.parse_args(argv)

    managed_frontend, managed_yaml = load_managed()
    strict_frontend = args.frontend if args.frontend is not None else managed_frontend
    strict_yaml = args.yaml if args.yaml is not None else managed_yaml

    overlays = {
        locale: exceptions for locale, exceptions in load_overlays().items() if locale in frontend_locales(args.root)
    }
    translated = [locale for locale in frontend_locales(args.root) if locale not in overlays]

    failures = 0
    for kind, locales, strict, check in (
        ("frontend", translated, strict_frontend, frontend_gaps),
        ("overlay", list(overlays), list(overlays), lambda root, locale: overlay_gaps(root, locale, overlays[locale])),
        ("yaml", yaml_languages(args.root), strict_yaml, yaml_gaps),
    ):
        for locale in sorted(set(locales) | set(strict)):
            gaps = check(args.root, locale)
            blocking = locale in strict
            print(f"{kind} {locale}: {len(gaps)} gap(s){' (blocking)' if blocking else ' (not managed)'}")
            if blocking or args.all:
                for gap in gaps:
                    print(f"  {gap}")
            if blocking:
                failures += len(gaps)

    if failures:
        print(f"\nFAILED: {failures} parity gap(s) in managed translations, see scripts/translation/README.md")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
