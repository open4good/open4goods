---
title: "ADR 0024: Governed attribute matrices replace attributesConfig"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0024: Governed attribute matrices replace attributesConfig

## Context

A vertical declares its attributes in `attributesConfig` (`verticals/src/main/resources/verticals/*.yml`). In
practice the list is key-only: `VerticalsConfigService.resolveAttributeConfig` replaces each key by its entry in
the global catalog `verticals/src/main/resources/attributes/*.yml` (109 files). An entry with any other field
ignores the catalog as a whole (one case, `air-conditioner`). The catalog mixes two concerns:

- **extraction mechanics**, valid in every category: names, synonyms, parser, mappings, scoring scale;
- **category governance**, which is not: which sources are trusted (`preferredSources`, one global list) and which
  Icecat features feed the key (`referentials.icecat`).

Nothing says what an attribute means in a category, which unit and values it admits, what it is used for, or how
far each source can be trusted for it. Measurements show the cost (GOU-3826, document `justesse-icecat`,
2026-12-07):

- Icecat open gives the right weight and battery capacity on 11 laptops out of 11, but the French repairability
  index matches the registry on 12 laptops out of 26. `REPAIRABILITY_INDEX` still lists `icecat.biz` as a source.
- On vacuum cleaners, Icecat "Poids" and "Puissance d'alimentation max." are not the quantities QA measured
  (weight with or without accessories, maximum versus rated power): 3 and 3 wrong values out of 9 and 5.
- Icecat absence is not evidence: it omits 3 EPEAT and 2 TCO certifications out of 7 and 2.

The owner decided on 2026-12-07 (GOU-3826, document `cadrage`) that each category gets a **governed attribute
matrix** in the manner of Icecat: Icecat is a starting list, each chosen attribute gets a definition, a type, a
unit, admitted values and a source order. The matrix is versioned in the repository and **replaces
`attributesConfig` with no coexistence**. One value per GTIN; product families are out of scope.

Amended by [ADR 0027](0027-same-product-link-and-proof.md) (2026-12-29): one stored value per GTIN, but a page may
display a value of a proven twin and, in ImpactScore version 3 where its vertical is listed, be scored with it.

Amended by [ADR 0028](0028-manufacturer-sites-as-a-source.md) (2026-12-29): `MANUFACTURER` has a datasource, ranked between EPREL
and Icecat.

## Decision

### 1. One matrix file per vertical

`verticals/src/main/resources/matrices/<verticalId>.yml` holds the category's attributes. The vertical YAML no
longer contains `attributesConfig`; the loader fails on startup (and `VerticalYamlValidationTest` fails) if one
does. `_default.yml` keeps no attribute list: the attributes it shares today (15) are written in each matrix by
the migration, so a matrix is complete on its own.

```yaml
vertical: laptop
matrixVersion: 1                # integer, +1 on every change of the file
status: governed                # governed | legacy (see 4)
icecatCategoryId: 151           # replaces VerticalConfig.icecatTaxonomyId in the vertical YAML
featuredValues: [...]           # moved from attributesConfig, unchanged semantics
exclusions: [...]               # moved from attributesConfig, unchanged semantics
attributes:
  - key: WEIGHT                 # catalog key, must exist in attributes/*.yml
    definition:
      fr: "Masse de l'ordinateur seul, batterie incluse, sans chargeur ni accessoire."
    type: NUMERIC               # NUMERIC | BOOLEAN | ENUM | TEXT
    unit: kg                    # canonical unit, required for NUMERIC
    range: { min: 0.5, max: 6 } # NUMERIC: plausible bounds, a value outside is rejected
    allowedValues: [...]        # ENUM: closed list of normalized values
    uses: [DISPLAY, FILTER, SCORE]   # IDENTITY | DISPLAY | FILTER | SCORE
    scope: MODEL                # MODEL (default) | VARIANT: may differ between two GTINs of a model (ADR 0027, 5)
    scoreMinConfidence: HIGH    # required when uses contains SCORE
    sources:                    # ordered; a source class not listed is rejected for this key
      - source: ICECAT
        icecatFeatureId: 94
        confidence: MEDIUM
        evidence: "GOU-3826 justesse-icecat: 11/11, sample too small for HIGH"
      - source: MERCHANT
        confidence: MEDIUM
```

