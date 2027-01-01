# ADR 0001: Enhanced EPREL Matching Logic with Score Resolution

## Status

Accepted

## Context

The EPREL completion service (`EprelCompletionService`) matches products with
their corresponding entries in the EPREL (European Product Registry for Energy
Labelling) database.

Previously, if multiple potential EPREL candidates were found after the initial
brand/category filter, the service applied `hasModelEvidence` to each candidate
and accepted the result only when exactly one candidate passed. When more than
one candidate passed, the service aborted and returned empty to prevent false
positives. This caused many valid matches to be missed when EPREL listed
multiple model variants that differed by a suffix, or when one candidate matched
the model name far more precisely than the others.

## Decision

Introduce a scoring function `getModelEvidenceScore` that replaces the binary
`hasModelEvidence` predicate and ranks candidates by match quality:

| Score | Condition |
|-------|-----------|
| 3 | Normalized model identifiers are equal, OR compact representations are equal |
| 2 | Product model contains EPREL model as a whole phrase, OR compact product model contains compact EPREL model (with min-length guard) |
| 1 | EPREL model contains product model as a whole phrase, OR compact EPREL model contains compact product model (with min-length guard) |
| 0 | No match |

`hasModelEvidence` delegates to `getModelEvidenceScore > 0` (no behaviour
change for existing callers).

When `selectUniqueResult` encounters several model-matching candidates, it:

1. Computes the highest score across those candidates.
2. Keeps only candidates that achieved that maximum score.
3. Accepts the result only when exactly one best candidate remains.

If ambiguity persists after scoring, the method still returns empty, preserving
the existing false-positive protection.

## Consequences

- **Higher completion rate**: variant matching and partially-overlapping model
  names are now resolved correctly.
- **Precision preserved**: a candidate is only accepted when it strictly
  outscores all other shortlisted candidates.
- **Test coverage**: the unit test suite (`EprelCompletionServiceTest`) was
  expanded to cover score-based resolution; all 6 tests pass.
- **Lint**: the stale en-dash character in a JSON test mock was normalized with
  `scripts/python/text_replacements.py --fix`.

## Amendment (GOU-3278, 30/11/2026)

The GOU-3271 analysis found 4 wrong matches out of 70 controlled model matches. Two come from weak evidence and
are fixed here; each rule has its switch under `eprel-matching` in the api `application.yml` (default `true`):

| Switch | Rule |
|--------|------|
| `short-word-evidence-guard` | Score 1 by whole-word containment now needs a product model of at least 7 compact characters, like the compact containment: the alternate model `14S44` no longer proves `966565 SBI 14S44 D SAD929C` (Valberg). |
| `promote-model-on-strong-evidence-only` | The EPREL model replaces the product model (`promoteModel`) only on a GTIN match or a score 3; a weaker match attaches the record and keeps the catalogue model. |
| `prefer-titled-sibling` | After the selection, a longer EPREL model of the same brand that starts with the selected model and is named by every offer title naming the selected model (compact form) replaces it: `Blade10` → `Blade10 Ultra Energy` (Doogee). Some titles naming `WIC 3C33 PFE UK` do not move a `WIC 3C33 PFE` product (Whirlpool). Two different named siblings reject the match. |

`EprelMatchingRegressionTest` replays the 70 controlled matches from frozen data (no Elasticsearch, extraction in
`api/src/test/resources/eprel-matching-regression/README.md`): with every switch off it reproduces the production
numbers; with the switches on, the 63 correct and the 3 doubtful matches keep their number, Doogee gets 2391819,
Valberg is rejected (its only evidence is `14S44`), and the two air-conditioner pairs (Toshiba, Mitsubishi) keep
their wrong number until the `modelParts` lever. Every later matching lever replays it.

Products already matched keep the EPREL model that `promoteModel` wrote: Valberg's MODEL is now
`966565 SBI 14S44 D SAD929C`, an equal model of 306722. The rules apply to the next matches, they do not restore
a catalogue model already replaced.

## Amendment (GOU-3280, 01/12/2026)

Cause D1 of the GOU-3271 analysis: the record is found, then rejected because the EPREL supplier is not the catalogue
brand. EPREL registers the brand printed on the product (`AEG`, `Balay`, `Gaggenau`, `Fagor`, `Rosieres`), while the
vertical `brandsAlias` rewrites the catalogue brand to its group (`Electrolux`, `Bosch`, `Brandt`, `Candy`), or the
catalogue brand is a marketplace seller or a placeholder (`SUPERMERCHANTPL`, `OEM`).

Switch `brand-equivalence-on-equal-model` (default `true`): when the strict brand check fails, the candidate is
accepted only if its model is equal to a product model (score 3) and the brands are equivalent:

- equal in compact form (`De'Longhi` / `DELONGHI`, `SmartTech` / `SMART TECH`);
- equal once the vertical `brandsAlias` applied (`AEG` → `Electrolux`);
- in the same entry of `eprel-matching.brand-groups` (AEG/Electrolux; Bosch, Siemens, Balay, Gaggenau, Neff;
  Whirlpool, Hotpoint, Ariston, Indesit; Candy, Hoover, Rosieres; Brandt, Fagor, De Dietrich, Sauter;
  Smart Tech/Smartek; Xiaomi, Redmi, POCO since GOU-4694), a composite supplier such as `HOTPOINT/ARISTON` counting each of its brands;
- a catalogue brand listed in `eprel-matching.placeholder-brands` (`SUPERMERCHANT*`, `NON RENSEIGNE`, `OEM`).

The tables default to `EprelMatchingProperties` and can be overridden in `application.yml`. The longer sibling search
(`prefer-titled-sibling`) keeps the strict brand check. A record that only contains the product model
(`L6TB62K 913123504` for `L6TB62K`, `g05 (XT2523-3)` for `XT2523-3`) stays rejected: the identical reference is
the guard. `EprelMatchingRegressionTest` replays the 70 controlled matches unchanged and 18 D1 cases of the annex
(`brand-equivalence-cases.json`): 15 get their number, 3 without equal model stay rejected.

