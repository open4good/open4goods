# ImpactScore V3 design

Status: scored, not active (GOU-5820). No vertical is in version 3. The shipped
`v3` blocks are dormant and the shipped scales are provisional, so
`methodologyVersion: 3` is refused at load time. Version 2 is unchanged:
[v2-design.md](v2-design.md). Decisions, in French:
[decisions.md](decisions.md).

Version 3 keeps version 2 and changes two things: the scales are frozen, so the
note of a product no longer depends on the other products of the batch, and a
criterion whose value is unknown counts at a published low value instead of
leaving the sum.

## 1. The score

`score = 4 x sum(w x v) / sum(w)`, from 0 to 20, over the criteria that apply to
the product, where `w` is the weight of the criterion and `v` its note from 0 to 5:

- **known value**: its position between the frozen `min` and `max`, clamped, 5 for
  the best bound;
- **unknown value**: the published low value of the criterion. An unreadable value
  is unknown, whatever the `missingValuePolicy` of the attribute. No score is
  stored on the product for it;
- **not applicable** (section 4): out of the sum and of the weights, even when the
  product holds a value;
- **brand criterion**: its own score when the brand has one, otherwise out of the
  sum, as in version 2. Never the low value.

"Not rated" keeps the rule and the thresholds of version 2, on known values only: a
low value never helps a product over a threshold. No place is reserved. A product
added to or removed from the category changes no other score; it still changes the
ranks.

## 2. The `v3` block

`verticals/impactscores/<vertical>.yml`, next to the `v2` block. It holds what
version 3 changes, nothing else:

| Key | Content |
|---|---|
| `criteriasPonderation` | V3 matrix, same rules as `v2` (sums to 1, `asScore` attributes, no `DATA_QUALITY`) |
| `brandCriteriasPonderation` | brand criteria, same rules as `v2`: out of the coverage, never at the low value |
| `criteriaScoring` | how the bounds of a criterion are chosen when the scale file is generated; the batch never reads it |
| `criteriaValueTables` | value tables of the criteria of the V3 matrix |
| `notApplicable` | criteria that do not apply to some products (section 4) |
| `criteriaRationales` | why each criterion has its weight: `sentence` by language and `sources` (`title`, `url`, optional `quote` and `celex`), the keys of the evidence of a weights proposal ([generation](../ai_impact_score_generation.md)). Optional, shown by the API only, part of neither revision. In version 3, a weighted criterion without sentence in French gives a warning at startup, never a refusal |

Everything else stays read in the `v2` block, which version 3 requires:
`minRealWeightCoverage`, `minRealCriteriaCount`, `eprelRequired`,
`positionLabels`, `minRatedForPositionLabel`, `excludedEprelCategories`,
`excludedModels`, `criteriaChecks` (those of the criteria of the V3 matrix).
`reservedPlaces` and `v2.criteriaScoring` do not apply in version 3. The check of
a criterion of the V3 matrix only is written in `v2.criteriaChecks` too: each
version reads the checks of the criteria of its own matrix.

**Value tables, criterion by criterion.** Version 3 takes the table of the `v3`
block, else the one of the `v2` block, for the criteria of its matrix only. A
criterion rated from version 3 on has its table in the `v3` block: in the `v2`
block it would be refused (criterion without V2 weight) and would change the V2
revision.

**Bounds that can be published as they are.** Version 3 refuses a weighted criterion
whose attribute has a `scoring.transform` or a `scoring.scale` other than 0 to 5.

**An invalid block that is not active** only gives a warning at startup: a wrong
sum, a missing criterion, an empty rule. The limit is a value of the wrong type
(a list where a map is expected, a text where a number is): the whole file is
then ignored, `v2` block included, and the vertical falls back to version 1
without weights. This holds for every block of the file, not only for `v3`. The
startup only logs an error; `VerticalYamlValidationTest` refuses such a file in
CI.

**In the code**, a rule version 3 keeps asks
`ImpactScoreConfig.isAtLeastV2()`, never an equality with 2: a missed equality
would send version 3 to the V1 path, which gives the mean of the batch to an
unknown criterion.

## 3. The scale file

`verticals/impactscores/scales/<vertical>.v3.yml`, one per vertical, generated
from an export of the rated products and committed. Never edited by hand.

