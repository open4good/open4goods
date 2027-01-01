---
title: "ADR 0031: Smartphone variants: commercial model, axes, proof and lines"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0031: Smartphone variants: commercial model, axes, proof and lines

## Context

ADR 0027 joins the pages of one product on proof, from the key of `ProductDuplicateGroups`. It leaves `smartphones`
out: one phone model comes in several storage capacities and colours, and its manufacturer code does not tell them
apart. The owner chose on 2026-12-29 (GOU-5499, document `maquettes`) what lot 4 (GOU-5752, document `plan`) delivers
for smartphones: price swatches at the top of the page, a price grid in the Prices section, one list line per model
and capacity, and `ProductGroup` for Google. Off by configuration, no score changes, every GTIN keeps its URL, new and
second-hand prices stay apart.

Measured on beta (connector, `products-verticals`, 2026-12-30), on the 5,112 smartphone pages with an offer, not
excluded:

- **`MODEL` is not a model outside Samsung.** Samsung gives `SM-S931B/DS` for every Galaxy S25 (1,095 of 1,099 pages
  start with `SM-`). Other brands give `5000MAH13MP`, `5MP16GB` (Oukitel), `RN14PRO8256N` (Xiaomi: memory and colour in
  the code), `TECHCARRE4`, `8GO/256GO`, or nothing.
- **No smartphone page has a `duplicateGroup` or a `modelGroup`** (0 of 5,112): the vertical is outside both today.
- **Storage is wrong on some pages.** The Oukitel C17 Mini 6927391704826 stores 2,048 GB from "12Go + 32Go/jusquà
  2To", 6927391706042 stores 1,024 GB from "64 Go/1 To": the memory card limit was read as storage. A Galaxy S25 Ultra
  page stores 12 (its memory). Storage is missing on 148 pages, colour on 666.
- **`COLOR` merges shades.** The Galaxy S25 128 GB "bleu nuit" (8806095852393) and "bleu clair" (8806095851143) both
  store `BLUE`: same model, capacity and `COLOR` is not proof of the same phone.

## Decision

### 1. The model is the brand and the commercial name read in the titles

A smartphone model is its brand and the **commercial name** its offer titles give ("Galaxy S25", "Redmi Note 14 Pro
5G", "C17 Mini"), never `MODEL` alone.

- **Reading a title.** After the brand and the generic words (`smartphone`, `téléphone`, `portable`...), and after the
  family words the vertical declares as optional for a brand (`Galaxy`, `iPhone`, `Pixel`, `Moto`...), the name runs up
  to its first word with a digit, then takes the suffixes the vertical lists (`Pro`, `Plus`, `+`, `Ultra`, `FE`,
  `Mini`, `Edge`, `Lite`, `Max`, `XL`, `Neo`, `FS`, `Smart`...), before or after the network word ("Reno15 5G FS").
  A known colour phrase after the name wins over a suffix: "Realme 16 Air White" is a Realme 16. A number followed by
  a unit (`Go`, `mAh`, `MP`, `Hz`) is a measure, not a name. Family words that stay in the name (`Redmi Note`, `Edge`, `Razr`) are part of it. Accents,
  case and punctuation do not count; letters glued to digits are split (`THINKPHONE25`).
  A colour or a generic word of four letters or more glued after the digits of a name is split from it, and so is the
  brand or an optional family word glued before it: `17ULTRANOIR` is a 17 Ultra, `GALAXYS25VERT` an S25 (GOU-5974).
  Anything else glued there stays a part of the model (`GALAXYS25FE`).
- **Suffixes change the phone.** `S25`, `S25+`, `S25 Ultra`, `S25 Edge` and `S25 FE` are five models.
  `+` and `Plus` after the name are one suffix: `S25+` and `S25 Plus` have the same key (GOU-5850).
  A `+` glued to the network word is not a suffix: "S25 5G+coque" is an S25 (GOU-5950).
- **An unknown word after the name is a doubt** (GOU-5850). The word right after the name (network words apart) must be
  a suffix, a colour, a generic word or one of the vertical's `followingWords` ("ecran", "Android"...). Any other word
  without a digit, in at least half of the titles of the page that give a name, may be a suffix the vocabulary does not
  know yet: the page is `UNPROVEN`, with the evidence `UNKNOWN_WORD`. The batch log gives the number of these pages and
  the most frequent words. Measured on beta (2026-12-31): 55 of 4,981 named pages.
- **A word of another product is a doubt, wherever it is** (GOU-5950). The vertical lists them (`otherProductWords`:
  "leitzphone", "factice"). A page with one in at least half of all its titles is `UNPROVEN`, with the evidence
  `OTHER_PRODUCT`: the Leica Leitzphone is not the Xiaomi 17 Ultra, a dummy phone is not an iPhone 16. "Leica" alone
  stays one of the `followingWords`: an ordinary Xiaomi 17 Ultra cites it.
- **Capacities.** A number without a unit counts next to another capacity: "8/256", "8+256 Go" and "16Go/512" (memory
  16, storage 512).
  A capacity that is neither a storage step (`plausibleStorage`) nor a multiple of the largest one (2 TB) is never a
  storage (GOU-5974). Up to `maxMemory` it is a memory. Up to `maxExtendedMemory` it is an **extended memory**, the
  memory with its virtual part: "36 Go", "(12+24) Go", "48 Go RAM". Above, it says nothing ("1524GB").
- **Network.** `5G` or `4G` is part of the name only where both versions exist under the same name in the vertical
  (Redmi Note 14 4G and 5G, Galaxy A16). Elsewhere it is dropped ("moto g35" and "moto g35 5G" are one name). Where both
  exist, a title without it gives no name.
- **The page's name.** Every title that gives a name gives the same one; a title that gives none (only a code, only
  glued words) is neutral. A shorter name that drops a suffix ("iPhone 16 Pro" on a "16 Pro Max" page) is another
  model, so the titles disagree.
