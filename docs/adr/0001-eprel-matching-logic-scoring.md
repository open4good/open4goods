# ADR 0001: Enhanced EPREL Matching Logic with Score Resolution

## Status

Accepted

## Context

The EPREL completion service (`EprelCompletionService`) matches products with
their corresponding entries in the EPREL (European Product Registry for Energy
Labelling) database.

Previously, if multiple potential EPREL candidates were found after the initial
brand/category filter, the service applied `hasModelEvidence` to each candidate
and accepted the result only when exactly one candidate passed. When more than
one candidate passed, the service aborted and returned empty to prevent false
positives. This caused many valid matches to be missed when EPREL listed
multiple model variants that differed by a suffix, or when one candidate matched
the model name far more precisely than the others.

## Decision

Introduce a scoring function `getModelEvidenceScore` that replaces the binary
`hasModelEvidence` predicate and ranks candidates by match quality:

| Score | Condition |
|-------|-----------|
| 3 | Normalized model identifiers are equal, OR compact representations are equal |
| 2 | Product model contains EPREL model as a whole phrase, OR compact product model contains compact EPREL model (with min-length guard) |
| 1 | EPREL model contains product model as a whole phrase, OR compact EPREL model contains compact product model (with min-length guard) |
| 0 | No match |

`hasModelEvidence` delegates to `getModelEvidenceScore > 0` (no behaviour
change for existing callers).

When `selectUniqueResult` encounters several model-matching candidates, it:

1. Computes the highest score across those candidates.
2. Keeps only candidates that achieved that maximum score.
3. Accepts the result only when exactly one best candidate remains.

If ambiguity persists after scoring, the method still returns empty, preserving
the existing false-positive protection.

## Consequences

- **Higher completion rate**: variant matching and partially-overlapping model
  names are now resolved correctly.
- **Precision preserved**: a candidate is only accepted when it strictly
  outscores all other shortlisted candidates.
- **Test coverage**: the unit test suite (`EprelCompletionServiceTest`) was
  expanded to cover score-based resolution; all 6 tests pass.
- **Lint**: the stale en-dash character in a JSON test mock was normalized with
  `scripts/python/text_replacements.py --fix`.

## Amendment (GOU-3278, 30/11/2026)

The GOU-3271 analysis found 4 wrong matches out of 70 controlled model matches. Two come from weak evidence and
are fixed here; each rule has its switch under `eprel-matching` in the api `application.yml` (default `true`):

| Switch | Rule |
|--------|------|
| `short-word-evidence-guard` | Score 1 by whole-word containment now needs a product model of at least 7 compact characters, like the compact containment: the alternate model `14S44` no longer proves `966565 SBI 14S44 D SAD929C` (Valberg). |
| `promote-model-on-strong-evidence-only` | The EPREL model replaces the product model (`promoteModel`) only on a GTIN match or a score 3; a weaker match attaches the record and keeps the catalogue model. |
| `prefer-titled-sibling` | After the selection, a longer EPREL model of the same brand that starts with the selected model and is named by every offer title naming the selected model (compact form) replaces it: `Blade10` → `Blade10 Ultra Energy` (Doogee). Some titles naming `WIC 3C33 PFE UK` do not move a `WIC 3C33 PFE` product (Whirlpool). Two different named siblings reject the match. |

`EprelMatchingRegressionTest` replays the 70 controlled matches from frozen data (no Elasticsearch, extraction in
`api/src/test/resources/eprel-matching-regression/README.md`): with every switch off it reproduces the production
numbers; with the switches on, the 63 correct and the 3 doubtful matches keep their number, Doogee gets 2391819,
Valberg is rejected (its only evidence is `14S44`), and the two air-conditioner pairs (Toshiba, Mitsubishi) keep
their wrong number until the `modelParts` lever. Every later matching lever replays it.

Products already matched keep the EPREL model that `promoteModel` wrote: Valberg's MODEL is now
`966565 SBI 14S44 D SAD929C`, an equal model of 306722. The rules apply to the next matches, they do not restore
a catalogue model already replaced.

## Amendment (GOU-3281, 01/12/2026): numeric and prefixed references

Lever 4 of the GOU-3271 analysis (≈ 500 products, mostly Cecotec, Valberg, Silver). Two switches under
`eprel-matching` (default `true`) and one pattern fix:

| Switch | Rule |
|--------|------|
| `same-brand-numeric-model` | A purely numeric MODEL or MPN of at least 5 digits (`01928`) stays dropped from the usual candidates. When they give no match, it is searched as an exact EPREL model (`term`, vertical groups) and a record is kept only if its supplier is the catalogue brand after normalisation, with no brand-group equivalence, no other GTIN, and one model (versions of one model core). The SKU is not read: marketplaces store their offer numbers there. A numeric match does not promote the model. |
| `embedded-reference-model` | A reference of the form `A01_EU01_117901` (model, alternate model, MPN or SKU) adds the EPREL model it embeds, `EU01_117901`, as the last model candidate. |

`CATEGORY_TITLE_PATTERN` now needs a word boundary before `TV`: `50QLEDTV` (Salora, 944803) is a model again,
`TV 50Q7` is still a title. This fix is not switchable: the pattern is shared with model storage.

`EprelNumericReferenceMatchingTest` freezes Cecotec `01928` (1946626), Salora `50QLEDTV` (944803) and Cecotec
`A01_EU01_117901` (2422973). `EprelMatchingRegressionTest` replays the 70 controlled matches with each switch alone
and all of them: no outcome changes. The search signature gains the numeric references, so the products that hold
one are searched again at the next batch; the others keep their signature.