```yaml
vertical: air-conditioner
provisional: false
source: what the values come from
exportDate: yyyy-MM-dd
lowValueRule: P25          # P25, WORST_QUARTER_MEAN or P25_ELSE_MEAN
ratedCount: 0              # rated products the low values are taken from
criteria:
  WEIGHT: {min: 0.0, max: 0.0, lowValue: 0.0, knownCount: 0}
```

- `min` and `max` are in the unit of the criterion. A value outside counts as the
  nearest bound.
- `lowValue` is a note from 0 to 5, 5 is the best: the direction of the criterion is
  already applied.
- `lowValueRule` names the rule the file was generated with. `P25`, the default,
  is the first quartile of the known relative notes of the rated products.
  `WORST_QUARTER_MEAN` is the mean of their lowest quarter. `P25_ELSE_MEAN` is
  `P25`, or the mean of the lowest quarter when `P25` equals the best known note.

**Generation.** `ImpactScoreSimulationTest#simulateV3` reads an export, one JSON
Lines file per vertical, and runs the scoring services twice: once with the
normalization `v3.criteriaScoring` chooses, else the one of the attribute, to keep
the bounds (6 decimals); once between these bounds, to take the low values (4
decimals) from the rated products. It writes the file, reads it back, validates it
and scores the products with it. The command is in the header of each file. Same
export, same bytes. It stops on a criterion without any known value, or with a
single one. Its report, `v3-criteria.csv`, marks each criterion where `P25` equals
the best known note (`p25_is_best`), with the number of known values: there, not
giving a value is worth as much as the best one.

**Loading.** The file is read only for a vertical whose effective version is 3:
with version 3 off, the startup depends on no scale file. The service does not
start when the file is missing or unreadable, belongs to another vertical, has no
`lowValueRule`, or does not give finite bounds (`min` below `max`) and a low
value for every criterion weighted above 0. The brand criteria have no frozen
scale: their source gives one.

**Provisional scale.** `provisional: true` marks a scale that does not come from
a production export. A vertical in version 3 refuses it; only the simulation and
the tests accept it, and no property does. The key must be present.

## 4. "Not applicable" is not "unknown"

An unknown value is missing where one could exist. A criterion is not applicable
when the product is of a kind that has no such value: it leaves the total of the
weights and the coverage.

```yaml
notApplicable:
  - {criterion: POWER_CONSUMPTION_TYPICAL, attribute: DUCTEDTYPE, values: [OTHER]}
```

The rule reads a raw attribute of the product (`attributes.all`, name in upper
case without accent) and compares its value ignoring case. When the attribute is
missing, the criterion is unknown. Reading a product without `attributes.all`
gives the same answer, so a projected list must not decide it.

The case above states what is measured: the hourly consumption of an air
conditioner is not declared when the EPREL register gives the type `OTHER`
(mostly split units, for which the register gives a yearly consumption).

Before version 3 the rule does nothing: such a criterion counts as unknown.

## 5. Two revisions

- **`methodologyRevision`**: version, active weights, value tables in force. Same
  definition in every version, stored on each rated product.
- **`scaleRevision`** (`ImpactScoreConfig.getScaleRevision()`): the thresholds,
  the "not applicable" rules and, for each weighted criterion, its bounds, its low
  value and the attribute settings that turn an indexed value into a note:
  - `impactBetterIs`, `scoring.transform`, `scoring.scale`;
  - `filteringType` (numeric or not) and `numericMapping`;
  - for a derived criterion, `scoreSources` in their order, the
    `scoreDerivation` method, the aspect ratio of a screen area density, and the
    `filteringType` and `numericMapping` of each source;
  - for a criterion with a value table, the `mappings` of the source attribute.

  What decides the indexed value itself (parsers, synonyms, plausible bounds,
  source order) is the data of the product, not the scale. Neither the date, the
  counts nor the name of the rule are part of the revision, nor the brand
  criteria. `null` before version 3. Stored on each rated product, in
  `scores.ECOSCORE.metadatas.scaleRevision`: between a deployment that changes the
  scale and the next batch, it tells which scale a score comes from. It is also the
  `scaleId` of the daily history ([snapshots.md](snapshots.md)).

**A new scale reaches the scores at the next batch.** Alone, it does not change the
`methodologyRevision`: until that batch, every score still comes from the former
scale and is shown as current. The batch then scores the products with offers and
the rated products without offers (`v2-design.md`, 2.5). Without any product with
offers in the vertical, the latter keep the score of the former scale, unless the
setting of section 9 lists the vertical.

