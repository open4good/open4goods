# Translation tools (GOU-4374)

Nudger translates its texts with AI, a writer then a reviewer from another provider (lot 2.1 of the
internationalisation, ADR [0025](../../docs/adr/0025-market-and-edition.md)). This directory holds the
translation tool and the deterministic checks that the reviewer and the CI share.

## Translation tool

```bash
export OPENAI_API_KEY=... GEMINI_API_KEY=...         # OPENAI_MODEL and GEMINI_MODEL override the models
python3 scripts/translation/translate.py --locale de-AT --keys home.hero --keys common   # writes de-AT.json
python3 scripts/translation/translate.py --locale de-AT --keys home.hero --pr            # and opens a PR
```

`translate.py` translates the frontend texts missing from `frontend/i18n/locales/<locale>.json`, by batches of
`--batch-size` texts (40 by default: one call per batch, cheaper than one per text):

1. the writer (`--writer`, OpenAI by default) translates from French with `glossary/<lang>.yml` and
   `glossary/<lang>-tone.md`;
2. `templates.py` checks the draft; its findings go to the reviewer;
3. the reviewer, from the other provider (`--reviewer`, Gemini by default; the same provider is refused), returns
   `{ok, issues, corrected}`: fidelity, glossary, units, templates, non-breaking spaces;
4. `templates.py` checks the corrected texts again.

A batch is accepted only if the reviewer says `ok` and its templates are intact. One refused batch stops the run:
nothing is written, the verdicts are printed. Otherwise the catalogue is written in the key order of French, the
locale is added to `managed-locales.yml` once it reaches parity, and `--pr` opens a PR with every verdict attached.
The YAML of the verticals are not handled yet.

## Parity check

```bash
python3 scripts/translation/parity.py              # managed translations block, the others are counted
python3 scripts/translation/parity.py --all        # also list the gaps of the unmanaged translations
python3 scripts/translation/parity.py --frontend de-AT --yaml de   # check these strictly
```

It compares every translation with its French source:

- the frontend catalogues `frontend/i18n/locales/<locale>.json` with `fr-FR.json`;
- the language blocks of the YAML under `verticals/src/main/resources`: a mapping whose keys are all
  two-letter languages, `fr` included (`i18n:`, `title:`, `scoreDescription:`...), plus the `default` fallback of
  the attribute `name:` and `suffix:` (`default` is not a language). Texts are keyed by
  language, `de` and not `de-AT` (ADR 0025, section 3).

A gap is a missing key, a key absent from French, or a broken template (`templates.py`):

| Template part | Rule |
|---------------|------|
| `{name}`, `{'\|'}` | same set of placeholders |
| `[[...]]` optional segment | balanced, same placeholders inside the segments |
| `\|\|a \| b\|\|` alternation group | balanced, same number of groups (the number of variants is free) |
| bare `\|` (vue-i18n plural) | same number of plural forms |
| `@:key` linked message | same linked keys |

Wording, units, typography and non-breaking spaces depend on the language: the AI reviewer checks them.

The languages listed in `managed-locales.yml` block the merge on any gap: list a language there when the
translation tool delivers it. The legacy English translation is only counted until it reaches parity.

The check runs in `./scripts/lint.sh`, so in `Lint Suite` on every PR. Its tests are
`scripts/tests/translation_parity_test.py` and `scripts/tests/translation_translate_test.py`.

## Glossary and tone rules (GOU-4377)

`glossary/<lang>.yml` is the glossary the writer imposes and the reviewer checks, `glossary/<lang>-tone.md` the tone
rules. German, in Austrian usage: `glossary/de.yml` and `glossary/de-tone.md`. Entries have `fr`, `de`, an optional
`note`, `keep: true` (never translated) or `status` (`valide`, or `a_valider` until a native Austrian speaker
confirms it). A new term goes in by PR. The glossary is not read by `parity.py`.