## Amendment (GOU-3279, 01/12/2026)

EPREL registers a split air conditioner as a system whose model names its units (`INDOOR / OUTDOOR`, `A+B`,
multi-split `X / A + B`). Scoring the whole model left two wrong matches and two doubtful ones in the controlled set.
Switch `split-system-references` (default `true`), for the records of the groups listed in `split-system-groups`
(default `airconditioners`), applied before the score:

| Rule | Effect |
|------|--------|
| Every known part | A product reference (model, alternate model, MPN) that equals a part of a candidate, or names it as a whole phrase (part of at least 7 compact characters), is a known part. The selected record must hold every known part; none left: rejected. Toshiba Haori (`RAS-10J2AVSG-E1`, alternate `RAS-B10N4KVRG-E`) gets 1446850 instead of the Shorai Edge record 2067425; `MSZ-HR25VF` gets 75439 instead of the `MSZ-HR25VFK` variant 1020856. |
| Tie without equal part | Tied split records of different systems, none with a part equal to a product reference, are rejected instead of being picked by version or freshness. |
| Unit sold alone | When an offer title names an indoor or an outdoor unit (FR, IT, ES, EN, DE) and no title names both, the system records are left: EPREL has no record for a unit alone. Only a unit in the singular is the product: plurals name the units of a kit ("+ 3 unités intérieures") or the capacity of an outdoor unit ("2 Unités Intérieures"). A unit negated ("sans unité extérieure" of a monoblock), targeted ("pour unité intérieure") or excluded ("unité intérieure non incl") does not count. Saunier Duval `SDH20-025NWO` and Olimpia Splendid `OS-SENEH09EI` are no longer matched. |

Replay of the 70 controlled matches: the 4 cases above change as intended, and one correct match moves to a more
exact record: the Mitsubishi dual split `MXZ-2HA40VF` (alternate `MSZ-HR25VF`) gets 19917
(`MXZ-2HA40VF / MSZ-HR25VF + MSZ-HR25VF`, class A++) instead of 1396425 (`MXZ-2HA40VF2 / MSZ-HR25VF + MSZ-HR25VF`, the revised outdoor
unit, class A++). No other case changes. Within the records holding every known part, the score and the version
order still decide (Haier `AS25S2SF1FA-BH` keeps 734350 among the outdoor revisions).

## Amendment (GOU-3281, 01/12/2026): numeric and prefixed references

Lever 4 of the GOU-3271 analysis (≈ 500 products, mostly Cecotec, Valberg, Silver). Two switches under
`eprel-matching` (default `true`) and one pattern fix:

| Switch | Rule |
|--------|------|
| `same-brand-numeric-model` | A purely numeric MODEL or MPN of at least 5 digits (`01928`) stays dropped from the usual candidates. When they give no match, it is searched as an exact EPREL model (`term`, vertical groups) and a record is kept only if its supplier is the catalogue brand after normalisation, with no brand-group equivalence, no other GTIN, and one model (versions of one model core). The SKU is not read: marketplaces store their offer numbers there. A numeric match does not promote the model. |
| `embedded-reference-model` | A reference of the form `A01_EU01_117901` (model, alternate model, MPN or SKU) adds the EPREL model it embeds, `EU01_117901`, as the last model candidate. |

`CATEGORY_TITLE_PATTERN` now needs a word boundary before `TV`: `50QLEDTV` (Salora, 944803) is a model again,
`TV 50Q7` is still a title. This fix is not switchable: the pattern is shared with model storage.

`EprelNumericReferenceMatchingTest` freezes Cecotec `01928` (1946626), Salora `50QLEDTV` (944803) and Cecotec
`A01_EU01_117901` (2422973). `EprelMatchingRegressionTest` replays the 70 controlled matches with each switch alone
and all of them: no outcome changes. The search signature gains the numeric references, so the products that hold
one are searched again at the next batch; the others keep their signature.

## Amendment (GOU-3282, 04/12/2026): reference suffixes

Lever 2 of the GOU-3271 analysis, first part: suffixes. Catalogues and EPREL write some references with a colour,
market or finish suffix that the other side does not carry. A closed list per brand,
`eprel-matching.brand-reference-suffixes`, names them: catalogue suffixes, and EPREL suffixes with the preferred one
first. Each entry is a regular expression matched at the end of the reference. A suffix is removed only when a model
code remains.

| Brand | Catalogue suffix | EPREL suffix |
|-------|------------------|--------------|
| Samsung | colour and region after the root, `SM-F966BZSBEUE` → `SM-F966B` | `/DS` |
| TCL | | `X1`, `X2`, `X7`, `XB`, `XC` (X1, the variant of the French offers, first) |
| Bomann | `-INOX`, `-BLANC`, `-NOIR`, `-BEIGE`, `-SILVER` | |
| Sharp | | `-FR`, then the other markets |
| Liebherr | index `-20` to `-29` | article number `_994866651` |
| Miele | finish `OBSW` | |

Two switches under `eprel-matching` (default `true`):

| Switch | Rule |
|--------|------|
| `reference-suffixes` | Fallback after the usual selection and the numeric references. It runs when they leave the product without a match, and not after the usual selection rejected an ambiguity (titled siblings, tied records). It reads the records of the first search again (TCL `85T8D`: the prefix tier finds `85T8DX1`, `XB`, `XC`, `X2`). If none qualifies, it searches the references without catalogue suffix (`SM-A576B`, `SBS7367`, `WPGBI 7473`, `KWT 6722 IGS-1`). A record is kept when a suffix was removed on one side at least: its model without its EPREL suffix equals a product reference in compact form, or its model equals a reference without its catalogue suffix. Its supplier must name the catalogue brand by whole words (no brand group), it must name no other GTIN, and it must not be a split system. The kept records must be of one model without suffix. A record without suffix wins, then the order of the list, then the version order. Records still tied must be versions of one model (one model identifier, one model core), else the match is rejected: two Liebherr article numbers, or TCL `X1` and `XB` without the order of the list. The product model is not replaced. |
| `market-suffix-preference` | The order of the EPREL suffixes decides among the records of one model, in the fallback and after the usual selection: a record with a later suffix gives way to the same model and supplier with an earlier suffix, at equal or better model evidence. |