## 6. Stored fields in version 3

The fields are those of version 2. Their meaning:

| Field | In version 3 |
|---|---|
| `impactScoreMeta.realCriteria`, `realCriteriaCount` | known criteria that apply to the product, without the brand criteria |
| `impactScoreMeta.totalCriteriaCount` | criteria weighted above 0 that apply to the product, without the brand criteria |
| `impactScoreMeta.realWeightCoverage` | weight of the known criteria / weight of the criteria that apply, without the brand criteria |
| `scores.<KEY>.value` | value of the criterion in its own unit; for a class, its value in `numericMapping`; for a value table, the value of the table |
| `scores.<KEY>.relativ.value` | the note from 0 to 5 that enters the sum: clamped, direction applied. For a criterion of the matrix only: the scores out of it keep their own normalization, which follows the batch |
| `scores.<KEY>` missing | the value is unknown, or the criterion does not apply although the product holds a value |
| `scores.ECOSCORE.value` | score from 0 to 20, stored without rounding |
| `scores.ECOSCORE.metadatas.scaleRevision` | revision of the scale the score was computed with; absent before version 3 |

- `min` and `max` of a criterion are in the unit of `scores.<KEY>.value`.
- The weight of a criterion, brand criteria included, is the one of
  `ImpactScoreConfig.activeCriteriasPonderation()`. When the brand has no score, its
  weight leaves the sum.

**After a batch in version 3**, `impactScoreMeta.methodologyVersion` is 3 on every
product with offers that is not excluded, rated or not. Two cases differ:

- an excluded product has no `impactScoreMeta`, no score and no rank: the batch clears
  them;
- a product without offers is scored only when it already holds a score, as in version 2
  (`v2-design.md`, 2.5): same score and same revisions as with offers, without a rank. Its
  criteria are measured on the frozen scale, even those no product with offers holds. The
  others keep the assessment of their last batch, so possibly version 2, unless the setting
  of section 9 lists the vertical: the batch then scores them too.

## 7. Explaining a stored score

`ImpactScoreBreakdown` (`model`) is the only place that adds up a score from version 2,
with the status, the note and the weight of each criterion. A criterion gives
`4 x weight x value / countedWeight` points out of 20. The batch calls `of(product,
config)` and stores its `score`. A reader calls `ofStored(product, config)`.

`ImpactScoreConfig.relative(attribute, value)` gives the note of a value on the frozen
scale, clamped and in the direction of the criterion. `value` is in the unit of
`scores.<KEY>.value`. The batch stores the result in `scores.<KEY>.relativ.value`. A
brand criterion has its own scale.

`ofStored` is empty unless its breakdown is the one of the stored score. All of this must
be true:

- version 3 is active, and `impactScoreMeta.status` is `RATED`;
- `impactScoreMeta.methodologyRevision` is `getMethodologyRevision()`: same version,
  weights and value tables. The version alone does not show that a weight changed since
  the batch;
- `scores.ECOSCORE.metadatas.scaleRevision` is `getScaleRevision()`: same bounds and low
  values;
- the sum gives back `scores.ECOSCORE.value` (gap of 1e-9 at most). The two revisions do
  not cover the attributes of the product: an EPREL completion run outside the batch can
  change whether a criterion applies, and the score only follows at the next batch;
- the known criteria are those of `impactScoreMeta.realCriteria`, in any order. The sum
  alone does not show that a known criterion was not loaded when its value is the low
  value.

The reader loads the product with `scores`, `impactScoreMeta` and `attributes.all`.
Without the attributes, "not applicable" reads as "unknown": the sum differs, and the
result is empty. An empty result means "show the score without its detail", never "not
rated".

## 8. Between the deployment and the batch

A deployment moves the configuration to version 3 at once. The scores follow at the next
batch, or later when `ImpactScoreBatchGuard` stops it. In between, "current version only"
(`v2-design.md`, 4.2) would show a whole vertical as "Not rated". So version 3 also
accepts a version 2 score:

| Stored assessment | Shown in version 3 |
|---|---|
| version 3 | as in version 2: with offers whatever the revision, without offers when the revision is the current one |
| version 2, product with offers | yes, with its rank or its "Not rated" reason, until the batch rescores it |
| version 2, product without offers | no, from the deployment until the batch rescores it: its revision is not the current one |
| version 2, product without offers, in a vertical that the setting of section 9 lists | yes, whatever its revision, without a rank, until the batch rescores it |
| version 1 or none | no |

