"""Texts of the YAML of the verticals, for the translation tool (GOU-5198).

Reads the French texts that a language lacks in the language blocks (``parity.language_blocks``) and writes their
translation back. The YAML are edited in place, next to the ``fr`` entry: comments, layout and the other languages stay
as they are. The result is parsed again before anything is written, and must equal the former content plus the
translation.
"""

from __future__ import annotations

import copy
import json
import textwrap
from pathlib import Path

import yaml

import parity
from catalogue import ABSENT, Text, leaves, merged_node

# Shared words first, then the verticals, then the pages that reuse their terms.
DIRECTORIES = ("attributes", "matrices", "verticals", "categories", "assistant")
WIDTH = 110


def _files(root: Path) -> list[tuple[Path, object]]:
    def order(item: tuple[Path, object]) -> tuple[int, str]:
        directory = _name(item[0]).split("/")[0]
        return DIRECTORIES.index(directory) if directory in DIRECTORIES else len(DIRECTORIES), str(item[0])
    return sorted(parity.yaml_trees(root), key=order)


def _name(relative: Path) -> str:
    return relative.relative_to(parity.YAML_RESOURCES).as_posix()


def _key(relative: Path, path: str, leaf: str) -> str:
    return parity._join(f"{_name(relative)}:{path}", leaf)


def missing_texts(root: Path, language: str) -> dict[str, Text]:
    """Every French text that the language lacks, ``<file>:<path> -> text``."""
    missing: dict[str, Text] = {}
    for relative, tree in _files(root):
        for path, block in parity.language_blocks(tree):
            existing = leaves(block[language]) if language in block else {}
            missing.update({_key(relative, path, leaf): text for leaf, text in leaves(block[parity.YAML_SOURCE]).items()
                            if leaf not in existing and parity.is_text(leaf, text)})
    return missing


def _identity(key: str, text: Text) -> tuple[str, str]:
    """Two places with the same identity share one translation: same French text, same kind (slug, prefix, text)."""
    kind = "slug" if parity.SLUG_PATH.search(key) else "prefix" if parity.URL_PREFIX_PATH.search(key) else "text"
    return kind, json.dumps(text, ensure_ascii=False)


def to_translate(root: Path, language: str, prefixes: list[str], limit: int | None = None) -> dict[str, Text]:
    """The missing texts under ``prefixes``, a repeated French text only once."""
    unique: dict[tuple[str, str], str] = {}
    missing = missing_texts(root, language)
    for key, text in missing.items():
        if not prefixes or key.startswith(tuple(prefixes)):
            unique.setdefault(_identity(key, text), key)
    return {key: missing[key] for key in list(unique.values())[:limit]}


def write(root: Path, language: str, french: dict[str, Text], accepted: dict[str, Text]) -> list[Path]:
    """Writes the accepted texts at every place of their French text. Raises ``ValueError``, with nothing written, when
    the French changed since the batch or when the result breaks the parity rules."""
    missing = missing_texts(root, language)
    if changed := [key for key in accepted if missing.get(key) != french[key]]:
        raise ValueError(f"already translated or French changed since the batch: {', '.join(changed)}")
    by_identity = {_identity(key, french[key]): text for key, text in accepted.items()}

    contents: dict[Path, str] = {}
    trees = []
    for relative, tree in parity.yaml_trees(root):
        expected = copy.deepcopy(tree)
        entries: dict[str, object] = {}
        for path, block in parity.language_blocks(expected):
            source = leaves(block[parity.YAML_SOURCE])
            keys = {leaf: _key(relative, path, leaf) for leaf in source}
            texts = {leaf: by_identity[_identity(keys[leaf], text)] for leaf, text in source.items()
                     if keys[leaf] in missing and _identity(keys[leaf], text) in by_identity}
            if texts:
                copied = {leaf: text for leaf, text in source.items() if not parity.is_text(leaf, text)}
                entries[path] = block[language] = merged_node(block[parity.YAML_SOURCE], block.get(language, ABSENT),
                                                              {**copied, **texts}, "")[0]
        trees.append((relative, expected))
        if entries:
            text = insert(_read(root / relative), language, entries)
            if yaml.safe_load(text) != expected:
                raise ValueError(f"{relative}: the translation cannot be inserted without changing the file")
            contents[root / relative] = text

    if gaps := [gap for gap in parity.yaml_tree_gaps(trees, language) if gap.message != parity.MISSING]:
        raise ValueError("\n".join(map(str, gaps)))
    for path, text in contents.items():
        with path.open("w", encoding="utf-8", newline="") as file:
            file.write(text)
    parity.yaml_trees.cache_clear()
    return list(contents)


