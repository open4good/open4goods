#!/usr/bin/env python3
"""AI translation of the frontend catalogue, a writer then a reviewer from another provider (GOU-4396).

The writer translates French texts with the glossary and the tone rules of the language. The reviewer, from another
provider, returns ``{ok, issues, corrected}`` (fidelity, glossary, units, templates, non-breaking spaces). The
deterministic template check (``templates.py``) runs before the review, its findings go to the reviewer, and after
it, on the corrected texts. Only a batch with ``ok`` and intact templates is written; one refused batch stops the run,
nothing is written and no PR is opened.

    OPENAI_API_KEY=... GEMINI_API_KEY=... python3 scripts/translation/translate.py --locale de-AT --keys home.hero --pr

Without a provider key, fleet agents write and review, through files (``prepare``, ``review-request``, ``apply``,
GOU-4488): see the README.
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

import yaml  # noqa: E402

import parity  # noqa: E402
import yaml_texts  # noqa: E402
from catalogue import Text, leaves, merge  # noqa: E402
from templates import compare  # noqa: E402

GLOSSARY = Path(__file__).resolve().parent / "glossary"
# The providers of GenAiServiceType, with the default models of api/src/main/resources/application.yml.
MODELS = {"openai": os.environ.get("OPENAI_MODEL", "gpt-4o-mini"), "gemini": os.environ.get("GEMINI_MODEL", "gemini-2.5-pro")}

Chat = Callable[[str, str], dict]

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

# Added to both prompts for the texts of the verticals (GOU-5198).
YAML_NOTES = """

# Texts of the verticals
A key is `<file>:<path>`. A French text used in several places is asked once, its translation is written everywhere.
- Slugs (`slug`, `verticalHomeUrl`, `subsets[n].url`): translate them, lower case ASCII words joined by hyphens, in
  German ae, oe, ue, ss for the letters outside ASCII. Two pages never share a slug. Published URLs do not change.
- `url.prefix` is the start of the product URLs: one or several names of the product in `|| a | b ||`, same ASCII
  letters as a slug.
- Links to `/blog/...` and to the guides (`/<category>/<article>`) lead to French pages: rewrite the sentence without
  the link nor the mention of the article. This is the only exception to "keep URLs intact".
- Line breaks inside a paragraph only wrap the French source: write each paragraph on one line. Keep the blank line
  between two paragraphs, the Markdown (`**bold**`) and the lists.
- `comparisonCriteria` ends the sentence "Compare {{criteria}}."; `suffix` and `unit` follow a number, an optional plural
  stays in brackets (`an(s)`, in German `Jahr(e)`).
