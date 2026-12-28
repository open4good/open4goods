# EPREL curated matches (lever 9, GOU-4048)

The curated table gives an EPREL registration number to a product that no automatic rule matches: a smartphone whose
regulatory code (`2611FPNFAG`, `CPH2859`) appears nowhere in our data, or an air conditioner sold under its range name
only, found by a web search and verified by someone else. It is one source of matches among the others, kept apart so it can be counted and turned off.

- Table: [`api/src/main/resources/eprel/eprel-curated-matches-v2.csv`](../../api/src/main/resources/eprel/eprel-curated-matches-v2.csv)
- Loader and validation: `EprelCuratedMatchTable` (api); application: `EprelCompletionService`.
- Origin: trial GOU-4025 (document `essai`, §6), verdict GOU-4042, decision GOU-4046. Campaign lot 1 (models 1
  to 10): proposals GOU-4049, verdict GOU-4050, added by GOU-4067; models 11 to 20: proposals GOU-4065, verdict
  GOU-4066, added by GOU-4076 (POCO C81 Pro left out: suffix `Y` not attested by a free source); models 21 to 30:
  proposals GOU-4095, verdict GOU-4096, added by GOU-4196 (realme C100 5G left out: two equal records); models 31 to
  40: proposals GOU-4197, verdict GOU-4198, added by GOU-4624 (3 Redmi Note 17 without network in their titles left
  out: the 4G and 5G records have the same battery and IP). Air conditioners: proposals GOU-5427, verdict GOU-5428,
  74 GTINs added by GOU-5429 (2 refused lines left out), with the model to show.

## Format 2

CSV, UTF-8, comma separated, `"` quotes a value that holds a comma. The header is exactly:

```text
gtin,brand,model,label,eprelRegistrationNumber,productGroup,proofUrl,date,proposer,verifier,source,displayModel
```

| Column | Rule |
|---|---|
| `gtin` | Key: 8 to 14 digits, leading zeros allowed (compared as a number). Leave `brand` and `model` empty. |
| `brand`, `model` | Key when `gtin` is empty: both required, compared in compact form (case, spaces and punctuation ignored) with the catalogue brand and the model candidates of the product. |
| `label` | Commercial name, for the reader only. |
| `eprelRegistrationNumber` | The EPREL number, digits only. |
| `productGroup` | EPREL group of the record (`smartphonestablets20231669`, `airconditioners`). The entry is read only for a vertical with this group. |
| `proofUrl` | An `http(s)` URL that proves the regulatory code of the model, else the EPREL record the verifier read. |
| `date` | Verification date, `yyyy-MM-dd`. |
| `proposer`, `verifier` | Who proposed, who verified (role and issue). Both required, and different. |
| `source` | How the entry was found: method, issue and line, rule applied. |
| `displayModel` | Optional (GOU-5429): verified model, shown on a product that has no model while the match stays. Must be a value a product can store (`ProductModelCandidateHelper.cleanEprelRecordModel`), else the entry is refused. Empty for the smartphones. |

One line per key; a key appears once. An entry that breaks a rule is refused at load with an `ERROR` log
(`EPREL curated match refused, line N: ...`) and the others are kept. A file with another header, or that cannot be
read, leaves the source empty (error log), and the batch runs without it. `EprelCuratedMatchTableTest` loads the
shipped table and fails on any refused line, so a bad entry fails the PR.

A change of columns is a new format: new file name (`-v3`), loader and this page updated in the same PR. Format 2
(GOU-5429) is format 1 plus `displayModel`, last; the entries of format 1 are unchanged.

