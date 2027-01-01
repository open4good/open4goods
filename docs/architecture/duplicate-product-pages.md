# Duplicate product pages: canonical to a master page (GOU-2733)

SEO lot I.7, decided on the study GOU-2712 (option a). The same product often
has two pages, one per GTIN (manufacturer and distributor GTIN). In each group
of such pages, one **master page** keeps its own canonical and its sitemap
entry; the other pages stay served, point their `rel=canonical` to it, leave
the product sitemap and are never `noindex`. No redirection, no slug change
(D3).

## Rule

The rule lives in `model`: `ProductDuplicateGroups`, stored on the product as
`duplicateGroup` (`ProductDuplicateGroup`).

- **Group (L1)**: same vertical, same normalised brand, same base model.
  - Brand: upper case, vertical `brandsAlias` applied, then letters and digits
    only, then the group aliases of `ProductDuplicateGroups.BRAND_ALIASES`
    (`HOTPOINT/ARISTON` = `HOTPOINT`, `MIELE & CIE KG` = `MIELE`...).
  - Base model: the referential `MODEL` cut at its first `/`, `.` or `#`
    (`/EF`, `.AEU`, `/DS`), normalised like the brand.
  - A page without brand or model is in no group. The `akaModels` never extend
    a group: they merge different products (L2, rejected).
- **Pages left out of their group** (`DuplicateGroupOutsiders`, GOU-5381). The
  referential `MODEL` can be wrong, so the pages of a key are checked against
  their offer titles, price and GTIN. A page left out stands alone: it has no
  `duplicateGroup`, is never the master, keeps its own canonical.
  - Bundle: at least a quarter of the titles sell several products, with a set
    word (`PACK`, `SET`, `ENSEMBLE`, `LOT`) or a second model code right after
    the first one (`EH 6427 ElfAD + KCT 6715 F`).
  - Other product: more titles carry another model code than the model of the
    group. A code written next to the model in a title is an alias of it. A
    regional suffix, a shortened model, a product number after the model or an
    article number before it do not separate pages.
  - Finish code: when the model ends with the finish code of a range (VALBERG
    `967847 SBS 532 F X625C`), the designation written before the finish code
    is compared (`SBS 548 E` is another product than `SBS 532 F`).
  - Not an appliance: the best price is under a tenth of the median price of
    the vertical, and no page at a normal price has the same GTIN company
    prefix (first 7 digits). Case of a CD or a spare part whose offer has the
    title of the appliance.
  - A price alone never separates two pages: a refurbished product stays with
    the new one. A page without title, or without model code in its titles,
    stays in its group.
  - Known limits: a title that writes the model of a close variant differently
    can stay grouped (`BS 48SB6-S` with `GD48SB6S`), and the pages left out are
    not grouped again under their own model: the `MODEL` must be fixed.
- **Master page**, chosen among the pages that are indexable under D2
  (`ProductIndexability`), in this order:
  1. the most active offers;
  2. the ImpactScore: of the vertical's current methodology before another
     one, then the highest score;
  3. a manufacturer GTIN (not a 36/37 prefix, except 3660);
  4. a slug that contains the base model (the leading GTIN of the slug does
     not count);
  5. the smallest GTIN.
- **Stability**: a new winner replaces the master only after winning **two
  batches in a row** (`challengerId` holds the first win). The master changes
  at once when it left the group or is no longer indexable.
- **Single index rule**, in order: a grouped page that is not the master gets
  the canonical to its master, leaves the sitemap and the product lists, no
  `noindex`; otherwise D2 applies. A group without indexable page has no master
  and stays entirely under D2.

## Flag

- `masterCanonical.enabled` in the vertical YAML, `false` in `_default.yml`
  and everywhere. A vertical is turned on by a separate PR, after a beta check.
  Turned on: `washing-machine` and `dishwasher` (GOU-2860, beta check of
  30/11/2026).
