# mcp-server - AGENTS Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)
> Design and rules: [ADR 0022](../docs/adr/0022-public-mcp-server.md).

## Layout

| Package | Role |
|---|---|
| `tool` | `@McpTool` methods (`NudgerTools`) and the prompts (`NudgerPrompts`), the agent-facing equivalent of controllers |
| `service` | Tool logic (`EcoProductService`), views, links, client channel |
| `client` | front-api HTTP client and its JSON subset (`FrontApiDtos`) |
| `dto` | Tool results returned to agents (`ToolResults`): the public contract |
| `exception` | Agent-facing tool errors (`AgentFacingException`): input, not found, unavailable |
| `config` | Transport, Origin check, HTTP client, throttling, `config.yml` properties |

Layering: `tool -> service -> client`. Every layer may throw an `exception` class.

## Rules

- Read front-api over HTTP only. Never add a dependency on an open4goods internal module,
  Elasticsearch or a database.
- Never map `compensation`, and never hand out a raw merchant URL. Links are
  `LinkService.offerLink` only (`/contrib/<token>?from=/mcp/<client>`): the stored
  `affiliationToken`, else the offer `url` only when it is front-api's `/contrib/` path, as the
  site does (`resolveOfferHref`). The token is already URL-encoded and is appended as is.
- Rank by ImpactScore or price only. A product that is not rated
  (`ImpactScoreView.rated == false`) is never ranked as an eco choice.
- Never log tool arguments that hold user text (`query`). Log the tool name and the GTIN or
  category. Never log the message of a front-api call failure: it holds the request URI, which
  carries the query. Log the operation, the status and the exception classes.
- A tool fails with an `AgentFacingException` subclass only: a French message that tells the agent
  what to do (fix the input, use another identifier, retry later). It carries an empty cause, so
  the SDK, which appends the root cause message, says it once. Never throw
  `IllegalArgumentException` or let a Java message reach the agent (`NudgerTools.guard`).
- Check the size of every free text an agent sends before any front-api call (`InputLimits`).
  Repeat agent text in a message through `InputLimits.echo` only. Pass agent text to front-api as a
  URI variable or in the body, never inside a URI template.
- Every front-api call goes through `FrontApiClient`: its bulkhead caps the concurrent calls of
  both listeners, and it maps the HTTP statuses to agent-facing errors.
- Throttle on the listener port and the servlet path, never on the raw request URI: the router
  decodes it (`/%6Dcp` is `/mcp`).
- The tool call budget (`ToolCallBudget`, ADR 0022, amendment of 2026-12-28) is applied in
  `ObservedServerTransport`, for the client `RateLimitFilter` identified: never compute the address a
  second time. Only a published address range exempts a client (`ExemptRanges`), never a header the
  client writes nor `?client=`. The figures are the owner's.
- Usage is measured in one place, `ObservedServerTransport` (ADR 0022, amendment of 2026-11-28): never
  add measuring code to a tool method. Its outcome follows the failure class recorded by
  `NudgerTools.guard` (`ToolOutcome`), never the error text. Usage events and metric tags never carry
  a tool argument, an address, a raw `User-Agent` or `clientInfo`: only closed values (tool name,
  channel, client family, numeric version, outcome, covered category, buckets). Events go to the
  dedicated `mcp.nudger.fr` Plausible site, never `nudger.fr`, and only with the `prod` profile. See
  [MCP server usage](../docs/operations/mcp-usage.md).
- Tool results that hold merchant links carry `EcoProductService.DISCLOSURE`.
- Every tool declares `readOnlyHint = true`, a French title, and a description in French then in English on a new line, as
  each of its arguments: 1,024 characters at most for a tool, new, used and refurbished named, the same facts in both.
  A price is "meilleur prix parmi les marchands suivis" / "best price among tracked merchants", never the best price
  alone (`ToolContractTest`). Results, errors, prompts and `outputSchema` descriptions stay in French. A tool that writes (alerts)
  needs OAuth first: amend ADR 0022.
- Never expose `impactScoreConfig.yamlPrompt` nor `aiJsonResponse`.
- front-api does not validate filter fields. A filter sent to it comes from a fixed field of the
  code, a sub-category's `activatedFilters` or a key that `list_category_filters` lists
  (`CategoryFilterService`: indexed attributes some product fills in, and brand). Never pass an agent-given field
  through (`excludedCauses` would show moderated products).
