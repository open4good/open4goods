# Verticals Agents Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)  
> This guide **extends** the root conventions with Verticals-specific rules.

This module is part of the open4goods multi-module Maven project.

## Technology

- Java 21
- Spring Boot 4
- YAML configuration resources

## Directory structure

- `src/main/resources/verticals` - vertical definitions
- `src/main/resources/matrices/{vertical-id}.yml` - attribute matrix of each vertical (ADR 0024), `_default.yml` for
  the products without vertical
- `src/main/resources/attributes/{KEY}.yml` - attribute catalogue: extraction mechanics shared by every vertical
- `src/main/resources/eprel-model-aliases/{vertical-id}/*.yml` - brand tables mapping commercial names and part
  numbers to the model registered in EPREL (for example Apple iPhone numbers), loaded into
  `VerticalConfig.eprelModelAliases`
- `src/main/resources/guides/{vertical-id}/{slug}.md` - buying guides of nudger.fr;
  `guides/{vertical-id}/{language}/{slug}.md` - those of another edition (below)
- `src/test/java` - unit tests

## Purpose

The `verticals` module stores YAML configuration describing product verticals.

## ImpactScore tables (GOU-5829)

`docs/impactscore/tableaux.md` holds, for each open vertical, the weights, scales, classes, thresholds, sources and
bounds of the ImpactScore. `ImpactScoreTables` (tests) writes them from the loaded configuration.

- A PR that changes one of these values in `src/main/resources`, or the French name, title or unit of an attribute in
  the tables, regenerates the file, else `ImpactScoreTablesTest` fails. The failure prints the command, also in the document. Never edit a table by hand.
- Exception to rule (c) of "No test pile-up" (root `AGENTS.md`): this test reads documentation. It compares the
  generated blocks only, never the prose around them.
- A new table is one entry of `ImpactScoreTables.TABLES`; any Markdown file of `docs/impactscore/` may ask for a table
  with the markers `<!-- impactscore:<table> <vertical> -->` and `<!-- /impactscore -->`. Opening or closing a
  vertical: add or remove its section in `tableaux.md` by hand, then regenerate.

## Buying guides (ADR 0025)

- The folder of a guide gives its edition: `guides/tv/x.md` is on `fr-FR`, `guides/tv/de/x.md` on `de-AT`. No other
  edition lists it or has it in its sitemap. A `fr/` folder, a language without edition or a deeper folder is skipped
  with a warning. The `language:` tag of the front matter decides nothing.
- The file name is the slug: `/{verticalHomeUrl of the edition}/{slug}`. It starts with a letter and is not the slug of
  a sub-category of the vertical in the same language, which would answer in its place.
  `VerticalsConfigServiceGuidesTest` refuses both.

## Attribute matrices (ADR 0024)

- The attributes of a vertical are listed in `matrices/{vertical-id}.yml`, never in the vertical YAML: the loader
  refuses an `attributesConfig` or an `icecatTaxonomyId` there, and a vertical without matrix, and the application
  does not start. `icecatCategoryId` of the matrix gives the Icecat category of the vertical. When the vertical YAML
  also lists `referentials.icecat`, `icecatCategoryId` must be one of their `categoryId`, else the loader refuses
  the vertical (`-1` or absent means no category and is not checked). `icecatCategoryRequired: true` in the vertical
  YAML drops the vertical of a product that Icecat files in another category (`externalIds.icecatCategoryId`,
  GOU-3919); the loader refuses it without `icecatCategoryId` in the matrix. Rule: `README.md`, "Icecat category
  rule".
