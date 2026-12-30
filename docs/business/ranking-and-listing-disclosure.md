# Ranking and listing disclosure (art. D111-6 C. conso)

A comparison site must publish, in a section reachable from every page, the
default ranking criteria for products and offers, the conditions for listing
merchants and whether a payment influences the ranking (article D111-6 of the
French consumer code). On nudger.fr this is the "Classement et referencement"
page (GOU-1995):

- route `ranking-and-listing`: `/classement-et-referencement` (fr-FR),
  `/ranking-and-listing` (en-US), in `frontend/shared/utils/localized-routes.ts`;
- page `frontend/app/pages/ranking-and-listing/index.vue`, texts under
  `rankingPolicy` in `frontend/i18n/locales/*.json`;
- linked from the footer (`TheMainFooterContent.vue`), from the note under the
  list of the category and search pages (`CategoryResultsNote.vue`, GOU-4708)
  and from the "Liens d'affiliation"
  paragraph of the legal notice (`frontend/server/utils/static-full-pages.ts`);
- listed in the sitemap through `LOCALIZED_ROUTE_PATHS`.

The "Pages Question" section (`rankingPolicy.sections.questionPages`) describes
how a Question page (ADR 0023)
picks its products: an agent selects them from the MCP server data, `api`
rejects a GTIN without an active offer or without a rated Impact Score, and
the page only shows widgets built from GTINs, so no commission, programme or
merchant decides the products or their order.

The "Assistants IA (serveur MCP)" section describes the public MCP server
([ADR 0022](../adr/0022-public-mcp-server.md)). The install page for that
server is the `ai-assistant` route (`/assistant-ia`,
`frontend/app/pages/ai-assistant/index.vue`), whose transparency block repeats
the same rules.

## Reserved first places

The default sort of a category reserves its first places to the products whose
criteria are filled in enough (GOU-5744, `docs/impactscore/v2-design.md`, 2.4):
in beta since GOU-5766, in production since GOU-5768, in every vertical with a
`v2.reservedPlaces` block (all the rated ones except `air-conditioner`). The
public page describes it in `rankingPolicy.sections.defaultSort.reservedPlaces`
and `rankingPolicy.summary.items.defaultSort`; the sentence above the list of
the category is `components.impactScore.v2.reservedPlaces`.

The paragraph states the values of the blocks (10 places, 80 % of the weight) and
the one vertical left out: change it, and `RANKING_POLICY_UPDATED_AT`, with any
change of `v2.reservedPlaces` or of `impactscore.reserved-places-verticals`.

Every list "best ImpactScore first" of a single vertical follows that order
(`ReservedPlaces` of front-api), so its texts say "best ranked", never "best
rated" or "the N best scores": `rankingPolicy` (brand page `p3`, alternatives
`p1`, choice assistant `p2`, MCP server `p1` and `p2`), `topRatedInset.lead` and
`leadNoTotal`, `brands.page.topProducts.title`, `blog.article.productWidget.title`
and the MCP page (`aiAssistantPage.tools.items.searchProducts`,
`example.answer.intro`, `transparency.items.affiliation.p2`). The pastille label
`components.impactScoreNote.ariaRanked` reads "better ranked than", and the
static descriptions of the MCP tools `search_products` and
`find_better_alternatives` (`NudgerTools`, checked by `ToolContractTest`) say
"the site's ImpactScore order" and point to `rankedBy`, which names the reserved
places of the category. A comparison (`compare_products`) still names the best
score, not the best rank.

Turning the rule off follows `docs/impactscore/decisions.md` ("Retour arrière")
and brings these texts back in the same pull request as the front-api value.

## Top 5 of the category hubs

