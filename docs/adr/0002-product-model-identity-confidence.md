# ADR 0002: Product Model Identity Confidence

## Status

Accepted

## Context

Product model identifiers are consumed across aggregation, EPREL completion,
review generation, official-resource fetching, API responses, and search
validation. The repository already stores a canonical `Product.model()` and
alternate `Product.akaModels`, but model values historically came from several
call sites with different cleaning rules.

The old canonical election also favored the shortest surviving model value. That
made weak candidates from merchant titles or noisy datasource references able to
replace better evidence, and it made sibling variants such as `4D 511` and
`4D 515` unsafe for pre-fetch searches.

## Decision

Centralize model identity handling in `ProductModelCandidateHelper`. All call
sites that persist, promote, rank, or validate model candidates use the shared
normalization, candidate quality checks, and source-aware scoring.

The persisted data shape is unchanged:

- `Product.model()` remains the canonical model.
- `Product.akaModels` remains the alternate model list.
- Existing API fields and storage mappings remain intact.

Model persistence is source aware:

- Code-like manufacturer references can be accepted from normal datasource
  ingestion.
- Named models are persisted only from strong evidence: EPREL, official
  manufacturer metadata, official manufacturer text, confirmed official URL
  tokens, or structured catalogue identifiers.
- Weak title-inferred candidates can participate in searches, but they do not
  promote named models into persisted product identity by themselves.

A technical specification token is never a model, whatever the source or the
vertical (GOU-4316): memory (`DDR5-SDRAM`, `LPDDR5X`, `16GBDDR4`, `PC4-25600`),
Wi-Fi (`802.11AX`), storage (`SSD512GO`, `256SSD`), processor (`I5-6300U`,
`CORE I7-1255U`, `7840HS`, `R5-5500U`, `N4020`, `1135G7`), graphics
(`RTX4060`, `UHD620`), connectors (`HDMI2.1`, `USB3.2`, `BT5.3`), frequency
(`4.7GHZ`), cores and threads (`14C/20T`) and operating system (`WIN11PRO`,
`W11-PRO`). Offer titles repeat these tokens more often than the model, so
title extraction used to elect them. A family token must match the whole
candidate: a model that only contains such a token is kept. A candidate that
starts with `DDR`, `LPDDR`, `GDDR`, `802.11` or `SSD` is refused whatever
follows (`DDR4-3200MHZ`, `SSD-M.2`), and so is a title fragment glued to a
processor, cores, frequency, battery, laptop screen or operating system token
(`I7-6600U-NVIDIA`, `14C/20TJUSQU`, `15.6FHD-INTEL`, `11PRO-RJ45-ORDINATEUR`).
The rule also applies to the EPREL record model. A stored technical model is
removed by the next aggregation; the best alternate model takes its place, or
the product has no model (`missing_model`). Known accepted refusals: HP range
names written without space (`1040G7`) and Roomba codes (`I315040`).

A dimension ends with a unit or nothing (`55X32`, `1920X1080`, `60X60CM`,
`2X400ML`): a reference such as Lenovo `21X0000TFR` or TCL `98X11K` is not a
dimension (GOU-4335). The number after the hyphen of a reference whose first
part ends with a letter and two digits or more is not a measure: Acer
`A515-58M` and `A514-54G` are kept, `2M`, `5KG` and `I3-2328M` stay refused.

Computer category words are never part of a model either (GOU-4328). A
candidate that starts with `PC`, `ORDINATEUR`, `PORTABLE`, `ULTRABOOK`,
`NOTEBOOK` or `LAPTOP` loses these leading words and keeps the reference that
follows when it passes the rules above (`ORDINATEUR PORTABLE T460` gives
`T460`); with nothing valid left (`PC PORTABLE`, `ULTRABOOK`, `PORTABLE-15.6`)
it is refused, whatever the source. Only the leading position is refused, so
`Surface Laptop 7` stays a named model; `ORDINATEUR` and `ULTRABOOK` are
category words anywhere. A shop name made of digits glued to a long word
(`123CONSOMMABLES`) is refused as well. The next aggregation treats a stored
model of this kind like a technical token. Known accepted loss: a named model
that starts with such a word (`Notebook 9 Pro` keeps only `9 PRO`).

Canonical election is deterministic and based on evidence confidence plus
candidate quality. The source priority is:

1. EPREL model identifiers.
2. Official manufacturer metadata and explicit official text.
3. Official URL or resource tokens confirmed by manufacturer content.
4. Structured identifiers such as Icecat, MPN, SKU, or brand part code.
5. Datasource referential model values.
6. Title-inferred candidates.
7. Unknown or weak evidence.

Sibling drift is treated conservatively. Candidates that share a family prefix
but differ in the terminal numeric variant are not promoted from weak evidence.
Pre-fetch search candidates are hardened before use: conflicting sibling
alternates are removed when a canonical candidate exists, and ambiguous sibling
families are omitted when no authoritative winner exists.

EPREL uses the same candidate hardening and model-zone matching helpers. EPREL
GTIN matches remain authoritative, while multiple EPREL sibling variants are
rejected unless scoring or GTIN evidence produces one safe winner.

## Consequences

- Product identity is cleaner before it reaches storage or API consumers.
- Strong official and EPREL evidence can promote readable named models without a
  schema migration.
- Weak merchant-title noise, storage variants, dimensions, pure numeric
  references, and sibling drift are less likely to contaminate canonical models.
- Search and fetch validation use the same hardened candidates as persistence,
  reducing false positives around neighbouring product variants.
- Callers that know the evidence source should use the source-aware
  `addModel(value, source)` or `promoteModel(value, source)` overloads.
