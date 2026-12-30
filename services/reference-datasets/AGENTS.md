# Reference datasets

> **Service Guide**: See [/services/AGENTS.md](../AGENTS.md#reference-datasets) for detailed guidance.

**Purpose**: Reads the open reference datasets that carry a GTIN or an ISBN (data.gouv indices,
RappelConso, Safety Gate...) as a stream and keeps one state snapshot per source on disk
([ADR 0021](../../docs/adr/0021-reference-datasets-and-projection.md), amendment of 2026-11-15;
[integration README](../../docs/datasources/integration/README.md) section 3).

## Boundaries

- Package `org.open4goods.services.referencedatasets`. Never depend on `api` (ADR 0007): the
  projection onto `Product` (`ReferenceProjectionService`, `ReferenceMatcher`, scheduler,
  controller) lives in `api`.
- No Elasticsearch index of its own: an index `ref-<id>` is created only when a source plan
  justifies it.
- Codes are validated by the shared `BarcodeValidationService` through `ReferenceGtinService`;
  a provider never filters codes itself.

## Contract

| Type | Role |
|---|---|
| `provider.ReferenceDatasetProvider` | one implementation per source: `id()`, `resolveDownloadUrls()`, `read(Path, ReferenceImportReport)`; `familyPrecedence()` orders the records that name the same family (P0-12), none by default; `datasourceName()` (the id by default), `owns(recordId)` and `retractsWhenDisabled()` serve the sources that share one datasource name (brand sites, ADR 0028; provider in `api`) |
| `model.ReferenceRecord`, `RecordState` | neutral record (identifier, GTINs, brand, models, category, attributes, payload, URL, date, `ACTIVE`/`ENDED`, `retrievedAt` when the source was read before the pass, not hashed) |
| `service.ReferenceSnapshotService` | snapshot `<folder>/<id>.json` (hash and `PROJECTED`/`PENDING`/`ENDED` state per record, row count), diff, `min-rows-ratio` guard before any write, atomic save; `retracted` puts the projected records back to `PENDING`, `delete` ends a confirmed removal; a record reported `unreadable` keeps its entry; the hash carries `PROJECTION_VERSION`, bumped when the projection method changes so that every record is projected again |
| `model.ReferenceImportReport` | lines read, rejections by reason, valid and restricted GTINs, arbitrated duplicates, removed records, abort reason |
| `config.yml.ReferenceDatasetsProperties` | `reference-datasets.<id>.*`, validated at start |

## Providers

| Provider | Source | Notes |
|---|---|---|
| `provider.AbstractDataGouvConsolidationProvider` | base of the data.gouv consolidated indices (plans 01, 02) | stable URL `api/1/datasets/r/{resourceId}`, fallback on the dataset API by schema and title; `download(Path)` through `RemoteFileCachingService`; `CsvMapper`; cell cleaning (tabs, spaces, `ŕ`), latest line per key (default: vertical and `id_modele`; hooks `retainKey`, `isMoreRecent`), producer aliases and own-brand retailers; scores outside [0, 10] counted, not emitted |
| `provider.FrDurabilityIndexProvider` | `fr-indice-durabilite`, TV and washing machine files, vertical from `categorie_produit` | `DURABILITY_INDEX`, `_REPAIRABILITY`, `_RELIABILITY`, `MINAVAILABILITYSPAREPARTSYEARS` (minimum of the durations; none when a `<N` class or a "Non disponible" part is published, except on an optional part named in `OPTIONAL_SPARE_PARTS`: external power supply, software, GOU-4078) |
| `provider.FrRepairabilityIndexProvider` | `fr-indice-reparabilite`, one file, every category | lines keyed by GTIN across categories (laptops, vacuums kept without vertical); duplicates: latest `date_calcul`, then producer over retailer, then `last_modified`; without GTIN, kept only for `dishwasher`, `washing-machine`, `smartphones`, else counted (`CUSTOMS_CODE`, `INVALID_GTIN`, `NO_GTIN_OUTSIDE_VERTICALS`); `REPAIRABILITY_INDEX` (`note_ir`), `MINAVAILABILITYSPAREPARTSYEARS` (minimum); `recordUrl`: scoring table, documentation, producer dataset, consolidated dataset |
| `provider.EnergyStarComputersProvider` | `energy-star-computers`, Socrata JSON of `rxdj-2c88` (plan 14 section 11) | the four laptop types (`Notebook`, `Two-In-One Notebook`, `Ruggedized Notebook`, `Mobile Workstation`), others counted `NOT_LAPTOP`; no GTIN, vertical `laptop`, id `pd_id`; `models`: `model_name`, `model_number` and `processor_brand` as written, never `additional_model_information`; `ENERGY_STAR_TEC_KWH` (`tec_of_model_kwh`), a row without a positive TEC counted `NO_TEC`; `ENERGY_STAR_SPEC_VERSION` `9` on every record (the dataset is V9.0 only, no version field), read as `ENERGY_STAR_CERTIFIED` by the laptop matrix (GOU-4171); `type` in the payload, `date_certified` as source date; no `familyPrecedence`: the full code of the product decides between the rows of one family (`ReferenceMatcher.decidingRecords`) |
| `provider.TcoCertifiedProvider` | `tco-certified`, `certificates.json` of the TCO Product Finder (plan 17) | notebook (`N...`, vertical `laptop`) and display (`D...`, vertical `monitor`, GOU-5621) certificates, desktops counted `OTHER_TYPE`; no GTIN; `models`: the whole `model_name` (not split on its commas, GOU-3861) and each `sales_name`; `brand`: first word of the first sales name (the file has none); `TCO_CERTIFIED_GENERATION` read in the number (`N92...` 9, `N10...` 10), `TCO_CERTIFIED_VALID_UNTIL` (`expiry_date`); status and `certified_on` in the payload; an archived certificate stays an active record but carries no generation, only its end date (displays GOU-5621, notebooks GOU-5644); `absenceRecord("monitor")`: the `not-certified` record (`TCO_CERTIFIED_GENERATION` `0`) written by the EPREL model rule (`eprel-model` of the source, FAMILY sources only); `familyPrecedence`: active, then higher generation, then most recent |

`ReferenceSnapshotService` and `ReferenceGtinService` are plain classes: the application that
runs the projection creates them (snapshot folder under its root folder).

## Configuration

```yaml
reference-datasets:
  fr-indice-durabilite:          # kebab-case, never contains "openfoodfacts"
    enabled: false               # default
    cron: "0 30 4 * * *"         # none: manual runs only
    projection: ENRICH_EXISTING  # default CREATE, refused on an enabled source until P0-11
    min-rows-ratio: 0.8          # default; 0 disables the guard
    match: GTIN_ONLY             # default; or GTIN_THEN_BRAND_MODEL, or FAMILY (P0-12)
    project: [attributes]        # P0-10 whitelist; empty or NONE writes nothing; no price, no category; resources: brand sites only (ADR 0028)
    max-created-per-run: 5000    # default
```

## Build and test

```bash
mvn --offline -pl services/reference-datasets -am install
mvn --offline -pl services/reference-datasets test
```
