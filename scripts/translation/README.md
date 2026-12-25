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
The YAML of the verticals go through the agents path only (`--source yaml`, below).

### Agents path, without a provider key (GOU-4488)

Fleet agents can be the writer and the reviewer instead of OpenAI and Gemini. The exchange goes through JSON files:

```bash
python3 scripts/translation/translate.py prepare --locale de-AT --keys home.hero --out work/   # work/batch-001.json...
# the writer agent follows "prompt" of the batch and answers {"texts": {...}} in draft.json
python3 scripts/translation/translate.py review-request --batch work/batch-001.json --draft draft.json --out work/
# the reviewer agent, another agent, follows "prompt" of work/batch-001-review.json, answers verdict.json
python3 scripts/translation/translate.py apply --batch work/batch-001.json --draft draft.json \
  --verdict verdict.json --reviewer-agent QA --pr          # repeat --batch --draft --verdict per batch
```

1. `prepare` writes one file per batch of 40 texts: locale, language, the French texts and the writer prompt
   (glossary and tone rules included).
2. `review-request` checks the draft with `templates.py` and writes the review request: the reviewer prompt, the
   source, the draft and `template_issues`, nothing else from the writer.
3. `apply` checks each verdict against `{ok, issues, corrected}`, then the templates of the final texts. The rules
   of the provider path apply: one refused batch, and nothing is written (exit code 1). `--pr` needs
   `--reviewer-agent`, whose name goes in the PR description with the verdicts.
4. A final text keeps the shape of its French source: a string, or a list of strings of the same length, empty
   only where the French is. A list of objects is one text per field, keyed as in the parity check
   (`impactScoreVersionsPage.entries.v2.changes[0].change`); `apply` writes the list back with the French length and
   order, and refuses a key absent from French. `prepare` clears the earlier `batch-*.json` of `--out`;
   `--batch-size` is at least 1.

The verdict is exactly `{"ok": <bool>, "issues": [<string>], "corrected": {<key>: <text>}}`: `corrected` is `{}`
when nothing is fixed, never `null` nor absent, and any other field refuses the batch. `apply` does not bind the
verdict to the draft the reviewer read: give it the same `draft.json`, unchanged since `review-request`.

### Texts of the verticals (GOU-5198)

```bash
python3 scripts/translation/translate.py prepare --source yaml --locale de-AT --batch-size 330 --out work/
python3 scripts/translation/translate.py prepare --source yaml --locale de-AT --keys verticals/oven.yml --out work/
```

`--source yaml` handles the language blocks of the YAML under `verticals/src/main/resources`, the ones of the parity
check, with the same files, `review-request` and `apply`. The batch says its source, the prompts add the rules of
these texts (`YAML_NOTES` in `translate.py`).

- A key is `<file>:<path>`, such as `verticals/oven.yml:i18n.verticalHomeTitle`. A French text used in several places
  is in the batches once, under its first key; `apply` writes its translation at every place.
- `url.attrs`, `productMetaOpenGraphType` and the `attribute` and `values` of an advice are not texts: `apply` copies
  them from French. A block without any text (an empty `suffix`, the `i18n` of `_default.yml`) needs no translation.
- `apply` inserts each translation after its `fr` entry and touches nothing else, comments included. It parses the
  result before writing: any difference other than the new entries is refused, and so is a batch whose French changed
  since `prepare`.
- `VerticalYamlValidationTest` keeps the SHA-256 of a few shared files (`FILES_OUT_OF_THE_LAPTOP_LAYER`): a PR that
  adds their translation updates the fingerprint.
- The language goes in `yaml` of `managed-locales.yml` at parity. From then on, a new French text of a vertical needs
  its translation in the same PR.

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
| `{name}`, `{'\|'}` | same set of placeholders; a literal of French typography (`{'\u00A0'}`, guillemets) is free |
| `[[...]]` optional segment | balanced, same placeholders inside the segments |
| `\|\|a \| b\|\|` alternation group | balanced, same number of groups (the number of variants is free) |
| bare `\|` (vue-i18n plural) | same number of plural forms |
| `@:key` linked message | same linked keys |

The YAML texts have more rules (`yaml_text_issues` in `parity.py`):

- `slug`, `verticalHomeUrl` and `subsets[n].url` are lower case ASCII words joined by hyphens, and two French pages
  never share a translated slug (in the site for a vertical, in its vertical for a sub-category, in its file for a
  subset); `url.prefix` holds ASCII letters only;
- a translated text never links to the path of a French page (blog article, guide): link the translated page or drop
  the link.

### Second edition of a language (GOU-5236)

`fr-BE` has no translation: the site loads `fr-FR.json`, then `fr-BE.json`, which holds only the texts that depend on the
market (ADR 0025, section 3). Its parity is checked on the loaded catalogue, always blocking:

- a key of `fr-BE.json` exists in `fr-FR.json`, with the same placeholders and another text. A list is loaded whole:
  to change one item, copy the others, which may then equal the French ones;
- no text of `fr-BE.json` shows the French flag;
- a French text that names France, shows its flag or names a French scheme (`FRANCE` in `parity.py`) is a gap: write
  its Belgian version in `fr-BE.json`, or list its key with a reason under `overlays` in `managed-locales.yml` when the
  French text is right there too. An exception that no longer serves is a gap as well.

`translate.py` does not handle these files.

Wording, units, typography and non-breaking spaces depend on the language: the AI reviewer checks them.

The languages listed in `managed-locales.yml` block the merge on any gap: list a language there when the
translation tool delivers it. Every catalogue that the frontend can load (it has a `<locale>.ts` wrapper) must be
listed, `en-US` included (`fr-BE` under `overlays`, below); a test checks it. A catalogue in translation is in `frontend_in_translation`
instead: it is only counted, and `translate.py` moves it to `frontend` when it reaches parity. The English of the YAML
is only counted until it reaches parity.

The check runs in `./scripts/lint.sh`, so in `Lint Suite` on every PR. Its tests are
`scripts/tests/translation_parity_test.py` and `scripts/tests/translation_translate_test.py`.

## Glossary and tone rules (GOU-4377)

`glossary/<lang>.yml` is the glossary the writer imposes and the reviewer checks, `glossary/<lang>-tone.md` the tone
rules. German, in Austrian usage: `glossary/de.yml` and `glossary/de-tone.md`. Entries have `fr`, `de`, an optional
`note`, `keep: true` (never translated) or `status` (`valide`, or `a_valider` until a native Austrian speaker
confirms it). A new term goes in by PR. The glossary is not read by `parity.py`.
