#!/usr/bin/env python3
"""Parity of the translated texts with French (GOU-4374).

Compares every translation with its French source, key by key and template by template (see ``templates.py``):

- the frontend catalogues ``frontend/i18n/locales/<locale>.json`` with ``fr-FR.json``;
- the language blocks of the YAML under ``verticals/src/main/resources`` (a mapping keyed by languages, ``fr``
  included, such as ``i18n:`` or ``title:``) with their ``fr`` entry.

A gap blocks for the languages listed in ``managed-locales.yml``, those produced by the translation tool. The other
translations (legacy English) are only counted, unless ``--all`` is passed.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from functools import cache
from pathlib import Path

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
    gaps = [Gap(_join(location, key), language, "missing translation") for key in expected if key not in actual]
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


def yaml_gaps(root: Path, language: str) -> list[Gap]:
    """Parity of the ``language`` entries of every YAML language block with their ``fr`` entry."""
    gaps: list[Gap] = []
    for relative, tree in yaml_trees(root):
        for path, block in language_blocks(tree):
            location = f"{relative}:{path}"
            if language not in block:
                gaps.append(Gap(location, language, "missing translation"))
            else:
                gaps += compare_trees(block[YAML_SOURCE], block[language], location, language)
    return gaps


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

    failures = 0
    for kind, locales, strict, check in (
        ("frontend", frontend_locales(args.root), strict_frontend, frontend_gaps),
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