One Icecat feature may be listed by several keys, and the Icecat features of one key are ranked by their order in
`sources[]` (added by GOU-3950: 427 gives `RAM_TYPE` and, ranked before 7696, the LPDDR rule of `RAM_UPGRADEABLE`; 9018 ranked before 9016 for `GPU_MODEL`).

### 2. The catalog keeps mechanics, the matrix owns governance

- The catalog (`attributes/*.yml`) keeps `key`, names, icons, `synonyms`, `parser`, `mappings`, `numericMapping`,
  `titleExtraction`, `valueDerivation`, scoring scale and comparison rules. One key means one quantity everywhere.
- `preferredSources` and `referentials.icecat` leave the catalog and live only in matrices (`sources[]`). EPREL,
  ETIM and Wikidata referentials stay in the catalog for now.
- A matrix entry cannot override a catalog field. A category that needs another quantity gets another key
  (for example `WEIGHT_WITHOUT_ACCESSORIES`), never a local redefinition. The inline override of
  `air-conditioner` becomes a catalog key or a catalog edit in the migration.

### 3. Source classes and confidence

A source class groups datasources: `REGISTRY:<reference-dataset name>` (for example `REGISTRY:fr-indice-reparabilite`),
`EPREL`, `ICECAT`, `MERCHANT` (any feed), `TITLE_RULES`, `TITLE_AI`, `MANUFACTURER`. The resolver from a
datasource name to its class lives next to the loader and is unit-tested.

`TITLE_RULES` and `COMPUTED` stay fallbacks whatever their rank in `sources[]`: they fill a key only when no
other source indexed it. Listing them only lets the key admit their values.

Confidence is declared per attribute and per source, from a measurement cited in `evidence`:

| Level | Meaning | Use |
|---|---|---|
| `VERIFIED` | official registry matched by GTIN | display, filter, score |
| `HIGH` | measured ≥ 95 % right and ≤ 2 % on the wrong product (thresholds of 2026-11-30) | display, filter, score |
| `MEDIUM` | not measured yet, or 80 to 95 % | display, filter; score only if `scoreMinConfidence: MEDIUM` |
| `LOW` | measured below 80 %, or absence not meaningful | display with a mention, never score |

A source missing from `sources[]` is excluded for that key: this is how Icecat stops feeding
`REPAIRABILITY_INDEX`. Raising a confidence level is a PR that cites the measurement.

### 4. `governed` and `legacy` matrices

- `governed`: every attribute has a definition, a type, a unit when numeric, `uses`, explicit `sources` and
  `scoreMinConfidence` for score uses. `VerticalYamlValidationTest` enforces it.
- `legacy`: the output of the migration for the 9 existing verticals. Definitions may be empty, and `sources`
  ends with `- source: ANY` so behaviour is unchanged: the former `preferredSources` order first, then any other
  source. A key added after the migration has no former behaviour to keep and may leave `ANY` out (GOU-5523,
  2026-12-29). A legacy matrix moves to `governed` by its own PR. `laptop` is `governed` from version 1.

### 5. Runtime

`VerticalsConfigService` compiles matrix + catalog into the existing in-memory `AttributesConfig`, so its ~80
call sites in 18 classes do not change in the migration. Two consumers change:

- aggregation rejects a value whose source class is not admitted for the key, and a NUMERIC value outside
  `range` or an ENUM value outside `allowedValues` (logged, counted per source);
- scoring reads `scoreMinConfidence` once per-value confidence exists (5 below).

### 6. Migration in one PR

One PR, generated by a script committed with it, so review reads the script and samples its output:

1. write `matrices/<id>.yml` for the 9 enabled verticals (`legacy`) from `attributesConfig`, `_default.yml`,
   `preferredSources` and `referentials.icecat`;
2. remove `attributesConfig` and `icecatTaxonomyId` from the vertical YAMLs, `preferredSources` and
   `referentials.icecat` from the catalog;
3. loader, model and validation tests;
4. equivalence test: for every vertical, the compiled `AttributesConfig` before and after is equal, key by key
   (order, sources, Icecat feature ids), except the documented `air-conditioner` case.

