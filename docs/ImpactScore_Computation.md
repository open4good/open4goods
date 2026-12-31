# Impact Score (Eco-Score) Computation Methodology

This document details the computation of the **Impact Score** (often referred to as `ECOSCORE` in the codebase), explaining the steps from raw attribute data to the final aggregated score.

> This page describes the V1 method. The versioned V2 method
> (real coverage, no imputation, per-vertical switch) is designed in
> [impactscore/v2-design.md](impactscore/v2-design.md).
>
> **V2 coverage (wave 1, GOU-1889, gate no. 3):** refrigerators and
> dishwashers use `methodologyVersion: 2` (merge date 2026-11-14; production
> follows with the next release train).
> **Wave 2 (GOU-2605):** washing machines, ovens and smartphones also use
> `methodologyVersion: 2` (wave date = merge date of the PR, 2026-11-23 if
> merged today; production with the next release train; EPREL filter kept,
> `v2.eprelRequired: true`).
> **Air conditioners (GOU-3096, owner decision of 2026-11-29):** `methodologyVersion: 2`
> without waiting for wave 3, with one GWP per refrigerant (`v2.criteriaValueTables`, see
> [v2-design.md](impactscore/v2-design.md), 2.9); in production since that release train.
> **Wave 3 (GOU-3799):** TVs also use `methodologyVersion: 2` (switch date = the
> release that ships the PR; production with the next release train). Energy block of
> option B (`POWER_DENSITY_SDR` and `POWER_CONSUMPTION_SDR`), EPREL filter kept with the
> excluded EPREL categories. Recount on production after the 2026-12-05 batch: 105 of
> 2,134 rated TVs become "Not rated" (4.9 %, under the 10 % guard; GOU-3791). Every
> vertical now uses V2.
> EPREL filter per vertical: `v2.eprelRequired: false` for refrigerators,
> `true` for dishwashers, washing machines, ovens, smartphones, air conditioners and TVs (kept; lifting it needs a
> separate decision).
> Rollback: set `IMPACTSCORE_METHODOLOGY_OVERRIDES=<vertical>:1`
> (for example `dishwasher:1`). Re-evaluation happens in the 13:00 batch after
> the release. Waves 2 and 3: GOU-2186.

## Overview

The Impact Score is a **Weighted Sum** of **Relativized Sub-scores**.

- **Sub-scores**: Individual criteria are first normalized to a **0-5 scale** (by default). In V2, **Sigma Scoring** only remains for the warranty of televisions, smartphones and air conditioners; every other criterion uses observed, fixed or quantile bounds (`v2.criteriaScoring`, [v2-design.md](impactscore/v2-design.md), 2.6). When a distribution is too discrete (few distinct values), the system automatically switches to **Percentile Scoring** to preserve meaningful separation.
- **Impact Score**: These normalized sub-scores are summed according to configured weights to produce the final Impact Score.

## Step-by-Step Computation

### 1. Data Collection & Cardinality Accumulation

**Service**: `AbstractScoreAggregationService` (and subclasses)

As products are processed in a batch, the system tracks the statistical distribution of every scores.
For each sub-score (attribute), we compute:

- **Count**: Number of products.
- **Sum**: Sum of raw values.
- **Min / Max**: Range of raw values.
- **Mean ($\mu$)**: Average value.
- **Standard Deviation ($\sigma$)**: Measure of data dispersion (variance).

_Code Reference_: `incrementCardinality` in `AbstractScoreAggregationService.java`.

### 2. Sub-score Relativization (Sigma Scoring)

**Service**: `AbstractScoreAggregationService`
**Method**: `relativize(Double value, Cardinality abs)`

Raw attribute values are converted to a standard rating (default **0 to 5**).
This uses a **Sigma (Standard Deviation)** approach to be robust against outliers.

#### Formula

We define a "Normal Range" of **$\pm 2\sigma$** around the Mean ($\mu$).

