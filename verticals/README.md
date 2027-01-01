# open4goods-verticals

This module defines **product verticals** and their eco-score rules through YAML files. Vertical definitions describe how products are grouped and scored.

## Directory layout

```
verticals/
├─ src/main/resources/verticals  # YAML vertical definitions
├─ src/test/java                 # tests for vertical parsing
```

## Build and test

From the repository root build only this module:

```bash
mvn -pl verticals -am clean install
```

Run tests:

```bash
mvn test
```

## Vertical of a product from its merchant categories

`VerticalsConfigService.getVerticalForCategories(categoriesByDatasources, eprelGroup)` gives the vertical
of a product from its `categoriesByDatasources`: one category per datasource (the last one received),
upper-cased and without accents (`IdHelper.getCategoryName`). `TaxonomyRealTimeAggregationService` calls it
on every aggregation, then sets the `nature` of a product left without vertical (GOU-2233). A category
matches a vertical when it is listed in its `matchingCategories`, under its datasource first, then under
`all`. The flag `categoryVoteEnabled` of `_default.yml` chooses between two rules.

### Historical rule (`categoryVoteEnabled: false`)

1. The first category of the map that matches a vertical gives it.
2. One category of any datasource containing one of the vertical's `excludingTokensFromCategoriesMatching`
   removes it, unless the product EPREL group is one of the vertical's `eprelGroupNames` (GOU-1700).

One misfiled merchant row decides in both directions: a PC case filed as a phone by one marketplace is a
smartphone, a real TV with one "PIECES DETACHEES" row loses its vertical. When categories match two
verticals, the result depends on the iteration order of the map.

### Vote between datasources (`categoryVoteEnabled: true`, the default since GOU-2317)