**Equivalent records.** A key carries one number. When EPREL holds two records of identical attributes (apart from
the identifier and the dates) for the same phone, keep the one the proofs name, else the lowest number, and cite the
other in `source`. Trial case: moto g06 power, `2445066` (XT2535-13) and `2348185` (XT2535-9): `2348185` is kept,
because the reference sold under the GTIN (LDLC `PBA00005SE`) has no NFC, as XT2535-9 (verdict GOU-4042, #5).

## Application in the batch

Switch `eprel-matching.curated-matches`, file `eprel-matching.curated-matches-location`. Off in the Java default
(`EprelMatchingProperties`), on in `application.yml` (prod) and `application-beta.yml` since the beta proof of the
removal path (on, off, on again; GOU-4269, GOU-4439). Turned off without a release by the environment variable
`EPREL_MATCHING_CURATED_MATCHES=false`.

- The table comes **last**, after every rule of `EprelCompletionService` (ADR 0001), ambiguity rejections included:
  a product the rules match keeps their match, even when the table names another number.
- The GTIN is looked up first, then the catalogue brand (not a brand that only EPREL gave) with each model
  candidate; two entries for one product give no match.
- The record is read by its number in the EPREL groups of the vertical; withdrawn or absent, there is no match (warn
  log). A model of the product is never replaced, and the aggregation does not add the record model to the product either
  (GOU-4195): otherwise the rule by model would find the record again before the table, and the match could no
  longer be removed.
- **Model to show** (GOU-5429): a product without model is excluded (`missing_model`), so its match alone would not
  publish it. The match writes the `displayModel` of its entry on such a product (`Product.adoptCuratedModel`), marked
  by `datasourceCodes["model.curated"]` (technical code). It is shown and proves nothing: the matching rules read
  `Product.provenModel()`, which leaves it out, and it is never an alternate model. It leaves with the match. A model
  from another source, even the same value, takes its place. An entry whose `displayModel` changes is read again at
  the next batch.
- A model or a brand the product learned from a table match proves nothing to the rules: before each search, the
  product forgets the record model (alternate or canonical model) and the brand that only EPREL gives, whenever it
  holds the record of its trace, or the record its entry gives without a GTIN match. The aggregation offers the
  record brand again while the table matches. A product matched by its GTIN keeps everything.
- Trace: the product keeps `datasourceCodes["eprel.curatedMatch"] = <number>` (technical code, never listed as a
  public source). `eprel-match.log` counts these matches per vertical (`byTable=`, also in `byGtin`/`byModel`) and
  the gauge `eprel.match.matched.table`.
- **Turned off**, or the entry removed or changed: at the next batch, every product with that trace is searched
  again, whatever its refresh window; without another match it loses its EPREL data. Other matches are left alone.
  A search that fails (Elasticsearch timeout) keeps the match and its trace, so the next batch can still remove it.
  A product without offers is not completed by the batch: it keeps its match and trace until it has offers again.
- Matches made before GOU-4195, which the rule by model took over once the trace was removed (beta, 10 to 12/12/2026),
  are found again by their entry while the table is on: such a product, holding the model of the record its entry
  gives, is searched again at the next batch and goes back to the table.
- Turned on, or an entry added: the product left without match changes its search signature and is searched again at
  the next batch.

## Adding entries

1. **Proposer** (the agent of the campaign, or Dev): for each product, finds the regulatory code by a web search
   (free sources only), the candidate records in `eprel-products` (prod connector, group, model, supplier), and checks
   the record attributes (battery, IP, release date, foldable) against the public sheet of the model. Proposes only
   at 95 % certainty or more; otherwise abstains (an abstention is not written in the table).
2. **Verifier** (QA, or an agent other than the proposer): checks each proposal blind (the commercial name only, not
   the proposer's code or URLs), reads the EPREL record, and gives a verdict per line (`juste`, `faux`,
   `indéterminé`) in an issue document.
3. **Dev**: adds the `juste` lines only, one line per GTIN of the proposal (a proposal covers a group of GTINs; the model
   candidates are the catalogue references, such as `PBA20014SE`, rarely the commercial name, so a brand and model
   key would miss most of them), with the `displayModel` when some of these products have no model (the
   `modelIdentifier` of the verified record), the proposer, the verifier, the verification date, a proof URL and the
   source (issue and line). PR reviewed per the gate of the card; `EprelCuratedMatchTableTest` must pass.
4. After deployment, the `byTable=` count of `eprel-match.log` shows the new matches. On the first batches of a
   campaign, follow the error rate (GOU-4025 §7: stop beyond 5 %).

To remove a wrong match: delete or correct its line; the next batch removes it. To remove them all at once:
`eprel-matching.curated-matches: false` (environment `EPREL_MATCHING_CURATED_MATCHES=false`).
