#!/usr/bin/env python3
"""AI translation of the frontend catalogue, a writer then a reviewer from another provider (GOU-4396).

The writer translates French texts with the glossary and the tone rules of the language. The reviewer, from another
provider, returns ``{ok, issues, corrected}`` (fidelity, glossary, units, templates, non-breaking spaces). The
deterministic template check (``templates.py``) runs before the review, its findings go to the reviewer, and after
it, on the corrected texts. Only a batch with ``ok`` and intact templates is written; one refused batch stops the run,
nothing is written and no PR is opened.

    OPENAI_API_KEY=... GEMINI_API_KEY=... python3 scripts/translation/translate.py --locale de-AT --keys home.hero --pr
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import urllib.request
from datetime import datetime
from pathlib import Path
from typing import Callable

sys.path.insert(0, str(Path(__file__).resolve().parent))

import parity  # noqa: E402
from templates import compare  # noqa: E402

GLOSSARY = Path(__file__).resolve().parent / "glossary"
# The providers of GenAiServiceType, with the default models of api/src/main/resources/application.yml.
MODELS = {"openai": os.environ.get("OPENAI_MODEL", "gpt-4o-mini"), "gemini": os.environ.get("GEMINI_MODEL", "gemini-2.5-pro")}

Chat = Callable[[str, str], dict]
Text = str | list[str]

WRITER = """You translate the texts of Nudger, a French website that compares products by their environmental
impact, from French into {language} ({locale}). Follow the glossary and the tone rules below strictly.
Keep every machine part intact: placeholders {{name}} and {{'|'}}, optional segments [[...]], alternation groups
||a | b||, vue-i18n plural forms separated by a bare |, linked messages @:key, HTML tags and URLs.
A list stays a list with the same meaning per item. Answer with JSON only: {{"texts": {{"<key>": <translation>}}}},
with exactly the keys you received.

# Glossary
{glossary}

# Tone rules
{tone}"""

REVIEWER = """You review a translation of the texts of Nudger from French into {language} ({locale}), made by
another model. Check each text for fidelity to the French meaning, the glossary below, units and number formats,
the machine parts (placeholders {{name}} and {{'|'}}, [[...]], ||a | b||, plural forms, @:key, HTML), and the
non-breaking spaces the language requires. "template_issues" lists the defects a deterministic check found.
Answer with JSON only: {{"ok": <bool>, "issues": ["<key>: <defect>"], "corrected": {{"<key>": <corrected text>}}}}.
"corrected" holds only the texts you fix. "ok" is true only if every text, with your corrections, is publishable.

# Glossary
{glossary}