- **The manufacturer code is only a candidate where it is clean.** The vertical declares, per brand, the pattern of a
  clean code (Samsung `SM-[A-Z][0-9]{3}[A-Z]?`, cut at its first `/`). A clean code linked to exactly one name by the
  pages whose titles agree lets a title that only cites the code ("SM-S931B") count as citing that name. A code never
  makes a name by itself and never joins two names.
- The vocabulary (generic words, family words per brand, suffixes, clean code patterns) is declared in
  `smartphones.yml`, never in code.

The **candidate key** is the vertical, the brand and the normalised name. `smartphones` stays outside
`ProductDuplicateGroups`: no duplicate group, no `masterCanonical`.

Measured with a prototype of this reading (beta, connector, 2026-12-30; no code table, no shade), share of pages
whose titles all agree on one name:

| Brand | Pages | Titles agree | Most titles agree | Titles disagree | No name |
|---|---|---|---|---|---|
| All | 5,112 | 4,131 (81 %) | 725 | 227 | 29 |
| Samsung | 1,099 | 752 (68 %) | 283 | 62 | 2 |
| Apple | 549 | 458 (83 %) | 59 | 29 | 3 |
| Oukitel | 509 | 472 (93 %) | 14 | 23 | 0 |
| Redmi | 502 | 403 (80 %) | 80 | 19 | 0 |
| Blackview | 310 | 269 (87 %) | 31 | 10 | 0 |
| Motorola | 306 | 237 (77 %) | 59 | 8 | 2 |
| Doogee | 277 | 246 (89 %) | 6 | 16 | 9 |
| Poco | 190 | 189 (99 %) | 1 | 0 | 0 |
| Honor | 166 | 129 (78 %) | 32 | 4 | 1 |
| Google | 150 | 146 (97 %) | 3 | 1 | 0 |
| Oppo | 121 | 72 (60 %) | 38 | 11 | 0 |

Most Samsung disagreements are a title that only gives the code (`SM-S931B`), an operator before the brand ("Wind Tre",
"TIM") or "Bundle": the code table and the generic words cover them. A page where most titles but not all agree stays
`UNPROVEN` (section 3): when in doubt, pages stay separate (owner decision, GOU-5499).

### 2. Axes, declared in the matrix

An attribute of `scope: VARIANT` (ADR 0024) may declare `variantAxis`:

```yaml
- key: "STORAGE_CAPACITY"
  scope: "VARIANT"
  variantAxis: { role: PRIMARY, order: 1 }
- key: "RAM_CAPACITY"
  scope: "VARIANT"
  variantAxis: { role: PRIMARY, order: 2, onlyWhenSeveral: true }
- key: "COLOR"
  scope: "VARIANT"
  variantAxis: { role: SECONDARY, shade: true }
```

- **Primary axes make lines.** Storage always; memory only when one model and storage come with several memories
  ("8 + 256 Go" and "12 + 256 Go" are two lines).
- **The secondary axis makes swatches inside a line**: the colour, with its **shade**. The shade is the colour phrase
  of the titles, normalised (accents, case), which the matrix maps to `COLOR`: "bleu nuit" and "bleu clair" are two
  shades of `BLUE`. A bare "bleu" agrees with any blue shade; two different shades on one page make the shade unknown.