- `VerticalsConfigService` compiles matrix + catalogue into the `AttributesConfig` of the vertical: each entry is a
  copy of `attributes/{KEY}.yml`, with `preferredSources` and `referentials.icecat` taken from the `sources` of the
  matrix. A matrix entry never overrides a catalogue field: a category that needs another quantity gets another key.
  The `unit` of a matrix key, and so its `range`, is the `parser.targetUnit` of the catalogue entry when it sets one
  (lengths in cm): the loader refuses another unit (`AttributeMatrixRules.catalogUnitViolations`, GOU-4167). Icecat
  lengths come in mm without unit: `parsers.bounds` of the vertical, equal to the `range`, make the parser read them
  in mm.
  A vertical that rates the same quantity on another scale gets its `numericMapping` from
  `numericMappingByVertical.{vertical-id}` of the catalogue entry (air-conditioner and oven `CLASSE_ENERGY`, A+++ to D; monitor `TCO_CERTIFIED`, with `0` "not certified"); the
  loader refuses a vertical id there without its matrix. It also refuses an unknown field in a matrix.
- One quantity, one EPREL synonym: an indexed attribute keeps one source per datasource, the first one read, so two
  EPREL fields of one key make the value depend on the field order. When EPREL declares a quantity in several fields,
  `EprelCompletionService` derives one raw attribute and only it is a synonym (`batteryEnduranceCycles`;
  `ovenEnergyConsumptionCycle`, the lower oven mode checked against the efficiency index, GOU-4622).
- The catalogue keeps names, synonyms, parser, mappings, scoring and comparison rules. `preferredSources` and
  `referentials.icecat` are refused there; EPREL, ETIM and Wikidata referentials stay.
- A score that the api batch sets and no matrix lists (`BRAND_RELIABILITY`) still has its catalogue entry, without
  synonym: front-api reads its `scoreTitle` there for the sort and filter menus, else the menu shows the raw key
  (GOU-4705).
- A criterion prepared before any version weights it (`DISPLAY_PANEL_FAMILY`, GOU-5821) has its catalogue entry and is
  listed in no matrix: an `asScore` key of a matrix is mapped in `products-v-{vertical-id}` at the api startup and
  served by the category API, weighted or not. The version that weights it adds the matrix line, the weight and, when
  it reads another attribute, its `criteriaValueTables` entry together.
- `featuredValues` and `exclusions` of `matrices/_default.yml` apply to every vertical, before those of its matrix.
  The attributes of `_default.yml` do not: each matrix lists all its attributes.
- `sources` are ranked, first wins a conflict. Source classes: `REGISTRY:{dataset}` (a reference dataset declared
  under `reference-datasets.{id}` in the api `application.yml`: `fr-indice-reparabilite`, `fr-indice-durabilite`),
  `EPREL` (`eprel`), `ICECAT` (`icecat.biz`, one entry per `icecatFeatureId`), `WIKIDATA` (`wikidata.org`),
  `TITLE_RULES` (`offerNames`), `COMPUTED` (`CATEGORY`, `valueDerivation`), `MERCHANT` (any other datasource, a
  missing name included), `MANUFACTURER` (`manufacturer`, the site of the brand: one name for every brand, ADR 0028),
  `TITLE_AI` (no datasource yet), and `ANY` (legacy only, last).
  In the nine open verticals `MANUFACTURER` comes after `REGISTRY` and `EPREL`, before `ICECAT`, `MERCHANT` and `ANY`.
  Never name it alone before `ANY`: it would move ahead of EPREL (`EPREL, MANUFACTURER, ICECAT, ANY`).
  `SourceClassResolver` maps a datasource name to its class; the api builds it from `reference-datasets` and does not
  start when a matrix lists an undeclared `REGISTRY:{dataset}`. In a governed matrix, each class has its own rank:
  `MERCHANT` ranks every datasource the order does not name (`*` in the compiled `preferredSources`), `TITLE_AI`
  holds its rank by its notation, so `[MERCHANT, ICECAT, TITLE_AI]` compiles to
  `["*", "icecat.biz", "TITLE_AI"]` and the merchants win over Icecat, Icecat over `TITLE_AI`. In a legacy matrix, as
  before, only the sources up to the first class without a single datasource are ranked; the next ones are admitted
  without rank.