- `smartphones` is never concerned (`ProductDuplicateGroups.EXCLUDED_VERTICALS`,
  true variants of capacity and colour, option b), whatever its flag. Its pages
  get their name, proof and line from the commercial name instead
  ([ADR 0031](../adr/0031-smartphone-variants.md), `VariantLines`, see
  "Variants of one model" in [verticals/README.md](../../verticals/README.md)).
- front-api `front.master-canonical.enabled-verticals` (empty by default)
  turns the product pages on for more verticals in one environment (beta
  check). The sitemap follows the YAML flag only.

## Modules

- **api batch** (`BatchService.assignDuplicateGroups`): after the scoring, the
  groups of every concerned vertical are computed whatever the flag, so that
  the master is already stable when the flag is turned on. Excluded pages lose
  their group; a page moved to another vertical keeps it until the batch of its
  new vertical, and the readers ignore a group of another vertical. The batch
  log line `Duplicate groups of vertical ...` gives the counts per vertical
  (groups, pages, canonicalised pages, groups without master, master changes,
  pending challengers, pages left out of a group). It is written in INFO on the `timings` logger
  (`org.open4goods.api.services.BatchService.timings`, next to `Batch of
  vertical ...`), so it shows in beta and production where `org.open4goods`
  is at `warn`.
- **Index mapping**: `duplicateGroup` is declared in `product-mappings.json`
  (`key`, `vertical`, `masterGtin`, `gtins` keyword; `masterId`,
  `challengerId` long; `masterUrl` not indexed; `canonicalised` boolean).
  `canonicalised` is the only member-specific field: `true` on a page that is
  not the master of a group that has one, written whatever the flag
  (GOU-3326), because Elasticsearch cannot compare `masterId` with the
  document id.
- **ui sitemap** (`SitemapGenerationService`): leaves out the canonicalised
  pages of an enabled vertical before applying D2. `logs/stats-sitemap.log`
  counts them per vertical.
- **front-api**: `base.duplicateGroup` (`ProductDuplicateGroupDto`: `master`,
  `masterGtin`, `masterFullSlug`, `alternativeGtins`), only in an enabled
  vertical and with a master. `masterFullSlug` follows `ProductCanonicalUrl`
  (`fullSlugOfSlugs` on the stored slugs of the master), the rule shared with
  the sitemap. `base.indexable` keeps its D2 meaning.
- **front-api product lists** (`SearchService`, GOU-3326): the category page,
  the search with or without vertical, the global search and the suggest leave
  out the pages with `duplicateGroup.canonicalised` whose group was computed in
  their own vertical, for the verticals that enable the canonical (same rule as
  `base.duplicateGroup`, `front.master-canonical.enabled-verticals` included).
  The clause is in the base query, so the total and the facets follow it. A
  page whose GTIN is typed as the whole query stays listed. The page itself
  stays served at its URL. In the joined view (`joinedOffers`, GOU-5504), `modelGroup.head = false` replaces
  `duplicateGroup.canonicalised`: only the pages joined to another one leave the lists, and an unproven page comes back.
- **frontend** (`app/utils/seo/product-canonical.ts`, `product-robots.ts`,
  `ProductPage.vue`): the `<link rel="canonical">` and `og:url` of a non
  master page point to `masterFullSlug`, without `noindex`, in the server HTML.
  The master page shows "Aussi référencé sous les EAN : ..."
  (`ProductAlternativeGtins`) under the hero, reduced to the proven ones when
  the near models are on (see "Near model"). Without `base.duplicateGroup`
  the page is unchanged.

## Same product proof