The size rule of 400 lines does not apply to this PR (owner's decision of 2026-12-07: one PR, no coexistence).
It is level N3, gate CTO then QA. `laptop` arrives after it, as a new vertical with `enabled: false`.

## Consequences

- **Per-value provenance and confidence** (which source gave this value, when, with which confidence) is the
  next step and is not decided here. `ProductAttribute.source` already keeps the datasource; adding confidence
  touches the `products-moustik` mapping, which is `strict`: a sensitive migration with its own card. See
  "Per-value provenance" below (GOU-3941).
- The front shows a mention on `LOW` values once per-value confidence exists; until then no display change.
- The scoring layer ("Extended EPREL") reads `uses: SCORE` and `scoreMinConfidence`; the ImpactScore registry
  (`docs/impactscore/decisions.md`) is not reopened by this ADR.
- Documentation: `docs/VerticalsConfiguration.md` and `verticals/AGENTS.md` describe the matrix in the migration
  PR; the `nouvelle-verticale` skill asks for a `governed` matrix.

## Per-value provenance (GOU-3941, addendum)

Each elected value of `attributes.indexed` carries a `provenance` object (`ValueProvenance`), set by the
aggregation (`AttributeProvenance`, second PR of lot A):

| Field | Content |
| --- | --- |
| `sourceClass` | class of the source, matrix notation (`ICECAT`, `MERCHANT`, `REGISTRY:<id>`, `TITLE_RULES`, `COMPUTED`) |
| `datasource` | contributing datasource (`icecat.biz`, `amazon.fr`, `fr-indice-reparabilite`) |
| `path` | field read at the source: Icecat feature name, registry column, merchant field |
| `icecatFeatureId` | Icecat feature, on an `ICECAT` value only |
| `date` | epoch ms: registry record read (`sourceAttributions.retrievedAt`); last successful EPREL, Icecat or Wikidata call (`datasourceCodes`); latest offer of the merchant; the aggregation for `TITLE_RULES` and `COMPUTED` |
| `confidence` | `sources[].confidence` of the matrix for this class (and Icecat feature) |

Rules:

- The source of the value is the best ranked source (order of the matrix) among those holding the elected value,
  compared as the election does (case, spaces, numbers). No source holds it: no provenance.
- No confidence is invented: a source admitted through `ANY`, a class or an Icecat feature the matrix does not
  list, or a `legacy` matrix (no `confidence`) leaves `confidence` absent. An Icecat value whose feature is unknown
  takes the confidence of its class only when every Icecat source of the attribute declares the same one.
- Neither the election, nor the scores, nor the ImpactScore read it. The product page reads it (GOU-3942): the
  front-api exposes `provenance` (`sourceClass`, `date`, `confidence`) on each `indexedAttributes` entry and
  computes `unverified`, true when the confidence is `LOW` or below the `scoreMinConfidence` of the attribute; an
  unknown confidence is never marked. The key specifications table shows the text "non vérifiée" next to such a
  value.

Mapping: one dynamic template, `attributes.indexed.*.provenance` → `{"type": "object", "enabled": false}`, like
`source`. Kept in `_source`, never searched, one mapping field per attribute key. Additive: existing documents read
back without it, no reindexing (`docs/operations/product-index-mapping.md`).

Options set aside (CTO review of #4156):

- **Typed sub-fields** (`keyword` and `long`, `index: false`): about 6 mapping fields per attribute key instead of
  one, against the limit of 1,500 fields of the index (424 under `attributes.indexed` in production on
  2026-12-08, 88 keys), for no query today. Not a later in-place change: Elasticsearch cannot turn `enabled: false`
  into typed sub-fields on an existing mapping. A filter or an aggregation on the confidence will need a new field
  (another template under another name) or a reindexing of `products-moustik`.
- **A product-level map** (`attributeProvenance.<KEY>`, `dynamic: false`, like `sourceAttributions`): one field in
  total, but the provenance is then read apart from its value and can drift from it (`Product.removeDatasourceData`
  re-elects `indexed` values; there it clears the `provenance` of the re-elected attribute).
- **Provenance per contributing source** (in `source[]`): keeps every candidate, not the elected one, which is what
  the page and the scores need.
