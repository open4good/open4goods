---
title: "ADR 0027: Typed link between product pages, decided on proof"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0027: Typed link between product pages, decided on proof

## Context

One appliance often has several GTINs, hence several pages. `ProductDuplicateGroups` groups the pages of one vertical,
brand and base model (the `MODEL` cut at its first `/`, `.` or `#`) and elects a master page. That group serves
Google and the product lists: canonical, sitemap, one page listed. It joins neither offers nor attributes.

Where the canonical is active (`washing-machine`, `dishwasher`), the lists therefore hide prices: in 25 groups out of
201, the cheapest new offer is on a page that left the lists (production, 2026-12-29, GOU-5494). The key alone is also
too weak to join offers: the same cut is a region on a television, a finish on an oven and sometimes another appliance
on a refrigerator, and a referential `MODEL` or an EPREL number can be wrong (GOU-5381).

The owner decided on 2026-12-29 (GOU-5499): offers are joined first; when in doubt the pages stay separate and linked;
every GTIN keeps its URL; one ImpactScore per model comes later, after a simulation. This ADR covers the first lot
(GOU-5500).

## Decision

### 1. The key finds candidates, the proof decides

The key of `ProductDuplicateGroups.groupKey` only gives **candidates**. `DuplicateGroupOutsiders` still runs first.
Each remaining page is then judged on its own, so a doubtful page leaves without breaking the group.

| Confidence | Rule | Effect |
|---|---|---|
| `CERTAIN` | an offer title of the page cites the base model (letters and digits only, up to 3 last characters missing, at least 5 kept, unless GOU-5887 below) and its titles agree (GOU-5550), and nothing contradicts the pages already joined | joined |
| `UNPROVEN` | nothing contradicts, no title cites the model, or the titles of the page disagree: another model, a lot for some titles only, measures that differ (GOU-5550) | separate |
| `CONTRADICTED` | a measure read in the titles (inches, litres, kg, place settings), a lot against an appliance alone or another lot (GOU-5550) or, between two different EPREL numbers, a label value differs from a joined page, or the most frequent colours of the titles differ (GOU-5890, GOU-5894) | separate |

- A shared EPREL number proves nothing: it is often found through the model name.
- The titles are compared with the model **without its product number** (8 digits or more at the end, written apart)
  nor its leading article number (6 digits or more): titles write `BDFN26440WC`, not `BDFN26440WC 7650303977`
  (GOU-5881). The candidate key keeps the number, so two product numbers stay two groups, and a title that cites another
  number of the same series is a doubt.
- With such a product number, a **shortened model proves nothing once a title of the group holds the model whole**
  (GOU-5887): `BM34WFU48411` is the white washer, `BM34WFU48411A` the anthracite one. When every page cites the short
  model, they name the same appliance and stay joined. Without a product number nothing changes: the end left out is a
  country or version code (`VTD36026 -01`). Rejected: looking for an EPREL record of the short model, which separates
  the same pages with one more read.
- The measures read in the titles feed both comparisons, within a page and between pages (GOU-5550): `9/6 kg` and
  `250/100 L` give both values, and kilograms over 30 are not read (a weight, not a capacity). A washer at `9 kg` and
  a washer-dryer page at `9/6 kg` therefore share a value and are not contradicted. Nor are a washer-dryer
  page and a page that gives one capacity only, `9 kg` and `6 kg`: one may be washing, the other drying (GOU-5856).
- A lot is read only in a vertical that lists `sameProduct.bundleTerms` (oven: hood, hob). A combined microwave oven
  is one appliance, and a range cooker title that names a hob (`plaque induction`, `plaque de cuisson`, `table de cuisson`) describes its own
  top; a hood or a `+` followed by a model still makes it a lot.
- The label values compared are declared per vertical, never in code. So are the ones left out between a class of the
  label from before 2021 (`A+++`) and one of the A to G scale: class and consumption (GOU-5856).
