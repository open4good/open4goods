# EPREL matching regression set (GOU-3278 to GOU-3282)

Frozen data of `EprelMatchingRegressionTest`: the 70 model matches controlled by hand in the annex
`analyse-echantillons` of GOU-3271 (the first 10 model matches of each vertical: smartphones, oven, washing-machine,
tv, dishwasher, refrigerator, air-conditioner). Verdicts: 63 correct, 4 wrong, 3 doubtful.

## `cases.json`, one case per line

| Field | Content |
|---|---|
| `vertical`, `pick` | vertical and pick number of the annex |
| `verdict`, `note` | control of the annex (`correct`, `faux`, `douteux`) and its comment |
| `observed` | EPREL number attached in `products-moustik` on 30/11/2026 |
| `expected` | number expected with the switches of `application.yml` (`null`: rejected) |
| `pendingLever` | lever of the GOU-3271 analysis expected to fix a wrong match; until then the case keeps `observed` |
| `revisedBy` | issue and reason when a match gets a more exact record (`expected` differs from `observed`): the Mitsubishi dual split (GOU-3279), the French Sharp record (GOU-3282), the Valberg model named by its title (GOU-4943) |
| `product` | catalogue input: GTIN, brand, model, alternate models, MPN, SKU, offer titles |
| `searchTier`, `candidates` | search strategy and EPREL numbers it returned |

## Extraction (01/12/2026, read-only access)

- **Product**: `products-moustik` on 01/12/2026. `promoteModel` had already replaced the MODEL of 69 products by the
  EPREL model and moved the catalogue model to `akaModels`. The catalogue model is restored from `akaModels`: the
  longest alternate model equal to, contained in or containing the EPREL model in compact form (36 cases), else
  the current MODEL. Three exceptions reproduce the production match: Blackview (smartphones #3) and Samsung
  (smartphones #4) keep their current MODEL; Valberg (dishwasher #8) drops `WAD929C` from `akaModels`, since that
  reference names the record 2411709 only and the production match was made on `14S44`.
- **Candidates**: the model candidates of the search come from `EprelCompletionService` itself (sanitised, in
  search order). The exact strategy was replayed on `eprel-products` for every candidate that looks like a
  reference (marketplace SKUs, UUIDs and seller identifiers left out). The other strategies (space-insensitive,
  prefix, best match, contains) were replayed on a pool of records gathered by prefix queries on the stems of the
  product and EPREL models, since the read-only access offers no regexp or wildcard query.
- **Records**: `eprel-records.json` holds the pool (170 records of the vertical groups), reduced to the fields read
  by the matching. The frozen search service answers the prefix (sibling) and model core (version) lookups from it.

`frozenDataReproduceTheProductionMatchWithEverySwitchOff` checks that the frozen data give the production number of
all 70 cases with every switch off.

## `brand-equivalence-cases.json` (GOU-3280)

18 D1 cases of the annex (record found, brand rejected), same fields, `verdict` = `D1`, `observed` = `null` (rejected
in production). Extracted on 01/12/2026 from `products-moustik` (MODEL, alternate models, MPN; offer titles and
SKUs reduced to a few entries) and `eprel-products` (records added to `eprel-records.json`). Candidates: the
records the strategy named in the annex returns (exact term, compact regexp, prefix, contains).

GOU-3422 adds 3 `wine-cooler` cases (picks 1 to 3, numbered in this file, not in the annex), one per brand group
proven on 02/12/2026 in `products-moustik` and `eprel-products`: Linarie / LeCepage, Koenig / Les Petits Champs,
Climadiff / Avintage.

GOU-3639 revises 2 of these cases: ELECTROLUX `L6TB62K` (washing-machine #12, AEG `L6TB62K 913123504`, 225595) and
`FFB33607ZW` (dishwasher #2, AEG `FFB33607ZW 911514194`, 1507332) equal the AEG record once its PNC is removed.

GOU-4229 adds the records of the Haier outdoor unit `1U25S2SM1FA` registered alone (60698 Haier, 15414 without
supplier), read in `eprel-products` bêta (connector) on 14/12/2026: the conflicting code guard reads them for the
learned model `AS25S2SF1FA-BH / 1U25S2SM1FA` of air-conditioner #1.
