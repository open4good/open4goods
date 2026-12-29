---
title: "ADR 0012: Consumer product search"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0012: Consumer product search

Revised on 2026-11-28. The first version also described a final search built on the `SearchSlice`
of a source-neutral product projection. That projection was dropped at the October 2026 reset, so
only the decision below remains. It is in force since v1.0.63 (PR #3456, GOU-260). Amended on
2026-12-18 (GOU-4403): the context now states the analysis the index really applies, and the
decision adds the language sub-fields. Amended on 2026-12-29: a trial of semantic search is authorised, search stays
lexical until it concludes.

## Context

Consumer search had optional query-time text embedding, kNN retrieval, a semantic fallback and
Java-side ranking. This added model and network cost and made relevance hard to explain.
Elasticsearch provides language analysis, field weighting, exact matching and `search_as_you_type`,
which cover the consumer use cases without a query-time model. The products index does not use
Elasticsearch's language analyzers, though: its analyzer named `french` only strips HTML, lowercases
and folds accents, with no stemming, elision or stop words (`product-settings.json`).

## Decision

Public consumer product search is lexical. No query-time or indexing-time text embedding is
computed, and no kNN clause or semantic diagnostic remains. The request fields `semanticSearch` and
`searchType` are accepted, deprecated and ignored. Stored product vectors stay in the `embedding`
field without being read, migrated or deleted; image embeddings are unaffected (see
[embedding services](../embedding.md)).

Text analysis stays without stemming. `offerNames` keeps its `french` analyzer, and the French search
matches it alone. Each other edition language has a sub-field of `offerNames` in the single products
index (ADR 0025, section 11): `offerNames.de` and `offerNames.en`, analyzed like `offerNames` plus the
language's stop words (and the German umlaut and `ß` normalisation). A German or English query
matches `offerNames` and its language sub-field. Stemming, elision or synonyms change what a query
matches: they are relevance work, with their own issue and a judged relevance benchmark.

Reintroducing semantic or hybrid retrieval requires a new Paperclip issue plus both a judged
relevance benchmark and a production-shaped capacity benchmark. Experimental hybrid code is not kept
dormant in the production path.

### Trial of semantic search

The owner authorised a trial on 2026-12-29. It opens no code path in production: `main` stays lexical until this ADR is
revised with its results.

- **Scope.** Vectors complete the keyword search, within the verticals only. They never replace it.
- **Relevance.** 100 real queries are judged: a first reading, then the owner settles the doubtful cases. Two candidates
  are compared with the current search: a model shared by images and text, and a text model, both on French queries.
- **Threshold.** The gain required is written in the issue of the trial before the first run. Semantic search is kept
  only if it is clearly better than keywords alone, with no loss on queries that name an exact model.
- **Capacity.** The query vector is computed on the server at all times, never by the external worker (ADR 0029). The
  trial names the process that computes it and measures the added latency and memory.
- **Storage.** Vectors are kept in the analysis store (ADR 0029). For search, the starting point is a copy in the
  vertical indexes, never in the global index. A full write of a product (ADR 0026) would erase a vector that is not in
  `Product`, so the trial also settles who writes this copy and what it costs at each price change.

## Consequences

Search costs no text model and no query vector. Removing the two deprecated request fields is a
breaking change of the front-api contract and needs its own coordinated release.