"With offers" means on a market of the cohort (`ImpactScoreConfig.isInCohort`), the test
the batch uses to choose what it scores. Versions 1 and 2 accept only themselves.

`ImpactScoreConfig.currentMethodologyVersions(int)` lists the accepted versions.
`requiredRevisionWithoutOffers()` gives the revision asked of a product without offers,
`null` when any will do. `isCurrentMethodology`, `ProductRepository.currentImpactScoreQuery`
and `currentImpactScoreSort` read both; `ProductRepositorySitemapExportIT` compares the
three with one table.

Limits:

- the page, the search and the statistics show version 2 scores next to the weights and
  the texts of version 3. `impactScore.methodologyVersion` and `currentMethodologyVersion`
  then differ. A reader must not explain such a score with the configuration:
  `ImpactScoreBreakdown.ofStored` is empty;
- for the same reason, `impactScore.brandCriteria[].weight` of a version 2 score is the
  weight of the version 3 matrix, not the one the score was computed with.
  `effectiveWeight` is then `null`;
- a product without offers that gets one back before the end of the batch shows its version
  2 score, without a rank, until a batch rescores it; after that, its version 3 score,
  without a rank until the next batch;
- in a vertical that the setting of section 9 lists, a product without offers whose version
  2 score comes from an older matrix is hidden in version 2. It shows that score between the
  deployment and the batch;
- the statistics of a vertical and the brand scores are cached: they can show version 2
  figures for one cache period after the batch.

**Back to version 2.** Before any batch in version 3, nothing changed: every score is
still of version 2. After one, version 2 does not accept the scores of version 3:

| Product | On the return to version 2 |
|---|---|
| with offers | "Not rated" until the vertical is batched again (`POST /batch/{vertical}`) |
| without offers, rated in version 3 | the same: the batch in version 2 rescores any product that holds a score (`v2-design.md`, 2.5), as long as one product of the vertical has an offer |
| without offers, no longer rated in version 3 | "Not rated" until it gets an offer: the batch in version 3 removed its version 2 score, and no batch in version 2 scores a product without offers nor score |
| without offers, first rated by the setting of section 9 | gets its first version 2 score, if version 2 rates it |

A version 2 score lost that way comes back only from a copy of the index made before the
batch in version 3.

**Switching a vertical to version 3.** Check first, then switch, one vertical at a time.

Already deployed before the switch:

1. the tolerance above, in `front-api` and in `ui`. Without it, the whole vertical is
   "Not rated" until the batch;
2. a product page that reads the frozen scale. In version 3 the `scoring` of a criterion is
   absent; a page that then falls back on `SIGMA` explains the note by a normal
   distribution (`ProductImpactSubscoreExplanation.vue`). With the setting of section 9,
   the page must not take a rated product without a rank for the only rated product of its
   category either (`ProductImpactWhyThisScore.vue`);
3. an MCP server that reads the version of the product, `impactScore.methodologyVersion`.
   With the version and the weights of the category, it presents a version 2 score as one
   of version 3 (`ProductViewMapper`). The statistics of a category that count the current
   version alone find no rated product until the batch (`CategoryStatsService`);
4. a scale that is not `provisional` (section 3), generated again from a production export.
   The start refuses a provisional one;
5. a copy of the index: the batch removes the version 2 score of a product without offers
   that version 3 does not rate, and a return to version 2 does not give it back;
6. with the setting of section 9 only, if the open data file holds the scores of version 3:
   an export whose check also counts the products without offers, as the batch scores them
   too, and a documentation that tells the reusers that the file holds more scores than
   ranked products.

On the day, a weekday: the batch must run before the weekly open data export, on Saturday at
20:00 (`open-data-config.generation-cron`).

1. In one change, set `methodologyVersion: 3` in `impactscores/<vertical>.yml` and, if its
   products without offers nor score must be scored too (section 9), add the vertical to
   `impactscore.score-without-offers-verticals` in `api`, `front-api` and `ui`.
2. Deploy the three services together, then run `POST /batch/{vertical}` at once.
3. Check that the batch indexed the vertical: a line "not indexed" in the timings log means
   that the version 2 scores are still the ones shown. Then check on a product page that
   `impactScore.methodologyVersion` is 3.