The editorial block of a category hub (`/smartphones`, `/televiseurs`...,
`CategoryHubEditorial.vue`, GOU-2716) shows a Top 5 taken from the hub listing
in its default order (Impact Score, descending), rated products only. It shows
one line per model (GOU-4605): two products are one model when their brand and
model match once normalized (case, accents, spaces and punctuation ignored,
`frontend/app/utils/_distinct-models.ts`, the rule of `ModelVariants` in
`mcp-server`), whatever their colour or storage. Unlike the MCP, the capacity
does not split a model. The line shows the best ranked variant, the first in
the listing order, and the order of the ranking is never changed. A product
without brand or model is never grouped. When the first page of the listing
holds fewer than 5 rated models, the next page of the same listing completes
the Top 5, once. No commission, programme or merchant takes part. The public page describes
this Top 5 in its default sort section (`rankingPolicy.sections.defaultSort.hubTop`).

## Brands rated in a category

The ImpactScore page of a category (`/<category>/ecoscore`, section "Marques
notees dans cette categorie", `CategoryBrandRanking.vue`, GOU-4664) lists the
brands of the category from front-api `GET /brands?verticalId=`, in its order.
A brand's score is the mean ImpactScore of its rated products in the category,
rounded to two decimals. Only the products the category page lists count
(`SearchService.verticalProductsQuery`: at least one offer, updated recently,
not excluded), so a rated product without offer is left out. Only brands with
at least `minRatedProducts` (5) of these products are listed. Brands are
ordered by that score, descending, then by name; equal scores share the rank
and the next rank is skipped (1, 2, 2, 4).
The page shows the score with its two decimals, the precision of the ranking.
No commission, programme or merchant takes part. Each brand links to its page
only through the slug front-api gives.

The block is in production since 20/12/2026 (GOU-4608), in every edition. The
public page describes it in its "Classement des marques" section
(`rankingPolicy.sections.brands`).
The section states the threshold of 5 products: change it with
`BrandScoreService.MIN_RATED_PRODUCTS`.

## Best rated products of a brand page

Each category of a brand page (`/marques/<brand>`, `BrandVerticalCard.vue`,
GOU-5589) links at most 5 product pages of the brand, as plain `<a href>` that a
search engine follows (the filtered category link keeps its `#` state). front-api
gives them in `BrandVerticalDto.topProducts` (`BrandTopProductsService`):
the brand's rated products of the category by the rules of the brand score
(`BrandScoreService.ratedProductsQuery`, every raw `BRAND` value merged into the
brand), in the order of the vertical list (reserved first places, then decreasing ImpactScore) then GTIN. A product is kept only with an
active offer on the edition's market (`ProductIndexability.isActiveOffer`) and
a page the product sitemap lists (`ProductIndexability.isIndexable` through
`EditionIndexingService`, not `ProductDuplicateGroups.isCanonicalisedDuplicate`).
One page per model: same brand and model once normalized (the rule of the hub
Top 5), same duplicate group or same joined model (`modelGroup.headId`); the
best ranked page stands for it. The duplicate group (same brand and base model)
counts whatever the proof on its pages (`modelGroup.confidence`), because the
sitemap rule does the same: where `masterCanonical` is on, a page of the group
that is not the master is left out, proven or not. The public text therefore says
"pages that we attach to the same model", never "the same product". No commission, programme or merchant takes
part. A category without such a product shows no block.

The products are read by pages of 40 in this order until 10 distinct models are
kept (5 shown, 5 spare) or the products are all read, at most 10 pages: past 400
products, the block may show fewer models than the brand has, and front-api logs a
warning. The result is cached per brand, category and edition and reloaded off the
request thread (`front.brands.score-cache-ttl`,
`front.brands.score-refresh-interval`); a product whose offers expire in the
meantime leaves the list at once. The public page describes it in
`rankingPolicy.sections.brands.p3`.

## The text describes the code

The page is a public statement: it must stay true to the code. Update its
texts and `RANKING_POLICY_UPDATED_AT` in the same pull request as any change
to one of these behaviours:

| Behaviour described | Code |
|---|---|
| Default listing sort (ImpactScore, descending) | `frontend/app/utils/_category-initial-sort.ts`, `CategoryPage.vue` (`PRIMARY_SORT_STRATEGY`) |
| Reserved first places of the default sort: 10 places to the best scores among the products whose filled-in criteria weigh at least 80 %, then the score order; whole category, filtered lists keep the order; air conditioners aside | `v2.reservedPlaces` of `verticals/.../impactscores/<vertical>.yml`, `impactscore.reserved-places-verticals` (api and front-api), `ReservedPlaces` and `SearchService` (front-api) |
| Unrated products last, GTIN tie-break | `ProductController.sanitizeSort`, `SearchService.withStableTieBreak` (front-api) |
| Top 5 of the category hubs: rated products of the default order, one line per model (brand and model normalized, capacity does not split), best ranked variant shown, order unchanged | `frontend/app/components/category/CategoryHubEditorial.vue`, `frontend/app/utils/_distinct-models.ts` |
| Brands rated in a category: mean ImpactScore of the brand's rated products listed on the category page (with an offer), at least `minRatedProducts` of them, descending, then name, equal scores share the rank, no commission input | `BrandScoreService`, `BrandPageService.ranking` (front-api), `frontend/app/components/category/CategoryBrandRanking.vue` |
| Best rated products of a brand page: rated products of the brand score, order of the vertical list (reserved first places, then ImpactScore descending) then GTIN, active offer and page in the sitemap, one per model (brand and model normalized, duplicate group, joined model), at most 5, no commission input | `BrandTopProductsService` (front-api), `frontend/app/components/domains/brands/BrandVerticalCard.vue` |
| Other sorts | `ProductDto.ProductDtoSortableFields`, `SearchService.resolveVerticalFields` |
| Price used for sorting (lowest, new and used) | `PriceAggregationService.computeMinPrice` (api) |
| Search relevance and suggestions | `SearchService.globalSearch`, `OFFER_NAMES_DENSITY_SCRIPT` |
| Highlighted offer and offer list order | `OfferFreshnessService.headlineOffer`, `AggregatedPrices.sortedOffers`, `ProductHeroPricing.vue`, `ProductPriceSection.vue` |
| Alternatives and choice assistant | `ProductAlternatives.vue`, `NudgeToolWizard.vue` |
| Merchant sources (joined affiliate programmes) | `services/feedservice`, `feed.*` in `api/src/main/resources/application.yml` |
| Amazon search link (no offer only) | `AmazonSearchLinkService` (front-api) |
| Question pages: products chosen by the agent from the MCP, ranked by Impact Score or price, each with an active offer and a rated Impact Score; shown with the category product card, no commission input | `frontend/app/components/questions/QuestionArticleView.vue`, `ProductCardEmbed.vue`, article validator in `api` (ADR 0023 §4) |
| AI assistants (MCP server): Impact Score order of the site (reserved first places first) or price order, unrated products left out of Impact Score rankings, best rated in a comparison, relevance for site-wide search; price order on the highlighted offer (of the requested condition), ascending, equal prices by GTIN, given up to a price no unread product undercuts; price ceiling, condition and active offer checked on the highlighted offer, never reordering; better rated alternatives of a rated product (same category, strictly higher Impact Score, similar capacity when known, best new offer up to 120 % of the product's by default when the product has a new offer) in the Impact Score order of the site; highlighted offer: the cheapest offer with a tracked link, equal prices by merchant name; one line per model in a list (same category, brand and model, and same capacity or storage when the category has one; a product without brand or model is never grouped, one without capacity joins its model only when the list holds that model in a single capacity), led by the first variant of the order, the others given by GTIN, never reordering | `EcoProductService.searchInCategory` (`OfferCriteria`, `PRICE_ORDER`, `certifiedPriceBound`), `compare` and `globalSearch`, `BetterAlternativesService.find`, `ModelVariants`, `ProductViewMapper.OFFER_ORDER` and `CAPACITIES` (`mcp-server`, ADR 0022) |

Any change that would let a commission, an affiliate programme or a merchant
change an order (a "sponsored" slot, a boost, a sort on `compensation`) changes
the legal text: raise it to the CTO before merging.