1. **Calculate Bounds**:
   $$ LowerBound = \mu - (2 \times \sigma) $$
   $$ UpperBound = \mu + (2 \times \sigma) $$

2. **Normalize (0 to 1)**:
   $$ Normalized = \frac{Value - LowerBound}{UpperBound - LowerBound} $$

3. **Scale and Clamp (0 to MaxRating)**:
   $$ Score = Normalized \times DEFAULT*MAX_RATING $$
   *(Default Max Rating is 5.0)\_

   The score is clamped to be between 0 and MaxRating.

#### Implications

- A product with an **Average** value gets **2.5 / 5**.
- A product at **$\mu + 2\sigma$** (top ~2.5% of random normal dist) gets **5 / 5**.
- A product at **$\mu - 2\sigma$** (bottom ~2.5%) gets **0 / 5**.

#### Low-entropy fallback: Percentile Scoring

> **Inactive today.** This fallback only applies to attributes without
> `scoring.normalization.method`. Every scored attribute configures one
> (`SIGMA`, `MINMAX_FIXED` or `MINMAX_OBSERVED`), and no vertical sets
> `minDistinctValuesForSigma`.

When a criterion has too few distinct values (e.g., power standby reported as only 0 W / 0.5 W / 2 W), sigma scoring collapses values near the mean. In that case, the system switches to **percentile scoring** to restore ranking separation.

**Rule (configurable)**:

```
if distinctValues < impactScoreConfig.minDistinctValuesForSigma
  use percentile scoring
else
  use sigma scoring
```

**Percentile formula** (mid-rank):

$$ Percentile = \frac{CountBelow + 0.5 \times CountAt}{TotalCount} $$

The percentile is then scaled to the same 0-5 range and clamped as usual.

### 3. Impact Score Aggregation

**Service**: `EcoScoreAggregationService`
**Method**: `generateEcoScore`

The final Impact Score is calculated as the **Coefficiented Sum** of the relativized sub-scores.

#### Formula

$$ ImpactScore = \sum (SubScore_i \times Weight_i) $$

- **$SubScore_i$**: The relativized score (0-5) for criteria $i$.
- **$Weight_i$**: The weighting coefficient defined in the Vertical Configuration (`vConf`).

#### Scale of the Impact Score

The **Impact Score is NOT relativized** again. Weights are normalized so that
they sum to 4 (`w * 4 / sum(w)`), so the Impact Score is always on a **0-20**
scale, whatever the configured weights. `ECOSCORE.relativ.value` is the same
score on 0-5 (`absolute / 4`).

`ECOSCORE` is a reserved name: an attribute cannot declare it in
`participateInScores`. A composite with that name would replace the weighted
0-20 score with a 0-5 sub-score (this happened to air conditioners through
`REFRIGERANT_GWP`). `VerticalYamlValidationTest` rejects it in every vertical
of the repository; at runtime `ParticipatingScoreHelper` ignores it with an
error log, so that a configuration override cannot stop a vertical from being
scored.

### 4. Ranking

`Score.ranking` is the ascending position of a **real** score in the scored
batch: 0 is the lowest score and `absolute.count - 1` the highest. Virtual
(imputed) scores are not ranked, so `ranking` and `absolute.count` describe the
same population. The frontend shows:

- for the Impact Score, "better than X %" with `X = ranking / (count - 1)`;
- for a criterion, a position from the best product, `count - ranking`.

`EcoScoreRanking.globalPosition` already counts from the best product (1 = best).

### 5. Persistence after a batch

`BatchService.batch(vertical)` re-indexes every product of the vertical but only
scores the products that have offers and are not excluded. After scoring:

- excluded products and products unmatched from the vertical lose all their
  scores and their ranking;
