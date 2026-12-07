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
rule is a prefix of the expected key or the reverse. As written, 27 keys are equal, 49 measured keys are a prefix of
the expected one, and:

- `FR` 4, `FR` 14, `RANDOM` 26 (`UX3407`, `X1607`, `X1704`): no title carries the processor letter, which the
  measure added by hand. The key is a prefix of the measured one.
- `RANDOM` 39 (`LATITUDE 7310`, measured `LATITUDE 7310 2`): same, the measure kept the start of "2in1".
- `RANDOM` 8 and 16 (`LATITUDE 5470`, `LATITUDE 7440`): the Dell rule drops the `E` of old Latitudes, because
  merchants also write it on later models (`RANDOM` 39, "Latitude E7310 2in1"). Read by the same rule, the measured
  keys give the expected ones.
