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
    article number before it do not separate pages. In the group of a TV model
    (it starts with a screen size), a code that starts like a characteristic is
    read as a model (`85P8L` is another product than `85P8K`, GOU-5494), unless
    it is a chain of specifications (`24V230V`, `55LED4K`).
  - Finish code: when the model ends with the finish code of a range (VALBERG
    `967847 SBS 532 F X625C`), the designation written before the finish code
    is compared (`SBS 548 E` is another product than `SBS 532 F`). A model that
    only has the shape of a finish code (`STL262D`) can be a whole model: the
    characteristics written before it (`60 cm`, `44dB`, `262 L`) are then not a
    designation (GOU-5494).
  - Not an appliance: the best price is under a tenth of the median price of
    the vertical, and no page at a normal price has the same GTIN company
    prefix (first 7 digits). Case of a CD or a spare part whose offer has the
    title of the appliance.
  - A price alone never separates two pages: a refurbished product stays with
    the new one. A page without title, or without model code in its titles,
    stays in its group.
  - Known limits: a title that writes the model of a close variant differently
    can stay grouped (`BS 48SB6-S` with `GD48SB6S`), and the pages left out are
    not grouped again under their own model: the `MODEL` must be fixed. A `MODEL`
    that names no product (`12V-220V`) groups several sizes, and a title
    that only lacks a variant word (`A400` for `A400 Pro`) counts as a shortened
    model and separates nothing.
    Colours that share one `MODEL` are one group.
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

- `masterCanonical.enabled` in the vertical YAML, `false` in `_default.yml`.
  A vertical is turned on by a separate PR, after a beta check.
  Turned on: `washing-machine` and `dishwasher` (GOU-2860, beta check of
  30/11/2026), `tv` and `refrigerator` (GOU-5494, groups checked in beta by
  GOU-5386, lists and canonical to check in beta after the first batch).
- Rollback of a vertical: `masterCanonical.enabled: false`. The groups stay
  computed, the pages come back in the lists at the next start of front-api
  and in the sitemap at its next generation.
- `smartphones` is never concerned (`ProductDuplicateGroups.EXCLUDED_VERTICALS`,
  true variants of capacity and colour, option b), whatever its flag.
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
  stays served at its URL. The lists only show pages with an offer: when the
  master loses its last offer but keeps an ImpactScore, or is excluded, its
  group is out of the lists until the batches elect another master (two
  batches in the first case, one in the second). The master is elected on the
  French offers (`MASTER_MARKET`), for every edition. The offers of a group
  are not merged: the price of the master page is that of its own offers, and a
  lower price on another page of the group is out of the lists.
- **frontend** (`app/utils/seo/product-canonical.ts`, `product-robots.ts`,
  `ProductPage.vue`): the `<link rel="canonical">` and `og:url` of a non
  master page point to `masterFullSlug`, without `noindex`, in the server HTML.
  The master page shows "Aussi référencé sous les EAN : ..."
  (`ProductAlternativeGtins`) under the hero. Without `base.duplicateGroup`
  the page is unchanged.

## Follow-up after activation

CTO follow-up over 4 weeks: indexed pages, URLs per reference query,
affiliation clicks. Stop threshold: more than 20 % fewer affiliation clicks in
a pilot vertical without more impressions of the master pages. Pilot:
`washing-machine` and `dishwasher`, then `tv` and `refrigerator` (GOU-5494).
`oven` waits: its groups mix bundles and colours.
