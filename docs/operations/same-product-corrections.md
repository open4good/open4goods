# Same product corrections (ADR 0027, GOU-5502)

The same product rule (`SameProductGroups`, model) decides page by page whether two pages are the same product. The
corrections table overrides it for a pair of GTINs, both ways: `SAME` joins two pages that the rule leaves apart,
`SEPARATE` separates two pages that the rule joins. In a vertical with variants (`smartphones`,
[ADR 0031](../adr/0031-smartphone-variants.md)), a `NAME` line sets the commercial name of one GTIN when the reading of
its titles (`VariantTitles`) is wrong.

- Table: [`api/src/main/resources/same-product/same-product-corrections.csv`](../../api/src/main/resources/same-product/same-product-corrections.csv).
  First pair (GOU-5746): Samsung The Frame `QE55LS03` of 2019 (`QE55LS03RAU`) against `QE55LS03AAU` of 2021,
  that the rule cannot separate, since a title may leave out the last 3 characters of the model.
- A `SEPARATE` line also serves doubt: two references of the manufacturer that nothing proves to be the same appliance
  stay separate (GOU-5876, such as the Candy `/1-47` and `/FR`, two EPREL records with almost equal values). Its
  `comment` then says "two manufacturer references, not proven to be the same appliance", never "different appliance".
  The page only says that the manufacturer lists two references (`product.vigilance.nearModel.separate`).
- Two colours of one model need no line: the rule separates them from the titles (GOU-5890). The Amica line
  (`5906006943363`, steel, and `5906006943370`, white) stays because the first page still carries the label of an older
  model: without the line, the page would show a wrong energy class as the difference.
- Loader and validation: `SameProductCorrectionTable` (api). Location: `same-product.corrections-location`; blank, no
  correction is applied.
- Rule: [duplicate product pages](../architecture/duplicate-product-pages.md#same-product-proof),
  [ADR 0027](../adr/0027-same-product-link-and-proof.md).

## Format

CSV, UTF-8, comma separated, `"` quotes a value that holds a comma. The header is exactly:

```text
gtin,otherGtin,decision,name,vertical,proofUrl,date,proposer,verifier,comment
```

| Column | Rule |
|---|---|
| `gtin`, `otherGtin` | 8 to 14 digits, leading zeros allowed (compared as numbers), two different GTINs. The order does not matter. `otherGtin` is empty for `NAME`. |
| `decision` | `SAME`, `SEPARATE` or `NAME`. |
| `name` | `NAME` only, empty for a pair: the commercial name, such as `Redmi Note 14 Pro 5G`. The page shows it in the case written here. No capacity, no colour. |
| `vertical` | `NAME` only, empty for a pair: the vertical id of the page. Its matrix must declare a variant axis (`smartphones` only today), else the line is refused. |
| `proofUrl` | An `http(s)` URL that proves the decision: manufacturer sheet, EPREL record. |
| `date` | Verification date, `yyyy-MM-dd`. |
| `proposer`, `verifier` | Who proposed, who verified (role and issue). Both required, and different. |
| `comment` | Optional, for the reader only. |

One line per pair; a pair appears once, in either order. One `NAME` line per GTIN. An entry
that breaks a rule is refused at load with an `ERROR` log (`Same product correction refused, line N: ...`) and the others are kept. A file with another header, or
that cannot be read, gives an empty table (error log), and the batch runs with the rule alone.
`SameProductCorrectionTableTest` reads the shipped table and fails on any refused line.

## Effect

- The table is read at the api startup and applied at the next batch.
- For `smartphones`, it acts between two pages of the same variant line (ADR 0031, GOU-5759): `SAME` joins two pages
  whose shade or memory the titles leave unknown, `SEPARATE` keeps two shades apart.
- `NAME` replaces the name read in the titles of that GTIN, before the proof; no other page changes name. The storage
  and memory of the titles are still checked, so the page can stay `UNPROVEN` or `CONTRADICTED`. Every word of the name
  counts, except the brand, the optional family words (`Galaxy`, `Moto`) and the network: write `4G` or `5G` when both
  versions exist. The titles of the page still teach the manufacturer codes and networks to the other pages, as before.
  The line has no effect once the page is in another vertical, or without a brand.
- A pair only acts between two pages of the same candidate group (same vertical, brand and base model,
  `modelGroup.candidateKey`). A `SAME` pair across two groups does nothing: fix the brand or the `MODEL` first.
- `SAME` joins the page to every page already joined with the other one. `SEPARATE` with one joined page keeps the
  page out of the group, even with a `SAME` pair with another one.
- The master page of the duplicate group is judged first. When `SEPARATE` lines set one page apart from several others
  and that page becomes the master, the others stay apart from each other too, unless a `SAME` line joins them.
- The verdict carries a `CORRECTION` evidence with the proof URL. The batch log line
  `Same product proof of vertical ...`, or `Variant lines of vertical ...`, counts these pages (`corrected by the
  table`). For `NAME`, the evidence is named `NAME`.

## Adding a line

1. **Proposer**: finds the pair or the wrong name, reads the manufacturer sheet or the EPREL record of each GTIN.
2. **Verifier** (another person or agent): checks the line from the proof, without the conclusion of the proposer.
3. Add the line in a PR. After the deployment and the next batch, check `modelGroup` on each page.

To cancel a correction, delete its line: the next batch goes back to the rule.
