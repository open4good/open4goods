# Laptop family samples (GOU-3858, P0-12 lot 1/4)

Frozen input of `ModelFamilyResolverTest`: the 2 x 50 laptops sampled for the Extended EPREL POC
(GOU-3273, document `echantillon`, drawn on 30/11 and 01/12/2026, seed 3273) and the family keys of the
registry measure of GOU-3827 (document `mesure-registres`, 07/12/2026).

- `FR`: 50 GTINs of the French repairability index with an offer (49 ASUS, 1 HP).
- `RANDOM`: 50 records drawn at random among the laptops with an offer.

## `laptop-samples.tsv`, one record per line, tab-separated

| Column | Content |
|---|---|
| `stratum`, `n`, `gtin` | stratum and rank of the sample |
| `category` | `LAPTOP`, or why the record has no key: `APPLE`, `GENERIC` (brand or reference not identifiable), `NO_TITLE`, `NOT_A_LAPTOP` (memory kit, all-in-one PC, GTIN shared with a tablet) |
| `brand`, `model` | catalogue brand and model, as read in `products-moustik` (`FNAC FR` is a merchant name, the model is often wrong) |
| `expected` | key expected from `ModelFamilyResolver`, empty without key |
| `measured` | key written by hand in the measure of GOU-3827 |
| `titles` | up to 5 distinct offer titles, separated by ` \|\| ` |

## `expected` and `measured`

The measure kept the family stem (`X1605V`); the resolver keeps the most specific code written (`X1605VA`), so that
P0-12 can tell `FA608UMI` from `FA608UP`. The test checks, for the 82 keys, that the measured key read by the same
rule is compatible with the expected key (`ModelFamilyResolver.compatible`: a code is a prefix of the other, followed
by a letter; a key of several words equals the other). As written, 29 keys are equal, 49 measured keys are a prefix of
the expected one, and:

- `FR` 4, `FR` 14, `RANDOM` 26 (`UX3407`, `X1607`, `X1704`): no title carries the processor letter, which the
  measure added by hand. The key is a prefix of the measured one.
- `RANDOM` 39 (`LATITUDE E7310 2IN1`, measured `LATITUDE 7310 2`): the merchant wrote "Latitude E7310 2in1" for a
  2020 Latitude 7310 2-in-1. The Dell rule keeps the `E` written, because `LATITUDE E7440` (2014) and `LATITUDE 7440` (2023) are
  two families: this key links to nothing rather than to a wrong family. The test asserts that it is not compatible
  with the measured key (`TITLE_CONTRADICTS_MEASURE`).

## `gou-4312-tco.json`, `gou-4312-energy-star.json` (GOU-4312)

Rows of the TCO Certified `certificates.json` (number, status, model name, sales names) and of ENERGY STAR V9
`rxdj-2c88` read on 17/12/2026, as published: the certificates and rows of the 10 TCO or ENERGY STAR links of the
registry measure of GOU-4297 (document `mesure-registres`, QA, 16/12/2026), and neighbours that must link nothing
(Book3 Pro 16 `NP960XFG`, Galaxy Book6 `NP744VJK`, `NP760XJG`, `TMP614-55T-TCO`, `TMP216-51-G3-TCO`). Read by
`LaptopRegistry` in `ReferenceMatcherFamilyTest`; the products are the titles of the beta catalogue, 17/12/2026.

## `gou-4327-energy-star.json` (GOU-4327)

The five ENERGY STAR V9 `rxdj-2c88` rows of the `ThinkPad E14 Gen 7`, read on 17/12/2026, as published: four Intel
machine types share the key `THINKPAD E14 GEN 7` with different TEC (`21U2` 11.0 kWh, `21T9` twice 13.9 kWh, `21SX`
14.5 kWh), the AMD `21T0` does not link an Intel title. Read by `EnergyStarComputersProvider` in
`ReferenceProjectionMachineTypeTest`, with the beta product `199272181576` (row 20 of the measure of GOU-4297) and all
its titles, 17/12/2026.