- A product of `search_products.notCovered` gives its `offersCount` and `bestOffer`, as `get_product`, from the same
  front-api call: price facts only, never a score, a link nor a `productUrl` (ADR 0022, amendment of 2026-12-29).
- front-api searches French offer names: the texts say so. No English synonym in the index.
- Filters and `minImpactScore` narrow a list; they never change its order.
- front-api filters and sorts on the index, which keeps offers older than two days. `search_products` checks
  `maxPrice`, `condition` and the active offer on the offer it shows (`EcoProductService.OfferCriteria`), whatever
  `activeOffersOnly`. A price order sorts the shown prices and gives them only up to a price that no unread product
  undercuts (`certifiedPriceBound`). Three pages at most, plus one count for a price order; when they run out full, the
  note says the list is partial, never that nothing else exists.
- `find_better_alternatives` gives no alternative to a product without ImpactScore (any `notRatedReason`). Its
  capacity band, price ceiling, active offer (`OfferCriteria`, as `search_products`) and strictly higher score narrow
  front-api's ImpactScore order and never reorder it,
  and `appliedFilters` echoes them. A band is a row of `ProductViewMapper.CAPACITIES`, documented in the README. When
  its pages run out full, it says the list is partial, never that nothing better exists.
- Server instructions, tool descriptions, prompt descriptions and `EcoProductService.DISCLOSURE` state facts: what
  Nudger covers, what a tool returns, which tool gives what. No instruction to the assistant beyond that tool guidance, and no promotion: directories
  refuse text that steers the assistant or promotes products. A prompt's message is the user's own request.
- Prompts are SDK prompt specifications (`NudgerPrompts`, `McpPromptConfig`), never `@McpPrompt`: its callback
  wraps any exception in an error naming the method and its class. A wrong argument throws an `McpError` with
  `INVALID_PARAMS` and a French message. Prompt arguments are bounded and never logged.
- Every `@Cacheable` name is listed in `spring.cache.cache-names` and given as `value`
  (`McpServerApplicationTest` reads `value()` and checks the list).
- A cache keyed on agent input normalizes its key (`CategoryCatalogService.normalizedId`). Never
  cache a failed front-api answer (let the failure propagate) nor an empty one (`unless`). No
  `sync = true` on a cache whose loader calls front-api: the waiters of a failing loader run it
  in turn, outside the bulkhead.
- The MCP gives no commercial calendar (sales, Black Friday): owner decision of 2026-11-28.
- A change to an order seen by agents updates
  [ranking and listing disclosure](../docs/business/ranking-and-listing-disclosure.md).

## Data shown to agents

Agents repeat these figures as facts (ADR 0022, amendment "what agents repeat as facts").

- A product without category (`vertical == null`) is `UNCLASSIFIED`, never `CATEGORY_NOT_COVERED`:
  front-api has not matched it yet, and its category may well be rated. `CATEGORY_NOT_COVERED` is a
  known category that is not enabled.
- Criteria are the keys of the category's matrix (`criteriasPonderation`) only, with
  `relativ.value × 4`, weighted as the api does in methodology 2: spread over the measured criteria.
  Methodology 1 gives no weight (`get_product` nor `explain_impact_score`): its missing-value fallback is not
  exposed, so the matrix weights do not reproduce the score. A brand criterion (`BRAND_*`, front-api
  `impactScoreConfig.brandCriteria`) is an entry of `type: brand` with its source, edition and note "Donnée de
  marque, hors couverture" (GOU-4438) in `explain_impact_score`, `get_product` and `compare_products` (GOU-4451): a brand
  datum, never presented as a product measure. A product without its value does not list it, not even as missing. Never list a composite score
  (`ENERGY_CONSUMPTION`, `DURABILITY`) as a criterion. `get_product`,
  `compare_products` and `explain_impact_score` share the criteria ids.
- A score of methodology 3 (GOU-5825) is never computed nor explained from the matrix: its criteria, points, known
  criteria and possible score are front-api's (`scores.impactScore.criteria[]`, `possibleMin`, `possibleMax`), and the
  scale of a category is front-api's `impactScoreConfig.criteria[]`. The version of a score is the product's
  (`impactScore.methodologyVersion`), never the category's: between the deployment of a version and its batch front-api
  still shows scores of the version before. A category in version 3 without that detail gives the score alone, never
  the weights of the matrix. No tool compares a methodology version: a filter on `scores.ECOSCORE.value` makes
  front-api apply its own rule of the scores shown.