# Tone rules
{tone}"""


def _post(url: str, headers: dict[str, str], body: dict) -> dict:
    request = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json", **headers})
    with urllib.request.urlopen(request, timeout=300) as response:
        return json.load(response)


def openai_chat(model: str) -> Chat:
    def chat(system: str, user: str) -> dict:
        answer = _post("https://api.openai.com/v1/chat/completions",
                       {"Authorization": f"Bearer {os.environ['OPENAI_API_KEY']}"},
                       {"model": model, "response_format": {"type": "json_object"},
                        "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]})
        return json.loads(answer["choices"][0]["message"]["content"])
    return chat


def gemini_chat(model: str) -> Chat:
    def chat(system: str, user: str) -> dict:
        answer = _post(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
                       {"x-goog-api-key": os.environ["GEMINI_API_KEY"]},
                       {"system_instruction": {"parts": [{"text": system}]},
                        "contents": [{"role": "user", "parts": [{"text": user}]}],
                        "generationConfig": {"responseMimeType": "application/json"}})
        return json.loads(answer["candidates"][0]["content"]["parts"][0]["text"])
    return chat


PROVIDERS = {"openai": openai_chat, "gemini": gemini_chat}


def leaves(node: object, path: tuple[str, ...] = ()) -> dict[str, Text]:
    """The texts of a catalogue, ``dotted.key -> text``; a list of strings is one text."""
    if isinstance(node, dict):
        return {key: text for name, child in node.items() for key, text in leaves(child, (*path, name)).items()}
    return {".".join(path): node}


def merge(source: dict, target: dict, texts: dict[str, Text], path: tuple[str, ...] = ()) -> dict:
    """The target catalogue with the new texts, in the key order of the French source."""
    merged: dict = {}
    for name, child in source.items():
        key = ".".join((*path, name))
        if isinstance(child, dict):
            branch = merge(child, target.get(name) or {}, texts, (*path, name))
            if branch:
                merged[name] = branch
        elif key in texts or name in target:
            merged[name] = texts.get(key, target.get(name))
    return merged


def template_issues(source: dict[str, Text], translation: dict[str, Text]) -> dict[str, list[str]]:
    """The deterministic defects per key: missing text, broken template."""
    issues = {}
    for key, text in source.items():
        if key not in translation:
            issues[key] = ["missing translation"]
        elif found := compare(_joined(text), _joined(translation[key])):
            issues[key] = found
    return issues


def _joined(text: Text) -> str:
    return "\n".join(text) if isinstance(text, list) else str(text)


def translate_batch(texts: dict[str, Text], writer: Chat, reviewer: Chat, prompts: tuple[str, str]) -> tuple[dict, dict]:
    """One batch through the writer, the checks and the reviewer: ``(accepted texts or {}, verdict)``."""
    draft = writer(prompts[0], json.dumps({"texts": texts}, ensure_ascii=False)).get("texts") or {}
    draft = {key: draft[key] for key in texts if key in draft}
    before = template_issues(texts, draft)
    review = reviewer(prompts[1], json.dumps({"source": texts, "translation": draft, "template_issues": before},
                                             ensure_ascii=False))
    corrected = {key: value for key, value in (review.get("corrected") or {}).items() if key in texts}
    final = {**draft, **corrected}
    after = template_issues(texts, final)
    accepted = review.get("ok") is True and not after
    verdict = {"keys": list(texts), "ok": review.get("ok") is True, "issues": review.get("issues") or [],
               "corrected": corrected, "template_issues_before": before, "template_issues_after": after,
               "accepted": accepted}
    return (final if accepted else {}), verdict


def run(root: Path, locale: str, language: str, prefixes: list[str], writer: Chat, reviewer: Chat,
        batch_size: int = 40, limit: int | None = None) -> tuple[list[dict], list[Path]]:
    """Translates the missing texts under ``prefixes``; writes them only if every batch is accepted."""
    directory = root / parity.FRONTEND_LOCALES
    source = json.loads((directory / f"{parity.FRONTEND_SOURCE}.json").read_text(encoding="utf-8"))
    target_file = directory / f"{locale}.json"
    target = json.loads(target_file.read_text(encoding="utf-8")) if target_file.exists() else {}
    existing = leaves(target)
    todo = {key: text for key, text in leaves(source).items()
            if key not in existing and (not prefixes or any(key == p or key.startswith(f"{p}.") for p in prefixes))}
    keys = list(todo)[:limit]
    glossary = (GLOSSARY / f"{language}.yml").read_text(encoding="utf-8")
    tone_file = GLOSSARY / f"{language}-tone.md"
    tone = tone_file.read_text(encoding="utf-8") if tone_file.exists() else ""
    prompts = tuple(p.format(language=language, locale=locale, glossary=glossary, tone=tone) for p in (WRITER, REVIEWER))

    accepted: dict[str, Text] = {}
    verdicts = []
    for start in range(0, len(keys), batch_size):
        texts, verdict = translate_batch({key: todo[key] for key in keys[start:start + batch_size]}, writer, reviewer,
                                         prompts)
        verdicts.append(verdict)
        if not verdict["accepted"]:
            return verdicts, []
        accepted.update(texts)
    if not accepted:
        return verdicts, []
    target_file.write_text(json.dumps(merge(source, target, accepted), ensure_ascii=False, indent=2) + "\n",
                           encoding="utf-8")
    written = [target_file]
    if not parity.frontend_gaps(root, locale):
        written.append(manage(locale))
    return verdicts, written


def manage(locale: str) -> Path:
    """Lists a frontend locale at parity in ``managed-locales.yml``: its gaps now block the merge."""
    path = parity.MANAGED_LOCALES
    managed = sorted(set(parity.load_managed(path)[0]) | {locale})
    text = re.sub(r"^frontend: \[[^\]]*\]", f"frontend: {json.dumps(managed)}", path.read_text(encoding="utf-8"),
                  count=1, flags=re.M)
    path.write_text(text, encoding="utf-8")
    return path


def open_pr(root: Path, locale: str, files: list[Path], verdicts: list[dict], providers: tuple[str, str]) -> None:
    """Commits the accepted translation on a new branch and opens a PR with the reviewer verdicts."""
    branch = f"translation/{locale}-{datetime.now():%Y%m%d-%H%M}"
    body = (f"AI translation into `{locale}`: writer {providers[0]} ({MODELS[providers[0]]}), reviewer "
            f"{providers[1]} ({MODELS[providers[1]]}). Every batch is `ok` and its templates are intact "
            f"(`scripts/translation/translate.py`).\n\n<details><summary>Reviewer verdicts</summary>\n\n```json\n"
            f"{json.dumps(verdicts, ensure_ascii=False, indent=2)}\n```\n</details>\n")
    git = ["git", "-C", str(root)]
    subprocess.run([*git, "switch", "-c", branch], check=True)
    subprocess.run([*git, "add", *map(str, files)], check=True)
    subprocess.run([*git, "commit", "-m", f"feat(i18n): traduction {locale} relue par IA"], check=True)
    subprocess.run([*git, "push", "-u", "origin", branch], check=True)
    subprocess.run(["gh", "pr", "create", "--title", f"feat(i18n): traduction {locale} relue par IA", "--body", body],
                   cwd=root, check=True)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Translate the frontend catalogue with an AI writer and reviewer.")
    parser.add_argument("--locale", required=True, help="target catalogue, such as de-AT")
    parser.add_argument("--language", help="glossary language (default: the locale language, such as de)")
    parser.add_argument("--keys", action="append", default=[], metavar="PREFIX", help="key prefix (default: all)")
    parser.add_argument("--limit", type=int, help="at most this many texts")
    parser.add_argument("--batch-size", type=int, default=40, help="texts per writer and reviewer call")
    parser.add_argument("--writer", choices=PROVIDERS, default="openai")
    parser.add_argument("--reviewer", choices=PROVIDERS, default="gemini")
    parser.add_argument("--pr", action="store_true", help="commit on a new branch and open a PR")
    parser.add_argument("--root", type=Path, default=parity.ROOT, help="repository root")
    args = parser.parse_args(argv)
    if args.writer == args.reviewer:
        parser.error("the reviewer must come from another provider than the writer")

    verdicts, written = run(args.root, args.locale, args.language or args.locale.split("-")[0], args.keys,
                            PROVIDERS[args.writer](MODELS[args.writer]),
                            PROVIDERS[args.reviewer](MODELS[args.reviewer]), args.batch_size, args.limit)
    print(json.dumps(verdicts, ensure_ascii=False, indent=2))
    if not written:
        print("REFUSED: no batch written, see the verdicts above" if verdicts else "Nothing to translate")
        return 1 if verdicts else 0
    print("Written: " + ", ".join(str(path) for path in written))
    if args.pr:
        open_pr(args.root, args.locale, written, verdicts, (args.writer, args.reviewer))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