def _read(path: Path) -> str:
    with path.open(encoding="utf-8", newline="") as file:  # keeps the line ends of the file
        return file.read()


def insert(text: str, language: str, entries: dict[str, object]) -> str:
    """The YAML text with the ``language`` entry of each block, by block path, right after its ``fr`` entry."""
    edits: list[tuple[int, int, str]] = []
    for path, block in _block_nodes(yaml.compose(text, Loader=yaml.SafeLoader)):
        if path not in entries:
            continue
        nodes = {key.value: (key, value) for key, value in block.value}
        key, value = nodes[parity.YAML_SOURCE]
        former = nodes.get(language)
        if block.flow_style:
            content = json.dumps(entries[path], ensure_ascii=False)
            if former:
                edits.append((former[1].start_mark.index, former[1].end_mark.index, content))
            else:
                edits.append((value.end_mark.index, value.end_mark.index, f", {language}: {content}"))
            continue
        if former:
            start = text.rindex("\n", 0, former[0].start_mark.index) if "\n" in text[:former[0].start_mark.index] else 0
            edits.append((start, _end(text, former[1]), ""))
        end = _end(text, value)
        lines = emit({language: entries[path]}, key.start_mark.column)
        edits.append((end, end, "\n" + "\n".join(lines)))
    for start, end, content in sorted(edits, reverse=True):
        text = text[:start] + content + text[end:]
    return text


def _block_nodes(node: yaml.Node | None, path: str = "") -> list[tuple[str, yaml.MappingNode]]:
    """The language blocks as YAML nodes, with the paths of ``parity.language_blocks``."""
    if isinstance(node, yaml.MappingNode):
        if parity.is_language_block({key.value: None for key, _ in node.value}):
            return [(path, node)]
        return [block for key, value in node.value
                for block in _block_nodes(value, f"{path}.{key.value}" if path else key.value)]
    if isinstance(node, yaml.SequenceNode):
        return [block for index, item in enumerate(node.value) for block in _block_nodes(item, f"{path}[{index}]")]
    return []


def _end(text: str, node: yaml.Node) -> int:
    """The end of the last line of a node, without the blank lines that a block scalar takes in."""
    while isinstance(node, yaml.CollectionNode) and not node.flow_style and node.value:
        last = node.value[-1]
        node = last[1] if isinstance(last, tuple) else last
    end = node.end_mark.index
    if isinstance(node, yaml.ScalarNode) and node.style in ("|", ">"):
        return len(text[:end].rstrip())
    newline = text.find("\n", end)
    return len(text) if newline < 0 else newline


def emit(node: object, indent: int) -> list[str]:
    """Lines of a tree in block style, in the style of the verticals: quoted texts, long ones folded or literal."""
    pad = " " * indent
    lines: list[str] = []
    items = node.items() if isinstance(node, dict) else ((None, item) for item in node)
    for key, value in items:
        lead = f"{pad}-" if key is None else f"{pad}{key}:"
        if isinstance(value, dict) and value and key is None:
            nested = emit(value, indent + 2)
            lines += [f"{lead} {nested[0].lstrip()}", *nested[1:]]
        elif isinstance(value, (dict, list)) and value:
            lines += [lead, *emit(value, indent + 2)]
        elif isinstance(value, str) and (block := _block_scalar(value)):
            header, body = block
            lines += [f"{lead} {header}", *(f"{pad}  {line}" if line else "" for line in body)]
        else:
            lines.append(f"{lead} {json.dumps(value, ensure_ascii=False)}")
    return lines


def _block_scalar(text: str) -> tuple[str, list[str]] | None:
    """Header and lines of a long text, or ``None`` when it is better quoted: short, or a template on one line."""
    lines = text.split("\n")
    if any(line != line.strip() or "  " in line or "\t" in line for line in lines) or not lines[0] or not lines[-1]:
        return None
    if len(lines) == 1 and (len(text) <= WIDTH or "||" in text):
        return None
    if max(map(len, lines)) <= WIDTH:
        return "|-", lines
    folded: list[str] = []
    for index, line in enumerate(lines):  # in a folded text, n line breaks are written as n + 1
        folded += [""] * (index > 0) + textwrap.wrap(line, WIDTH, break_long_words=False, break_on_hyphens=False)
    return ">-", folded