- One Icecat feature may feed several keys: every key whose `sources` list its `icecatFeatureId` gets it
  (`AttributesConfig.resolveAllFromProductAttribute`, GOU-3950); laptop reads 427 for `RAM_TYPE` and for the LPDDR
  rule of `RAM_UPGRADEABLE`. In a governed matrix, the Icecat features of one key are ranked by their order in
  `sources`: the first one that gives a value wins, the next ones share its datasource (`icecat.biz`) and do not
  vote. In a legacy matrix, the order of the raw attributes still decides. laptop: `GPU_MODEL` reads 9018 (dedicated
  card) before 9016 (integrated graphics); the "Not available" of 9018 is a `deleteTokens` of the catalogue, so 9016
  gives the value of a laptop without a dedicated card.
- `TITLE_RULES` and `COMPUTED` are fallbacks whatever their rank in `sources`: the title extraction
  (`titleExtraction`) and the derivation (`valueDerivation`) fill a key only when no other source indexed it
  (`AttributeRealtimeAggregationService`). Ranking them first does not make them win over a feed, EPREL or Icecat.
- The aggregation rejects a source whose class is not listed for the key, and a value outside `range` (NUMERIC) or
  `allowedValues` (ENUM), the values read from the offer titles (`TITLE_RULES`) and derived (`COMPUTED`) included.
  Each rejection is logged and counted by datasource
  (`AttributeRealtimeAggregationService.rejectedValuesBySource`).
- `status: legacy` (the 9 verticals migrated by GOU-3833): sources in the former order (`preferredSources`, else
  `EPREL` then `ICECAT`), then `ANY`; no definition, no admitted values: the loader refuses a `range` or
  `allowedValues` there (GOU-3910). A key added after the migration may leave `ANY` out: only the listed classes feed
  it (GOU-5523: dimensions of `refrigerator` and `wine-cooler`), and its plausible range goes in `parsers.bounds`.
  `VerticalYamlValidationTest` holds the list of those keys, so a migrated key never loses `ANY` unseen.
  The behaviour of the others is the former one, `AttributeMatrixEquivalenceTest` compares it with the snapshot taken before the migration. A governed matrix has
  no snapshot.
- `status: governed` (`laptop` and every new vertical): each attribute has a definition, a type, a unit when NUMERIC,
  its `uses`, explicit sources each with a `confidence` (`HIGH` with its `evidence`, `VERIFIED` for `REGISTRY` or
  `EPREL` only) and `scoreMinConfidence` when `uses` has `SCORE`. `AttributeMatrixRules` checks it at load and in
  `VerticalYamlValidationTest`. Moving a legacy matrix to governed is its own PR.
- `scope: VARIANT` marks an attribute that may differ between two GTINs of a model (colour, year, warranty): a page never
  takes it from a twin (ADR 0027, section 5). `MODEL` is the default. Declare it on such a new attribute, in `legacy` and
  `governed` matrices alike, and nowhere else (ADR 0028, section 6).
- Increment `matrixVersion` on every change of a matrix. It is a mark for the reader: no score, methodology revision or
  batch reads it.

## Product name of a vertical (ADR 0025)

- `i18n.{language}.productType` is the singular name shown in the product title, written as it is shown
  (`réfrigérateur`, `Kühlschrank`). The German `url.prefix` is a slug (`kuehlschrank`) and is never shown. `ProductSeoMetaServiceTest` (front-api) refuses a vertical without it.

## Value codes and their labels (ADR 0025, section 10)

- A canonical value of a text attribute is a language-neutral code, upper case English (`FREE_STANDING`, `YES`,
  `BLACK`; technical tokens unchanged, without space: `MINI_LED`, `OLED`, `A+++`). Its labels live in the `values`
  block of `attributes/{KEY}.yml`, by language: `values: {FREE_STANDING: {fr: "Pose libre", de: "Freistehend"}}`.
  A label is written as it is shown, in sentence case, technical tokens and brands as they are written (`OLED`,
  `Wi-Fi 6`, `MediaTek`): the SEO title and meta description print it as is (front-api `ProductSeoMetaService`).
  The governed matrix lists codes only (`allowedValues`).
- The former French values stay keys of `mappings` (`"POSE LIBRE": "FREE_STANDING"`), so sources and stored values
  converge to the code. With `tokenMatch`, each code a value can reach is also a token, added at the end of the
  list: a value mapped whole to its code (`mappings` apply first) must still match a token, and the former tokens
  keep their priority. Quote the codes in YAML: `YES` and `NO` unquoted are booleans.
