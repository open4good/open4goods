# ImpactScore V3 design

Status: configuration contract only (GOU-5820). No vertical is in version 3, no
shipped file has a `v3` block, and `methodologyVersion: 3` is refused at load
time until the scoring reads it. Version 2 is unchanged:
[v2-design.md](v2-design.md).

Version 3 keeps version 2 and changes two things: the scales are frozen, so the
note of a product no longer depends on the other products of the batch, and a
criterion whose value is unknown counts at a published low value instead of
leaving the sum.

## 1. The `v3` block

`verticals/impactscores/<vertical>.yml`, next to the `v2` block. It holds what
version 3 changes, nothing else:

| Key | Content |
|---|---|
| `criteriasPonderation` | V3 matrix, same rules as `v2` (sums to 1, `asScore` attributes, no `DATA_QUALITY`) |
| `brandCriteriasPonderation` | brand criteria, same rules as `v2`: out of the coverage, never at the low value |
| `criteriaScoring` | how the bounds of a criterion are chosen when the scale file is generated; the batch never reads it |
| `criteriaValueTables` | value tables of the criteria of the V3 matrix |
| `notApplicable` | criteria that do not apply to some products (section 3) |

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

## 2. The scale file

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
- `lowValue` is a relative note, on the scale of the attribute (0 to 5, 5 is the
  best): the direction of the criterion is already applied.
- `lowValueRule` names the rule the file was generated with. `P25`, the default,
  is the first quartile of the known relative notes of the rated products.
  `WORST_QUARTER_MEAN` is the mean of their lowest quarter. `P25_ELSE_MEAN` is
  `P25`, or the mean of the lowest quarter when `P25` equals the best known note.

**Loading.** The file is read only for a vertical whose effective version is 3:
with version 3 off, the startup depends on no scale file. The service does not
start when the file is missing or unreadable, belongs to another vertical, has no
`lowValueRule`, or does not give finite bounds (`min` below `max`) and a low
value for every criterion weighted above 0. The brand criteria have no frozen
scale: their source gives one.

**Provisional scale.** `provisional: true` marks a scale that does not come from
a production export. A vertical in version 3 refuses it; only the simulation and
the tests accept it, and no property does. The key must be present.

## 3. "Not applicable" is not "unknown"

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

## 4. Two revisions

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
  criteria. `null` before version 3. Not stored on the products.

**A new scale reaches the scores at the next batch.** Alone, it does not change the
`methodologyRevision`: until that batch, every score still comes from the former
scale and is shown as current. The batch then scores the products with offers and
the rated products without offers (`v2-design.md`, 2.5). Without any product with
offers in the vertical, the latter keep the score of the former scale.