- No level word for a score of methodology 3: `impactScore.positionLevel` and `explain_impact_score.positionLevels`
  are absent, `betterThanPercent` tells the position ("mieux classé que X % des produits notés de la catégorie").
- Prices keep their cents (`round2`). The high price mark is the usual price of the history
  (`ProductViewMapper.usualPrice`, GOU-3000), never front-api's `average`, which a short-lived expensive offer pulls
  up. Since GOU-3215, the median of the shown offer's merchant in front-api's merchant history
  (`newMerchantHistory`, `occasionMerchantHistory`) when it has 3 entries there, not capped: that history mixes every
  merchant's prices, best or not, so the median of all its entries means nothing. Otherwise, in the best price
  history (`bestPriceUsualPrice`): the median of the shown offer's merchant when it has 3 entries and that median
  does not exceed the median of all entries, else the median of all entries. None when the shown merchant has fewer than 3 entries (GOU-3205): the
  median of all entries is then mostly marketplace placeholders, and no figure beats a wrong one; `price_advice`
  then gives `PRIX_BAS` or `DONNEES_INSUFFISANTES` only. `mcp.usual-price-merchant-only: false` restores the median
  of all entries, as the site's `usualPriceMerchantOnly`. Never another merchant's median: in the best price history, a
  merchant records a price only while it holds the best one, so its entries may all be promotions. Never uncapped
  there: an always expensive merchant (a 1,000 EUR marketplace placeholder) would call its own price usual. The site
  applies the same rule; both tests run the cases of `frontend/app/utils/_usual-price-cases.json`. `medianMerchant` and `lastVariationMerchant`
  name the merchants behind `medianPrice` and `lastVariation`.
- The best offer and the offer lists follow `ProductViewMapper.OFFER_ORDER`: front-api returns equal
  prices in no stable order.
- `capacity` reads `ProductViewMapper.CAPACITIES`. It is shown, and `find_better_alternatives` filters on its band;
  it is never ranked on.
- A category search reads `POST /products/cards`. Never add `attributes` to the include of a product
  list: it drags every raw attribute with its sourcing.
- The energy label is the indexed `CLASSE_ENERGY`, never EPREL's raw code (`AP`).
- `impactScore.positionLevel` is front-api's `level`: the level of the product's position in its category
  (`betterThanPercent` against `explain_impact_score.positionLevels`), never a grade of the score out of 20. Its name
  and its schema description say so (owner decision of 2026-11-29).

## Tool contract

A change of a tool name, description, schema or annotation after the directory listing forces a new
review (Claude, ChatGPT): list every such change in the pull request.

- Every tool declares `generateOutputSchema = true`. Every record of `ToolResults` is `NON_NULL`, and
  every component that can be null is `@Nullable` (JSpecify): a required component that is absent
  makes the SDK reject the answer against its own schema, as an error. `ToolContractTest` calls every
  tool with answers full of absent values; extend it with any new tool or result.
- A result component's schema description is a `@JsonPropertyDescription`: Spring AI makes a component with
  swagger's `@Schema` required unless its `requiredMode` is `NOT_REQUIRED`.
- GTINs leave the server as strings (`ProductViewMapper.gtin`), never as numbers.
- The bounds of top-level arguments live in `ToolInputConstraints`, next to the server checks of the
  same bounds. It fails the startup when it names a tool or argument that does not exist. An enum
  lists every spelling the service accepts: the SDK refuses any other before the tool runs.
- `NudgerTools.guard` records that the tool returned (`ToolOutcome.recordReturn`): a call that fails
  after it is the SDK rejecting the result against the `outputSchema`, measured as `internal_error`.

## Build and test

```bash
mvn -o -pl mcp-server verify
```

Tests use `MockRestServiceServer` with front-api payloads in
`src/test/resources/fixtures/`. They are hand-written from the front-api contract (generated
client models, `ProductMappingService`), not captured responses. When front-api changes a
field the tools read, update the fixture in the same pull request and check the tool against
beta.