4. Wait for one cache period before reading the statistics and the brand scores.

To go back, revert the version and the setting in one change, deploy the three services, then
run the batch at once (table above).

Without the setting of section 9, the rated pages without offers leave the sitemap at the
deployment, and come back after the batch when version 3 rates them. When many leave at once,
`ui` logs an `ERROR` and keeps the previous state of the vertical for its `lastmod`: it is
expected.

## 9. Scoring the products without offers

In every version, the batch rescores the products without offers that hold a score, when one
product of the vertical has an offer (`v2-design.md`, 2.5). With a frozen scale, the score of
a product does not depend on the others: the batch can also score those that hold none, and
do it without any product with offers. `impactscore.score-without-offers-verticals` lists the
verticals, comma-separated, whose batch does it. It is empty by default: no product and no
answer changes.

In a listed vertical, a version 2 score of a product without offers also stays shown between
the deployment and the batch (section 8).

- **Same value in `api`, `front-api` and `ui`**, profile by profile
  (`BrandCriteriaVerticalsParityTest`): `api` scores, the two others tell which stored
  scores are current.
- **Version 3 only.** A listed vertical that is not in version 3 stops the start of the
  three services. So a return to version 2 empties the list in the same change; an
  override of the version alone (`impactscore.methodology-version-overrides`) is refused.

After the cohort and the rated products without offers, the batch scores every other product of
the vertical that is not excluded (`BatchService.scoreWithoutOffers`):

| Stored field | Product without offers nor score |
|---|---|
| criteria of the matrix, `ECOSCORE`, `impactScoreMeta` | those it would have in the cohort, with the same `methodologyRevision` and `scaleRevision`. `ImpactScoreBreakdown.ofStored` explains the score |
| `ranking`, `scores.<KEY>.ranking`, `lowestScoreId`, `highestScoreId` | empty: neither rank nor number of rated products |
| count, minimum, maximum and average of a score | those of the cohort, which the product does not enter. Its score can be outside them. Without any product with offers: count 0, no minimum |
| data quality, attributes out of the matrix, other `BRAND_*` scores | not recomputed: they follow the products of a batch. The last stored ones stay |
| composites (`compositeScores`) | removed: they would sum up the former criteria |

Once it holds a score, the next batches rescore it like any rated product without offers, data
quality and composites included.

The rated products without offers get what they get without the setting. The scores and the
ranks of the products with offers, the statistics of the vertical, the daily history and the monthly snapshot do not change. The canonical page of a product with
offers can: a rated page without offers can be indexed, so it can stay the master of its
duplicates until the next batch, as in version 2, and the head of a line of variants, chosen
by clicks first (`ProductDuplicateGroups`, `VariantLines`).

The batch already loads and indexes every product of the vertical: it reads and writes no
more documents. Those it scores get larger by their criteria and their score.

What a reader must expect:

- a rated page without `position` nor `ratedCount` (`impactScore`): never "first of 0";
- more rated pages than before: a product that never had an offer during a batch gets its
  first score, and a rated page can be indexed without an offer;
- `scores.ECOSCORE` without a rank is not the sign of an old score any more: read
  `impactScoreMeta`.

## 10. One score per model

Several GTINs can be the same product (ADR 0027). In the verticals of
`impactscore.score-by-model-verticals`, comma-separated, the pages proven to be one model share
one value per criterion, one score and one position. The list is empty by default: no score
changes.

- **Its own list**, whatever `same-product.enabled-verticals` (the joined view) and
  `impactscore.score-without-offers-verticals` (section 9). Read by `api` alone.
- **Version 3 only.** In version 2 a listed vertical is scored page by page, so a return to
  version 2 does not need the list to change.
- **The start stops** on an unknown vertical, on one the proof does not judge (`laptop`) or
  that has variants (`smartphones`), and on one with a `notApplicable` rule (`air-conditioner`).
  That rule is read on each page, by the batch and by the readers: if only one page of a model
  matched it, two pages of one model would count different criteria.

**Who shares.** The pages that are not excluded and whose `modelGroup` is `SAME_PRODUCT` and
`CERTAIN`. An uncertain page is scored alone. A page without offers gives its values like the
others; an excluded page gives nothing.