- products without offers keep their last score, without rank (they stay in the
  sitemap, GOU-1744). Their `EcoScoreRanking` is reset and every score's
  `ranking`, `lowestScoreId` and `highestScoreId` are cleared (GOU-2071): the
  ranks of an earlier cohort would contradict today's cohort. If their Impact
  Score is a composite, which only the defect above produces, it is recomputed
  from the sub-scores they hold, then its rank is cleared too; it is removed only
  when it cannot be recomputed;
- if scoring throws, nothing is indexed for that vertical;
- if an automatic check below is blocking, nothing is indexed for that vertical either.

Products outside the batched verticals (no `vertical`, or a vertical id the
batch does not run) are never loaded by `batch(vertical)`, so the rule above
cannot reach them: in November 2026, about 31,000 such products, most of them
excluded, still showed an old Impact Score on their page, in the global search
and in the comparator (GOU-2133). After the last vertical, `BatchService.batch()`
runs `clearScoresOutsideVerticals()`:

- it targets the products holding `scores` or `impactScoreMeta` whose `vertical`
  is not a batched vertical (`ProductRepository.countScoredOutsideVerticals`);
- `score-cleanup.enabled` is `false` in the code and `true` in the API
  `application.yml` since GOU-2134; when it is `false`, the batch only logs
  `Score cleanup outside verticals : disabled, N products would be cleared`;
- when enabled, it clears, by partial bulk updates of `score-cleanup.bulk-size`
  products (default 500), at most `score-cleanup.max-products` products per run
  (default 100,000): `scores` and `ranking` become empty objects and
  `impactScoreMeta` is removed, the same result as above for an excluded product.
  The script leaves a product that joined a batched vertical since it was read.
  It logs `Score cleanup outside verticals : X products cleared, Y failed, of N
  targeted, in S s`;
- a cleared product no longer matches, so the next run touches nothing; a
  failure is logged and never stops the batch. Both lines go to the
  `BatchService.timings` logger, which stays at INFO in beta and prod.

Check after a run (should be 0):
`{"bool":{"filter":[{"term":{"excluded":true}},{"exists":{"field":"scores.ECOSCORE.value"}}]}}`
on `products-moustik` (`_count`).

### 6. Automatic checks after each batch (GOU-1895)

`ImpactScoreBatchGuard` runs after scoring and before indexation, per vertical, and compares with the previous
accepted batch of the same vertical (the accepted snapshot is persisted as `<rootFolder>/impactscore-guard/<verticalId>.json`, written atomically and
reloaded after a restart; a missing or unreadable file means no reference, so only the absolute checks run; a blocked batch never becomes the baseline). Thresholds live under `impactScoreGuard` in
`application.yml` (`ApiProperties`), with `defaults` and per-vertical overrides in `verticals.<id>`.

| Rule | Severity | Condition | Property (default) |
|------|----------|-----------|--------------------|
| `BOUNDS` | blocking | ImpactScore outside [0, 20] | fixed |
| `RELATIV` | blocking | `relativ` != `value / 4` | fixed |
| `COMPOSITE` | blocking | `aggregates` not empty (cannot happen since lot 0) | fixed |
| `SPREAD` | blocking | p95 - p5 under the floor (compressed scale, defect B1), if at least `minProductsForDistribution` rated | `minSpread` (1.0 point) |
| `MEDIAN_SHIFT` | warning | median moves by more than X points | `maxMedianShift` (2.0) |
| `COVERAGE_SHIFT` | warning | mean real-weight coverage (`1 - imputed share`, V1 and V2) moves by more than Y | `maxCoverageShift` (0.10) |
| `RATED_DROP` / `SCORED_DROP` | warning | rated or scored count drops by more than Z | `maxCountDrop` (0.20) |
| `EPREL_DROP` | warning | EPREL-matched count drops by more than Z | `maxEprelDrop` (0.20) |
| `IMPLAUSIBLE_VALUE` | warning | a rated product holds a real criterion score whose raw value is outside its plausible range (GOU-4773) | `v2.criteriaChecks.<criterion>.min` / `max` |
| `OFFICIAL_OVERRIDDEN` | warning | a criterion expected from EPREL or a registry was scored from another source while the product holds an official value for it (GOU-4773) | `v2.criteriaChecks.<criterion>.officialSource` |

