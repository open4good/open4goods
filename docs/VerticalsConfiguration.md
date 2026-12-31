# Verticals Configuration and Generation

This document explains how verticals are configured, how the configuration is structured, and how the **Generation API** is used to assist in creating and updating these configurations.

## Configuration Structure

Vertical configurations are split into two primary locations within the `verticals` module resources (`verticals/src/main/resources/verticals/`):

### 1. Main Vertical Configuration (`/verticals/*.yml`)

These files (e.g., `tv.yml`, `refrigerator.yml`) contain the core definition of a vertical:

- **Identity**: ID, Google taxonomy mapping (the Icecat category is in the attribute matrix).
- **UI Configuration**: Images, icons, i18n texts (URLs, titles, meta tags).
- **Filters**: Which attributes are offered as filters, with their display options.
- **Nudge Tool**: Configuration for the "Nudge" wizard (questions, subsets).
- **Categories Matching**: Rules for mapping retailer categories to this vertical.
- **Electricity price** (`_default.yml`): `averageKwhCost` is the French price, used to index `USAGE_COST_YEAR`;
  `averageKwhCostByMarket` holds the other markets (key = country code), each value with its public source. A market
  without a price shows no usage cost (GOU-5238).

### 2. Impact Score Configuration (`/verticals/impactscores/*.yml`)

These files (e.g., `impactscores/tv.yml`) are dedicated to the Impact Score (Eco-Score) logic for the corresponding vertical. They are loaded separately and merged into the vertical configuration at runtime.
A vertical without this file rates nothing, and the tests list it in `VerticalYamlValidationTest.WITHOUT_IMPACT_SCORE`
(empty since GOU-4311: `laptop`, still hidden, has its own V2 file and is rated on its registries, Icecat and merchants).

- **Criteria Ponderation**: Weights for each attribute contributing to the score (must sum to 1.0).
- **Texts**: Localized explanations for _why_ specific criteria are used, the method purpose, available data analysis, and critical reviews.
- **Methodology blocks**: `v2` ([design](impactscore/v2-design.md)) and `v3` ([design](impactscore/v3-design.md)), next to
  the frozen V1 weights. A vertical in version 3 also reads its frozen scale, `impactscores/scales/{id}.v3.yml`.
- **AI Metadata**: Prompts and raw responses used to generate the configuration (useful for debugging and re-generation).
  Internal: front-api exposes the audit texts, never `yamlPrompt` nor `aiJsonResponse`.
- **Audit texts by edition** (`auditTextsByEdition`): the texts of `aiResult` that name a market, rewritten for another
  French edition (`fr-BE`): geographic scope, meaning for users, usefulness, rationales by criterion. Same method, same
  weights. An edition in another language (`de-AT`) writes all of them, with `whatIsMissingVsFullLca`, `mitigations` and
  one rationale per criterion: one missing text hides its audit, French never shows (GOU-4380). An
  edition without its own block shows no audit, it never falls back on `fr-FR`.

### 3. Attribute Matrices (`/matrices/*.yml`)

Since ADR 0024 (`docs/adr/0024-governed-attribute-matrices.md`), the attributes of a vertical live in
`matrices/{id}.yml`, next to the catalogue `attributes/{KEY}.yml`:

- **Matrix**: the attributes of the category, in display order, with for each one its admitted sources by rank
  (`EPREL`, `ICECAT` with its `icecatFeatureId`, `REGISTRY:{dataset}`, `MERCHANT`...), and for a `governed` matrix
  its definition, type, unit, plausible `range` or `allowedValues`, uses and source confidence. One Icecat feature
  may feed several keys. `scope: VARIANT` marks an attribute that may differ between two GTINs of a model, `MODEL` by
  default (ADR 0027, section 5).
- **Catalogue**: how a key is extracted in every category (names, synonyms, parser, mappings, scoring).
- **Loading**: `VerticalsConfigService` compiles both into the `AttributesConfig` of the vertical. A vertical YAML
  that still declares `attributesConfig` or `icecatTaxonomyId` (the message names the file), a vertical without
  matrix, an unknown field in a matrix, or a `numericMappingByVertical` or an `excludedSourcesByVertical`
  naming a vertical without matrix, stops the startup.
- **Aggregation**: a `governed` matrix ranks its sources in its own order, a group such as `MERCHANT` included,
  never in the default one; every value of a class it does not list, or outside `range` / `allowedValues`, is
  rejected, the values read from the offer titles and derived included. A class it does not list is left out
  silently (no title extraction, no derivation, DEBUG log only); a value outside `range` / `allowedValues` is counted
  by the Micrometer counter `nudger.attributes.rejected`, tagged `sourceClass` (`MERCHANT`, `TITLE_RULES`,
  `COMPUTED`...), `key` and `reason` (`range` or `allowedValues`) (GOU-3908).