- **Two colours of one model are two articles** (GOU-5890): each has its own price, so the pages do not share their
  offers. The colour is read in the titles, not in the `COLOR` attribute, which is often wrong (the Bomann `VS7258-Inox`
  is `BLACK`). Words and families are declared per vertical, never in code; a dark grey (`anthracite`) belongs to grey and
  to black. A page without a read colour is not contradicted. The most frequent family of each page is compared, several
  on a tie (GOU-5894): one wrong title kept a white page and a steel one joined, with the price of the other. Separating
  by mistake leaves each page its own price; joining by mistake shows a wrong one. The verdict stays `CONTRADICTED`
  with an evidence
  `MEASURE` named `COLOR`; it comes last, so it is the first cross-page evidence only when nothing else differs: same
  model, another colour. Televisions only read white and black, since merchants say grey, black or blue of the same one.
  Rejected: one line of the corrections table per pair (no end to it), and pages kept joined without the offers of the
  other colour (a second kind of group for every reader).
- Pages are compared in a stable order: the master page first when it is certain, then by GTIN. The result does not
  depend on the order of the offers.
- A **corrections table**, a CSV reviewed in a PR like `EprelCuratedMatchTable`, overrides the rule for a pair of
  GTINs (`SAME` or `SEPARATE`), with a proof, a proposer and another person as verifier.

### 2. A typed link, next to the duplicate group

A new root object `modelGroup` is stored on each candidate page by the batch: candidate key, vertical, relation,
confidence, evidence, GTINs joined, head page, and what section 3 adds.

- The relation is `SAME_PRODUCT` or `UNCERTAIN` in this lot. `VARIANT`, `FAMILY` and `BUNDLE` are added by the lot that
  produces them, not before.
- The **head** is the page that answers for the joined pages in the lists: the master page of the duplicate group when
  it is among them, otherwise the first by `ProductDuplicateGroups.MASTER_ORDER`.
- `duplicateGroup` keeps the canonical and the sitemap, unchanged. It is removed when a later lot moves the canonical
  to `modelGroup`.

### 3. Offers: each page keeps its own, and carries those of its twins

`price` and `offersCount` stay the offers of the GTIN. A joined page also carries **the fresh offers of its twins that
are not out of stock**, each with its GTIN, and their summary per market (best price, its date and condition, offers
count, conditions).

- The best price of the group is the lower of the page's own `price.minPrice` and the summary of the twins. An
  own price changed in real time counts at once.
- The batch computes the twins' offers. Between two batches a **scheduled pass of the api** (every 10 minutes)
  recomputes them for the enabled verticals and writes only what changed, with a script on that object alone, to the
  global and vertical indexes. One pass covers every writer of prices (feeds, expiry sweep, purge) without a hook in
  each one. A real-time write that puts back an older copy is repaired by the next pass.
- Readers still apply `OfferFreshnessService` to each offer: if the pass stops, twin offers expire, they do not stay.
- An offer of a twin that its source says out of stock (`OUTOFSTOCK`, which a quantity of 0 gives) is not copied
  (GOU-5853): it would become the best price of a page that has offers in stock. An unknown, presumed or missing stock
  state is copied. The page's own offers do not change, so a page without offer of its own whose twins are all out of
  stock shows no price.
- `NEW` and second-hand offers keep their separate buckets.

Options set aside:

- **Reading the twins when the page opens.** No copy, but one more read per page view and per list page, and it leaves
  the sort and the budget filter on the old price, since both come from the index.
- **`collapse` in Elasticsearch.** Totals and facets still count pages, and the page returned is the one that wins the
  sort, not the head.
- **Overwriting `price` on the head.** It would change every reader that must stay per GTIN.

### 4. Who reads the joined price

| Reader | Price |
|---|---|
| Product page, its meta description and its JSON-LD | joined: structured data must match what the page shows |
| Product lists: card, sort, price and condition filters, offers count | joined, all from the same values |
| Google CSS feed | **same headline offer as the page** in an enabled vertical, since Google compares both; still one input per GTIN |
| MCP server, price alerts, open data | per GTIN, unchanged |
| Price history and trend | per GTIN, unchanged; the page says so when the best price comes from a twin |