- A new value, criterion or admitted value names a code of `values`, with its `fr` and `de` labels.
- `AttributeConfig.valueLabel(code, language)` reads a label without fallback: a missing language stays missing
  (D13), it never shows the French label nor the code.
- `AttributeValueRules` (checked by `VerticalYamlValidationTest`): in an attribute that declares `values`, each code
  matches `^[A-Z0-9_+]+$` (`+` for the energy classes) and has a `fr` and a `de` label, and the targets of
  `mappings`, the keys of `numericMapping`, `valueDerivation.value`, the `allowedValues` of the matrix and the
  criteria of subsets and sub-categories on `attributes.indexed.{KEY}.value` are codes of the block. The mapping
  target `NC` rejects a raw value (empty placeholder) and is not a code. `unlabelledAttributes` is empty for every
  vertical (GOU-4417): an attribute whose values a vertical names has a `values` block, except a `NUMERIC` one,
  whose values are numbers.
- After a change of codes, the values indexed before it stay until the next aggregation of each product:
  `sanitizeAllVerticals` (Ops) recomputes them from the raw values.

## Translations of the vertical texts

- The language blocks (`i18n:`, `title: {fr, en}`, `scoreTitle:`...) are translated with
  `scripts/translation/translate.py prepare --source yaml` (GOU-5198), see `scripts/translation/README.md`. Once a
  language is listed in `yaml` of `scripts/translation/managed-locales.yml`, a new French text needs it in the same PR.
- A translated product slug (`url.prefix`) is frozen at the first aggregation after its release, like the French one:
  review it before the merge.

## Popular attributes

- `popularAttributes` of a vertical feeds the attribute line of the listing cards, which shows the value without the
  attribute name, in the order of the list. Every entry must read alone ("251 L", "37 dB"): a yes/no attribute
  (`filteringType: BOOLEAN`) is refused by `VerticalYamlValidationTest` (GOU-4956). The same list also feeds the head of
  the product page, the comparator, the alternatives filters, the SEO title and description and the Google CSS details.

## Numeric criteria of subsets and sub-categories

`subsets`, `nudgeToolConfig.subsets` and the `activatedFilters` of
`src/main/resources/categories/{vertical-id}/*.yml` share the same operators, applied as written
by the listing (frontend `_subset-to-filters.ts`, front-api `SearchService`, GOU-2586):

| Operator | Elasticsearch | Bound |
|---|---|---|
| `LOWER_THAN` | `lt` | exclusive |
| `LOWER_THAN_OR_EQUAL` | `lte` | inclusive |
| `GREATER_THAN` | `gt` | exclusive |
| `GREATER_THAN_OR_EQUAL` | `gte` | inclusive |

- Adjacent buckets are half-open: `[a, b)` is `GREATER_THAN_OR_EQUAL a` + `LOWER_THAN b`, and the
  next bucket starts with `GREATER_THAN_OR_EQUAL b`. `LOWER_THAN b` followed by `GREATER_THAN b`
  leaves the products at exactly `b` out of both buckets.
