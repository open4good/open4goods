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

## Amendment (GOU-3280, 01/12/2026)

Cause D1 of the GOU-3271 analysis: the record is found, then rejected because the EPREL supplier is not the catalogue
brand. EPREL registers the brand printed on the product (`AEG`, `Balay`, `Gaggenau`, `Fagor`, `Rosieres`), while the
vertical `brandsAlias` rewrites the catalogue brand to its group (`Electrolux`, `Bosch`, `Brandt`, `Candy`), or the
catalogue brand is a marketplace seller or a placeholder (`SUPERMERCHANTPL`, `OEM`).

Switch `brand-equivalence-on-equal-model` (default `true`): when the strict brand check fails, the candidate is
accepted only if its model is equal to a product model (score 3) and the brands are equivalent:

- equal in compact form (`De'Longhi` / `DELONGHI`, `SmartTech` / `SMART TECH`);
- equal once the vertical `brandsAlias` applied (`AEG` → `Electrolux`);
- in the same entry of `eprel-matching.brand-groups` (AEG/Electrolux; Bosch, Siemens, Balay, Gaggenau, Neff;
  Whirlpool, Hotpoint, Ariston, Indesit; Candy, Hoover, Rosieres; Brandt, Fagor, De Dietrich, Sauter;
  Smart Tech/Smartek), a composite supplier such as `HOTPOINT/ARISTON` counting each of its brands;
- a catalogue brand listed in `eprel-matching.placeholder-brands` (`SUPERMERCHANT*`, `NON RENSEIGNE`, `OEM`).

The tables default to `EprelMatchingProperties` and can be overridden in `application.yml`. The longer sibling search
(`prefer-titled-sibling`) keeps the strict brand check. A record that only contains the product model
(`L6TB62K 913123504` for `L6TB62K`, `g05 (XT2523-3)` for `XT2523-3`) stays rejected: the identical reference is
the guard. `EprelMatchingRegressionTest` replays the 70 controlled matches unchanged and 18 D1 cases of the annex
(`brand-equivalence-cases.json`): 15 get their number, 3 without equal model stay rejected.

## Amendment (GOU-3279, 01/12/2026)

EPREL registers a split air conditioner as a system whose model names its units (`INDOOR / OUTDOOR`, `A+B`,
multi-split `X / A + B`). Scoring the whole model left two wrong matches and two doubtful ones in the controlled set.
Switch `split-system-references` (default `true`), for the records of the groups listed in `split-system-groups`
(default `airconditioners`), applied before the score:

| Rule | Effect |
|------|--------|
| Every known part | A product reference (model, alternate model, MPN) that equals a part of a candidate, or names it as a whole phrase (part of at least 7 compact characters), is a known part. The selected record must hold every known part; none left: rejected. Toshiba Haori (`RAS-10J2AVSG-E1`, alternate `RAS-B10N4KVRG-E`) gets 1446850 instead of the Shorai Edge record 2067425; `MSZ-HR25VF` gets 75439 instead of the `MSZ-HR25VFK` variant 1020856. |
| Tie without equal part | Tied split records of different systems, none with a part equal to a product reference, are rejected instead of being picked by version or freshness. |
| Unit sold alone | When an offer title names an indoor or an outdoor unit (FR, IT, ES, EN, DE) and no title names both, the system records are left: EPREL has no record for a unit alone. Only a unit in the singular is the product: plurals name the units of a kit ("+ 3 unités intérieures") or the capacity of an outdoor unit ("2 Unités Intérieures"). A unit negated ("sans unité extérieure" of a monoblock), targeted ("pour unité intérieure") or excluded ("unité intérieure non incl") does not count. Saunier Duval `SDH20-025NWO` and Olimpia Splendid `OS-SENEH09EI` are no longer matched. |

Replay of the 70 controlled matches: the 4 cases above change as intended, and one correct match moves to a more
exact record: the Mitsubishi dual split `MXZ-2HA40VF` (alternate `MSZ-HR25VF`) gets 19917
(`MXZ-2HA40VF / MSZ-HR25VF + MSZ-HR25VF`, class A++) instead of 1396425 (`MXZ-2HA40VF2 / MSZ-HR25VF + MSZ-HR25VF`, the revised outdoor
unit, class A++). No other case changes. Within the records holding every known part, the score and the version
order still decide (Haier `AS25S2SF1FA-BH` keeps 734350 among the outdoor revisions).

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
