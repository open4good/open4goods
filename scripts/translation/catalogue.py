"""Texts of a catalogue tree: read them by key, write the translated ones back with the French structure."""

from __future__ import annotations

Text = str | list[str]


def leaves(node: object, prefix: str = "") -> dict[str, Text]:
    """The texts of a catalogue, ``dotted.key -> text``, with the keys of ``parity.flatten``: a list of strings is one
    text, a list of objects is walked item by item (``x[0].title``). Numbers, booleans and nulls are not texts."""
    if isinstance(node, dict):
        return {key: text for name, child in node.items()
                for key, text in leaves(child, f"{prefix}.{name}" if prefix else str(name)).items()}
    if isinstance(node, list) and not _is_text_list(node):
        return {key: text for index, item in enumerate(node)
                for key, text in leaves(item, f"{prefix}[{index}]").items()}
    return {prefix: node} if isinstance(node, (str, list)) else {}


def _is_text_list(node: list) -> bool:
    return not any(isinstance(item, (dict, list)) for item in node)


ABSENT = object()


def merge(source: dict, target: dict, texts: dict[str, Text]) -> dict:
    """The target catalogue with the new texts, in the key order of the French source. A list of objects keeps the
    length and the order of the French one; its numbers, booleans and nulls are copied from the French."""
    merged = merged_node(source, target, texts, "")[0]
    return merged if isinstance(merged, dict) else {}


def merged_node(source: object, target: object, texts: dict[str, Text], key: str) -> tuple[object, bool]:
    """``(merged node or ABSENT, holds a text)``: a branch without any text is left out."""
    if isinstance(source, dict):
        target = target if isinstance(target, dict) else {}
        merged = {}
        has_text = False
        for name, child in source.items():
            value, text = merged_node(child, target.get(name, ABSENT), texts, f"{key}.{name}" if key else str(name))
            if value is not ABSENT:
                merged[name] = value
                has_text = has_text or text
        return (merged, True) if has_text else (ABSENT, False)
    if isinstance(source, list) and not _is_text_list(source):
        target = target if isinstance(target, list) else []
        items = [merged_node(item, target[index] if index < len(target) else ABSENT, texts, f"{key}[{index}]")
                 for index, item in enumerate(source)]
        if not any(text for _, text in items):
            return ABSENT, False
        # an item without any text yet keeps its place, empty, so that the next items keep their index
        return [value if value is not ABSENT else type(item)() if isinstance(item, (dict, list)) else None
                for (value, _), item in zip(items, source)], True
    if not isinstance(source, (str, list)):
        return source, False
    if key in texts:
        return texts[key], True
    return target, target is not ABSENT