- **Status**: the 9 verticals migrated by GOU-3833 are `legacy` (former behaviour, sources ending with `ANY`,
  except keys added since, GOU-5523);
  `laptop` and the next verticals are `governed`. Rules: `verticals/AGENTS.md`, "Attribute matrices".
- **Migration**: `scripts/migrate/generate_attribute_matrices.py` wrote the legacy matrices from the former
  `attributesConfig` (one-shot, kept for the record).

### 4. Scoring of a Criterion (`scoring` in `/attributes/{KEY}.yml`)

An attribute with `asScore: true` gives a criterion score on `scoring.scale`, 0 to 5 by default. `scoring.normalization`
converts its value; `v2.criteriaScoring.{KEY}.normalization` of an impact score file replaces that block for one
vertical (`docs/impactscore/v2-design.md`, 2.6). Code: `NormalizationStrategyFactory` (api).

| `method` | Criterion score | `params` |
|---|---|---|
| `SIGMA` | linear from `mean - k × σ` to `mean + k × σ`; the mean gets the middle of the scale | `sigmaK` (2) |
| `PERCENTILE` | share of the values below, plus half of the equal ones | |
| `MINMAX_FIXED` | linear between two fixed bounds: the score does not depend on the other products | `fixedMin`, `fixedMax` |
| `MINMAX_OBSERVED` | linear between the lowest and the highest value of the batch: one extreme value moves every score | |
| `MINMAX_QUANTILE` | linear between two quantiles of the batch: extreme values no longer set the bounds | `quantileLow`, `quantileHigh` |
| `FIXED_MAPPING` | the score written for each value. Numeric keys; unused today: the batch mean needs an entry too, or the scoring of the vertical stops | `mapping` |
| `BINARY` | highest score from the threshold up, else lowest; from the threshold down with `greaterIsPass: false` | `threshold`, `greaterIsPass` (true) |
| `CONSTANT` | the same score for every product | `constantValue` (middle of the scale) |

- **Bounds**: a value outside the bounds gets the score of the nearest bound. With bounds read from the batch
  (`SIGMA`, `MINMAX_OBSERVED`, `MINMAX_QUANTILE`), equal bounds give every product the middle of the scale. For
  `MINMAX_QUANTILE` this also happens when the values differ, as soon as both quantiles are equal. With
  `degenerateDistributionPolicy: ERROR`, the scoring of the vertical stops instead.
- **Direction**: `impactBetterIs: LOWER` mirrors the score (`max + min - score`). `userBetterIs` is what a buyer
  prefers, for the display and the comparator only: a larger screen is better for the buyer, worse for the impact.
- **Transform**: `transform: LOG` (`log(1 + value)`) or `SQRT` applies to the value before the normalization.
- **Missing value**: in version 2, a missing criterion stays missing and its weight goes to the others
  (`docs/impactscore/v2-design.md`, 2.1 and 2.2). In version 1, it gets the batch mean, and `missingValuePolicy` only
  decides when no product of the batch has the criterion: middle of the scale (`NEUTRAL`) or lowest score (`WORST`).
  `WORST` also replaces a value that cannot be read by the minimum of the scale, taken as a raw value. Every attribute is `NEUTRAL`.
- **No method**: `SIGMA`. The switch to `PERCENTILE`, when the batch holds fewer distinct values than
  `minDistinctValuesForSigma`, is inactive today: no vertical sets that key. A new attribute names its method.

**Note**: A `_default.yml` exists in the three directories to provide fallback values (e.g., default constants or thresholds).

## Hot Loading and Updates

The `VerticalsConfigService` is responsible for loading these files.

- It merges the `impactscores/{id}.yml` content into the main `VerticalConfig` object at runtime.
- This separation allows for cleaner management of the scoring logic, which can be complex and text-heavy, separate from the structural vertical definition.

## Generation API

`VerticalsGenerationController` (api, admin role) drafts configuration. Every endpoint is read-only: the caller writes
the YAML files.

### Impact Scores

- `GET /verticals/{vertical}/ecoscore` runs the `impactscore-generation` prompt and returns YAML for
  `impactscores/{vertical}.yml`: weights (`criteriasPonderation`), `aiResult`, prompt and raw answer. Cached for one
  hour; `force=true` runs it again.
- `GET /verticals/{vertical}/suggestions/impact-prompt` returns the resolved prompt without running it;
  `POST /verticals/{vertical}/suggestions/impact-config` turns the JSON answer of a model into the same configuration.
- The result holds neither the `v2` block nor `auditTextsByEdition`: keep those of the file, and review the texts
  against the new audit.

### Attributes and Categories

- `GET /verticals/{vertical}/suggestions/attributes`: attributes with their coverage, for `matrices/{vertical}.yml`.
- `GET /verticals/{vertical}/suggestions/categories`: merchant categories, for `verticals/{vertical}.yml`.