Starting values are conservative and to be tuned per vertical from the GOU-1876 distributions;
`impactScoreGuard.enabled=false` switches the checks off.

**Criterion checks (GOU-4773).** `v2.criteriaChecks` of `verticals/impactscores/<vertical>.yml` declares, per
weighted criterion, a plausible range of its raw value (`min`, `max`, in the unit of the criterion, either may be
absent) and `officialSource: true` when the criterion is expected from EPREL or a reference dataset
(`REGISTRY:<id>`). The block is passive: neither the aggregation nor the scoring reads it, and
`methodologyRevision` does not hash it, so a check changes no score; unlike `parsers.bounds`, a value outside the
range is still indexed and scored. A value that cannot be true is therefore dropped by a `parsers.bounds` of the
vertical, as wide as the check; when the value is true, both ranges are widened (GOU-5385). The guard reads the rated
products only (non-virtual ImpactScore) and their real criterion scores (`absolute.value`, the raw value). The
official source check reads the provenance of the attribute the score was read from (the criterion itself, the source
of its value table, or, for a derived criterion, the attribute named by the `source` metadata among its
`scoreSources`): `provenance.sourceClass`, else the datasources holding the retained value, classed by
`SourceClassResolver`. It reports the product when that value is not official while an official source gave a value,
on that attribute or, for a first-available derived criterion (`FIRST_AVAILABLE`), on another of its `scoreSources` (a
merchant durability index over the official repairability index, GOU-4614). The sources of another derivation are
inputs, not other values of the criterion: an electric oven scored on an Icecat kWh beside an EPREL volume and energy
type is not reported. An attribute whose provenance cannot be read is never reported. One violation per criterion and
rule, with the product count and at most 5 GTINs (`IMPLAUSIBLE_VALUE` gives each value, `OFFICIAL_OVERRIDDEN` the
attribute read and its source class over the official one, e.g. `DURABILITY_INDEX=MERCHANT over
REPAIRABILITY_INDEX=REGISTRY:fr-indice-reparabilite`).

tv and washing-machine do not set `officialSource` on `REPAIRABILITY_OR_DURABILITY_INDEX` (GOU-5385): the durability
index replaced the repairability index for these products, so a merchant durability index read before the registry
repairability index is the order kept by GOU-4614, not an anomaly. The `OFFICIAL_OVERRIDDEN` and `IMPLAUSIBLE_VALUE`
warnings hold as long as the data does, unlike the trend warnings that compare two batches, so `impactScoreGuard` may
stay `WARN` on a vertical: read its details, not its status. Invalid checks (criterion not weighted, nothing checked,
`min` above `max`) are reported by `ImpactScoreMethodology.validate` and `VerticalYamlValidationTest`, and logged as
`WARN` at start-up, never blocking.

Alert: one structured `ERROR` log line per violation (`impactscore_guard vertical=... severity=... rule=... message=...
action=indexation_blocked|none`), Micrometer gauge `impactscore.guard.violations{vertical,severity}`, and the
`impactScoreGuard` health component (`/actuator/health/impactScoreGuard`, status `ALERT` when blocking, `WARN`
otherwise, never `DOWN`, so the aggregate health and the probes are unchanged). A failure of the guard itself is
logged and does not block the indexation.

### 7. EPREL match metrics and update cycle (GOU-1893)