- No axis, no list of values and no shade word is written in code. A vertical without `variantAxis` gets no line.

### 3. Proof, page by page

The key finds candidates; the proof decides, page by page, as in ADR 0027. Capacities are read in the titles outside
memory card phrases (`jusqu'à`, `extensible`, `microSD`, virtual memory); `8+256`, `8/256` and `8 Go + 256 Go` give
memory then storage; 1 To, 1,024 Go and 1,000 Go are one value.

| Confidence | Rule | Effect |
|---|---|---|
| `CERTAIN` | the titles agree on the name (section 1), at least one cites it, a title cites the stored storage, every title that cites a storage gives that one, and nothing below contradicts | joins its line (`VARIANT`) |
| `UNPROVEN` | another name in a title, a shorter name, an unknown word after the name in at least half of the titles that give one, a word of another product in at least half of the titles, two storages or two memories in the titles, no title citing the name or the storage, or no storage stored | its own line |
| `CONTRADICTED` | a storage or memory of the titles differs from the stored attribute, or the stored storage is not a plausible step of the vertical (`plausibleStorage`: 8, 16, 32 ... 1,024 GB) | its own line |

A page that meets both an `UNPROVEN` rule and a `CONTRADICTED` rule is `CONTRADICTED`: `CONTRADICTED` wins over
`UNPROVEN`, which wins over `CERTAIN`. Example: C17 Mini 6927391706042, titles "64 Go" and "1 To", stored 1,024 GB:
two storages (`UNPROVEN`) and one that differs from the stored one (`CONTRADICTED`), so `CONTRADICTED`.

A capacity that is no storage never contradicts the storage, and an extended memory never contradicts the memory
(GOU-5974). Two storage steps in the titles still do, also when the smaller one is 16 or 32 GB ("32 Go + 256 Go").
When the titles of a page only give an extended memory, the page takes the memory of the certain pages of its model and
storage it can come from: "36 Go" joins the 12 GB phone. The extended memory must be a whole multiple of that memory, at
most four times it. Without exactly one such memory, the extended memory tells the line itself: 36 GB and 48 GB of one
storage may be two phones, so they stay apart.