The fallback leaves the usual scores, `promoteModel` and the brand equivalence of GOU-3280 unchanged. A reference
equal only without suffix proves neither the model nor an equivalent brand.

Setting `brand-reference-suffixes` in `application.yml` replaces the default list entirely. A suffix that is not a
valid regular expression stops the startup.

The search signature gains the references without catalogue suffix: the Samsung, Bomann, Liebherr and Miele products
that hold one are searched again at the next batch. TCL and Sharp products only have EPREL suffixes, so their
signature does not change. An unmatched one reaches the fallback at its next search after a miss, within
`api.eprelMissRefreshDays` (7 days). A matched one reaches the market preference at its next refresh
(`api.eprelRefreshDays`, 2 days).

`EprelReferenceSuffixMatchingTest` freezes Samsung `SM-F966BZSBEUE` (2284559) and `SM-A576BLBBEUB` (2526633), TCL
`85T8D` (2545342), Bomann `SBS7367-INOX` (2496696) and `KS7254-BLANC` (2188815), Sharp `-FR` before `-IT`, Liebherr
and Miele (GOU-3413), and the rejections: two Liebherr articles, TCL without the order of the list, a titled-sibling
ambiguity not reopened, another brand, another GTIN, several models. Its search emulates the production tiers (exact term, regular expression, prefix, best match,
contains). `EprelMatchingRegressionTest` replays the 70 controlled matches: no correct match changes, and the doubtful
Sharp `ES-NFA714BWNNA` (washing-machine #7) moves from the Italian record 2389781 to the French record 2335761. That
replay freezes the search results: it does not cover a change of search tier.

Left to the next parts of the lever: PNC/12NC (done by GOU-3639, below), `.` and parentheses as separators, and EPREL suffixes that no tier finds (Teka `RVU 10020 GBK `, Sharp
`QW-NI15I47D34X-FR`, Comfee `CFE12EW80/W-FR`), both done by GOU-3640, below. Indexing the parts of a split separately is a mapping change, left to
the CTO.

## Amendment (GOU-3639, 05/12/2026): manufacturer product codes

Lever 2, second part. AEG and Electrolux register their models with the PNC after a space (`L6TB62K 913123504`),
Whirlpool with the 12NC (`TW 621 SILENCE FR 859991737740`); some catalogues copy it (`L7TER652C 913123814`). The
closed list `brand-reference-suffixes` gains a `product-codes` list per brand, forms read on `eprel-products`
(05/12/2026, samples of the AEG, Electrolux and Whirlpool models):

| Brands | Product code |
|--------|--------------|
| AEG, Electrolux | PNC, a space then 9 digits from `91` to `94` (`\s9[1-4]\d{7}`) |
| Whirlpool | 12NC, a space then `859` and 9 digits (`\s859\d{9}`) |

Switch `eprel-matching.product-code-suffixes` (default `true`). The codes are removed in the fallback of
`reference-suffixes`, on both sides, after the colour or market suffixes of the brand; the fallback runs when either
switch is on, and each switch only governs its own suffixes. Three additions:

- **Search.** Still without match, for a brand with product codes, `EprelSearchService
  .searchBySpaceInsensitiveModelWithCode` runs the regular expression of the space-insensitive tier followed by a
  separator and digits (`t[-_/ ]*w...r[-_/ ]+[0-9]+`): no other tier finds `TW 621 SILENCE FR 859991737740` for
  `TW621SILENCEFR`. The code must then be one of the brand.
- **Brand.** A code is no part of the model: a record equal to a product reference once its code is removed has an
  equal model. An equivalent brand (GOU-3280: alias, group, placeholder) is so accepted, under
  `brand-equivalence-on-equal-model` too: ELECTROLUX `L6TB62K` gets AEG `L6TB62K 913123504`. The colour and market
  suffixes keep the strict brand of GOU-3282.
- **Ties.** One code registered under two regulations (`washingmachines` 44736 and `washingmachines2019` 225595)
  is one product: model cores are counted within the EPREL group of the selected record. Several codes of one model
  (`L6TBD624G 913123629`, `913123647`, `913143616`) stay rejected.

The product model is not replaced. The search signature gains the catalogue references without code; Whirlpool and
AEG products without a catalogue code keep theirs and reach the rule at their next search after a miss.

`EprelReferenceSuffixMatchingTest` freezes Whirlpool `TW621SILENCEFR` (2640635) and `TW621CSENSEWASHFR` (2581621),
ELECTROLUX `L6TB62K` (225595) and `L7TER652C` (41392), the `L6TBD624G` rejection, an unrelated brand, and a 9-digit
block of a brand without codes, purely numeric references and `A01_EU01_117901` left unchanged.
`EprelProductCodeSearchIT` replays the search and two matches on Elasticsearch 9.5.1. In `EprelMatchingRegressionTest`
the 70 controlled matches do not change; two brand-equivalence cases now get their AEG record, `L6TB62K` (225595) and
`FFB33607ZW 911514194` (1507332, whose PNC is an alternate model of the product).

## Amendment (GOU-3640, 05/12/2026): other separators and suffixed records

Lever 2, third part. The search regexp only takes `-`, `_`, `/` and spaces as separators, and must match the whole
EPREL model: INDESIT `BTWPD61253FR` misses `BTW P D61253 (FR)`, Bomann `KG320-3` misses `KG 320.3`, and a record
with an EPREL suffix after a separator is found by no tier (Sharp `QWNI15I47D34X` and `QW-NI15I47D34X-FR`, Comfee
`CFE12EW80W` and `CFE12EW80/W-FR`, Teka `RVU10020` and `RVU 10020 GBK `, trailing space included). Cases read on
`eprel-products` and `products-moustik` (05/12/2026) and in the GOU-3271 annex.

The usual search does not change. Both rules run after the fallbacks of GOU-3281, GOU-3282 and GOU-3639, when the
product is still without match and the usual selection rejected no ambiguity; `EprelSearchService
.searchBySeparatorInsensitiveModel` builds the regular expression. Two switches under `eprel-matching` (default
`true`):

| Switch | Rule |
|--------|------|
| `dot-and-parenthesis-separators` | The model candidates are searched with `.`, `(` and `)` as separators too, trailing spaces and closing parenthesis accepted, and selected as usual (`ReferenceMatcher.selectUnique`, GOU-3280 brands included); an ambiguity stops the fallback. Still without match, the references without catalogue suffix are searched the same way and selected as in GOU-3282 (`KG320-3-INOX` gives `KG 320.3`, 2764033). A dot between two digits is a decimal point unless the reference separates the two digits too: `KG320-3` finds `KG 320.3`, `XG245F` does not find `XG 24.5F`. |
| `suffixed-record-search` | For a brand with EPREL suffixes in `brand-reference-suffixes`, the references followed by a separator and a block of letters or digits. A record is kept under the rules of `reference-suffixes` (which must be on): the block is an EPREL suffix of the brand, the supplier names the catalogue brand, one model, `-FR` first. A colour in parentheses (`CFE10EW80 (W)`) is no suffix and is left. |

The closed list gains Comfee (`-FR`, then `-UK`) and Teka (`GBK`). The product model is not replaced. The search
signature does not change: an unmatched product reaches these rules at its next search after a miss, within
`api.eprelMissRefreshDays` (7 days).

`EprelReferenceSuffixMatchingTest` freezes INDESIT `BTWPD61253FR` (63905), Bomann `KG320-3-INOX` (2764033), Sharp
`QWNI15I47D34X` (2499377), Comfee `CFE12EW80W` (2269494 before the UK record 2497335), Teka `RVU10020` (944000), the
decimal point and colour rejections, and each case unmatched with its switch off. `EprelProductCodeSearchIT` replays
the regular expressions on Elasticsearch 9.5.1. `EprelMatchingRegressionTest` replays the 70 controlled matches with
each switch alone and all of them: no outcome changes.

## Amendment (GOU-3283, 05/12/2026): references read in the offer titles

Lever 1 of the GOU-3271 analysis, the generalization of the Apple alias table. The catalogue model is sometimes a
screen size (`6.52HD`), a capacity (`GO/256`), an IP rating or a whole title, while the offer titles name the model
registered in EPREL: "OUKITEL G7 Téléphone Portable...", "Candy Idea FIDCP X625 LIT 70 L", "Trevi LTV 3207 SA1".

Switch `eprel-matching.title-references` (default `true`): last fallback, after the usual selection, the numeric
references, the suffix fallback (colour and market suffixes, then the GOU-3639 product codes) and the GOU-3640
search with other separators and suffixed records, never after an ambiguity rejection. `TitleReferenceMatcher`
reads the models the catalogue brand registers in the EPREL groups of the vertical (supplier equal to the brand in compact form, no brand
group), listed by `EprelSearchService.searchModelsBySupplier` and kept in memory for
`title-reference-cache-hours` (12). A brand with more than `title-reference-brand-model-limit` records (9,999, the
most the Elasticsearch `index.max_result_window` of 10,000 allows) gives no list: an incomplete list cannot prove a
model is the only one named. A failed read gives no list either and is not kept: the product is left to the other
rules.

| Guard | Rule |
|-------|------|
| Whole words | The compact model equals a run of whole words of a label (`Armor  X32 Pro`, `KS 7257` in `KS7257-Blanc`); a run with an accessory marker (`pour`, `compatible`, `avec`...) among its two previous words is ignored. |
| Short model | Up to `title-reference-short-model-length` (4) compact characters (`G7`), the model must appear with its own words in a label that names the brand: `C1` is not read in "type c 1". |
| Reference | A digit, and a letter unless 5 digits or more: `Industry` and `70` are no reference. |
| Labels | The offer titles and a long catalogue model: more than two spaces, a word with a digit, not an offer title nor its beginning. A title taken for the model (`WINECOOLER RETRO XL - CAVE À VIN...`, GOU-3413) is no second evidence. |
| One model | The models a longer named model prolongs are left out (`Blade10` under `Blade10 Pro`); any other model named by a label, even a single title, rejects the match (sibling variant). |
| Majority | The model kept is named by a strict majority of the distinct titles, or by the long catalogue model. |

The records of that model must name no other GTIN; a split-system record is left out for a unit sold alone. Among
them, the usual preference decides (latest version, version number, model core, freshness). The product model is
not replaced: a title proves the record, not a product reference.

The brand of the attached record counts as the catalogue brand here when an offer title names it (GOU-4964): the brand
of a product sold by one merchant leaves no trace of its source, so it looked borrowed from EPREL once the record was
attached, and the next search removed the record this rule had found. The smartphone references (GOU-4047) read the
same brand. For the same reason, a search without safe result keeps a brand an offer title names when it removes the
record, unless a curated match gave that record. `EprelCatalogueBrandStabilityTest` repeats the search on products lost in
prod on 2026-12-25.

The search signature gains a `title-references` marker for a product with a catalogue brand and offer titles: the
products left without match are searched again once at the next batch after the deployment (and again if the switch
is turned off). The titles themselves stay out of the signature, as they change with the offers.

`EprelTitleReferenceMatchingTest` freezes the "titles" cases of the annex (Oukitel `G7` 2648920 and `G6` 2648894,
Ulefone `Armor  X32 Pro` 2392621, Candy `FIDCP X625 LIT` 2065159 over `FIDCP X625 L`, Kaiser `EH 9309` 1404700,
Trevi `LTV 3207 SA1` 2025914, Bomann `KS 7257` 2199916) and the rejections: truncated brand (`GU` for Gurari),
minority of titles (Daan Tech `Bob 3 couverts`, 3 of 7), sibling named by one title, short model without the brand,
accessory titles, title taken for the model, brand over the limit. `EprelSupplierModelsIT` runs the brand query on a
real Elasticsearch (case-insensitive supplier on a keyword with doc values only, reduced source, limit).
`EprelMatchingRegressionTest` replays the 70 controlled matches with every switch on, the GOU-3639 product codes
and the GOU-3640 separators included: none changes.

Not covered, left to other levers: models registered with an article code (`ECV28-ca1 8009707` at Essentiel B,
`990737 SBS 592 A X625C` at Valberg), descriptions in another language (`WINECOOLER XXL - Vinoteca refrigerada 70
botellas` at Create), regulatory codes absent from the titles (Xiaomi, Honor), truncated or seller brands (`GU`,
`DEL`), seller codes or GTIN taken for the model (Cecotec `A01_EU01_100461`, Klarstein).

## Amendment (GOU-4047, 09/12/2026): deterministic smartphone references, Samsung code

First step of lever 9 (GOU-4025 trial, §4), without web search. Samsung offers carry the regulatory code with a
colour and market suffix (`SM-F966BDBBEUE`), in lower case in a title (`Sm-f966b`) or without the region letter
(`SM-S948`), while EPREL registers `SM-F966B/DS`, `SM-S948B/DS`.

Switch `eprel-matching.smartphone-references` (default `true`), group `smartphone-reference-group`
(`smartphonestablets20231669`): last fallback, after the title references, never after an ambiguity rejection, for a
vertical whose EPREL groups contain that group. `SmartphoneReferenceMatcher.samsungCode` reads in the model, the
alternate models, MPN, SKU and offer titles the series letter, three digits and the region letter (`B`, the
European variant, when absent; four digits such as `SM-S9480` are no code). Several codes give no match. The record
`SM-XnnnL/DS`, else `SM-XnnnL`, is searched in that group only, supplier `Samsung` in compact form, catalogue brand
naming Samsung in whole words (a marketplace brand such as `MULAN COSMETIC` or `SUPERMERCHANTPL` is refused: data
quality, axis 5.2), naming no other GTIN. The product model is not replaced.

The search signature gains a `smartphone-references` marker for the verticals of that group: the smartphones left
without match are searched again once at the next batch after the deployment.

`EprelSmartphoneReferenceMatchingTest` freezes the Samsung cases of the trial (8806097424413 → 2284559,
8033779085673 → 2488593, 8806099028244 → 2526633, the first and the last only under the brand Samsung) and the
rejections: other region (`SM-A576U`), two codes, marketplace brand, other EPREL group, switch off.

### Commercial name declared as model identifier (GOU-4047, part 2)

Ulefone, Doogee and Cubot register the commercial name as model identifier (`Armor X16`, `Note 56 Plus`,
`KINGKONG Dura`, `V Max Play`), while the catalogue model is a capacity or a seller code (`5000MAHX2`, `56---`,
`ULEARX16DA`). For a catalogue brand naming a brand of `eprel-matching.commercial-name-brands` in whole words
(`DOOGEE OFFICIAL STORE` names Doogee), `SmartphoneReferenceMatcher.commercialName` reads the models the brand
registers in the smartphone group (`searchModelsBySupplier`, supplier equal to the brand in compact form). A model is
named by an offer title when it follows the brand (separators allowed, `Smartphone - DOOGEE - V MAX PLAY`), compared
without case nor separators (`Note56 Plus` = `Note 56 Plus`), the brand not preceded by an accessory marker, and is
followed by the end of the title, a punctuation mark, a generic word (`smartphone`, `android`, `double`...) or a
quantity with its unit or a decimal number (`128GB`, `20500mAh`, `6,52`, `5G`). "DOOGEE Note 56 Plus" names
`Note 56 Plus` and never `Note 56`; a plain number continues the name (`KingKong ES 4` is not `KINGKONG ES`). Several
models named give no match; no majority of titles is needed, the brand right before the name being the evidence.

Tests: Cubot 6221300289474 → 2785606, Doogee 6942654900418 → 2469208, Ulefone 6975326660570 → 2402609 (3 titles of
7), Doogee 6923740273678 → 2453452; rejections: `Note 56 Plus` record missing, plain number, two names, other brand,
accessory title, other EPREL group.

GOU-4056 (09/12/2026): in the smartphone group (`eprel-matching.smartphone-reference-group`), the title references
(GOU-3283) apply the same name end. A title or long catalogue model names a model only when the model, between word
boundaries, is followed there by the end, a punctuation mark, a generic word or a quantity
(`SmartphoneReferenceMatcher.endsName`): "DOOGEE Note 56 Plus" no longer gives `Note 56` when `Note 56 Plus` is not
registered. The other verticals are unchanged ("Candy Idea FIDCP X625 LIT 70 L"). A colour right after the model
("Oukitel G7 noir") no longer names it in that group, as in the commercial name rule. Products already matched to a
shorter model are not re-examined.

## Amendment (GOU-4048, 09/12/2026): curated table, a distinct source

Second step of lever 9: matches found by web search and verified blind by someone else are written in a versioned
table (`api/src/main/resources/eprel/eprel-curated-matches-v2.csv`, format 2), read by `EprelCuratedMatchTable`.
Switch `eprel-matching.curated-matches` (Java default `false`, `true` in prod and beta since GOU-4439). The table comes after
every other rule, ambiguity rejections included, and never replaces their match; the product model is not replaced.
The match keeps its source (`datasourceCodes["eprel.curatedMatch"]`, technical code); turned off or its entry
removed, the next batch searches such a product again and removes the match when no rule gives one. The search
signature gains the table number of the product. Format, validation and procedure: [EPREL curated matches](../operations/eprel-curated-matches.md).

GOU-5429 (28/12/2026): format 2 adds `displayModel`, the verified model shown on a matched product that has none, which
would otherwise stay excluded (`missing_model`). It is written and removed with the match
(`datasourceCodes["model.curated"]`), and it is no evidence: every rule of this ADR reads `Product.provenModel()`, not
`Product.model()`. Were it evidence, the exact model rule would find the record by itself, and the match could no
longer be removed (GOU-4195). First entries: 74 air conditioners (verdict GOU-5428). Scoring is unchanged.

## Amendment (GOU-4178, 13/12/2026): conflicting product codes

The search stops at the first product code with an exact EPREL record, so a wrong merchant code (`24115RA8EG`, Redmi
Note 14 Pro+) listed before the product code (`2510ERA8BG`, Note 15 Pro+) gave the other model, which was then
promoted and searched first. Switch `eprel-matching.conflicting-code-guard` (default `true`): before the curated table,
a match not given by the GTIN is removed when another code of the product (model, alternate models, MPN, split at
commas) is the exact model of a record of another model (not a prefix variant, not the same model core) and of a
compatible brand. Only the curated table can then match the product.

GOU-4229 (14/12/2026): a code that is one unit of the selected record (its model split at commas, semicolons and
spaced slashes) is not a conflict. The learned model `AS25S2SF1FA-BH / 1U25S2SM1FA` (Haier, 734350) gave the code
`1U25S2SM1FA`, the outdoor unit registered alone (60698), and the split lost its record.

GOU-4964 (25/12/2026): the offer titles can settle the conflict. When a strict majority of them names the model of one
of the codes of the product, and none names another model of the brand (rule of GOU-3283, `title-references`), that
record is kept and gives its model to the product. Essentiel B 3497674189563 held `ELF814-2B 7158448000` (297246),
learned from an earlier match, beside its MPN `ELF814-4b` (1643734): both titles name `ELF814-4B`, and the guard removed
its record. The catalogue model is no evidence here, as it is one of the codes in conflict.

GOU-5939 (01/01/2027): the offer titles choose between the models in conflict. This replaces the rule of GOU-4964, which
asked for a strict majority of all titles and ignored the titles that confirm the record. Each title is counted for the
models it holds in compact form, without leading article number; the units of a split record count for it, and a model
contained in a longer one that the same title names does not count.

1. The model of the record found is named by more titles than each other one: the record stays (LG `F84B15WHS`, 2009223,
   beside `F84B15MBS`).
2. Another model is named by more titles than each other one: its record is matched and gives its model to the product
   (Hisense `RB440N4BWE`, 336775, beside the catalogue model `RB440N4BCE`). A record with another GTIN is refused, and
   so is a split set for a unit sold alone.
3. A tie, or no model named: no match, as before. Only the curated table can then match the product.

Measured on prod data on 01/01/2027 (GOU-5937), the guard without this rule would have removed the record of 93 visible
products, 56 of them wrongly. It stays off in prod until the beta check. Known limit: one title is enough when
no other model is named in full. Samsung 8806099020613 (`GQ65QN70HAU`) has four titles with the short name `QN70H` and
one with `GQ65QN700AT`, another TV, and takes the record of the latter.

## Amendment (GOU-4943, 23/12/2026): codes shared by several models

Electro Depot registers `<article number> <model> <finish code>` (`978931 WF 714 A W566C`,
`10012651 WD 12814 A/E W566C`) and its product feed often gives the finish code alone. Before GOU-3278 that code found
the record of any model of the range; the aggregation then copied the model of the record on the product, and the exact
search found the same record again at each batch. Codes of 7 characters (`WAD929C`) still matched at random.

Switch `eprel-matching.shared-code-guard` (default `true`, on in prod since GOU-4964):

1. A code is shared when at least two models of the brand carry it, in whole words, after different texts
   (`SharedModelCodes`). A code at the start of the models is left out (`QW-NI15I47D34X-FR`/`-IT` are variants of one
   model, settled by the suffix rules), as is a code that is itself a registered model. The codes come from the EPREL
   models of the brand in the groups of the vertical; there is no list of codes or brands. Split system groups are left
   out: a unit belongs to several systems there.
2. A shared code is not searched and proves nothing. Among the models that carry it, the offer titles must name exactly
   one in full, article number left out, separators ignored. None or several give no match. The same model under two
   article numbers (`10001406` and `992210 14S40 B WAD929C`) counts as several. A record found by another code of the
   product stays, unless fewer titles name it (Candy 8059019127880 mixes the titles of two appliances).
3. A product model equal to one of these EPREL models is forgotten when the titles do not name it and no other
   reference of the product holds it. An MPN counts even when written the same way (GOU-4964): only the feeds write
   MPNs, never an EPREL match. Such a product is searched again at the next batch, without waiting for its
   refresh day. A record that names the GTIN of the product is never questioned.

A brand borrowed from the EPREL record counts to refuse a shared code, but gives no new match unless a title names it.

Limit: a product does not keep the source of its models, so rule 3 also forgets a model a merchant gave when it is
written in one form only, no MPN holds it and no title names it (`CI 3E7L0W`).

Whatever the switch, each search removes the whole previous `eprel` contribution before it applies the retained record:
an attribute the new record does not publish no longer keeps the value of the former appliance (3497670126517 kept the
7 kg of 1450128 after moving to 2459082, a 12 kg washer-drier).

## Amendment (GOU-5071, 24/12/2026): manufacturer reference written in the GTIN

Cecotec registers its article number as EPREL model (`02142`) and its offers give a commercial name only ("Bolero
CoolMarket Combi 250 White Glass"), so no product code reaches the record. The article number is in the GTIN:
`8435484` (company prefix) + `02142` + check digit. In a replay on the prod data of 24/12/2026, 222 of the 289 excluded
Cecotec products gain their record this way, and the products already matched keep theirs.

Switch `eprel-matching.gtin-references` (on in `application.yml`, beta and prod, since the beta proof of GOU-5134),
with the closed list `eprel-matching.gtin-reference-prefixes` (GTIN-13 prefixes per catalogue brand,
`Cecotec: ["8435484"]`):

1. The rule runs after the title and smartphone rules, for a product still without match and never after an ambiguity.
   The conflicting-code guard and the curated table come after it.
2. The record must register exactly that reference, under the catalogue brand and in the groups of the vertical, with
   the guards of the numeric references (GOU-3281): one model core, no other GTIN. A brand known only from an EPREL
   record is not enough.
3. The match is refused when the model, the MPN or an offer title holds another number of at least 5 digits that the
   brand registers too: 8435484001298 (`00129`) is sold as "Cecotec 02766".
4. The reference becomes the model of a product that has none; a catalogue model is kept. The match is traced in
   `datasourceCodes["eprel.gtinReference"]`.
5. Each search first forgets a model that came from this rule, otherwise the numeric rule would find the record again.
   With the switch off or the brand removed from the list, the next batch removes the match and that model.

A brand enters the list only after a measure: the reference must equal the EPREL model of its products already matched
otherwise, and the capacity and class of the records must agree with the titles. For Cecotec: 35 equal, 8 absent from
EPREL, 1 different.

Limit: the Java default of `EprelMatchingProperties` holds the Cecotec prefix too, and Spring merges the YAML map into
it. Erasing the brand from the YAML does not remove it: turn the switch off, or also remove it from the Java default.

Side effect: a new EPREL record also confirms a vertical. A product that merchants file under two verticals of the same
EPREL group goes to the first of them by id: a 46 L mini-fridge (8435484036177, `ONE_COMPARTMENT`, `FRESH_FOOD`) with one
"congélateur coffre" category moved from `refrigerator` to `freezer` in beta. The record is right, the vertical is not.

## Amendment (GOU-5430, 28/12/2026): sets taken for a unit sold alone, no market suffix rule

Three split air conditioners stayed excluded in prod although EPREL holds their system:

| Product | Cause | Result |
|---------|-------|--------|
| 00761062321211 `FTXF20E5V1B / RXF20E5V1B` | One title elides the second noun ("Unité Intérieure Ftxf20e Et Extérieure Rxf20e"), so the GOU-3279 rule read an indoor unit sold alone and left every system record, even 1685827 with the identical model | 1685827 |
| 03770022905009 `RXC60C`, `FTXC60C` | Same title defect. The market suffix (`FTXC60CV1B`) was not the obstacle: a part of at least 7 characters is already found inside the EPREL model | 1177859 |
| 04548848246953 `FTXZ25N` | Two systems share this indoor unit: 218083 (`RXZ25NV1B`) and 1842276 (`RXZ25NV1B9`). No title names the outdoor unit | No match, as intended |

Two corrections to "Unit sold alone", under the same switch `split-system-references`:

1. A French title that elides the second noun ("unité intérieure [reference] et extérieure", or the reverse, with at
   most 4 words between) names both units.
2. When the titles still look like a unit sold alone, the records whose every part is named by one offer title are
   kept, if that title calls neither reference a unit: "Adt71ux4rcl8 + Auw71u4rj7" sells the set (06946087364793, 2773110).
   "Unité intérieure MSZ-HR25VF compatible MUZ-HR25VF" does not.

An identical MODEL is not enough: it can come from a former EPREL match. Olimpia `OS-SENEH09EI` carries the model of the
system and is an indoor unit sold alone.

Rejected: a rule for the market suffixes of the units. On the 559 excluded prod air conditioners with offers
(28/12/2026), it would bring at most 6 products to one single system: 3 whose EPREL model holds a longer reference and
3 Samsung references that end with `EU` in the catalogue only. The threshold set for the rule was 10. The correction
above gains 3 products, and 5 of the 83 products read as a unit sold alone are now read as a set.

Limit: a set whose titles never name both units stays without match (Panasonic 05025232946327, "Kit-bz25-xke").

## Amendment (GOU-5622, 29/12/2026): monitor models of HP and Lenovo read in the titles without their EPREL code

HP and Lenovo register the commercial name of a monitor followed by a regulatory code: `E24 G4 HSD-0054-W`,
`HP Z22n G2(HSTND-9641-L)` at HP, the machine type `L27-45(A24270FL0)`, `T34WD-40(A253403T0)` at Lenovo. The offer
titles name `HP E24 G4` or `Lenovo L27-45`, so the title references (GOU-3283) found nothing: 18 of 457 HP monitors
and 42 of 300 Lenovo monitors were matched in prod (bench of GOU-5576, 29/12/2026).

1. The closed list of GOU-3282 gains two EPREL suffixes: HP `[ ]?\(?HST?N?D-[0-9A-Z]+(?:-[0-9A-Z]+)?\)?`, Lenovo
   `[ ]?\([A-Z0-9]+\)`. They also serve the suffix fallback of GOU-3282.
2. With `reference-suffixes` on, the title references compare the titles to the EPREL model without its EPREL suffix
   of the list (product codes excluded). The guards stay: one model named, strict majority, same brand. `Z24q` and
   `Z24q G3` stay two models; `L24-40` does not take `L24e-40`; titles naming two models match nothing. Among the
   records of the model kept, the suffix preference of GOU-3282 decides.
3. `eprel-matching.brand-suppliers` lists the EPREL suppliers of a catalogue brand that differ from it in compact form,
   read as the brand by the title references and the shared codes of GOU-4943. Default: `HP` → `HP, Inc.` (294
   records), which the whole-word supplier rule could not read. The YAML map is merged into the default.

Measure on the 5,670 prod monitors against the 14,065 EPREL monitor and professional display records: HP 18 → 237,
Lenovo 42 → 197, no product lost or changed, no other brand changed, no diagonal contradicting the record among the
374 products gained; 30 of them reviewed by hand, all right. `EprelMatchingRegressionTest` is unchanged.
`EprelSupplierModelsIT` holds the positive and negative cases on a real Elasticsearch.

The search signature does not change: the products left without match get the rule at their next miss refresh
(`api.eprel-miss-refresh-days`, 7), so the batch is not lengthened. Out of scope: MSI, LG, Philips, Asus.

## Amendment (GOU-5914, 01/01/2027): the "+" that ends a model name

`ProductModelCandidateHelper.compactModel` leaves the "+" out, and the stored catalogue model has lost its final "+".
`Tab A9` and `Tab A9+` were therefore equal for every rule, and the freshest record won: 14 of the 582 matched prod
tablets had the record of the other model. The helper also serves the URLs and other matchings, so it does not change.

Switch `eprel-matching.plus-sign-guard` (default `true`, off in prod until the beta proof), after the conflicting code
guard and before the curated table, on a record given neither by the GTIN nor by its reference (`PlusSignMatcher`):

1. The name is the EPREL model without its final "+" or "Plus", and without its supplier. Only what directly follows the
   name in a label counts: `Tab A9+`, `TAB A9 + - GRIS`, `Tab A9 Plus` and `Pro+5G` are "+" models; `8+256 Go`,
   `Tab A9 + étui` and `plus de 300 litres` are not; `Tab A9 + 128 Go` and `Tab A9 Pro+` say nothing of `Tab A9`.
2. A strict majority of the offer titles that hold the name decides. Otherwise a model, alternate model or MPN written
   with the "+" does; one written without it proves nothing. Such a reference against titles without "+" leaves the
   question open.
3. Read as the record is: the record is kept. Read the other way: the record of the same name and the same supplier
   replaces it, or none. Nothing read: a "+" record is removed, a record without "+" is removed only when the supplier
   also registers the "+" model. The correction below (GOU-5957) narrows the first case.

An energy class that ends a model (`KG39 A+`) is no part of its name. Split systems are left out: their "+" joins two
units. The search signature does not change: a matched product gets the rule at its next refresh
(`api.eprel-refresh-days`, 2), a product without match at its next miss refresh (7).

Measured offline on the matched prod tablets of 01/01/2027: 582 matches before and after, none gained, none lost, 14
changed (Doogee Tab A9, A9+, A9 Pro, A9 Pro+, Tab E3+ and Tab G6+), all read and right. On the 14,265 prod smartphones
with offers: 5,114 matches become 5,105, none gained, none changed, 9 lost (Ulefone Armor 34 Plus, 34 Pro Plus and 27T
Plus, Logicom Orion E2 Plus, Brondi Amico Vero 4G+, none registered under that name; and three Blackview BV6200 whose
model `BV6200 PLUS` came from the record itself).

### Correction (GOU-5957, 01/01/2027): appliances

In beta the guard removed the right record of four Miele dishwashers ("Active Plus") and of a Frigelux freezer
(`CUBECV40A++`). The guard chooses between two models that only a "+" tells apart; three cases are not that choice:

1. **Energy class.** An EPREL model that ends with `A+`, `A++` or `A+++`, glued to a digit or apart, ends with a class of
   the former scale: the record is kept. The smartphones and tablets group is left out, its label never had these
   classes. A class glued to another letter (`RF218RRA++`) is not read as one: the guard still judges that record.
2. **"P" for "Plus".** Merchants cut "Active Plus" to "Active P". The word "P" right after the name, in a title or a
   reference, is read "Plus" only when the supplier registers this name with the word "Plus" in full, in the record or
   in another one.
3. **Name absent.** When no title and no reference holds the name of a "+" record, there is nothing to compare: the
   record is kept, unless the supplier also registers the model without "+". No title of the G 5812 SC says "SC Front
   Active". Labels that hold the name and say nothing of the "+", or disagree, still remove the record: the three
   Blackview BV6200 stay without match.

Offline replay, guard off then on: on 5,114 matched smartphones (prod, 01/01/2027) 9 lose their record, and on 3,622
tablets 14 change record and none loses it. Both lists are the same as before this correction.

Out of scope: a "+" inside the identifier, as in `The Fairphone (Gen.6+) Model: FP6`. The six Fairphone products matched
to the Gen.6 and Gen.6+ records are right without this rule.

## Amendment (GOU-5915, 01/01/2027): references given by the merchants

Some merchants give the EPREL reference themselves, in raw attributes that no rule read: on rakuten.com,
`EPREL CERTIFICATION CODE` (the registration number, `2261267`) and `NUMERO DE MODELE DU FABRICANT` (the regulatory
model, `A3268`). The catalogue model of these products is often a commercial name ("IPAD AIR 11").

Switch `eprel-matching.merchant-references` (Java default and `application.yml`: off; on in beta; prod after the beta
proof), with the attribute names in `merchant-code-attributes` and `merchant-model-attributes`:

1. Last resort: the rule runs after every other rule, the curated table included, and only for a product still without
   match. It also runs after an ambiguity, because the merchant names the record. An existing match is never replaced: a
   merchant code that names another model is logged (`outcome=kept_other`).
2. The registration number first, then the model number. Merchants get the number wrong more often: 16 iPad Air have the
   code of A3460 and the number A3459. The model number serves only when no code gives an accepted record.
3. The record must be in the groups of the vertical, under the catalogue brand, without another GTIN. Brand
   equivalences are not used. A record of another screen size is refused when the sources give sizes
   (`merchant-screen-size-attributes`) and none is the size of the record, in inches or centimetres: a 40" Sharp
   carries the code of the 32" model. One agreeing source is enough, because merchant sizes are wrong too. Under
   `plus-sign-guard`, a record whose final "+" the labels contradict is refused too; labels that say nothing leave the
   choice to the merchant. Records of several models give no match. The guards "unit sold alone" and
   `conflicting-code-guard` apply, each under its own switch. For the second, the titles can confirm the record of the
   merchant, not replace it by another.
4. The match is traced in `datasourceCodes["eprel.merchantReference"]`, in the `eprel_merchant_reference` lines and in
   the `byMerchant=` count of `eprel-match.log`. The catalogue model is kept and the EPREL model is not learned, so no
   other rule can confirm the match later. With the switch off, or when the merchants stop giving a reference, the next
   batch removes the match.
5. The references are part of the search signature: a new merchant code starts a new search at the next batch.

Measure on prod, 01/01/2027, on the nine open verticals: of the products with offers and without match, 405
carry a reference, all from rakuten.com, and 66 gain a match, all by the registration number (the numbers alone are older
smartphones that EPREL does not hold). On the products already matched, the merchant code agrees in about 95 % of the
cases.