Merged disabled (GOU-2256), switched on by GOU-2317 after the before/after measure
([replay](#beforeafter-replay-gou-2317)). CTO decisions on GOU-2317: one vote per datasource name, another
vertical votes against, EPREL step 2 kept, a tie loses, moved to "tie = historical rule" if the measure showed
more real products lost than false positives removed. It did, through ties between verticals (population (c)):
step 4 below. Each datasource votes once on each candidate vertical V, a vertical matched by at least one
category of the product:

| Category of the datasource | Vote on V |
|---|---|
| contains one of V's `excludingTokensFromCategoriesMatching`, or a `sparePartCategoryMarkers` or `accessoryCategoryMarkers` marker of `_default.yml` (substrings) | against |
| matches V (and carries none of these markers) | for |
| matches another vertical | against |
| matches no vertical, or is blank | abstains |

Decision:

1. A candidate whose `eprelGroupNames` contain the product EPREL group wins, whatever the votes (GOU-1700).
   EPREL still never assigns a vertical that no category matches.
2. When the EPREL group belongs to a vertical that no category matches, no vertical: the categories
   contradict EPREL, and the aggregation keeps an EPREL-confirmed current vertical instead of moving the
   product to the vertical of the categories.
3. Otherwise V wins when it has strictly more votes for than against. At most one vertical can win: a
   datasource voting for W votes against V, so both winning would need
   `for(V) > against(V) >= for(W) > against(W) >= for(V)`.
4. When no vertical wins, a tie goes to the historical rule (GOU-2317): V wins when its votes for equal its
   votes against, none of these votes against comes from a marker or an excluding token, and the historical
   rule gives V. A tie with one marked vote against V loses.

Only step 4 depends on the order of the map, through the historical rule. The aggregation keeps its EPREL
fallback: a product whose EPREL group confirms its current vertical keeps it when the vote gives nothing.

"EPREL confirms a vertical" means, everywhere above: the product EPREL group is one of the vertical
`eprelGroupNames`, and its EPREL `applianceType` (`categorySpecificAttributes`) is not one of the vertical
`eprelExcludedApplianceTypes` (ignoring case; a product without type is confirmed by its group alone). `freezer`
shares `refrigeratingappliances2019` with `refrigerator` and excludes `COMBI`: a refrigerator-freezer filed as a
freezer by one merchant goes to `refrigerator` when a category matches it, and gets no vertical otherwise (GOU-3538).
`refrigerator` likewise excludes `WINE_STORAGE` (GOU-3690): a wine cooler confirmed by both verticals stayed in
`refrigerator`, the first candidate by id (55 products with offers on 05/12/2026); it now goes to `wine-cooler` when
a wine cooler category matches it, and gets no vertical otherwise (4 drink mini-fridges registered as wine storage
appliances on 05/12/2026). Replayed by `RefrigeratorWineCoolerSplitTest` on the 63 products.

A vertical can also require an EPREL compartment, with `eprelConfirmingCompartmentTypes`: EPREL confirms it only
when one of the `compartments[].compartmentType` of the product is in that list (ignoring case);
`wineStorageAppliance: true` counts as `WINE_STORAGE`, since such an appliance only has wine storage compartments
(regulation (EU) 2019/2016). A product without compartment data is confirmed by its group alone. Without the
compartment, the group only *admits* the vertical: step 1 does not keep it, step 2 does not drop it, the excluding
tokens and the title rule apply, and the votes decide; the aggregation fallback does not keep it either.
`wine-cooler` requires `WINE_STORAGE` (GOU-3569). Measure of 04/12/2026 on `products-moustik`: 29 of the 476 visible
wine coolers have no wine storage compartment (28 `PANTRY`, 1 `FRESH_FOOD`). Requiring the compartment outright, so
that EPREL rejects the product, would have removed the 27 glass-door wine coolers among them (CUVEE, xxSILENCE,
CAVSxx, PRIMO...); admitting them leaves their categories and titles in charge, and only the cool box MESTIC MCC-25
(`GLACIERE` category and titles) and the cigar humidor CIG260 (`CIGARE`) leave. Replayed by
`WineCoolerEprelCompartmentTest` on the 29 products.

`freezer` requires `FOUR_STAR`, `THREE_STAR` or `VARIABLE_TEMP` (GOU-5274). It comes before `refrigerator` by id, so a
one-door refrigerator filed once as a freezer became a freezer as soon as its EPREL record was found. It now goes to
`refrigerator`, which EPREL confirms, when a category matches it; otherwise the votes decide. `VARIABLE_TEMP` stays in
the list: these products are sold as freezers (convertible chest and upright models). Measure of 26/12/2026 on every
product stored in `freezer`: 7 of the 626 with compartment data in production, and 7 of 716 in beta, have none of the
three compartments. 5 and 4 of them go to `refrigerator`; the others stay through their categories (two cool boxes,
and in beta a mini freezer matched to the EPREL record of a wine cabinet). Replayed by `FreezerEprelCompartmentTest`.

The vote reuses the markers of the nature (GOU-2233) without a second list, but not its
`natureNeutralCategoryFragments`: for the nature, a PC component is not a spare part, whereas for the vote
`INFORMATIQUE > COMPOSANT - PIECE DETACHEE > ...` is what says the product is not a phone or a fridge.

PC component markers (GOU-2317): `BOITIER PC`, `COMPOSANT PC`, `COMPOSANTS PC` and `INFORMATIQUE | COMPOSANTS |`
are in `sparePartCategoryMarkers` for the vote, and in `natureNeutralCategoryFragments`, written identically, so
that the nature removes them before it searches the markers: the nature does not change (`PcComponentMarkersTest`
compares it with and without them on every real category, every `matchingCategories` entry and each marker next to
every other marker and fragment). There is no generic `COMPOSANT` token. The historical rule does not read these
lists.

The price aggregation reads the same markers on the category of each offer of a product of a vertical
(`VerticalConfig#offerCategoryNature`, GOU-4682): an offer whose own category carries one is dropped (rule in
`api/AGENTS.md`). It removes the `natureNeutralCategoryFragments`, then the `offerNeutralCategoryFragments`
(`& ACCESSOIRES`), which the nature does not read. Measure in production on 2026-12-20 (connector), with
`BATTERIES NEUVES` added: 33 of the 13,255 smartphones with offers carry a marked category, all of them accessory
or spare part rows (Fnac "ACCESSOIRE TELEPHONIE", Darty "ACCESSOIRE POUR TELEPHONE MOBILE", Cdiscount
"ACCESSOIRE TELEPHONE > ...", the Certideal battery); without `& ACCESSOIRES`, 130 real smartphones of JPG would lose
an offer.

`priceOutliers` (`_default.yml`, GOU-4683) sets the thresholds of the aberrant offers that the price aggregation drops
from a product of a vertical: `facadePrices` (exact values, `9999`), `highRatio` (3) and `highMinOtherOffers` (2),
`lowRatio` (0.12) and `lowMinOtherOffers` (2), each against the median of the other offers of the same condition. A
vertical overrides any of them under its own `priceOutliers` block; `highRatio: 0` or `lowRatio: 0` turns a step off.
The rule is in `api/AGENTS.md`, the production replay behind the values in the comment of `_default.yml`.

Choices made at review (GOU-2317):

- **Another vertical votes against.** The card only counts marked categories against V. Counting the votes
  for another vertical makes the winner unique. Alternative: they abstain, and a tie between verticals is
  broken by the number of votes for, then by id.
- **One vote per datasource name.** The legacy and current names of one merchant (`darty.com` and
  `Darty FR`) are two voters. Alternative: one vote per distinct category.
- **The vote moves the severity in both directions.** Compared with the historical rule:
  - *looser on excluding tokens*: one row with an excluding token (`ACCESSOIRE`, `PIECES DETACHEE`, `CABLE`,
    `MEUBLE`, `QUINCAILLERIE`...) was a veto, it is now one vote against. A phone case filed as a phone by two
    marketplaces and as `ACCESSOIRES TELEPHONE > COQUE` by a third goes from no vertical to `smartphones`; the
    same for a USB cable;
  - *stricter on nature markers that are not excluding tokens* (`PIECE DETACHEE` singular, `HOUSSE`,
    `PRODUIT(S) D'ENTRETIEN`, `PRODUIT ENTRETIEN`, the PC component markers): one such row did nothing, it is
    now one vote against, so a product with a single row for its vertical loses it on the tie. A real
    dishwasher with one dishwasher row and one `PIECE DETACHEE LAVE-VAISSELLE > PANIER` row goes from
    `dishwasher` to no vertical, which undoes the 4e.4 decision (GOU-2236) to keep the singular out of the
    excluding tokens; the same for a real TV or phone with one row for and one
    `INFORMATIQUE > COMPOSANT - PIECE DETACHEE > ...` or `BOITIER PC` row, or a fridge with one `HOUSSE` row.
    EPREL-confirmed products are not affected (step 1).

  Unchanged: the air conditioners under `ENTRETIEN DE LA MAISON > ...` (no marker, the row abstains) and the
  EPREL-confirmed fridges under `... > PORTE-SAVON`. The activation PR must rewrite
  `SparePartsCategoriesTest#singularSparePartCategoryKeepsTheVertical`, which asserts the historical result.
- **A tie with a marker against loses, a tie between verticals follows the historical rule** (GOU-2317). One
  marked row against one row for V is enough doubt: the historical rule already drops the vertical when that
  row carries an excluding token, and the false positives of the card (Lian-Li, ASRock) lose theirs this way.
  A tie between two verticals is a conflict of merchant mappings: Fnac files dishwashers under
  `PETIT MENAGER & CUISINE - LAVAGE`, a washing machine category, and air conditioners under
  `PETIT MENAGER & CUISINE - FROID`, a refrigerator one, while the long `Darty FR` categories were only mapped
  under `darty.com` (until GOU-5179). With "a tie loses", a real dishwasher with one Darty row and one Fnac row lost its
  vertical: 26 of 1,412 air conditioners and about 27 of 1,497 dishwashers of the measure. With step 4, 2 real
  products are lost on 10,412 (two air coolers with a misfiled PC component row, population (a)).
- **EPREL group of an unmatched vertical.** Step 2 keeps every EPREL-confirmed product in its vertical.
  The historical rule moves such a product to the vertical of its first matching category. Alternative:
  drop step 2 and accept that move.
- **The marker wins over the match.** The two `air-conditioner` categories of `ManoMano FR` that contain
  `QUINCAILLERIE` vote against their own vertical. They never assign it with the historical rule either.
- **PC component rows without `PIECE DETACHEE`** (`BOITIER PC ...`, `INFORMATIQUE ET BUREAU > COMPOSANT PC ...`,
  `INFORMATIQUE | COMPOSANTS | ...`) abstained with GOU-2256: the Zalman P10 PC case kept `refrigerator` from one
  row against two such rows. They vote against since GOU-2317 (PC component markers above).

Outside four populations, the vote gives the historical result:

- (a) products with a vertical and a category holding a nature marker that is not an excluding token of
  their vertical (`PIECE DETACHEE`, `HOUSSE`, `PRODUIT(S) D'ENTRETIEN`, `PRODUIT ENTRETIEN`, the PC component
  markers): they may lose it;
- (b) products without vertical and without EPREL confirmation, with a matched category and a category
  holding an excluding token: they gain the vertical when its votes for outnumber the votes against;
- (c) products whose categories match several verticals;
- (d) products whose EPREL group belongs to a vertical that no category matches, while a category matches
  another vertical: they get none (their current vertical stays when EPREL confirms it).

Tests: `CategoryVoteTest` (the eleven products of the card on their real categories, read in
`products-moustik` on 16/11/2026, the excluding tokens of the measure on real products read on 23/11/2026, and
one case per rule), `PcComponentMarkersTest` (nature and historical rule
unchanged by the PC component markers), `CategoryVoteReplayTest` (this module) and
`TaxonomyRealTimeAggregationServiceCategoryVoteTest` (`api`).

### Before/after replay (GOU-2317)

`CategoryVoteReplayTest` replays the historical rule and the vote on an export of indexed products, without
Elasticsearch or network. For each vertical it gives the products of the historical rule, those of the vote, the
products lost and gained, and the differences classified in the populations (a) to (d) above (one product may
belong to several). It also counts the differences outside the four populations, which must be 0, and the products
whose EPREL group confirms their historical vertical and that lose it, which must be 0. In CI it runs on the eleven
products of the card (`src/test/resources/category-vote/real-categories-2026-11-16.json`) and writes nothing.

The replay measures the two rules on the categories, not the stored verticals: a stored vertical may be stale
(G.Skill RAM is stored in `dishwasher` but the historical rule already gives none), and the aggregation keeps an
EPREL-confirmed current vertical when the rule gives none.

**Export format.** One JSON object, product id to its `categoriesByDatasources` and its EPREL group
(`eprelDatas.productGroup`, missing or null without EPREL). Other fields are ignored. Keep the order of
`categoriesByDatasources` as indexed: the historical rule takes the first matching category.

```json
{
  "8800263650385": {
    "categoriesByDatasources": {
      "RueDuCommerce FR": "BOITIER PC",
      "rakuten.com-csv.yml": "INFORMATIQUE | COMPOSANTS | BOITIER"
    },
    "eprelGroup": null
  }
}
```

**Producing it with the Elasticsearch read connector** (agents CTO, Dev, QA, Growth; read only):

1. One `search` per sample, on `products-moustik`, with
   `"source": ["categoriesByDatasources", "eprelDatas.productGroup"]` and `size` up to 500 (20,000 documents per
   agent per hour). `categoriesByDatasources` and `eprelDatas` are not searchable (an `enabled: false` object, an
   unmapped one): select the products on `vertical` (`term`, or `must_not` + `exists` for the products without
   vertical), on exact `datasourceCategories` values (`terms`, a keyword: no substring search) or on `ids`.
2. Paginate only with a `sort` on a field that `get_mapping` flags `agg`, then `search_after`. `id` is not one
   (`index: false`, `doc_values: false`).
3. Save the text of each answer (`{"total": ..., "hits": [{"_id": ..., "_source": {...}}], ...}`) as a JSON file,
   then merge the hits, keyed by `_id`:

   ```bash
   jq -s 'map(.hits[]) | map({key: ._id, value: {categoriesByDatasources: ._source.categoriesByDatasources,
     eprelGroup: ._source.eprelDatas.productGroup}}) | from_entries' answers/*.json > export.json
   ```

**Running the replay** (absolute paths: the test runs in `verticals/`). It writes the Markdown report to
`categoryvote.replay.output` (default `verticals/target/category-vote-replay.md`; its directory must exist) and
nothing else:

```bash
mvn --offline -pl verticals -am test -Dtest=CategoryVoteReplayTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dcategoryvote.replay.input=/abs/path/export.json -Dcategoryvote.replay.output=/abs/path/report.md
```

The report has a table by vertical, a table by change (historical vertical, voted vertical) and the list of the
differences with their populations, ready for the activation PR.

**Measure of the activation (23/11/2026, `products-moustik`).** Samples sorted on `_doc` (the first indexed
products, not a random draw): 1,500 products per vertical (all 1,412 air conditioners), and 500 products without
vertical per vertical with a `datasourceCategories` value of its `matchingCategories` (435 for dishwashers). On
both: 0 difference outside the populations, 0 EPREL-confirmed product lost.

- With vertical (10,412): 26 differences. 20 are right: 11 dishwashers filed as washing machines move to
  dishwasher, 1 dishwasher to washing-machine, 1 oven/dishwasher combo to dishwasher (EPREL `dishwashers2019`),
  1 refrigerator to air-conditioner, 3 PC components, 2 cleaning products and ASRock leave their vertical.
  2 real air coolers are lost (a misfiled PC component row), 1 dryer moves from refrigerator to washing-machine.
  The 3 others are signage displays or an interactive whiteboard (BenQ RE7503A, Samsung QM32C, LG 32SM5J) that
  the tv excluding tokens below remove from the historical rule, while the vote keeps them in `tv` (population
  (b)).
- Without vertical (3,407), population (b): 115 products gain a vertical, about 100 rightly (real phones that
  one `AUTRES ACCESSOIRES SMARTPHONE` row excluded, dishwashers, washing machines, ovens, 7 real TVs).

**Monitors and accessories of population (b)** (GOU-2317 review). Before the tokens below, 18 PC monitors,
signage displays or interactive whiteboards gained `tv` in the sample without vertical: Cdiscount
`TELEVISEUR LCD` / `TELEVISEUR LED` and Rakuten `HIFI | TELEVISION` outvoted Fnac `ACCESSOIRES POUR TELEVISEURS`.
`tv.yml` now excludes the merchant forms that name a monitor: Darty `MONITEUR SEMI PRO` and
`INFORMATIQUE / ECRAN / ECRAN PC`, GrosBill `ECRAN PC >`, `AFFICHAGE DYNAMIQUE >` and `AFFICHAGE COLLABORATIF >`,
Carrefour `> ECRAN PC`, Inmac `IT | MONITEURS | MONITEUR `, Joom and Back Market `MONITORS`. Measured on the same
two samples:

- 14 of the 18 no longer gain `tv`. 4 signage displays keep it (Philips 65BDL3117P and 43BDL3117P, LG 55EF5K-L,
  Sony FW-55BZ40H): their `tv` rows come twice, from `cdiscount.com` and `Cdiscount FR` or from `rueducommerce.fr`
  and `RueDuCommerce FR`, and no remaining row of theirs names a monitor without naming real TVs too.
- With vertical: 0 real TV lost, under the vote and under the historical rule. 6 monitors, signage displays or
  whiteboards leave `tv` under both rules, and the 3 above under the historical rule only. A Philips signage
  display of the sample without vertical leaves `tv` too. No other vertical changes.
- Rejected forms, each costing a real TV under the historical rule, where an excluding token removes the
  vertical: bare `MONITEUR` (alternate `TV & MONITEUR > TV` is a tv category, Inmac `IT | MONITEURS | TV HOTEL`),
  bare `ECRAN PC` (RueDuCommerce files Fox Spirit TVs there), Cdiscount `ECRAN ORDINATEUR` (LG 43LT340C hotel
  TV), icecat `ECRANS PLATS DE PC` (LG 28TK410V monitor TV), `AFFICHAGES DE MESSAGES` and
  `ECRAN D'AFFICHAGE DYNAMIQUE` (Samsung and Sony business TVs), Rakuten `INFORMATIQUE | ECRAN` (a Silver TV).

`smartphones` gained 51 products, 36 real phones. `smartphones.yml` excludes `BATTERIE EXTERNE` (a power bank
filed under Darty `TELEPHONE MOBILE`). Accepted residue, no safe token: a car charger, a phone bag and two cases,
and 10 GTINs shared by an old Nokia, BlackBerry or Sony phone and an iPhone spare part (`3663448...`). Rejected
forms: `CHARGEUR` (11 real phones in `products-moustik` carry a charger row: Redmi Note 15 sold "chargeur non
inclus") and `COQUE ET ETUI` (a real Xiaomi Mi 10).

### Category formats of the Darty FR and Fnac FR feeds (GOU-5179)

`Darty FR` sends one category X, Y, Z in four formats: `X / Y / Z | Y | Z` (current feed),
`X / Y / Z | X>Y>Z | Y | Z`, `X / Y / Z | X / Y / Z` and `X | X>Y>Z | Y | X`. For this datasource only,
`VerticalsConfigService.matchingKey` reduces them to `X / Y / Z`:

- **Declare the current format** (`X / Y / Z | Y | Z`) under `Darty FR`. It opens the other three at classification.
- The batch still selects the products *without vertical* by the exact strings of the YAML: the older formats already
  listed stay, so that it loads their products too.
- The same category in two verticals stops the loading, as for ManoMano. `darty.com` is another datasource, unchanged.
- **Declare the old formats that hold products** (GOU-5251). The batch does not reduce the strings it loads: a product
  filed as `X / Y / Z | X / Y / Z` (or `X | X>Y>Z | Y | X`) stays without vertical until that exact string is
  declared. Measured on 2026-12-25 (connector, products with offers, without vertical), prod and beta: the piano
  `GROS ELECTROMENAGER / CUISINIERES / PIANO DE CUISSON` (122 on beta), three `LAVE-LINGE` shelves, `IPHONE`,
  `LAVE-VAISSELLE POSE LIBRE` and four `REFRIGERATEUR` shelves, now declared. Only chains that hold products are
  added; `CLIMATISEUR MOBILE` and `GAZINIERE` stay closed. The prod sample of the `X>Y>Z` formats was capped at 400
  rows: a new chain seen later is added the same way.
- Stainless steel tables named "table de lave-vaisselle" are left out of `dishwasher` with the other `TABLE` forms
  (`dishwasher.yml`, GOU-5251); the pattern stays anchored at the start of the title.

`Fnac FR` has no reduction: the smartphone formats are listed one by one. Removing its prefixes (`430 | KITCHEN |`,
`363 | LAUNDRY & CLEANING |`...) would make its shared shelves (`... - FROID`, `... - LAVAGE`) vote refrigerator or
washing machine against real air conditioners and dishwashers.

Measure of 2026-12-25 (connector). "Without vertical" counts the products with offers under an opened category. The
replay reads the first 9,000 candidates by GTIN of each target, categories and EPREL only. The titles were read on a
random sample of the products gained or moved on the beta:

| Vertical | Without vertical, prod / beta | Gained in the replay, prod / beta | Kept with titles (beta sample) |
|---|---|---|---|
| `smartphones` | 2,223 / 4,325 | 1,202 / 2,084 | 439 of 451 |
| `oven` | 700 / 928 | 382 / 464 | 197 of 250 |
| `refrigerator` | 766 / 748 | 207 / 256 | 136 of 181 |
| `washing-machine` | 349 / 529 | 196 / 254 | 180 of 180 |
| `dishwasher` | 626 / 750 | 175 / 248 | 60 of 188 |
| `air-conditioner` | 43 / 49 | 9 / 11 | 9 of 12 |

No classified product of the replay loses its vertical; 18 (prod) and 11 (beta) move, mostly dishwashers that a
Fnac `LAVAGE` row had put in `washing-machine`. Titles leave out basic phones, professional appliances and, with the
patterns added here, stainless steel tables, dishwasher parts and pizza ovens. Accepted residue: about
a dozen unrelated or basic products of the 439 `smartphones` (sensors, a PC case, a few basic phones).

Left out: `CLIMATISEUR MOBILE` (about half fans, air coolers and accessories) and `GAZINIERE` (246 products without
vertical in production, a category that Darty never had in `oven`).

### Two category formats of the ManoMano FR feed (GOU-4935)

The feed `ManoMano FR` sent `464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | <chain> | <leaf>` and now sends `<chain>`
alone, under the same key. For this datasource only, `VerticalsConfigService.matchingKey` reduces a category to its
chain (the segment that holds ` > `), both when the YAML is loaded and when a product is classified (GOU-4945):

- **Declare the chain only.** It opens every format; a category cannot be open in one format and closed in the other.
- A category without ` > ` is compared as it is. Excluding tokens and markers still read the raw category.
- The same chain in two verticals stops the loading (`IllegalStateException`), so every test of the module fails.
- `manomano.fr`, a former feed, is another datasource: its long categories still match exactly.
- The batch selects the products *without vertical* in Elasticsearch by the exact strings of the YAML
  (`ProductRepository.getUnclassifiedProductsMatchingCategories`): it no longer loads the ones known by the long
  format only. After loosening an exclusion, count them (`terms` on `datasourceCategories`) before relying on the batch.

Replay of 2026-12-23 (production, connector) on the 13,029 products with offers under a declared category, in any
format and from any datasource: no product changes vertical. 153 ManoMano rows match differently: 53 long rows not
listed before now match (30 `tv`, 20 `refrigerator`, 2 `oven`, 1 `dishwasher`), and 100 rows of the three long `oven`
entries that had no short format (`MINI FOUR GRILL`, `MINI FOUR CHALEUR TOURNANTE`, `FOUR A PIZZA ELECTRONIQUE`) no
longer do. Removing these three entries costs no product: their excluding tokens already voted against `oven`.
None of the products that the batch stops loading gets a vertical in the replay.

The rest of this section is the history of the opening of the short format, when both formats had to be listed.

Before/after replay of 2026-12-23 (production, connector) on the 8,605 products with offers under a short category,
with titles, EPREL and Icecat:

| Vertical | Gained | Price under 7 days | Out of scope | Short format |
|---|---|---|---|---|
| `air-conditioner` | 2,673, and 1 from `refrigerator` | 528 | 0 of 30 read; about 40 USB coolers, wall heaters or tables under 200 EUR | added |
| `dishwasher` (household) | 234, and 7 from `washing-machine` | 157 | 17 of 234 (7 %), all titles read | added |
| `dishwasher` (`LAVE-VAISSELLE PROFESSIONNEL`) | 524 | 472 | nearly all 30 read: commercial machines, glass rinsers, sinks | left out, then excluded (GOU-4944) |
| `oven` | 272 | 213 | 11 of 30 read: commercial cookers and convection ovens, a wood oven | left out, then opened (GOU-4944) |
| `refrigerator` | 917 | 475 | 12 to 19 of 150 read (8 to 13 %), 4 of 30 in the first draw: commercial, cosmetic, a lamp | left out, then opened (GOU-4944) |

No product loses its vertical. `tv` gains nothing (no product under `TV AMBILIGHT`). The two
`BRICOLAGE - OUTILLAGE - QUINCAILLERIE` categories of `air-conditioner` have no short format: no product carries it,
and `QUINCAILLERIE` votes against the vertical anyway.

**Refrigerators and ovens opened after title exclusions, commercial dishwashers excluded (GOU-4944).** The title rules
of [`refrigerator` and `oven`](#products-outside-the-perimeter-of-a-vertical-gou-3285) drop what the first replay let through,
then the short format is listed. For `oven`, only the built-in categories: mini-ovens and pizza ovens stay excluded by
their tokens (GOU-3285). `dishwasher` no longer lists `... > LAVE-VAISSELLE PROFESSIONNEL` and excludes it by token: the
other merchants file the same machines as household ones, so removing the entry was not enough. Replay of the same
8,605 products:

| Vertical | Gained | Price under 7 days | Out of scope among the gained |
|---|---|---|---|
| `refrigerator` | 861 (917 without the title rule) | 435 | 7 to 11 of 138 (5 to 8 %): same draw of 150 as above, 8 left by the title rule, 4 without a usable title. Drinks display cabinets, a 12 V fridge whose title gives no voltage, a beauty fridge (one title of two), a lamp, a massage table |
| `oven` | 141 (272 without the title rule) | 86 | 8 of 140 (6 %), all titles read, 1 without a usable title: two commercial ovens, two countertop ovens, four products that are not ovens (a blanket, an iron...) |

Products with offers that leave their vertical, all titles read. Replayed: these 8,605 and the 471 products already in
one of the four verticals that the change can reach (a word of a new pattern in a title, the commercial category, or
any `air-conditioner`), read in production the same day. All but one have a price under 7 days.

| Vertical | Lost | What they are |
|---|---|---|
| `oven` | 100 | commercial ranges and ovens (Redfox, Stalgast, Bartscher, Casselin, Hendi, Gastro M...), 2 camper ovens, a 30 L mini-oven |
| `refrigerator` | 34 | boxes of 4 to 20 L, most of them thermoelectric or for make-up, USB coolers, a vehicle cool box |
| `dishwasher` | 20 | every product of the commercial category (Casselin, Bartscher, Combisteel, Maxima, Stalgast, Elettrobar), none registered in EPREL |
| `air-conditioner` | 13 | outdoor units sold alone |
| `freezer` | 1 | a commercial cabinet: its refrigerator row now ties with the freezer one |

False positives of the new patterns on the titles of 4,408 EPREL-registered refrigerators and ovens: two cool boxes would
leave without EPREL, no household appliance.

**Commercial glass washers excluded (GOU-5008).** `... > EQUIPEMENT DE LAVAGE > LAVE-VERRE PROFESSIONNEL` is an excluding
token of both `washing-machine` and `dishwasher`: Fnac files these machines under `PETIT MENAGER & CUISINE - LAVAGE`
(listed by `washing-machine`, kept because real washing machines use it) and Darty as dishwashers, so excluding them from
one vertical only could move them to the other. Replay of 2026-12-24 (production, connector) on every product indexed in
one of the two verticals and every product of the category, with or without offers (15,024 products):

| Vertical before | Products of the category | After | Other products that change |
|---|---|---|---|
| `washing-machine` | 33 | none | 0 |
| `dishwasher` | 10 | none | 0 |
| none | 251 | none | 0 |

None of the 43 is registered in EPREL, and all their titles are commercial machines (Adler, MEC, Hendi, Casselin, Beko
Professional...).

**Professional equipment (GOU-5072).** Marketplace sellers (Materiel CHR Pro, Tefcold, Adler, MEC, Elettrobar...) file
restaurant and laundry equipment under household categories. Two kinds of rule take it out, never the seller
name, which also covers household products:

- category tokens: `MATERIEL PROFESSIONNEL DE CUISINE` (ManoMano) in `washing-machine` and `dishwasher`, `CUISSON CHR` in
  `dishwasher`, `FROID CHR` (Darty) in `freezer` and `wine-cooler`, and the ManoMano refrigeration types (`CELLULE DE
  REFROIDISSEMENT`, `CHAMBRE FROIDE`, `TABLE REFRIGEREE`, `VITRINE REFRIGEREE`) in `freezer`. The whole ManoMano branch
  cannot be used in `freezer`: it also holds household freezers (Cecotec TF 97, Heinrich's HGB 5088);
- title patterns ([below](#products-outside-the-perimeter-of-a-vertical-gou-3285)), because most of these products have
  more household rows than professional ones. The same dishwasher patterns are in `washing-machine` and `dishwasher`.

Replay of 2026-12-24 (production, connector) on every product with offers of the six verticals (13,148 products). A
product that leaves gets no vertical: none moves to another one, none was publishable, none has an EPREL record.

| Vertical | Products before | Leave | What leaves |
|---|---|---|---|
| `freezer` | 954 | 200 | blast chillers, GN cabinets and tables, display freezers, chest freezers of CHR brands |
| `washing-machine` | 2,941 | 145 | commercial dishwashers and glass washers, laundry equipment for professionals |
| `refrigerator` | 3,538 | 49 | ice cream and supermarket freezers, keg and bottle coolers |
| `dishwasher` | 1,557 | 18 | hood dishwashers, 50 x 50 baskets, loading tables |
| `oven` | 2,955 | 18 | 600 x 400 and GN ovens, CHR cookers |
| `wine-cooler` | 945 | 10 | dry-ageing cabinets, refrigerated display cabinets |

Kept on purpose: wine coolers for professionals (Regulation 2019/2016, as the household ones), and plain chest freezers,
minibars or "bar" refrigerators whose titles name no professional type. The Miele PWM 1108 TwinDos leaves ("lave-linge
professionnel", no EPREL record) while the PWM 1108 EL DP, registered in EPREL, stays.

### Removing a dead feed key (GOU-2916)

A `matchingCategories` key is a feed name. A product keeps the categories of the feeds that once described it, and
the aggregation clears its vertical (and changes its URL) when no category matches and EPREL does not confirm it. So a
key whose feed closed still classifies products: keep it, with a comment giving the reason and the count, while real
indexed products depend on it. Measure before removing one: export the products carrying its categories (`terms` on
`datasourceCategories`, format above), then run

```bash
mvn --offline -pl verticals -am test -Dtest=DeadKeysReplayTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Ddeadkeys.replay.input=/abs/path/export.json "-Ddeadkeys.replay.keys=Key one||Key two" \
  -Ddeadkeys.replay.output=/abs/path/report.md
```

The report gives, key by key and for all keys together, the products that lose their vertical (EPREL-confirmed ones
are kept, as in the aggregation) and lists them: check whether they are real products or false positives. On
2026-11-29 only the plain-accent `Boulanger - Référentiel produits` of `tv` (0 product) and `Darty Pro - Cashback`
in `oven` and `dishwasher` (5 accessories) went; the other dead keys classify 447 real products.

### Products outside the perimeter of a vertical (GOU-3285)

A product that its regulation does not cover leaves the vertical through excluding tokens of the vertical YAML,
not by removing its categories from `matchingCategories`: a removed category no longer makes the vertical a
candidate, so an EPREL-registered product filed only under it would lose the vertical too. Tokens added from the
analysis GOU-3271 (cause A):

- `oven`: mini-ovens, pizza and outdoor ovens, barbecues, rotisseries, toasters, wood stoves, professional cooking;
- `air-conditioner`: evaporative air coolers, and purifiers, hoods, hair dryers, towel and radiator heaters filed
  under a matched category;
- `refrigerator`: commercial refrigeration (CHR, beverage and back-bar coolers, display cabinets; the EPREL group
  `refrigeratingappliancesdirectsalesfunction` is not loaded, GOU-3277), cool boxes and vehicle fridges, furniture.
  Mini-bars stay;
- `smartphones`: basic phones, basic phones for seniors, landline, cordless and VoIP phones. Senior smartphones stay.

Each token is one vote against: a product filed in the vertical by more merchants than those filing it outside
keeps it. Darty FR files real Samsung smartphones under `TELEPHONE PORTABLE BASIQUE` and Joom under
`BUTTON PHONES`; they stay when two other merchants file them as smartphones, and are lost on a one-for, one-against
tie. Tests: `VerticalPerimeterExclusionTest`.

**Title rule (GOU-3313).** Some products have no category of their own: air conditioner indoor or outdoor units sold
alone, VRF units (DRV in French) and covers are filed as air conditioners, cool boxes, 12 V and beauty fridges as
mini-bars. Only their titles say it. `VerticalsConfigService.getVerticalForProduct`, called by the aggregation, takes
the vertical of the categories and drops it when strictly more than half of the distinct offer names (normalised as
the categories: upper case, no accent) contain one of its `excludingPatternsFromTitles` and none of its
`keepingPatternsFromTitles` (Java regular expressions, merged with `_default.yml`, empty by default). A product whose
EPREL group belongs to the vertical is never excluded (GOU-1700): an indoor unit registered in EPREL, such as the Daikin
FTXM35A, stays. A majority and not one title: one merchant writing "unite interieure" in the title of a complete
air conditioner does not remove it, and the decision is stable since offer names accumulate (the 50 most recent).

**Bundles (GOU-5910).** `bundleExclusionTerms` (`oven`) keeps the product in the vertical but excludes it, cause `bundle`,
when strictly more than half of its distinct offer names sell another appliance with it (`ExclusionRules`,
`ProductBundles`). EPREL does not lift it: the record is the one of the oven, the price the one of the bundle.

**EPREL rule of a vertical (GOU-4202).** `eprelRequired: false` in the vertical YAML (`laptop`) keeps a product
without EPREL label when it has a brand and a model, even without ImpactScore criterion; without criterion, no coverage
is checked. The key wins over `v2.eprelRequired`. Absent (every other vertical), the ImpactScore configuration decides as
before (`ExclusionRules`, `docs/impactscore/v2-design.md`). `lowCoverageExclusion: false` (no vertical today,
`laptop` from GOU-4532 to GOU-5928) also keeps a product without EPREL label that the ImpactScore thresholds would not
rate: no `missing_eprel_low_coverage`, the product stays not rated. Absent or `true`, the coverage rule applies. It is
for a hidden vertical: remove it, and let a batch pass, before the vertical opens, else its unrated products are
indexable until the next batch.

**Icecat category rule (GOU-3919).** A vertical with `icecatCategoryRequired: true` (`laptop`) is dropped when
Icecat files the product in another category than the `icecatCategoryId` of its matrix (151 "Laptops"): an
all-in-one PC (Icecat 2282) sold in a laptop merchant category is not a laptop. The Icecat completion stores the id in
`externalIds.icecatCategoryId` (`_source` only), before the aggregation. Neither EPREL nor the vote keeps the
vertical. A product not found in Icecat, or not completed yet, keeps the rule of its categories: absence is not a
contrary signal. The Icecat category never assigns a vertical on its own. The loader refuses the flag on a vertical
without Icecat category. Tests: `IcecatCategoryPurityTest`.

**Icecat categories by id (GOU-4372).** `matchingIcecatCategoryIds` of a vertical lists the Icecat category ids that
match it, whatever the language of their name: a German Icecat feed ("Fernseher") matches `tv` as the French one
("TV"). For a product with `externalIds.icecatCategoryId`, its Icecat category (`categoriesByDatasources`, key
`icecat.biz.yml`) votes for the vertical of its id; an id no vertical declares falls back to the name. The Icecat
names under `matchingCategories."icecat.biz.yml"` stay for the products completed before GOU-3919, which have no id
yet. The excluding tokens and nature markers still read the name. The loader refuses an id declared by two verticals.
Tests: `IcecatCategoryIdMatchingTest`.

**German forms (GOU-4402).** The excluding tokens, nature markers, neutral fragments and title patterns also list
their German forms, written as normalised: umlaut stripped (`ZUBEHÖR` gives `ZUBEHOR`) and, for the words that feeds
also spell out, the `UE` form (`ZUBEHOER`). As `ACCESSOIRE`, `ZUBEHOR` also reaches a parent "TV & ZUBEHOR" node of a
merchant category, which votes against the vertical; the nature ignores it (`& ZUBEHOR` is a neutral fragment). No
bare `KABEL`, which would reach `KABELLOS` (cordless): `"KABEL "` and `"-KABEL"` only. German merchant attribute
names are `synonyms.all` of the numeric and letter-coded attributes (`GEWICHT`, `ENERGIEEFFIZIENZKLASSE`,
`SCHLEUDERDREHZAHL`...); not those of the text attributes, whose German values ("Schwarz", "Freistehend") have no
French canonical value yet. `GermanClassificationTest` classifies a German sample and checks that no German form is
found in a French category (`matchingCategories` and the replay exports of `src/test/resources`).

No volume threshold: the volume attribute is aggregated after the vertical, and Regulation 2019/2016 excludes mobile
refrigerating appliances (extra-low voltage or fuel, even with a mains adapter) whatever their volume.

- `air-conditioner` excludes `UNITE INTERIEURE|EXTERIEURE`, `DRV|VRF|VRV`, `BACHE`, `HOUSSE`, and keeps the titles of a
  set (`ENSEMBLE`, `KIT`, `SET`, "unite exterieure ... et unite interieure", "1 unite interieure + 2 unites",
  "unite exterieure et interieure") and of a monobloc "sans unite exterieure";
- `refrigerator` excludes `GLACIERE` (unless "pour/de chambre": a table-top fridge some merchants call a glaciere),
  `COSMETIQUE` (unless the title gives a volume of 20 L or more: a mini-bar listing cosmetics among its uses),
  `SKINCARE`, `12 V`, `12/24 V`, `12 VOLTS` and `VOITURE`. Mini-bars stay. The EPREL group
  `professionalrefrigeratedstoragecabinets` is no longer loaded: professional storage cabinets fall under Regulation
  2015/1095, and their EPREL confirmation would cancel the commercial refrigeration tokens above (0 indexed product).
- `refrigerator` also excludes professional refrigeration (GOU-3468): the CHR equipment types (`SALADETTE`, "vitrine",
  "armoire" or "table" followed by "refrigeree", "positive", "negative", `COMPTOIR INOX`, `SOUBASSEMENT`, `DESSERTE`,
  `ARRIERE-BAR`), the gastronorm sizes (`GN 1/1`, `GN 2/1`) and, for the titles that name no type, the brands `POLAR`,
  `COMBISTEEL` and `VIRTUS`. Their CHR categories already vote against the vertical, but a plain "REFRIGERATEUR" row
  of other merchants outvotes them. "Refrigerateur armoire" and "table top" stay, and so do the mini-bars of CHR brands
  registered in EPREL under Regulation 2019/2016. Replay of 2026-12-03 on the 4,955 `refrigerator` products of
  `products-moustik`: 54 leave, none of them a household fridge, none moves to `freezer`.
- `air-conditioner` also excludes the outdoor unit named `GROUPE EXTERIEUR` (not "sans groupe exterieur") and the titles
  with a number of outlets ("multi-split 2 sorties": the outdoor unit counts them), unless the title names the indoor
  units with "et", "avec" or "+" (GOU-4944).
- `refrigerator` also excludes (GOU-4944) "refrigerateur professionnel", "armoire (semi) professionnel", "armoire
  frigorifique" and "patissiere", medicine and insulin coolers, `12 VDC`, `9V/240V`, beauty fridges and boxes that cool
  and heat (both unless the title gives 20 L or more) and "refrigerateur portable" (unless 40 L or more, where it is a
  merchant word for a mini-bar; "portable a compresseur" is a cool box whatever its volume).
- `oven` (GOU-4944) excludes `FOURNEAU`, "professionnel" (not "cuisson professionnelle"), the gastronorm (`GN 1/1`) and
  baker (`600 x 400`) sizes, the CHR brands (Bartscher, Casselin, Furnotel, Goldinox, Hendi...,
  completed by GOU-5072), wood and forge ovens, and mini-ovens (unless 50 L or more: some merchants call a 72 L built-in oven a "mini four"). An EPREL
  `ovens` product stays.
- `smartphones` (GOU-4695) excludes the phones outside Regulation 2023/1669 that merchants file as smartphones
  (Cdiscount "TELEPHONE PORTABLE", "SMARTPHONE ANDROID"): keypad, flip, senior and mini phones, by type, by a screen
  under 3 inches or by feature phone range (Nokia 105 to 8210, Doro, Maxcom, Gigaset GL, Logicom Fleep...), landline
  and cordless phones, and the other products filed there when named first or sold alone (spare part, case, screen
  protector, charger, SIM card, bag, tablet, watch). A guard keeps any title naming a smartphone, Android, 5G, an
  iPhone, a Galaxy, a foldable or a RAM + storage pair out of the feature phone patterns. Bundles ("+ coque", "avec
  chargeur"), generic brand smartphones (Yonis, Oukitel, Blackview) and the old Nokia Symbian smartphones stay. Replay
  of 2026-12-21 on the 13,136 `smartphones` products with offers of `products-moustik` (prod): 698 of 13,096 leave
  (vertical of the categories), none publishable, none registered in EPREL; tests: `SmartphoneTitleExclusionTest`.
- Professional equipment (GOU-5072): `washing-machine` and `dishwasher` exclude `LAVE-VERRES`, `LAVE-BATTERIE`,
  `LAVE-USTENSILES`, "lave-vaisselle a capot", "pro" right after "lave-vaisselle" (not "360Clean Pro"), "professionnel"
  and the basket sizes (`50 x 50`, `500 x 600`, not the three dimensions of a countertop dishwasher); `washing-machine`
  also excludes "lave-linge (semi-)professionnel", "industriel", "aseptique" and "super essorage". `freezer` excludes the
  equipment types, the GN and baker sizes, "professionnel", "commercial" and the CHR brands; `refrigerator` also excludes
  ice cream, display and supermarket freezers, blast chillers, keg and bottle coolers; `wine-cooler` excludes
  refrigerated display cabinets and dry-ageing cabinets. Counts: [replay above](#two-category-formats-of-the-manomano-fr-feed-gou-4935).
- `washing-machine` also excludes the tumble dryers that merchants file as washing machines (GOU-5690): "seche-linge",
  "secheuse", "tumble dryer", "sechoir a condensation", and the Italian, Spanish and German names. A title that names a
  washing function does not count (washer-dryer, "pack lave-linge + seche-linge", mini-machines), nor one with a spin
  speed of 1200 to 1600 rpm or two capacities (`9/6 kg`): some merchants sell a washer-dryer as a dryer. The guard is in
  the expression, because a `keepingPatternsFromTitles` would also cancel the professional patterns. Replay of 2026-12-30
  on the 10,249 products of the open dataset `impact-washing-machine` of 2026-12-27, with the titles public in production
  and the category given: 293 products leave (13 with offers), none registered in EPREL, none rated. Not detected: a bare
  model name without another title, a tie between a dryer title and a neutral one, accessories (socles, stacking kits,
  covers).

Replay of 2026-12-01 on the `products-moustik` products of both verticals whose offer names hold one of these words
(1,820 products; the others cannot match a pattern): 175 of 334 air conditioners and 975 of 1,358 refrigerators (vertical
of the categories) leave. The air conditioners are units sold alone (wall, ducted, cassette, outdoor multi-split),
Airwell DRV units, covers, a remote control and heat pump units; the refrigerators are cool boxes, vehicle, 12 V and
gas fridges, 4 to 15 L beauty fridges, and a few accessories. Sets, the monobloc and mini-bars stay; EPREL keeps 11 air conditioners
and 10 refrigerators of the export whose titles match. Tests: `VerticalTitleExclusionTest`. To replay, export the products with
their `offerNames` (format of the [category vote replay](#beforeafter-replay-gou-2317), plus an `offerNames` array)
and run

```bash
mvn --offline -pl verticals -am test -Dtest=TitleExclusionReplayTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtitles.replay.input=/abs/path/export.json -Dtitles.replay.output=/abs/path/report.md
```

## Vertical for unclassified products only (GOU-5623)

`unclassifiedProductsOnly: true` in a vertical YAML (`monitor` and `tablet`, `false` by default) makes its
`matchingCategories` count only for a product that no other vertical takes. A monitor and a television share one EPREL group
(`electronicdisplays`), and some merchant categories mix both: without this rule, a television with one row in a monitor
category could leave `tv`, on EPREL or on a tie of votes. A tablet and a phone share one group too
(`smartphonestablets20231669`), and some tablet categories hold products of `smartphones`, `laptop` and `tv` (GOU-5916).
The rules below name `monitor` and `tv`; they hold for `tablet` and its neighbours.

- **Two passes** (`VerticalsConfigService`, vote and historical rule). The first one ignores the vertical, as if its YAML
  did not exist: its rows abstain. The second one reads it, only when the first gives no vertical.
- **Tie**: in the second pass of the vote, as many rows for the vertical as against it give no vertical, whatever the
  order of the rows. The historical rule still depends on that order, as for every vertical.
- **Current vertical** (`TaxonomyRealTimeAggregationService`), when EPREL confirms it by its group:
  - in another vertical (`tv`), a product without any matching category stays there, also against the categories of
    `monitor`;
  - in `monitor`, a product stays there although the first pass now gives `tv`: its EPREL record is only found by the
    batch of `monitor`, after its classification. It leaves for `tv` only when its EPREL category is one that `tv`
    admits (`TELEVISION`, not in its `excludedEprelCategories`). A record without category keeps it in `monitor`.
    Without EPREL record, the rows alone decide at each aggregation.
- **Invariant**: a product that has a vertical without `monitor`, from its rows or kept by EPREL, is never taken by
  `monitor`. Proof:
  `CategoryVoteTest#aVerticalForUnclassifiedProductsTakesNoProductFromAnother`, on every fixture of `category-vote`,
  in both rules and several orders of the categories (every one up to six rows, a sample beyond), and
  `TaxonomyRealTimeAggregationServiceCategoryVoteTest#aMonitorStaysAMonitorOnceItsEprelRecordIsFound`.
- **Consequence**: a real monitor already in `tv` stays there, where the EPREL category rule leaves it unrated, as
  before.
- A merchant category still belongs to one vertical only
  (`VerticalYamlValidationTest#noMerchantCategoryOfAHiddenVerticalIsClaimedByAnotherVertical`).
- **Type of device** (`tablet`, GOU-5916): the group is shared and its records have no category, so `deviceType` sorts
  them. `eprelExcludedApplianceTypes: [SMARTPHONE]` reads `applianceType`, else `deviceType`: a product
  of `tablet` whose record is a phone loses the vertical at its next aggregation, because the group then belongs to
  `smartphones` only. `excludedEprelCategories: [SMARTPHONE]` of its ImpactScore reads `eprelCategory`, else
  `deviceType`: until then the product is not rated. `smartphones` reads no type: it keeps its products.

## Refine your choice (GOU-5126)

Three keys of a vertical describe the "Refine your choice" column of its category page and the end of its banner
sentence. front-api exposes them, localised, in the full category configuration (`VerticalConfigFullDto`).

| Key | Content |
|---|---|
| `refineGroups` | Groups of the column, in display order |
| `refineFilters` | Attribute keys of the filters shown folded under the groups, in display order; `BRAND` is the brand |
| `comparisonCriteria` | End of the banner sentence, `en` and `fr`: name only criteria shown in the category |

```yaml
refineGroups:
  - id: "noise"                  # unique in the vertical
    title: { en: "Noise", fr: "Bruit" }
    layout: "tiles"              # tiles, or rows for longer labels
    collapsed: true              # optional: closed on arrival
    helpLink:                    # optional; address on the site, starting with /
      label: { en: "Which level?", fr: "Quel niveau ?" }
      url: "/blog/..."
    options:
      - subCategory: "dishwasher_under_40_db"   # id of a sub-category, or subset: "price_lower_400"
        label: { en: "< 40 dB", fr: "< 40 dB" }
        hint: { en: "very quiet", fr: "très silencieux" }   # optional
    other:                       # optional last choice, opens the filter of an attribute
      label: { en: "Other level", fr: "Autre niveau" }
      field: "NOISE_LEVEL"
  - id: "condition"              # id alone: the group of _default.yml
  - id: "impactscore"
```

- An option names a sub-category or a subset and never copies its criteria: these stay in `subCategories` and
  `subsets`.
- `type: "condition"` is the condition group (new, used), read from `price.conditions`; it lists no option.
- `_default.yml` gives the condition, the Impact Score tiers and the brand filter. A vertical that declares
  `refineGroups` replaces the whole list, order included: it repeats `condition` and `impactscore` by their id.
  `refineFilters` is replaced the same way.
- Every sub-category is an option of a group, or its field is in `refineFilters`.
- `RefineGroupsTest` checks every vertical: unknown sub-category, subset or attribute, missing text, missing
  condition or Impact Score group, unreachable sub-category.

## Contributing new verticals

The rule above runs only when a product is aggregated: a changed feed fragment, the nightly batch of its
vertical, or `POST /aggregate/verticals/{vertical}`. An unchanged offer only gets a partial update (price,
`lastChange`), which never replays the taxonomy. So the products indexed before a new vertical exists do not
join it by themselves, nor do the products of a category added later to a vertical. So the nightly batch of a
vertical also loads the products without vertical holding one of its `matchingCategories`
(`ProductRepository.getUnclassifiedProductsMatchingCategories`) and classifies them with the rule above; the
others are written back without vertical. A hidden vertical (`enabled: false`) always does it (GOU-3413); a
published one when `batchUnclassifiedStock` is true, the value of `_default.yml` (GOU-3675). Set it to `false`
in a vertical to stop it there. The timings log gives, per vertical, the products added and the load time.

Add the id of the new vertical, enabled or not, to `product-index.vertical-indexes` in the `application.yml` of
`api`, `front-api` and `ui`, in the same PR: `BrandCriteriaVerticalsParityTest` (front-api) fails otherwise
([products index mapping](../docs/operations/product-index-mapping.md#vertical-indexes-adr-0026-lot-2a-gou-4648)).

## Model of the attached EPREL record (GOU-4248)

EPREL registers the model as the manufacturer names it, and some identifiers fail the model storage rules
(`ProductModelCandidateHelper.cleanForStorage`), written for noisy title tokens: short codes (`C69`, `G6`, `T8`), a
network generation read as a mass (`CONSTRUCTION 3 5G`), a numeric reference (Cecotec `02428`). The product then
keeps `missing_model` although its EPREL record is attached: 140 smartphones with offers in production on
2026-12-14 (GOU-4247). With `eprelRecordModelAsIs: true` in a vertical, the aggregation takes this identifier as is
(trimmed, upper-cased, two letters or digits at least) as model of a product without model
(`Product.adoptEprelRecordModel`). Limits:

- only the record attached to the product, never a record naming another GTIN, nor a curated table match (its entry may give a
  model to show instead, [`displayModel`](../docs/operations/eprel-curated-matches.md), GOU-5429);
- never over a model already elected, never as alternate model;
- not a search key: the EPREL searches by model and the title rules still clean the stored model with the strict
  rules, and the duplicate groups (`masterCanonical`) need the brand.

`false` in `_default.yml`, so in every vertical but `smartphones`, turned on 2026-12-14 (GOU-4249): the rules before
GOU-4248. Turning it off does not remove a model
already taken; a later model from another source replaces it, as for any model the strict rules reject.

## Model from the laptop family (GOU-4688)

Laptops have no EPREL record, and the model rules leave many of them without model: merchants write the series
("ThinkPad T14 Gen 3", "EliteBook 840 G6") but no reference, and the technical tokens (`DDR5-SDRAM`, `802.11BE`) are
no model since GOU-4316. 11,198 laptops with offers were excluded for `missing_model` in beta on 2026-12-19. With
`modelFamilyAsModelFallback: true` in a vertical, a product that has no model once the model rules have run (EPREL
model, titles) takes the family that `ModelFamilyResolver` (api, `services/reference`) reads in its brand and offer
titles, with the rule of the declared brand only, as P0-12 links registries (`Product.adoptModelFamily`).

The family is written in a readable form (`ModelFamilyResolver.displayName`), not as its key: `ThinkPad T14 Gen 3`
for `THINKPAD T14 GEN 3`, `EliteBook 840 G6`, `Latitude 7310 2-in-1`, `ThinkBook 14 G4+ IAP`, `X1605VA`. Series
names take their makers' case, other words one capital, codes stay in capitals; normalising the readable form gives
the key back, so the P0-12 linking reads the same family in it. Limits:

- never over a model, never as alternate model, never a search key;
- no family when the titles name several (`AMBIGUOUS`), when the brand has no rule in `ModelFamilyRules` (Apple,
  generic brands) or when the rule finds none (consumer lines without rule);
- the family is marked (`datasourceCodes` key `model.family`) and removed at each aggregation before the model rules:
  a reference found since, or held as alternate model, takes its place, and a family that the titles no longer give
  goes away. Turning the flag off removes every family at the next batch.

`false` in `_default.yml`, `true` in `laptop.yml` only.

## Brands without model reference (GOU-5187)

Some brands publish no reference: VANWIN and MICREAR laptops had a fragment of a title (`COURS/16`, read in
"8 Cours/16 Threads") or a merchant label (`TABLETTE TACTILE 14 POUCES`) as model, and refusing one fragment only
elected the next one. `brandsWithoutModelReference` lists these brands in a vertical. It is compared case
insensitively with the elected brand, after aliases. For a listed brand, each aggregation:

- removes the stored model and every alternate model, whatever the source: offer titles, merchants, Icecat, Amazon;
- does not read the titles for a model;
- keeps the two other ways to a model: the EPREL record, and the laptop family when the vertical allows it.

A product left without model is excluded (`missing_model`). This is accepted for the two brands: 1,392 of their 1,511
laptops with offers were already excluded in beta on 2026-12-25.

Empty in `_default.yml`, `VANWIN` and `MICREAR` in `laptop.yml` only. Read the models of a brand before listing it: its
real references are removed too. Rollback: empty the list. The models read in titles come back at the next batch, those
of the merchants when their feed is next read.

## Variants of one model (ADR 0031, GOU-5759)

A phone model comes in several storage capacities, memories and colours, and its manufacturer code does not tell them
apart. For a vertical whose matrix declares a variant axis, the batch reads the **commercial name** in the offer titles,
checks each page against it and stores names, proof and lines in `modelGroup` (`VariantLines`, model). Rule:
[ADR 0031](../docs/adr/0031-smartphone-variants.md). Only `smartphones` has axes today.

**Axes, in the matrix.** `variantAxis` goes on an attribute of `scope: VARIANT` only (`AttributeMatrixRules` refuses it
elsewhere):

```yaml
STORAGE_CAPACITY:
  variantAxis: { role: PRIMARY, order: 1 }
RAM_CAPACITY:
  variantAxis: { role: PRIMARY, order: 2, onlyWhenSeveral: true }
COLOR:
  variantAxis: { role: SECONDARY, shade: true }
```

A vertical without a `PRIMARY` axis has no name and no line.

**Vocabulary, in the vertical YAML** (`variants` block of `smartphones.yml`): generic words skipped before a name,
optional and kept words by brand, the pattern of a clean manufacturer code, name suffixes, network words, measure and
capacity units, plausible storage steps, largest memory, memory card and virtual memory words, colour phrases (shades)
and their `COLOR`, `packWords` (phrases of a title that sells the phone with something else), `plusWords` (words after a
`+` that do not make a pack: "+ eSIM"; any other word after a `+` that does not touch the word before it does, except a
network, a memory, a memory card or a shade), `otherProductWords` (words that name another product wherever they are:
"leitzphone", "factice") and `followingWords` (words that may follow a name without changing the model). Any other word right after a name, in at least half of the titles of
a page that give a name, may be a missing suffix: the page is `UNPROVEN`, evidence `UNKNOWN_WORD`, a line of its own. The
"Variant lines" log of the batch gives the number of these pages and the most frequent words. Add the word to `suffixes` when it
names another model, to `followingWords` when it does not, to `shades` when it is a colour.

**What the batch stores, page by page:**

- `name`: the commercial name the titles agree on, without the brand (it is in `brand`), cased as a title writes it
  ("Galaxy S25", not "GALAXY S25"); `candidateKey`: vertical, brand and name.
- `confidence`: `CONTRADICTED` when a title gives another storage or memory than the stored one, or when the stored
  storage is not a plausible step (12 GB is a memory); `UNPROVEN` when a title names another model, when an unknown word
  follows the name, when at least half of the titles have a word of `otherProductWords` (evidence `OTHER_PRODUCT`), when
  storage is missing or the titles give several; else `CERTAIN`. `evidence` holds what was read.
- `lineKey` and `lineHead`: a line is one name and one storage, and one memory when the name comes with several
  (`onlyWhenSeveral`). A page that is not `CERTAIN` is a line of its own. The line head follows
  `ProductDuplicateGroups.MASTER_ORDER` with its stability rule (`lineHeadId`, `lineChallengerId`).
- `relation`: `SAME_PRODUCT` for the pages of a line with the same memory and one known, equal shade (`shade`, a colour
  phrase: "bleu nuit" and "bleu clair" are two products), `VARIANT` for the other pages of a line of several,
  `UNCERTAIN` alone. A shade that contradicts the stored `COLOR` is unknown; a pack is never the same product. `headId` and `head` are the head of the same product.
- The [same product corrections](../docs/operations/same-product-corrections.md) (`SAME`, `SEPARATE`) apply inside a
  line; a `NAME` line sets the name of one GTIN, before the proof.

**Flags.** Names, proof and lines are computed whatever the flags; nothing reads them while they are off:

- `variants.enabled` (vertical YAML, `false` in `_default.yml` and `smartphones.yml`): turns the variants on.
  The batch then carries the offers of the `SAME_PRODUCT` pages (`modelGroup.twins`, lot 1 code), the product page
  shows them with its own, and its answer carries `base.variants` (GOU-5764). The cards and counts of the category hold
  one entry per line (GOU-5763, `front-api/README.md`, "One entry per line").
- `variants.google` (`false`): sends the variants to Google (GOU-5765). The page of a line of two variant heads or more
  carries `base.productGroup`, which the frontend renders as a `ProductGroup` (`productGroupID` =
  `VariantLines.productGroupId`, 32 hexadecimal characters of the SHA-256 of the line key; `variesBy` color;
  `hasVariant` = the variant heads of the line). A page joined as `SAME_PRODUCT` that is not its variant head points
  its canonical to it (`base.duplicateGroup`, `master: false`) and leaves the sitemap, when that head is indexable in
  the edition (the rule of the sitemap); otherwise, or when the head has no address in the edition or is missing from
  a list cut at 60 variants (`WARN` with the model), it keeps its own canonical (GOU-5783). Two colours or two
  capacities keep their own. Every page of a line publishes the name of its line head (`VariantLines.lineName`). The
  CSS feed sends `item_group_id` and `color`, leaves out the non-head pages (`NOT_VARIANT_HEAD`) and sends their
  head with their offers, by the YAML flag only.
- `variants.enabled-verticals` (api and front-api, same value; `smartphones` in beta, empty in prod) turns a vertical on
  in one environment; `variants.google-verticals` (front-api and ui, same value; `smartphones` in beta, empty in prod)
  likewise for the page and the sitemap, not for the CSS feed. `BrandCriteriaVerticalsParityTest` checks both
  lists. An unknown vertical in the api list stops the startup.
- The lot 1 readers (lists, near model, Google CSS feed, page) stay off for `smartphones`, which
  `SameProductGroups` never concerns; the brand top keeps one page per named model, once the variants are on.

**Line summary and variants (GOU-5760, `VariantSummaries`, model).** The batch also stores, from the pages of the
named model:

- `line`, on the line head only: per market, the lowest fresh price and the offer count, new and used apart
  (`newPrice`, `usedPrice`; refurbished counts as used, an offer without a condition counts in neither), and the
  sorted colours (`COLOR`) of the line.
- `variants`, on every page of the model: `count` and at most 60 `pages` (GTIN, storage, memory, colour, shade, URL,
  best fresh price per market and condition). A `CERTAIN` product is one entry, whatever its joined pages; a page
  that is not `CERTAIN` sees the certain variants and itself. Above 60, the page keeps itself, then the variants
  with an offer. About 18 KB for the 57 pages of the largest model.

A fresh offer is valid now and seen in the last `maxOfferAge`, as for the twins. The twin pass
(`TwinOffersSweepService`, every 10 minutes) recomputes both for the verticals that `variants.enabled` or
`variants.enabled-verticals` turns on, and writes a page only when a value changed or an expiry is near; its
script does nothing when the line of the page changed since the read. In front-api, `ProductVariantsService` reads
them: it drops a variant whose page left the vertical and applies `OfferFreshnessService`. The product page calls it
once, for `base.productGroup` and `base.variants`. Its `card` gives the lists the line of a head from the stored summary,
without that read.

**Log** (`timings` logger): `Variant lines of vertical smartphones (variants disabled) : N named pages, N certain, N
unproven, N contradicted, N corrected by the table, N pages in N lines, N pages joined as the same product,
N pages with an unknown word after the name [WORD=N, ...]` (the 20 most frequent words).

**Mapping.** `modelGroup.lineKey` (keyword) and `modelGroup.lineHead` (boolean) are searchable; `name`, `shade`,
`challengerId`, `lineHeadId` and `lineChallengerId` are stored only. `line.colors` and `line.prices.<market>.<newPrice|usedPrice>` are
searchable (GOU-5760); `variants` is stored only (`enabled: false`). Additive, put at the api startup, no reindex
([deploy order](../docs/operations/product-index-mapping.md)).

**Tests.** `SmartphoneVariantsTest` (verticals: ADR fixtures on the real vocabulary), `SmartphoneVariantSummariesTest`
(verticals: line summary, variants, pass difference, 60 limit and size), `VariantNameCaseTest` (model: name casing),
`ProductVariantsServiceTest` (front-api: reader), `BatchServiceDuplicateGroupsTest`
(api: lines always, twins only when turned on), `ProductIndexModelGroupIT` (api, real Elasticsearch: fields put on an
existing index, the pass writes only what changed), `ProductMappingServiceTest`, `SameProductViewServiceTest` and `BrandTopProductsServiceTest`
(front-api: no visible change while off).

**Upkeep.** A model without a name in the log: read its titles, add the missing generic, optional or kept word. A
wrong name on one page only: add a `NAME` line to the corrections table. A wrong
`CONTRADICTED`: check the units and the memory card words. Two products on one line: add the colour phrase.

Contributions are welcome! Add new YAML files under `src/main/resources/verticals` and open a pull request. For project-wide details see the [root README](../README.md).