- **Same product** (`SAME_PRODUCT`, ADR 0027) inside a line needs, in addition: the same memory, written the same
  way ("36 Go" is not proof of a "12 Go" phone), and a known and equal shade. Joined pages carry their twins' offers by
  the code of lot 1. Two pages of a line with different shades, or a shade unknown on one, stay `VARIANT` of each
  other. Two guards (GOU-5850):
  - **Contradicted shade.** When the colour of the shade read differs from the stored `COLOR`, the shade is unknown. No
    tolerance, not even grey and silver: a doubt keeps the pages apart. Without a stored `COLOR`, nothing changes.
  - **Packs.** A page with a pack phrase (`packWords`: "pack", "montre", "+ coque"...) in at least half of its titles is
    never the same product as another page: its price is not that of the phone alone. It stays `VARIANT` in its line.
    A `+` that does not touch the word before it, followed by a word, is a pack by default ("+ Zagg Crystal Defence
    Case"), whatever the accessory (GOU-5950). Exceptions: a network word, a memory, a memory card, a shade and the
    `plusWords` ("nano SIM + eSIM"). A word of the phone that is not listed ("+ OIS") keeps the page apart: a false
    separation, which does not block.
- Measured on the pages whose titles agree (beta, 2026-12-30): the titles give the stored storage on 3,302 pages, give
  it among others on 600 (often "1 To" next to "1000 Go", one value), contradict it on 80 (Oukitel C17 Mini and Wave
  pages at 2,048 GB whose titles say 32 or 64 GB), give none on 14; 135 have no storage.
- The **corrections table** of ADR 0027 is shared: `SAME` or `SEPARATE` for a pair of GTINs, plus `NAME` to set the
  name of one GTIN, each with a proof, a proposer and a verifier.
- Pages are compared in a stable order: line head first when it is certain, then by GTIN.

**Threshold, set before the measure** (plan of GOU-5752): on new groups judged by QA after a batch, on beta then in
production, 0 false exact duplicate (offers of two different phones joined, shades included) and 0 line that mixes two
models or two capacities. False separations are measured, they do not block.

### 4. Lines

`modelGroup` (ADR 0027) gets, on each smartphone page with a name:

- `relation`: `VARIANT` is added, for a page in a line with other pages; `SAME_PRODUCT` and `UNCERTAIN` keep their
  meaning.
- `lineKey`: vertical, brand, name, storage and, when several, memory. A page that is not `CERTAIN` has a key of its
  own (its GTIN).
- **Line head**: the page with the most Google clicks over the last 28 days (Search Console, by page), then
  `ProductDuplicateGroups.MASTER_ORDER`. The stability rule of the duplicate groups applies: a new winner replaces the
  head only when it already won the previous batch. Without a Search Console key, the order is `MASTER_ORDER` alone.
  The clicks are not indexed and are read by the batch only.
- **Variant head**: the same order among the pages joined as `SAME_PRODUCT`; it receives their canonical (section 6).
- **Line summary on the line head**, indexed: lowest fresh price per market and condition bucket (new, second-hand) over
  every page of the line, its offers count, and the colours of the line (`COLOR` values).

The lists, in an enabled vertical, show line heads and pages of their own line. They read the line summary for the
card price, the sort, the budget filter, the condition filter and the offers count; the counters of "Affiner votre
choix" count lines; a colour filter keeps a line as soon as one of its pages has that colour. Same mechanism as lot 1:
an indexed field on the head, no `collapse`. The batch computes lines; the 10-minute pass of ADR 0027 recomputes the
line price and offers count from the fresh offers and writes only what changed.

Measured with the prototype of section 1 (beta, 2026-12-30; a line takes only pages whose titles all agree and whose
storage is stored, no title check of section 3):

| Scope | Pages (lines today) | Lines after | Of which pages on a line of their own |
|---|---|---|---|
| All smartphones with an offer | 5,112 | 2,079 | not counted |
| Galaxy S25 (S25, S25+, Ultra, Edge, FE) | 228 | 82 | 68 |
| Galaxy S25 alone | 94 | 23: 128, 256, 512 GB and 20 pages apart | 20 |
| Oukitel C17, C17 Mini, C17 Plus | 35 | 15 | 7 |
| Redmi Note 14 (4G, 5G, Pro 4G, Pro 5G, Pro+) | 43 | 31 | 25 |

The Galaxy S25 Ultra line at "12 GB" and the C17 Mini line at "1,024 GB" of the prototype are the wrong storages of
the context: section 3 makes them `CONTRADICTED`. Most pages apart are pages where most titles but not all agree; the
code table moves the Samsung ones into their line.

### 5. The page carries the summary of its variants

Each page of a named model carries `modelGroup.variants`: every page of the same brand and name, with its GTIN, axes
(storage, memory, colour, shade), best fresh price per condition bucket, URL and whether it has an offer. Computed by
the batch, prices refreshed by the 10-minute pass; the page reads nothing more when it opens.

- The swatches (colours of the line, with their price) and the grid (capacity × colour) are drawn from it. "Neuf /
  Occasion" switches every price of both.
- A variant without offer is drawn dotted and leads to the nearest one that has an offer, keeping what the visitor has
  just chosen: a **swatch** leads to the same colour in the nearest capacity that sells it; a **cell** of the grid, or a
  capacity button, leads to the same capacity, then to the nearest one.
- The limit counts **cells** (storage, memory, colour, shade), not pages (GOU-5978). A model of more than 60 variants
  lists, on each page: the page itself; for each cell, the cheapest variant by market and condition, or one variant
  when the cell has no offer; then the others up to 60, those with an offer first. The cells may take the list beyond
  60, up to 120. Beyond 120, the list keeps the cheapest variant of each capacity first, then one variant per cell, and
  the grid shows the lines only (`modelGroup.variants.linesOnly`). Measured on beta (2027-01-01): seven models have more
  than 60 variants (85 to 108 for the Galaxy S25, iPhone 15 and iPhone 16), in 22 to 45 cells each.
- Readers drop a variant whose GTIN left the vertical, and apply `OfferFreshnessService` to its prices.

### 6. Google

- **`ProductGroup` in the JSON-LD.** Google accepts six `variesBy` values (color, size, suggestedAge, suggestedGender,
  material, pattern; product variants documentation, read on 2026-12-30): storage is not one. So one `ProductGroup` is
  one **line**: its pages differ by colour, `variesBy` is `https://schema.org/color`, `productGroupID` is a hash of the
  line key (50 characters at most, the Merchant Center limit). Each page of the line carries the full group, since
  each variant has its own URL (multi-page layout), with `hasVariant` listing the variant heads of the line. Two
  capacities are two groups, linked by nothing in the markup; the page links them for visitors.
  The `Product` of the page publishes its `color`: the shade of its variant, written as in the CSS feed
  ("Bleu nuit"), else the label of `COLOR` in the language of the edition, never the code (GOU-5841).
- **Canonical.** A page joined as `SAME_PRODUCT` that is not its variant head points its canonical to that head and
  leaves the sitemap, as for washing machines today, when that head is indexable in the edition (the rule of the
  sitemap). A noindex head, a head without an address in the edition or missing from the stored list leaves the
  page with its own canonical, in the sitemap (GOU-5783). Two colours or two capacities keep their own canonical.
  Every page of a line publishes the same `ProductGroup.name`, that of its line head.
- **CSS feed.** The Google CSS API has `item_group_id` and `color`, no `variant_option`. Today the feed has **no**
  smartphone exclusion in code: `CssSyncService` sends every enabled vertical unless `front.css.sync.verticals`
  (`CssProperties`) lists some, and only the GTINs of `front.css.sync.gtins` when it is set; no `application*.yml` of
  the repo sets either. `CssProductInputMapper` sends no `item_group_id` (GOU-4566). The deployed lists are not
  readable from here; the logs of 2026-12-30 (`nohup-front-api.log`) show the state: beta examines up to 48,021
  products per run (all verticals, with `backmarket.fr` and `mobile24.fr` headlines, so smartphones already go
  out), production examines 144 to 224 (a closed list). Smartphones therefore go out as separate products, without
  `item_group_id`, wherever the selection takes them. Under `variants.enabled` of the YAML, every page reads its
  offers with those of its exact duplicates (the twins the batch stores), as its product page shows them (ADR 0027,
  GOU-5783). `variants.google` changes the rest: on, the mapper sets `item_group_id` to the group ID and `color` to the shade, and `CssEligibilityService` excludes a page
  joined as `SAME_PRODUCT` that is not its variant head, with a new reason `CssExclusionReason.NOT_VARIANT_HEAD`
  (its offers are carried by the head: the feed reads them on the pages of the head's GTINs, GOU-5783). Off, the feed
  keeps today's items and groups. Turn `variants.enabled` on before `variants.google`, or with it: `google` alone
  leaves out the duplicates while the page of their head does not show their offers. No other guard is added: which
  verticals go is still `front.css.sync.verticals`.
- Google documents merchant listings for sellers; Nudger compares offers (`AggregateOffer`). Whether Google shows
  variants for a comparison site is unknown: the CTR of smartphone pages (0.80 % at start) is read by Growth after
  8 weeks.

### 7. Mapping, flags and rollback

- **Mapping.** Additive fields under `modelGroup` in the strict products mapping: `lineKey` (keyword), `lineHead`
  (boolean), line summary (price per market and bucket: double; offers count: integer; colours: keyword).
  `variants`, `shade` and clicks are `enabled: false` or not indexed. No reindex. The release that carries them needs
  the owner's approval, like any mapping change; the PR says so.
- **Flags.** `variants.enabled` in `smartphones.yml`, `false` by default: lines in the lists, swatches and grid on the
  page. `variants.google`, `false` by default: `ProductGroup`, canonical of exact duplicates, `item_group_id`. A list of
  extra verticals per environment turns beta on, read by `api` and `front-api`, as in lot 1. Production is turned on
  by a PR that changes a flag only, after QA's verdict on beta then in production.
- **Always computed.** Names, proof, lines and variants are computed by the batch whatever the flags, so that they are
  measured before activation.
- **Rollback.** Each flag. Off, the stored fields are ignored: lists show every page, the canonical goes back to the
  page itself at the next render, the sitemap takes the page back at its next build.

## What changes in ADR 0027

Section 6, "`smartphones` stays out (true variants)", becomes: `smartphones` gets its candidates from the commercial
name (this ADR), not from `ProductDuplicateGroups`, and uses `VARIANT` next to `SAME_PRODUCT`. `laptop` stays out.

## Consequences

- One model key replaces five written apart, removed after production is on: `ModelVariants` (MCP),
  `ProductTitleCollisionService` and the colour suffix of titles, `_distinct-models.ts`, the model keys of
  `GuideProductGrid.vue` and `_hero-alternative.ts`.
- No ImpactScore changes: lines, swatches and grid only show prices and axes.
- The vertical YAML grows a vocabulary to keep up to date when a brand names a new range. A missing word
  right after the name leaves the page on a line of its own (`UNKNOWN_WORD`) once half of its titles
  have it; the log of the batch gives the words to sort into `suffixes` or `followingWords`.
- A phone sold under another name that cites the base model (Leitzphone) is only seen once its word is in
  `otherProductWords`; no log reports it.
- `modelGroup.variants` costs about 320 bytes per variant, so some 20 KB on a page that lists 60. The cells of the
  largest models need 16 to 36 variants (beta, 2027-01-01): their pages still list 60, and weigh the same.
- The line price can be up to 10 minutes late, as the joined price of ADR 0027.