The front-api endpoints are shared with the MCP server, so the joined view is **asked for by the caller** (the site);
without the parameter the answer is unchanged.

In a vertical where both flags are on, the lists hide a page only when it is joined and is not the head: an unproven
page comes back as its own line, or its offers would be shown nowhere. Its canonical does not change. Where
`masterCanonical` is off, no page leaves the lists.

### 5. Attributes: gaps are filled, one score per model in version 3

A joined page shows the value of a twin for an attribute **it does not have**, chosen by the source order and
confidence of the matrix (ADR 0024), with its provenance and its GTIN. Its own value always wins. Colour and other
attributes that differ between twins are excluded in the matrix (`scope: VARIANT`, ADR 0024).

- **Own value**: a value elected on the page, even without provenance, of low confidence or with sources that disagree.
  A raw value that the matrix refused is not one.
- **Choice**: best rank in `sources`, then highest confidence. `TITLE_RULES` and `COMPUTED` come last whatever their
  rank. On one page, a derivation may replace a merchant or Icecat value it is configured to correct
  (`overridesSources` and `overridesSourceClasses` of `LOADING_TYPE` and `OVEN_INSTALLATION_TYPE`); between twins that
  value wins. A value without provenance is never copied.
- **Disagreement**: at the same rank and confidence, twins that give different values give nothing. `1400`, `1400.0` and
  the same value with its unit are one value; case and spaces do not count.
- **When**: chosen by the batch, not by the 10-minute pass of section 3. The reader drops a value whose GTIN is no longer
  in the group, or for which the page now has its own.

These values live in `modelGroup`, never in `attributes.indexed`: scoring, exclusion causes, filters and open data do
not see them.

**Amended (GOU-5878).** The joined view changes no ImpactScore. In ImpactScore version 3, in the verticals of
`impactscore.score-by-model-verticals` only (none by default), the joined pages share one score and one position. The
value of each criterion is then chosen for the model by a rule of its own, not read from `modelGroup.twinAttributes`:
[ImpactScore version 3, section 10](../impactscore/v3-design.md#10-one-score-per-model). Elsewhere, each page keeps the
score of its own attributes.

**Amended (GOU-5976).** There, a page that differs from another one by its colour alone (section 1) shares that score
and that position too. `modelGroup` does not change and the two pages stay two articles, each with its own offers: only
the scoring reads the `COLOR` evidence as "same model".

### 6. Flags

- `sameProduct.enabled` in the vertical YAML, `false` in `_default.yml`. A vertical is turned on by its own PR.
- A list of extra verticals per environment, read by `api` and `front-api`, turns beta on without the YAML flag.
- The proof is computed in every concerned vertical whatever the flag, so that it can be measured before activation.
  `smartphones` stays out (true variants), and so does `laptop`: one model name covers several configurations
  (processor, memory, storage). Laptops keep their duplicate groups and their canonical.
  [ADR 0031](0031-smartphone-variants.md) amends this point: `smartphones` gets its candidates from the commercial
  name and uses `VARIANT` next to `SAME_PRODUCT`.

## What changes in ADR 0024

"One value per GTIN; product families are out of scope" becomes: **one stored value per GTIN; a page may display a value
of a proven twin, marked as such, and, where section 5 turns it on, be scored with it.** Product families stay out of
scope.

## Consequences

- The `strict` mapping of the products index gets one additive root object. Offers, evidence and attributes are
  `enabled: false`; only the summary, the head and the confidence are indexed. No reindex; the release that carries
  it needs the owner's approval, like any mapping change.
- Offers of twins are stored twice. Groups are small (2 to 3 pages), so the cost is a few kilobytes per joined page.
- The joined price in the index can be up to 10 minutes late on a twin's change, 20 minutes when a twin leaves the
  vertical. In a group whose pages disagree on their GTINs (a feed wrote an old copy over the batch), it stays late until
  the next batch, 48 hours at most for one offer: the readers then drop it.
- Rollback: the vertical flag. The stored object is then ignored.