**Two colours are one model** (GOU-5976). A page that the proof separates by its colour alone
(`CONTRADICTED`, first evidence against another page named `COLOR`, ADR 0027, section 1) joins the
model of the page it was compared with, even when that one is alone in its colour. Several pages
in other colours join it the same way.

- Nothing else changes: `modelGroup`, the joined offers, the lists and the "close model" block
  still show one article per colour.
- A page stays apart when something else separates it too (volume, label value, lot), when the
  corrections table says `SEPARATE`, when its title does not prove the model (`UNPROVEN`), or when
  it is excluded.
- Two pages in other colours are compared with the same page, not with each other. Beta,
  01/01/2027: 163 pages differ by their colour alone, from 78 pages. The litres, kilograms and
  centimetres of their titles show one gap between such pages: an oven at 70 and 71 L, against 70 L.

**Which value.** For each weighted criterion, among the pages that have a value in
`attributes.indexed`, read as the scoring reads it:

1. the best source, in the order of the `sources` of the matrix; a value read from a title or
   derived comes last;
2. at equal source, the value most pages give;
3. then the one with the most sources;
4. then the least favourable to the product.

Examples: a warranty of 1 year from EPREL wins over 2 years from a merchant. Two merchants that
give 40 and 44 dB on one page each: 44. The warranty is shared although the matrix declares it
`scope: VARIANT`, which only keeps it out of the joined view. Between pages, an Icecat warranty
follows the matrix too, before a merchant's; on a single page it only fills a missing one.

- A criterion is unknown, hence at the low value, only when no page of the model knows it. The
  coverage and the "not rated" thresholds are those of the model.
- A criterion computed from several attributes is read whole on one page. When no page holds all
  of them, it is unknown. When it has several possible attributes, their order in the
  configuration (`scoreSources`) comes before the order of the sources.
- The brand criterion takes the most frequent value of the pages, then the lowest.
- The attributes do not change. The scores out of the matrix stay those of each page.

**Positions.** One page per model enters the count, the statistics and the ranks: the head of
the group, or the lowest GTIN when the head has no offer. Each colour has its own head: the lowest
GTIN of the heads counts. The other pages with offers get the
same position. A page without offers has no position, and is rated only in the two cases of
section 9. When its model does not rate it either, the batch gives it back what it has alone,
with nothing of its twins: no later batch may score it again.

**Order of the batch.** The proof elects the page it judges first with the score each page has
alone. So the batch scores page by page, proves the models, scores again with them, then runs
its checks, snapshot and history on the second scores, and last joins the offers and the
attributes of the twins. `modelGroup` is the same as without the setting, with one
exception. Between pages without offers the score breaks the ties, and a page can hold one thanks
to its model alone: the head, the canonical page and, in an ambiguous group, the joined pages can
differ. When the proof or the second scoring fails, nothing
is indexed.

`batch-timings.log` gives the number of models and of ambiguous groups, `scored again with one
value per model`: in an ambiguous group (8 kg, 9 kg and a page without capacity), the page judged
first decides which one the third page joins, and so whose values it takes.

**Origin of a value.** `scores.<KEY>.metadatas` of a page whose value comes from another one has
`twinGtin`, the GTIN of that page, and `twinSource`, the datasources it was kept from, when they
are known. Both are absent when the page itself gives the value from the best source. A page that
holds the same value from a lesser source has them. `metadatas` is not indexed: the mapping does
not change, and `front-api` returns it as it is.

**Scale.** A frozen scale counts each model once, with the same code as the batch
(`ImpactScoreModels`). Before a vertical is listed, generate its scale again with
`-Dimpactscore.simulation.score-by-model=<verticals>`, on an export that holds the pages without
offers and the `modelGroup` of each page.

**Daily history.** In the CSV file, `position` and `ratedCount` count models, as on the page, and
`modelGroup` names the model of each line, so the index counts the models placed behind
([snapshots.md](snapshots.md)). The counts of `scale.json`, of the monthly snapshot and of the
batch checks still count pages.

A page that leaves its model gets its own score back at the next batch. When `modelGroup` changes
between two days, the cause of the change is `UNKNOWN`, never "the data of the product was
corrected": the page entered a model, left it, or the setting was emptied (GOU-5976). The cause of
the other pages of the model stays `PRODUCT_DATA` when a page joins them without becoming their
lowest GTIN: their `modelGroup` is the same.