- `factualSummary`: every template is a whole sentence of a product page. `criteria.<KEY>` may also be put in
  `contrast` as {{fact}}, with its first letter in lower case: start it with an article or a preposition, never with a
  noun, and write `contrast` so that the word order of {{fact}} does not change (in German a colon, not an adverb).
  {{percent}}, {{price}}, {{value}}, {{average}}, {{consumption}} and {{years}} already hold their unit."""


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


def template_issues(source: dict[str, Text], translation: dict[str, Text]) -> dict[str, list[str]]:
    """The deterministic defects per key: missing text, key absent from the source, wrong shape, broken template."""
    issues = {key: ["key absent from French"] for key in translation if key not in source}
    for key, text in source.items():
        if key not in translation:
            issues[key] = ["missing translation"]
        elif found := _shape_issues(text, translation[key]):
            issues[key] = found
        elif found := (compare(_joined(text), _joined(translation[key]))
                       + parity.yaml_text_issues(key, _joined(text), _joined(translation[key]))):
            issues[key] = found
    return issues


def _shape_issues(source: Text, text: object) -> list[str]:
    """A text keeps the shape of its source: a string, or a list of strings of the same length, empty only where
    the source is."""
    if isinstance(source, list):
        if not isinstance(text, list) or len(text) != len(source):
            return [f"must be a list of {len(source)} strings"]
        pairs = list(zip(source, text))
    else:
        pairs = [(source, text)]
    if not all(isinstance(item, str) for _, item in pairs):
        return ["must be a string" if not isinstance(source, list) else f"must be a list of {len(source)} strings"]
    if any(original and not item.strip() for original, item in pairs):
        return ["empty translation"]
    return []


def _joined(text: Text) -> str:
    return "\n".join(text) if isinstance(text, list) else str(text)


def review_request(texts: dict[str, Text], draft: dict[str, Text]) -> dict:
    """What the reviewer receives: the source, the draft and the template findings, nothing else of the writer."""
    return {"source": texts, "translation": draft, "template_issues": template_issues(texts, draft)}


def judge(texts: dict[str, Text], draft: dict[str, Text], review: dict) -> tuple[dict, dict]:
    """A reviewed batch: ``(accepted texts or {}, verdict)``, accepted if ``ok`` and the final templates are intact."""
    corrected = review.get("corrected") or {}
    final = {**draft, **corrected}
    after = template_issues(texts, final)
    accepted = review.get("ok") is True and not after
    verdict = {"keys": list(texts), "ok": review.get("ok") is True, "issues": review.get("issues") or [],
               "corrected": corrected, "template_issues_before": template_issues(texts, draft),
               "template_issues_after": after, "accepted": accepted}
    return (final if accepted else {}), verdict


def translate_batch(texts: dict[str, Text], writer: Chat, reviewer: Chat, prompts: tuple[str, str]) -> tuple[dict, dict]:
    """One batch through the writer, the checks and the reviewer: ``(accepted texts or {}, verdict)``."""
    draft = writer(prompts[0], json.dumps({"texts": texts}, ensure_ascii=False)).get("texts") or {}
    review = reviewer(prompts[1], json.dumps(review_request(texts, draft), ensure_ascii=False))
    return judge(texts, draft, review)


def _catalogues(root: Path, locale: str) -> tuple[dict, dict, Path]:
    directory = root / parity.FRONTEND_LOCALES
    source = json.loads((directory / f"{parity.FRONTEND_SOURCE}.json").read_text(encoding="utf-8"))
    target_file = directory / f"{locale}.json"
    target = json.loads(target_file.read_text(encoding="utf-8")) if target_file.exists() else {}
    return source, target, target_file


def missing_texts(root: Path, locale: str, prefixes: list[str], limit: int | None = None) -> dict[str, Text]:
    """The French texts under ``prefixes`` that the target catalogue lacks."""
    source, target, _ = _catalogues(root, locale)
    existing = leaves(target)
    todo = {key: text for key, text in leaves(source).items()
            if key not in existing and (not prefixes or any(key == p or key.startswith(f"{p}.") for p in prefixes))}
    return {key: todo[key] for key in list(todo)[:limit]}


def prompts_for(locale: str, language: str, source: str = "frontend") -> tuple[str, str]:
    """The writer and reviewer prompts, with the glossary and the tone rules of the language."""
    glossary = (GLOSSARY / f"{language}.yml").read_text(encoding="utf-8")
    tone_file = GLOSSARY / f"{language}-tone.md"
    tone = tone_file.read_text(encoding="utf-8") if tone_file.exists() else ""
    notes = YAML_NOTES if source == "yaml" else ""
    writer, reviewer = ((prompt + notes).format(language=language, locale=locale, glossary=glossary, tone=tone)
                        for prompt in (WRITER, REVIEWER))
    return writer, reviewer


def write(root: Path, locale: str, accepted: dict[str, Text]) -> list[Path]:
    """Writes the accepted texts in the key order of French; lists the locale once at parity."""
    source, target, target_file = _catalogues(root, locale)
    target_file.write_text(json.dumps(merge(source, target, accepted), ensure_ascii=False, indent=2) + "\n",
                           encoding="utf-8")
    written = [target_file]
    if not parity.frontend_gaps(root, locale):
        written.append(manage(locale))
    return written


def run(root: Path, locale: str, language: str, prefixes: list[str], writer: Chat, reviewer: Chat,
        batch_size: int = 40, limit: int | None = None) -> tuple[list[dict], list[Path]]:
    """Translates the missing texts under ``prefixes``; writes them only if every batch is accepted."""
    todo = missing_texts(root, locale, prefixes, limit)
    keys = list(todo)
    prompts = prompts_for(locale, language)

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
    return verdicts, write(root, locale, accepted)


def manage_yaml(language: str) -> Path:
    """Lists a YAML language at parity in ``managed-locales.yml``: its gaps now block the merge."""
    path = parity.MANAGED_LOCALES
    managed = sorted(set(parity.load_managed(path)[1]) | {language})
    path.write_text(re.sub(r"^yaml: \[[^\]]*\]", f"yaml: {json.dumps(managed)}", path.read_text(encoding="utf-8"),
                           count=1, flags=re.M), encoding="utf-8")
    return path


def write_yaml(root: Path, language: str, french: dict[str, Text], accepted: dict[str, Text]) -> list[Path]:
    """Writes the accepted texts in the YAML of the verticals; lists the language once at parity."""
    written = yaml_texts.write(root, language, french, accepted)
    if not parity.yaml_gaps(root, language):
        written.append(manage_yaml(language))
    return written


def manage(locale: str) -> Path:
    """Lists a frontend locale at parity in ``managed-locales.yml``: its gaps now block the merge."""
    path = parity.MANAGED_LOCALES
    text = path.read_text(encoding="utf-8")
    managed = sorted(set(parity.load_managed(path)[0]) | {locale})
    in_translation = sorted(set(yaml.safe_load(text).get("frontend_in_translation") or []) - {locale})
    for key, locales in (("frontend", managed), ("frontend_in_translation", in_translation)):
        text = re.sub(rf"^{key}: \[[^\]]*\]", f"{key}: {json.dumps(locales)}", text, count=1, flags=re.M)
    path.write_text(text, encoding="utf-8")
    return path


def open_pr(root: Path, locale: str, files: list[Path], verdicts: list[dict], authors: str) -> None:
    """Commits the accepted translation on a new branch and opens a PR with the reviewer verdicts."""
    branch = f"translation/{locale}-{datetime.now():%Y%m%d-%H%M}"
    body = (f"AI translation into `{locale}`: {authors}. Every batch is `ok` and its templates are intact "
            f"(`scripts/translation/translate.py`).\n\n<details><summary>Reviewer verdicts</summary>\n\n```json\n"
            f"{json.dumps(verdicts, ensure_ascii=False, indent=2)}\n```\n</details>\n")
    git = ["git", "-C", str(root)]
    subprocess.run([*git, "switch", "-c", branch], check=True)
    subprocess.run([*git, "add", *map(str, files)], check=True)
    subprocess.run([*git, "commit", "-m", f"feat(i18n): traduction {locale} relue par IA"], check=True)
    subprocess.run([*git, "push", "-u", "origin", branch], check=True)
    subprocess.run(["gh", "pr", "create", "--title", f"feat(i18n): traduction {locale} relue par IA", "--body", body],
                   cwd=root, check=True)


# The agents path (GOU-4488): fleet agents write and review, the files below carry the exchange, no provider key.

def _read(path: Path) -> object:
    return json.loads(path.read_text(encoding="utf-8"))


def _save(path: Path, content: dict) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(content, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return path


def prepare(root: Path, locale: str, language: str, prefixes: list[str], out: Path, batch_size: int = 40,
            limit: int | None = None, source: str = "frontend") -> list[Path]:
    """Writes one batch file per ``batch_size`` missing texts, with the writer prompt."""
    if source == "yaml":
        todo = yaml_texts.to_translate(root, language, prefixes, limit)
    else:
        todo = missing_texts(root, locale, prefixes, limit)
    keys = list(todo)
    prompt = prompts_for(locale, language, source)[0]
    for stale in out.glob("batch-*.json"):  # a batch of an earlier run must not be applied by mistake
        stale.unlink()
    return [_save(out / f"batch-{number:03d}.json",
                  {"locale": locale, "language": language, "source": source, "prompt": prompt,
                   "texts": {key: todo[key] for key in keys[start:start + batch_size]}})
            for number, start in enumerate(range(0, len(keys), batch_size), 1)]


def draft_texts(path: Path) -> dict[str, Text]:
    """The texts of a draft ``{"texts": {...}}``."""
    draft = _read(path)
    if not isinstance(draft, dict) or not isinstance(draft.get("texts"), dict):
        raise ValueError(f'{path}: a draft is {{"texts": {{"<key>": <translation>}}}}')
    return draft["texts"]


def write_review_request(batch_file: Path, draft_file: Path, out: Path) -> Path:
    """Writes the review request of a batch: the reviewer prompt, the source, the draft and its template findings."""
    batch = _read(batch_file)
    texts = batch["texts"]
    request = {"prompt": prompts_for(batch["locale"], batch["language"], batch.get("source", "frontend"))[1],
               **review_request(texts, draft_texts(draft_file))}
    return _save(out / f"{batch_file.stem}-review.json", request)


def verdict_errors(verdict: object) -> list[str]:
    """The defects of a verdict against ``{ok, issues, corrected}``."""
    if not isinstance(verdict, dict):
        return ["the verdict is not a JSON object"]
    errors = [f"unknown field: {name}" for name in verdict if name not in ("ok", "issues", "corrected")]
    if not isinstance(verdict.get("ok"), bool):
        errors.append("ok must be a boolean")
    if not isinstance(verdict.get("issues"), list) or not all(isinstance(i, str) for i in verdict["issues"]):
        errors.append("issues must be a list of strings")
    if not isinstance(verdict.get("corrected"), dict):
        errors.append("corrected must be an object")
    return errors


def apply(root: Path, reviews: list[tuple[Path, Path, Path]]) -> tuple[str, list[dict], list[Path]]:
    """Judges every ``(batch, draft, verdict)``; writes the texts only if every batch is accepted."""
    accepted: dict[str, Text] = {}
    french: dict[str, Text] = {}
    verdicts = []
    targets = set()
    for batch_file, draft_file, verdict_file in reviews:
        batch = _read(batch_file)
        targets.add((batch["locale"], batch["language"], batch.get("source", "frontend")))
        french.update(batch["texts"])
        review = _read(verdict_file)
        if errors := verdict_errors(review):
            verdicts.append({"batch": batch_file.name, "keys": list(batch["texts"]), "verdict_errors": errors,
                             "accepted": False})
            continue
        texts, verdict = judge(batch["texts"], draft_texts(draft_file), review)
        verdicts.append({"batch": batch_file.name, **verdict})
        accepted.update(texts)
    if len(targets) != 1:
        raise ValueError(f"the batches must share one locale and one source, found {sorted(targets)}")
    locale, language, source = targets.pop()
    if not all(verdict["accepted"] for verdict in verdicts) or not accepted:
        return locale, verdicts, []
    if source == "yaml":
        return locale, verdicts, write_yaml(root, language, french, accepted)
    return locale, verdicts, write(root, locale, accepted)


def _positive(value: str) -> int:
    if not value.isdigit() or int(value) < 1:
        raise argparse.ArgumentTypeError("must be a positive integer")
    return int(value)


def agents_main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Translate the frontend catalogue or the verticals with fleet agents, by files.")
    parser.add_argument("--root", type=Path, default=parity.ROOT, help="repository root")
    commands = parser.add_subparsers(dest="command", required=True)
    prep = commands.add_parser("prepare", help="write the batches and the writer prompt")
    prep.add_argument("--locale", required=True, help="target catalogue, such as de-AT")
    prep.add_argument("--language", help="glossary language (default: the locale language, such as de)")
    prep.add_argument("--source", choices=("frontend", "yaml"), default="frontend",
                      help="the frontend catalogue, or the YAML of the verticals")
    prep.add_argument("--keys", action="append", default=[], metavar="PREFIX",
                      help="key prefix, such as home.hero or verticals/oven.yml (default: all)")
    prep.add_argument("--limit", type=int, help="at most this many texts")
    prep.add_argument("--batch-size", type=_positive, default=40, help="texts per batch")
    prep.add_argument("--out", type=Path, required=True, help="directory of the batch files")
    request = commands.add_parser("review-request", help="check a draft and write its review request")
    request.add_argument("--batch", type=Path, required=True)
    request.add_argument("--draft", type=Path, required=True, help='the writer answer, {"texts": {...}}')
    request.add_argument("--out", type=Path, required=True, help="directory of the review request")
    judgement = commands.add_parser("apply", help="accept the reviewed batches and write the texts")
    judgement.add_argument("--batch", type=Path, action="append", required=True, help="repeat per batch")
    judgement.add_argument("--draft", type=Path, action="append", required=True, help="in the order of --batch")
    judgement.add_argument("--verdict", type=Path, action="append", required=True, help="{ok, issues, corrected}")
    judgement.add_argument("--reviewer-agent", help="name of the reviewer agent, required with --pr")
    judgement.add_argument("--pr", action="store_true", help="commit on a new branch and open a PR")
    args = parser.parse_args(argv)

    if args.command == "prepare":
        files = prepare(args.root, args.locale, args.language or args.locale.split("-")[0], args.keys, args.out,
                        args.batch_size, args.limit, args.source)
        print("\n".join(map(str, files)) if files else "Nothing to translate")
        return 0
    try:
        if args.command == "review-request":
            print(write_review_request(args.batch, args.draft, args.out))
            return 0
        if not len(args.batch) == len(args.draft) == len(args.verdict):
            parser.error("give one --draft and one --verdict per --batch")
        if args.pr and not args.reviewer_agent:
            parser.error("--pr needs --reviewer-agent")
        locale, verdicts, written = apply(args.root, list(zip(args.batch, args.draft, args.verdict)))
    except ValueError as error:  # a malformed draft, a JSON syntax error, batches of several locales
        print(f"REFUSED: {error}", file=sys.stderr)
        return 2
    print(json.dumps(verdicts, ensure_ascii=False, indent=2))
    if not written:
        print("REFUSED: no batch written, see the verdicts above")
        return 1
    print("Written: " + ", ".join(str(path) for path in written))
    if args.pr:
        open_pr(args.root, locale, written, verdicts, f"writer and reviewer are fleet agents, reviewer agent "
                f"`{args.reviewer_agent}`")
    return 0


def main(argv: list[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    command = argv[2:3] if argv[:1] == ["--root"] else argv[:1]  # the subcommand follows the optional --root
    if command and command[0] in ("prepare", "review-request", "apply"):
        return agents_main(argv)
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
        open_pr(args.root, args.locale, written, verdicts, f"writer {args.writer} ({MODELS[args.writer]}), "
                f"reviewer {args.reviewer} ({MODELS[args.reviewer]})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