ADR [0027](../adr/0027-same-product-link-and-proof.md) (GOU-5502). A duplicate group is a list of candidates, not a
proof. `BatchService.assignSameProductGroups` runs right after `assignDuplicateGroups` and judges its pages one by one
(`SameProductGroups`, model). The verdict is stored in `modelGroup` (`ProductModelGroup`). It never changes
`duplicateGroup`, the canonical or the sitemap, nor a score, except in a vertical that shares one ImpactScore per model
([v3-design, section 10](../impactscore/v3-design.md#10-one-score-per-model), none today). The pages and the lists read it
only in a vertical whose flag is on.
Joined pages also carry the [offers of their twins](#offers-of-the-twins) and
[their values for the attributes the page lacks](#attributes-of-the-twins).

- **`CERTAIN`**: an offer title cites the base model, no title of the page raises a doubt, and nothing contradicts the
  pages already joined. Letters and digits only are compared. Up to 3 last characters may be missing, with at least 5
  kept, when the title has no letter or digit right after: `WFQP90141` proves `WFQP901418VM`, `WFQP901414VM` does
  not. A base model under 5 characters is never proven by a title.
- **Product number** (GOU-5881): the titles are compared with the model without its final product number (8 digits or
  more) nor its leading article number (6 digits or more), when they are written apart in `MODEL`: `BDFN26440WC` for
  `BDFN26440WC 7650303977`, `GKP41521` for `GKP415-21_090246151`, `ELVF44C` for `8012098 ELVF44C`. The model stays whole
  when only digits or fewer than 5 characters would be left. The numbers are read by `DuplicateGroupOutsiders`, for both
  uses. The candidate key does not change: two product numbers are two groups. The doubts below are read on the short
  model.
- **Shortened model next to the whole one** (GOU-5887), only in a group with such a number: when a title of any page,
  proven or not, holds the whole cited model, the pages that only cite it shortened are not proven. `BM34WFU48411`
  (white) leaves `BM34WFU48411A` (anthracite). They are `UNPROVEN` without evidence, or `CONTRADICTED` when a measure
  also differs (`BBIE12100X`, 72 L, from `BBIE12100XC`, 66 L). When no title holds the whole model, the shortened one
  still proves (`BDIN38560C` for `BDIN38560CF 7690303877`). The start of a word written after a space does not complete
  the model: `EW6S326A blanc` does not hold `EW6S326ABL`.
- **Titles that disagree** (GOU-5550, GOU-5746): a page is never proven, and stays `UNPROVEN` with the title as
  evidence, when
  - one title cites **another model**: at least 4 characters of the base model at a word start, then any other
    character, in a word holding a digit (`85P8L` for `85P8K`, `OLED65C61LA` for `OLED55C61LA`, `65P8K` for
    `65P89KX1`). A letter where the model has a digit, or the reverse, is not another model past the shortened model
    (a suffix: `HW90BP14357GTUFR`, `TQ55LST7D2025`) nor when the word goes on with the model after one or two added
    or dropped characters (a typo: `100qnedd87b`, `Hcr38s18enpt`, `50qn70b`). Past a word end, the next word counts only when glued by `-`, `/` or `.`, holds a digit and has
    letters and digits where the rest of the model has them (`ELF814-3b` for `ELF8142B7158448000`, `ELF1014-4b` for
    `ELF10142N8009875`); `OLED83G6 4K` still cites `OLED83G64LW`. A word of letters as long as the rest of the model
    (`CI-54177 ST` for `CI54177NF`) cites nothing. A word as long as the model, with letters and digits at the same
    places and one character apart, is another model wherever it differs (`50qv01v` for `50UV01V`). So is another
    product number of the same series, as long and with the same first 4 digits (`EW6S326A 914342347` for
    `EW6S326ABL 914342346`).
    Evidence `TITLE`, name `OTHER_MODEL`.
  - some titles sell a **lot** and others the appliance alone. Evidence `TITLE`, name `BUNDLE`.
  - two titles differ on inches, kilograms or place settings, and no title holds both values. Evidence `MEASURE` with
    the page's own GTIN. Volumes are not compared within a page (total, fridge alone, usable volume). `9/5 kg`, `9+6kg`
    and `250/100 L` give both values; on a washer-dryer, the kilograms of all its titles count for each title.
- **Lot**, in a vertical that lists `sameProduct.bundleTerms` (oven only: hood, hob): a title names one of these
  appliances, or a `+` or `ET` right after the base model adds another model: a word holding a digit within the next 3, after
  short words of letters only (`EH 6427 AD+KCT 97 FI`, `GCH E 610 BL+GCH S 482 60 IS`). A combined
  microwave oven is one appliance: `micro-ondes` is not a term. A title that names a range cooker (`cuisinière`,
  `piano de cuisson`, `range cooker`) describes its own top: `plaque induction`, `plaque de cuisson` and `table de cuisson` are not a lot there,
  a hood or a connected model still is. A page
  whose titles all sell a lot is `CONTRADICTED` by an appliance alone, and by another lot, whose composition the
  titles do not prove the same: evidence `TITLE`, name `BUNDLE`, with the lot and the other page's title. Pages alone
  are judged before lots. Without `bundleTerms`, `+` is not read (`MSZ-HR50VF + MUZ-HR50VF`, a split air conditioner).
- **`CONTRADICTED`** between pages: a measure of the titles differs from a joined page (inches, litres, place
  settings: more than 5 %; kilograms: more than 0.5), and no title value is common to both pages. The values are the
  ones read for the comparison within a page (GOU-5550): `9/6 kg` and `250/100 L` give both values, and kilograms
  over 30 are not read, so a washer at `9 kg` and a washer-dryer page at `9/6 kg` agree. Between two
  different EPREL numbers, a label value also contradicts: attributes of `sameProduct.labelAttributes` in the vertical
  YAML. The same EPREL number proves nothing, since it is often found through the model name.
  Two values that do not measure the same thing contradict nothing (GOU-5856):
  - **washer-dryer**: when a title of either page names one, a page that gives a single capacity does not contradict the
    other on kilograms (`9 kg` washing, `6 kg` drying). Two pages that give both capacities, with none in common, still do.
  - **two label scales**: when only one of the two energy classes has a `+` (`A+++` before 2021, `D` since), the
    attributes of `sameProduct.rescaledLabelAttributes` (class and consumption) are not compared; the others, such as the
    capacity, are. Ovens and air conditioners declare none: their label still runs from A+++ to D.
- **Colour** (GOU-5890), in a vertical that lists `sameProduct.colors` (dishwasher, washing machine, refrigerator,
  oven: white, grey, black and bright colours; `tv`: white and black only): two pages whose titles give two colours are
  `CONTRADICTED`, evidence `MEASURE` named `COLOR` with the family of each page and the other GTIN
  (`SameProductColors`, model).
  - A word may belong to two families: `anthracite` is grey and black, and contradicts neither. A title with several
    colour words keeps the families of the word that covers all the others (`gris anthracite`: grey and black);
    without one it says nothing (`inox et noir`).
  - Each page is compared by the family that most of its titles give, several on a tie (GOU-5894). The pages agree when
    one of these families is common: a single wrong title does not join a white page (5 white titles, 1 grey) with a
    grey one, and a tie agrees with each of its families. A page without a read colour is not contradicted. The evidence
    names the most frequent family of each page, the first of the vertical on a tie.
  - The colour comes after the other evidence, and a joined page that differs by more than its colour is preferred as
    witness: when the first evidence from another page is `COLOR`, the two pages are the same model in another colour.
  - It never replaces the proof: a page whose titles do not cite the model stays `UNPROVEN` when only its colour differs.
  - The pages of the second colour are not joined with each other: a candidate group has one group of joined pages.
- **`UNPROVEN`**: no title cites the model, or the titles disagree, and nothing but a colour contradicts a joined page.
- **Order**: the master page first when it cites the model without doubt, then by GTIN. A doubtful page leaves without
  breaking the group. Only the pages joined by the rule are witnesses against the next ones.
- **Head** (`headId`, `head`): the master page when it is joined, else the first joined page by the master order. A
  separate page is its own head.
- **Relation**: `SAME_PRODUCT` for a page joined with another one, else `UNCERTAIN`, even when it is certain and alone.
- **Corrections**: a [table of verified GTIN pairs](../operations/same-product-corrections.md) overrides the rule.
- **Mapping**: `confidence`, `headId` and `head` are searchable; `evidence` is stored only. Additive: the api puts it at
  its startup, without reindexing. Deploy the api before any other module that writes products.
- **Log** (`timings` logger): `Same product proof of vertical ...` with the certain, unproven, contradicted and
  corrected pages, then the joined groups and pages.
- **Flags**: `sameProduct.enabled` (vertical YAML, `false` everywhere) and `same-product.enabled-verticals` (api and
  front-api, same value) drive the offers of the twins and their readers. The list is empty in production and holds
  `washing-machine`, `dishwasher`, `tv` and `refrigerator` in beta. The proof is computed whatever the flag, except for
  `smartphones` and `laptop`, never concerned. Since GOU-5759, the batch fills `modelGroup` of `smartphones` from the
  commercial name (ADR 0031): relation `VARIANT` or `SAME_PRODUCT`, `lineKey`, `lineHead`, log `Variant lines of
  vertical ...`. Its twins are carried only when `variants.enabled` or `variants.enabled-verticals` turns it on; the
  readers of this section still ignore it. Since GOU-5762, the line head and the variant head are the page with the
  most Google clicks over the Search Console window (`metriks.gsc.window-days`, ending `lag-days` ago), then the master
  order, with its stability rule. The batch reads the clicks once (`ProductPageClicks`: one Search Analytics query on
  the `page` dimension, filtered on the product paths, every page of rows), resolves each URL to its GTIN like the Nuxt
  product route (`SeoTemplate.productGtin`) and stores the clicks of each page in `modelGroup.clicks`, not indexed
  (`null` when they could not be read). Its `timings` line says `Search Console : clé présente, N pages lues (...)`, or
  `clé absente, ordre MASTER_ORDER`, or `clé présente, lecture en échec (HTTP 403), ordre MASTER_ORDER`: without
  clicks, the master order alone elects the heads and the batch goes on.
- **Activation in production**: never before the site that sends `joinedOffers` is online, since the Google CSS feed
  reads the joined offers as soon as a vertical is on and would send a price that the page does not show. Before the site is
  rolled back, turn the verticals off.

### Offers of the twins

In a vertical whose flag is on, each joined page carries in `modelGroup.twins.<MARKET>` the active offers of the other
joined pages, except those out of stock (GOU-5853), each with its GTIN, and their summary: `minPrice` (price, date,
condition), `offersCount`, `conditions` (GOU-5504, `TwinOffers`, model). The summary is searchable, the offers are
stored only. `price` and `offersCount` stay the offers of the page itself, and `gtin` is never set on them. front-api
reads the twins when the caller sends `joinedOffers=true` (`front-api/AGENTS.md`), as the site does, except for open
data (`frontend/AGENTS.md`).

- **Batch**: computed right after the verdicts, from the offers loaded.
- **Pass**: `TwinOffersSweepService` (api, every 10 minutes) computes them again from the index of the vertical and
  writes only the pages that differ, in both indexes. Operation: `api/AGENTS.md`.
- **Dates**: a page is written when an offer comes, leaves or changes, or when a twin was seen again and the copied date
  is over 12 h old. The copy then gives the same answer as the source to the age limits of the readers (48 h, and 24 h
  for the headline offer of Google CSS), without a write at each feed read.
- **Expiry**: an offer that expires within 30 minutes is already left out, so nothing expires between two passes.
- **Skipped group**: a group that the batch is writing, or in which a feed put back the list of GTINs of before the
  batch, is not computed again until its pages agree, at the next batch at the latest. Its copies then keep their old
  price, and an offer can expire in them. The readers drop an expired offer, but show an old price until then. A page
  deleted or moved to another vertical is left out of its group at the second pass that misses it, within 20 minutes.

### Attributes of the twins

With the same flag, each joined page carries in `modelGroup.twinAttributes.<KEY>` the value of a twin for each attribute
it lacks, with its GTIN and its provenance (GOU-5506, `TwinAttributes`, model). Rule: ADR 0027, section 5. The values are
stored only, not searchable. front-api gives them in `attributes.twinAttributes` when the caller sends
`joinedOffers=true`, apart from the attributes of the page.

- **Scores**: written after the scoring, outside `attributes.indexed`. Scores, exclusion causes, filters, open data and
  the MCP server do not see them.
- **Excluded attributes**: those the matrix declares `scope: VARIANT` (`verticals/AGENTS.md`).
- **Between two batches**, the values do not follow the twins, unlike the offers:
  - a twin whose value changes, or that is deleted, excluded or moved to another vertical, keeps showing its former value
    on the page until the next batch;
  - a value whose GTIN is not in `modelGroup.gtins` is never shown;
  - a page that gets its own value shows it at once, and a page that changes vertical shows no value of a twin.
- **Flag off**: front-api ignores the stored values at once, and the next batch removes them.

## Near model

A page that the batch left separate (`relation` `UNCERTAIN`) can link another page of its model (GOU-5753). front-api
gives it in `base.nearModel` (`ProductNearModelService`), on the product page only, when the caller sends
`joinedOffers=true`. The stored verdict is read as it is: no score, list, canonical or offer changes.

- **`CONTRADICTED`**: links the page of the first evidence that comes from another page (`otherGtin`), and tells the
  difference in `difference`. The evidence of the page alone is stored before it and is skipped: the title that cites
  the model, and the doubts, whose measures carry the page's own GTIN.
  - `MEASURE`: name and unit from `texts/edition_<language>.properties` (`near-model.<KEY>`). `LABEL`: name, unit and
    value labels from the attribute matrix, the name without its brackets when they repeat the unit
    (`DIAGONALE_POUCES` only). The numbers are in the format of the edition.
  - `MEASURE` / `COLOR`: the colours differ and nothing else does, so the site says "same model, another colour". Name
    and families from the same texts (`near-model.COLOR.<FAMILY>`).
  - `TITLE` / `BUNDLE`: the stored title of each page, in the French editions only. The batch does not store which page
    sells the lot, sometimes both do, so nothing tells it.
  - `CORRECTION` / `SEPARATE`: the fact only, never its proof.
  - Unknown or incomplete evidence: the link without `difference`.
- **`UNPROVEN`**: never a `difference`. Links, among the other `duplicateGroup.gtins`, the head of the joined pages,
  else the master page, else the first one by GTIN.
- **Other GTINs**: for the same calls (flag on, `joinedOffers=true`), `base.duplicateGroup.alternativeGtins` only keeps
  the GTINs of `modelGroup.gtins`, proven to be the same product, on every page of the group, with or without a
  `nearModel`. No page then shows as its own the GTIN of a page that one of the two calls different; a page left separate
  lists none. The list stays whole while the batch has stored no verdict, or one of another vertical, which
  gives no `nearModel` either. The master page and the canonical path do not change.
- **No link** to a page that is gone, that is now in another vertical or that has no path in the edition. Without a
  valid page, or when the read fails, `nearModel` is absent.
- **Cost**: one request for the other pages, limited to the useful fields, and none when the flag is off, when the caller
  does not ask for it or when the verdict gives no link.
- **Flags**: `sameProduct.nearModel` (vertical YAML, `false` everywhere) or `same-product.near-model-verticals`
  (front-api only; `washing-machine,dishwasher,tv,refrigerator` in beta, empty in prod), whatever `sameProduct.enabled`. `smartphones` and `laptop` are never concerned.
  Rollback: turn the flag off.

## Follow-up after activation

CTO follow-up over 4 weeks: indexed pages, URLs per reference query,
affiliation clicks. Stop threshold: more than 20 % fewer affiliation clicks in
a pilot vertical without more impressions of the master pages. Pilot:
`washing-machine` and `dishwasher`, then `tv`, `refrigerator`, `oven`.
