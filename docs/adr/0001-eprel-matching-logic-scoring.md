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
