# Same product corrections (ADR 0027, GOU-5502)

The same product rule (`SameProductGroups`, model) decides page by page whether two pages are the same product. The
corrections table overrides it for a pair of GTINs, both ways: `SAME` joins two pages that the rule leaves apart,
`SEPARATE` separates two pages that the rule joins.

- Table: [`api/src/main/resources/same-product/same-product-corrections.csv`](../../api/src/main/resources/same-product/same-product-corrections.csv).
  First pair (GOU-5746): Samsung The Frame `QE55LS03` of 2019 (`QE55LS03RAU`) against `QE55LS03AAU` of 2021,
  that the rule cannot separate, since a title may leave out the last 3 characters of the model.
- Loader and validation: `SameProductCorrectionTable` (api). Location: `same-product.corrections-location`; blank, no
  correction is applied.
- Rule: [duplicate product pages](../architecture/duplicate-product-pages.md#same-product-proof),
  [ADR 0027](../adr/0027-same-product-link-and-proof.md).

## Format

CSV, UTF-8, comma separated, `"` quotes a value that holds a comma. The header is exactly:

```text
gtin,otherGtin,decision,proofUrl,date,proposer,verifier,comment
```

| Column | Rule |
|---|---|
| `gtin`, `otherGtin` | 8 to 14 digits, leading zeros allowed (compared as numbers), two different GTINs. The order does not matter. |
| `decision` | `SAME` or `SEPARATE`. |
| `proofUrl` | An `http(s)` URL that proves the decision: manufacturer sheet, EPREL record. |
| `date` | Verification date, `yyyy-MM-dd`. |
| `proposer`, `verifier` | Who proposed, who verified (role and issue). Both required, and different. |
| `comment` | Optional, for the reader only. |

One line per pair; a pair appears once, in either order. An entry that breaks a rule is refused at load with an
`ERROR` log (`Same product correction refused, line N: ...`) and the others are kept. A file with another header, or
that cannot be read, gives an empty table (error log), and the batch runs with the rule alone.
`SameProductCorrectionTableTest` reads the shipped table and fails on any refused line.

## Effect

- The table is read at the api startup and applied at the next batch.
- For `smartphones`, it acts between two pages of the same variant line (ADR 0031, GOU-5759): `SAME` joins two pages
  whose shade or memory the titles leave unknown, `SEPARATE` keeps two shades apart. A `NAME` decision (the commercial
  name of a GTIN) is planned by ADR 0031 and comes with a later PR, with its column.
- It only acts between two pages of the same candidate group (same vertical, brand and base model,
  `modelGroup.candidateKey`). A `SAME` pair across two groups does nothing: fix the brand or the `MODEL` first.
- `SAME` joins the page to every page already joined with the other one. `SEPARATE` with one joined page keeps the
  page out of the group, even with a `SAME` pair with another one.
- The verdict carries a `CORRECTION` evidence with the proof URL. The batch log line
  `Same product proof of vertical ...` counts these pages (`corrected by the table`).

## Adding a pair

1. **Proposer**: finds the pair, reads the manufacturer sheet or the EPREL record of both GTINs.
2. **Verifier** (another person or agent): checks the pair from the proof, without the conclusion of the proposer.
3. Add the line in a PR. After the deployment and the next batch, check `modelGroup` on both pages.

To cancel a correction, delete its line: the next batch goes back to the rule.