- Reference count for a sub-category (the "Feasibility" comment of its YAML, the "fiche
  pratique" routine): alias `products`, `vertical = {vertical-id}`, `offersCount >= 1`,
  `excluded = false`, plus the `activatedFilters` with the operators above. Without
  `excluded = false` the count overstates the page total.
- `refineGroups`, `refineFilters` and `comparisonCriteria` describe the "Refine your choice" column and the banner
  sentence (GOU-5126). A sub-category or subset removed or renamed is also changed there; `RefineGroupsTest` checks
  every vertical. Rule: `README.md`, "Refine your choice".

## Units and plausible ranges of numeric attributes

- An indexed numeric value is stored in the unit shown on the product page, named by the `unit` (or
  `suffix`) of `attributes/{KEY}.yml`. The frontend appends it after a no-break space and formats the
  number with the locale ("59,5 cm"). Lengths (WIDTH, HEIGHT, DEPTH) are in cm, WEIGHT in kg,
  WARRANTY in years, COOLING_CAPACITY in kW (GOU-2707).
- `UnitAwareNumericParser` converts to `parser.targetUnit`. A value sent without unit is read with
  the first of `parser.unitlessHints` that falls inside the vertical bounds, else with
  `defaultUnitHint`: Icecat sends a width as "600" (mm), EPREL as "60" (cm).
- `parsers.bounds.{KEY}` of a vertical (`min`, `max`, in the stored unit) is the plausible range of
  the attribute. A source outside it does not vote; an elected value outside it is not indexed, so
  neither the product page nor the ImpactScore uses it, and the aggregation log records it. Without a
  vertical bound, `parser.minValue` / `parser.maxValue` of the attribute apply.
- In a governed matrix, `range` of the attribute is the plausible range. When `parsers.bounds.{KEY}` is also set,
  both must be equal (`min` and `max`), else the loader refuses the vertical (GOU-3910): remove the bound or align
  it, never keep two different ranges.
- `v2.criteriaChecks.{CRITERION}` of `impactscores/{vertical-id}.yml` (`min`, `max`, `officialSource`, GOU-4773) is
  passive: only the api post-batch guard reads it and warns on the rated products outside the range, or scored from
  a non-official source while EPREL or a registry gave a value. Unlike `parsers.bounds`, nothing is dropped and no
  score changes, and `methodologyRevision` does not hash it.
  Rules: `docs/ImpactScore_Computation.md`, section 6.
- `parsers.warranty.eprelOnlyWhenPresent: true` (`smartphones`, `monitor` and `tablet`, GOU-3097) makes a readable EPREL warranty the
  only source of WARRANTY: every GTIN of a model gets the warranty of the model. Without one, and in the other
  verticals, the longest warranty of the sources wins.
- `parsers.warranty.eprelIgnoredFromYearsWhenEqualToSupport` (years, 5 in `tv` only, GOU-5122) leaves out an EPREL
  warranty that reaches this duration and equals the support, software update or spare part duration EPREL gives for
  the product: the supplier typed the support duration in the warranty field. The other sources stay; without one,
  the product has no WARRANTY. It is not a cap: 8 years with 7/7/7 is kept. No key, no rule.
- `parsers.warranty.eprelIgnoredBelowRawValue` (value as EPREL gives it, 12 in `smartphones` only, GOU-5666) leaves out
  an EPREL warranty whose raw value is lower: the field is in months, and 3, 5 or 6 may be months or years. Compared
  with the raw value, not with the duration read from it. The other sources stay. No key, no rule.
- `parsers.warranty.fallbackDatasources` (`icecat.biz` in `_default.yml`, GOU-5747) names the sources of WARRANTY that
  count only when no other source gives a readable warranty: Icecat fills a missing warranty and never changes the one
  of EPREL or the merchants, shorter or longer. `fallbackMaxYears` (5 in `_default.yml`) leaves out a value of these
  sources above it: Icecat can give the warranty of one part (10 years on the motor of a washing machine).
- A category or subset threshold on such an attribute is written in the stored unit
  (`dishwasher_45.yml`: WIDTH from 43 to 47, in cm).
- `titleExtraction` in `attributes/{KEY}.yml` reads a numeric attribute from the offer titles when no
  datasource gives a value that can be indexed (GOU-3033). Each distinct title votes with one value
  read by the parser of the attribute; the value needs a strict majority of the titles that voted.
  When the current offers give a value, each merchant votes once instead, with the majority of its own
  titles (GOU-4036).
  The indexed source is named `offerNames`. Rules and options: `api/AGENTS.md`. `STORAGE_CAPACITY`
  uses it, stored in Go (`1 To` gives 1024, plausible range 2 to 4096).
  `excludeMismatchedOffers: true` (default `false`) drops from the prices an offer whose title gives another
  value than the product, when a datasource other than its merchant carries the product value (GOU-4045).
  `STORAGE_CAPACITY` turns it on (GOU-4057), for every vertical that uses the attribute: no vertical overrides
  an attribute. laptop stores the total of its disks while a title gives the largest ("256 Go SSD + 1 To
  HDD"), so turn the flag off or check it before laptop opens.
  `alternativeMaxRatio` (`STORAGE_CAPACITY`: 4) makes a title that offers close values separated by a slash
  ("256 Go/512 Go") give no value, for the vote and the exclusion (GOU-4059).
- `valueDerivation` in `attributes/{KEY}.yml` gives a fixed value (`OUI`) to an attribute that no datasource
  gives, from other signals: raw values of listed attributes (key or raw name), merchant categories, and offer
  titles found in at least `minTitles` distinct titles (GOU-3349). `excludedPatterns` remove a text before the
  other patterns are tried. No signal, no value: the opposite value is never deduced. Rules: `api/AGENTS.md`.
  `OVEN_STEAM_COOKING` uses it; steam is no longer an `OVEN_ENERGY_TYPE` token.
- `valueDerivations` (a list of the same blocks, in priority order) derives one of several codes (GOU-4440): each
  entry with a signal is a candidate and drops the codes of its `overrides`; the value is given when a single code
  remains, else none (merchants that disagree give no value). An entry with `value: "NC"` gives no value and only
  drops its `overrides` (a "combiné" title can veto a one-door value); a code it drops drops nothing itself (GOU-4939). `LOADING_TYPE` and the routing attributes
  `WASHING_MACHINE_TYPE` (washer-dryer over front or top), `FREEZER_TYPE`, `REFRIGERATOR_TYPE` (GOU-4443: `ONE_DOOR`
  added; "combiné" vetoes one-door and table-top, "multi-portes" vetoes American and is not read as a value; GOU-4533: one title "congélateur haut/bas",
  "double porte" vetoes American, one "side-by-side" title is enough; GOU-4701: one "multi-portes", "4 portes",
  "French door" or "cross door" title or category, or `DOOR_COUNT` of 4 or more, vetoes side-by-side; GOU-4936: the
  same signals and one "combiné" or "combi" title veto American, whose merchant category counts only with one
  "américain" title, `categoryNeedsTitle: true`) and
  `OVEN_INSTALLATION_TYPE` (built-in, free-standing cooker; the parent "fours et cuisinières" is excluded) use it;
  the Baromètre SAV families of brands-company-mapping route on them.
  `overridesSources` on an entry (GOU-4448, empty by default) lets a value read in a merchant category replace an
  indexed value whose sources are all listed there; never on a title or attribute signal, never when the derivation
  is ambiguous. `overridesValues` (GOU-4462, empty by default: any value) limits it to the listed indexed values.
  `OVEN_INSTALLATION_TYPE` lists `rakuten.com` on both entries: a built-in category replaces `FREE_STANDING`, a cooker
  category replaces `BUILT_IN`. It has no `FULLY_INTEGRATED`: "Intégré" is `BUILT_IN` for an oven (GOU-5911), while
  `INSTALLATION_TYPE` keeps the two apart.
  `numericRange` (GOU-4505: `attribute`, `sources`, `min`, `max`, bounds included) is a signal read on an indexed
  numeric value; it replaces an indexed value like a category does, and `overridesSourceClasses` (`MERCHANT`) lists
  source classes instead of datasources. `LOADING_TYPE` and `WASHING_MACHINE_TYPE` use the EPREL `WIDTH`: at least
  55 cm is front-loading over top, at most 45 cm top over front; a merchant loading type alone is replaced, and an
  Icecat "Top-load" from 55 cm (GOU-4625: `overridesSources` and `overridesSourceClasses` combine, each source of the
  value being listed in one of them). `WASHING_MACHINE_TYPE` also reads a washer-dryer in the EPREL raw attributes
  `ENERGYCLASSWASHANDDRY`, `RATEDCAPACITYWASHANDDRY`, `ENERGYANNUALWASHANDDRY` and `WATERANNUALWASHANDDRY` (the last two:
  former regulation, GOU-4939), which only washer-dryers carry.
  `eprelGroups` (GOU-4939, empty by default: any product) is a condition, not a signal: the entry counts only when the
  EPREL product group of the product is listed. `WASHING_MACHINE_TYPE`: in `washingmachines*`, an EPREL or Icecat
  `HEIGHT` of at most 100 cm vetoes a merchant washer-dryer; a washer and dryer tower, in the same group, is above the
  `HEIGHT` bounds of the vertical, has no indexed height and stays a washer-dryer. Raising these bounds is safe, the
  100 cm limit still tells them apart.
  Rules: `api/AGENTS.md`.
- The ranked `sources` of a matrix only rank datasources in a legacy matrix: `ANY`, when listed, still lets a source
  not listed win when it is alone. To refuse a datasource for an attribute in every vertical, list it in `excludedSources` of
  `attributes/{KEY}.yml` (GOU-3830): its contributions neither vote nor give a value, and the attribute stays absent
  when it is the only contributor. `REPAIRABILITY_INDEX` excludes `icecat.biz` (wrong on 14 laptops out of 26
  against the FR registry). To refuse it in one vertical only, list it in `excludedSourcesByVertical.{vertical-id}` of
  the same file (GOU-5666): it is added to `excludedSources`, and a vertical id without its matrix stops the startup.
  `WEIGHT` excludes `Boulanger` in `smartphones`, a packaged weight there. A governed matrix refuses a source by not listing its class.

## Text values: mappings and tokenMatch

- `mappings` of `attributes/{KEY}.yml` replace a whole value (after upper-casing and trimming). When
  `parser.tokenMatch` then finds a token inside the value, the token goes through `mappings` too: "NOIR MAT" gives
  the token NOIR, then the code BLACK. Keep one code per meaning, or the filter lists two codes for one colour.
- A `tokenMatch` token only matches a whole word: before and after it, the start or end of the value or a character
  that is neither a letter nor a digit (accented letters are letters). OR is not found in MULTICOLORE, CORAL or
  HORIZON, A not in CLASS, GRIS not in GRISÂTRE. A token that ends with a sign needs no bound after it (A+++):
  "A+++10%" and "A+++E" give A+++. A derived form (NOIRE, ARGENTÉE) or a word written without its
  space (PINKGOLD) needs its own token, mapped to the canonical value: COLOR lists the feminine forms. When several
  tokens are found, the first in the list wins ("NOIR / ARGENT" gives NOIR, then BLACK; "N-ST" gives N); an occurrence that lies
  inside the occurrence of a longer token found in the value is ignored (A in A+++, INTÉGRÉ in SEMI-INTÉGRÉ, OLED
  in QD-OLED; GOU-2998). The list order also orders the values of a `MAPPED` attribute (mcp-server): add a token at
  the end unless that order must change.
- `parser.flagValues` turns yes/no flags into one value: raw attribute name to the value it gives when it is
  "true". For each datasource, the values of its true flags are joined with "-" in the map order, then parsed as
  one value; a datasource whose flags are all "false" gives no value. EPREL sends `CLIMATECLASSSN`, `CLIMATECLASSN`,
  `CLIMATECLASSST`, `CLIMATECLASST`: ST and T true give "ST-T", which `tokenMatch` reads as ST, like the "SN-T" of
  Icecat gives SN (GOU-3031). A "true" outside the flags (`CLIMATECLASS`) is still rejected.
- A yes/no attribute maps `TRUE`, `FALSE`, `Y`, `N`, `YES`, `NO` to `OUI` / `NON` (`BATTERY_USER_REPLACEABLE`,
  `VOICE_AVAILABLE`). Without the `FALSE` mapping, "false" is dropped as an empty placeholder and the filter
  only lists the positive value.

## Factual product summary

- `factualSummary.enabled` (vertical root, `false` in `_default.yml`) turns on the factual summary of the
  product pages; the sentence templates are in `i18n.<lang>.factualSummary` (GOU-2802). Placeholders and
  rules: front-api `README.md`, "Factual product summary".
- A template never names the product, never repeats a block of the page word for word, and stays
  grammatical for every value (no agreement with a variable). Each sentence
  names its subject: no pronoun nor possessive that could stand for the price or the index (GOU-4670). `position`
  has one template per `RankingSituation`; an `advice` tied to a feature sets `attribute` and `values`, any other
  must be true of every product of the vertical (GOU-5104). A vertical is turned on by a separate PR, after the QA check in beta.
- Exception (owner decision GOU-4548, 19/12/2026): the factual summary is extended to every vertical but
  `washing-machine` (control) without a prior beta check; the beta check follows the merge, and the rollback is
  `factualSummary.enabled: false` in the faulty vertical. Lot 1: `refrigerator`, `freezer`, `wine-cooler`,
  `dishwasher` (GOU-4571). Lot 2: `oven`, `air-conditioner`, `smartphones`, `laptop` (GOU-4572).

- `criteria` gives each citable criterion its own sentences in everyday words (GOU-5108): `strong` and `weak`, and
  `zero` when 0 is a strong value ("ne consomme rien en veille"). No internal label, no "le critère", no straight
  quote. Whole sentences that name the product, starting in lower case and without final full stop, so that
  `contrast` can introduce them. A criterion without sentence is never cited: a new criterion of the ImpactScore with
  a unit needs its sentences in `fr` and `en`.
- `factualSummary.usualWarrantyYears` (2 by default) is the warranty that is not worth a sentence (GOU-5108).
- `factualSummary.sizeDependentCriteria` lists the criteria that follow the size of the product (watts of a TV, kWh of
  a refrigerator): compared with the average of all sizes they would mislead, so they are never cited (GOU-5104).

## Canonical to the master page of duplicate pages

- `masterCanonical.enabled` (vertical root, `false` in `_default.yml`) points the pages of the same product under
  several GTINs to one master page: canonical, sitemap, product lists (GOU-2733, GOU-3326). The batch computes the
  groups in every vertical whatever the flag; `smartphones` is never concerned. A vertical is turned on by a separate
  PR, after the beta check. Rule: `docs/architecture/duplicate-product-pages.md`.
- `sameProduct` (ADR 0027, GOU-5502) follows the same activation rule: `enabled` is `false` everywhere, the batch
  computes the proof whatever the flag. `smartphones` and `laptop` are never concerned. A vertical with an energy label
  lists in `sameProduct.labelAttributes` the attributes whose values separate two pages with different EPREL numbers
  (`VerticalYamlValidationTest` checks the keys). A vertical whose appliances are sold in lots lists in
  `sameProduct.bundleTerms` the other appliances a title may add (oven: hood, hob); only those verticals read `+` and
  `ET` after the model as a lot (GOU-5550). `sameProduct.colors` lists the colour words of the titles by family: two
  pages whose most frequent families have none in common are not joined (GOU-5890, GOU-5894). A word that merchants use for two families goes in both
  (`anthracite`); a new family needs its `near-model.COLOR.<FAMILY>` texts in front-api. `nearModel` (GOU-5753), a
  separate flag with the same activation rule, links a page left separate to another one of its model.

## Bundles out of a vertical

- `bundleExclusionTerms` (vertical root, empty by default, `oven` only) lists the words that name another appliance
  sold with the one of the vertical (GOU-5910). A product is excluded with the cause `bundle` when strictly more than
  half of its distinct offer titles name one of them, or add a model after its own with `+` or `ET`
  (`EH 6326 W+KCT 6705 I`): one merchant with a bundle in a normal page changes nothing. The titles are read as the
  same product proof reads them: in a cooker title, the terms starting with `plaque` or `table` are ignored.
- It is separate from `sameProduct.bundleTerms`: there, one title is enough to leave a page unproven, so a word added to
  that list changes which duplicate pages are joined. Never add `micro-ondes`: a combined microwave oven is one
  appliance.
- Before adding a term or a vertical, count the pages it takes out and read them: the exclusion also moves the scores
  of the remaining products. Rollback: remove the list, then run the batch.

## Build and test this module only

From this directory:

```bash
mvn --offline clean install
```

Run only the tests with:

```bash
mvn --offline test
```

From the repository root you can also execute:

```bash
mvn --offline -pl verticals -am clean install
```
