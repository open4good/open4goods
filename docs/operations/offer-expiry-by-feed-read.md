# Offer expiry by feed read: read the measure, decide on `on` (GOU-4803)

`api.offer-expiry.by-feed-read` makes an offer expire once a valid read of its
feed no longer gives it, instead of after 48 hours. It has three modes:

- `off` (default): the 48-hour rule, nothing else runs.
- `dry-run`: the display is unchanged. After each valid read, the api counts
  the offers of the feed that would expire and writes nothing.
- `on`: the same sweep removes those offers from the products and recomputes
  their prices.

The rule, the valid read and the settings are described in the
"Expiration des offres par lecture de flux" section of
[api/AGENTS.md](../../api/AGENTS.md). This page covers reading the measure and
deciding when to switch to `on`. It only reads.

## Where the measure is

The api writes one INFO line per feed sweep, logger `FeedReadSweepService`:

```text
Sweep of feed <feedKey> (DRY_RUN, read started at <epoch ms>): 1200 products, 1180 offers,
35 expired (20 shown), 0 updated, 0 noop, 0 failed, 3 of 41 previously expired came back in 850 ms
```

`GET /feeds/expiry` on the api returns the last sweep of each feed since the
api started, sorted by feed key. It needs the admin role, like the other
`FeedController` routes. It returns an empty list in `off`. A feed is
identified by its key (datasource configuration, scheme, host and a hash of
the URL), never by its URL, which can carry an API key.

| Field | Meaning |
|---|---|
| `readStartedAt` | start of the valid read swept, epoch ms |
| `products` | products holding an offer of the feed (`price.offerFeedKeys`) |
| `offers` | offers of the feed seen within 48 hours, shown (`price.offers`) or kept apart (`price.feedOffers`) |
| `expired` | among them, offers seen before the start of the read: they would expire (`dry-run`) or did (`on`) |
| `expiredShown` | the expired offers that are in `price.offers`, so shown on the site |
| `updated`, `noop`, `failed` | `on` only: products written; left as they were because they changed since the sweep read them (the next aggregation applies the same rule) or were deleted; updates that failed |
| `previousExpired` | products with an expired offer at the previous sweep of the feed (at most 10 000 remembered per feed) |
| `cameBack` | among them, products the new read gave the offer of the feed again |

## How to read it

- `expired / offers` is the share of the offers of the feed that a valid read
  no longer gives. Its expected value is the merchant's catalogue turnover
  between two reads.
- `cameBack / previousExpired` is the share of the products whose offer would
  have expired, or did, that came back at the next read. It is an upper bound
  of wrong expiries and mixes three causes:
  - an aggregation batch that failed but still settled the read: the api logs
    `Error while dequeing DataFragments` (ERROR, `DataFragmentStoreService`)
    in the same window;
  - an update lost because two aggregations of the same product read the index
    before the first write (`multiGetForAggregation`);
  - a merchant that removed an offer and listed it again.

  The count is per product. A product whose fresh offer of the feed is in
  another condition also counts.
- A sweep happens only after a settled, valid read. A feed that has no line has
  no valid read: either its read was not settled within `settle-timeout`
  (`WARN ... deferred to the next read`), its volume dropped (`WARN ... makes no
  offer expire`), or its read failed.

## Deciding on `on`

The measure lives in the api process only: a restart (each release) empties
`GET /feeds/expiry` and the products remembered for `cameBack`. A feed gets a
`cameBack` only after two sweeps with no restart in between, so count only
those cycles. `previousExpired = 0` means no previous sweep to compare with,
not a safe feed. Then, per feed, compare `cameBack / previousExpired` with the
ERROR lines of the aggregation over the same window:

- When `cameBack` stays low and does not follow aggregation errors, the
  expiries are real and `on` removes them a full cycle earlier than the 48-hour
  rule.
- When `cameBack` follows aggregation errors, fix the failing batches first: in
  `on`, a failed batch makes its offers disappear until the next read.

Switching modes needs a restart. Reads waiting to settle are lost on restart,
so the first sweep after the restart comes from the first read that ends
after it.
