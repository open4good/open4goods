"""Template integrity of a translated string (GOU-4374).

A translation must keep the machine parts of its French source intact:

- interpolations ``{name}`` and literal interpolations ``{'|'}`` (vue-i18n and vertical templates);
- optional segments ``[[...]]``, dropped by the vertical templates when one of their values is missing;
- alternation groups ``||a | b||``, where the vertical templates pick one variant (the number of variants is free);
- vue-i18n plural forms, separated by a bare ``|``;
- vue-i18n linked messages ``@:key``.

The wording, typography and non-breaking spaces belong to the language and are left to the reviewer.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

PLACEHOLDER = re.compile(r"\{([^{}]+)\}")
OPTIONAL_SEGMENT = re.compile(r"\[\[(.*?)\]\]", re.S)
ALTERNATION_GROUP = re.compile(r"\|\|(.*?)\|\|", re.S)
LITERAL_PIPE = "{'|'}"
# Literal made only of French spacing or guillemets, escaped or not: typography, which belongs to the language.
TYPOGRAPHY_LITERAL = re.compile(r"'(?:\\u(?:00A0|202F|00AB|00BB)|[\s\u00A0\u202F\u00AB\u00BB])+'", re.I)
LINKED_MESSAGE = re.compile(r"@(?:\.[a-z]+)?:\{?'?([\w.-]+)")


@dataclass(frozen=True)
class TemplateSignature:
    """The machine parts of a string, which every translation must reproduce."""

    placeholders: frozenset[str]
    optional_placeholders: frozenset[str]
    alternation_groups: int
    plural_forms: int
    linked_messages: frozenset[str]
    malformed: tuple[str, ...]


def _placeholders(text: str) -> frozenset[str]:
    names = (match.strip() for match in PLACEHOLDER.findall(text))
    return frozenset(name for name in names if not TYPOGRAPHY_LITERAL.fullmatch(name))


def signature(text: str) -> TemplateSignature:
    """Extracts the template signature of ``text``."""
    malformed: list[str] = []
    if text.count("[[") != text.count("]]"):
        malformed.append("unbalanced optional segment [[...]]")
    if text.count("||") % 2:
        malformed.append("unbalanced alternation group ||...||")
    if text.count("{") != text.count("}"):
        malformed.append("unbalanced braces {...}")

    optional = OPTIONAL_SEGMENT.findall(text)
    alternations = ALTERNATION_GROUP.findall(text)
    outside = ALTERNATION_GROUP.sub("", text).replace(LITERAL_PIPE, "")
    return TemplateSignature(
        placeholders=_placeholders(text),
        optional_placeholders=frozenset().union(*(_placeholders(segment) for segment in optional)),
        alternation_groups=len(alternations),
        plural_forms=outside.count("|") + 1,
        linked_messages=frozenset(LINKED_MESSAGE.findall(text)),
        malformed=tuple(malformed),
    )


def _names(values: frozenset[str]) -> str:
    return ", ".join(sorted(values))


def compare(source: str, target: str) -> list[str]:
    """Lists the template defects of ``target``, translated from ``source``; empty when intact."""
    expected = signature(source)
    actual = signature(target)
    issues = list(actual.malformed)
    if missing := expected.placeholders - actual.placeholders:
        issues.append(f"missing placeholders: {_names(missing)}")
    if extra := actual.placeholders - expected.placeholders:
        issues.append(f"unknown placeholders: {_names(extra)}")
    if expected.optional_placeholders != actual.optional_placeholders:
        issues.append(
            "placeholders of the optional segments [[...]] differ: "
            f"expected {_names(expected.optional_placeholders) or 'none'}, "
            f"got {_names(actual.optional_placeholders) or 'none'}"
        )
    if expected.alternation_groups != actual.alternation_groups:
        issues.append(
            f"alternation groups ||...||: expected {expected.alternation_groups}, got {actual.alternation_groups}"
        )
    if expected.plural_forms != actual.plural_forms:
        issues.append(f"plural forms (bare |): expected {expected.plural_forms}, got {actual.plural_forms}")
    if expected.linked_messages != actual.linked_messages:
        issues.append(
            f"linked messages @:key differ: expected {_names(expected.linked_messages) or 'none'}, "
            f"got {_names(actual.linked_messages) or 'none'}"
        )
    return issues