**Metrics.** After scoring, `EprelMatchMetrics` measures each vertical on the products with a brand, a model and at
least one offer: how many carry EPREL data, split into matched by GTIN (EPREL GTIN = product GTIN) and matched by
brand and model, the rate, and its variation since the previous batch of the same vertical (kept in memory: the first
batch after a restart has no variation). One log line per vertical:
`eprel_match vertical=... eligible=... matched=... byGtin=... byModel=... rate=...% variationPts=...`, and gauges
`eprel.match.{eligible,matched,matched.gtin,matched.model,rate.bp,rate.variation.bp}{vertical}` on
`/actuator/metrics` (rates in basis points, 1 % = 100). The logger is kept at INFO in `application.yml` despite the
`warn` of `org.open4goods` on beta and prod, and its lines are also appended to `eprel-match.log` next to the other
api logs (`EprelMatchLogFile`, GOU-3418), so they can be read without the actuator.

**Withdrawn entries.** At the end of a group refresh that succeeded (download, parse and indexing without error),
`EprelCatalogueService` flags `withdrawn=true` and `withdrawnAt` on the documents of that group absent from the new
catalogue. They are flagged, not deleted, so the withdrawal is dated and reversible (indexing the entry again clears
the flag). A failed group, or an empty catalogue, marks nothing. `EprelSearchService` ignores withdrawn documents:
at the next EPREL completion of a product (throttled by `api.eprelRefreshDays`) its `eprelDatas` and
`externalIds.eprel` are cleared.

**Completion throttle (GOU-2099, GOU-3421).** A product associated with an EPREL record is searched again every
`api.eprelRefreshDays` (2 days, the period of the EPREL index): from 1 day on its own day, given by its GTIN
(`(batch day in Europe/Paris + floorMod(Long.hashCode(id), N)) % N == 0`), after 2 days in any case, so the matched
products are spread over the batches instead of being all searched again every other day. A product left without
association is searched again after `api.eprelMissRefreshDays` (7 days), or at the next batch when its GTIN, its model candidates or the EPREL groups of
its vertical changed (signature `datasourceCodes."eprel.searchSignature"`). An unsuccessful search runs every model
strategy on every candidate; most smartphones and ovens have no EPREL record, and searching them again every day made
the batch last about 12 hours. Excluded products follow the same rule: `missing_eprel` depends on that search.
Every threshold is lowered by `api.eprelRefreshMarginHours` (2 hours): a product searched at 13:05 is 23 h 55 old at
the next 13:00 batch, and without the margin it waited one more day (the 1-day refresh happened every other day).

**Cycle.** EPREL refresh at 03:00 every odd day (`eprel.refresh-cron`, `0 0 3 */2 * *`), batch at 13:00 every day
(`BatchService`). A new or changed EPREL entry is in the index from 03:00 and reaches the score at the 13:00 batch of
the same day if the product is completed in this batch; the maximum delay is the refresh period plus the completion
throttle: 2 days for the EPREL index plus `api.eprelRefreshDays` for an associated product, or
`api.eprelMissRefreshDays` for a product without association whose identifiers did not change.

## Source Code pointers

- **Base Logic**: `api/src/main/java/org/.../AbstractScoreAggregationService.java`
  - Handles `relativize` logic (Sigma calculation).
  - Manages `Cardinality` statistics.
- **Aggregation Logic**: `api/src/main/java/org/.../EcoScoreAggregationService.java`

  - Implements `generateEcoScore`.
  - Performs the weighted sum.
  - Skips re-relativization of the final EcoScore.

- **Configuration**:
  - `StandardiserService.DEFAULT_MAX_RATING` (Default: 5.0).
  - Vertical YAML files (define weights). See [Verticals Configuration](VerticalsConfiguration.md) for details on file structure (`verticals/*.yml` and `verticals/impactscores/*.yml`).
  - `impactScoreConfig.minDistinctValuesForSigma` (minimum distinct values required to keep sigma scoring).

## Potential Improvements / Methodology Notes

1. **Dependency Order**: This computation assumes sub-scores are available and can be relativized. The `EcoScoreAggregationService` runs these logic steps generally in the `onProduct` (summation) and `done` (relativization) phases.
