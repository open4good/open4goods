---
title: "ADR 0012: Consumer product search"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0012: Consumer product search

Revised on 2026-11-28. The first version also described a final search built on the `SearchSlice`
of a source-neutral product projection. That projection was dropped at the October 2026 reset, so
only the decision below remains. It is in force since v1.0.63 (PR #3456, GOU-260).

## Context

Consumer search had optional query-time text embedding, kNN retrieval, a semantic fallback and
Java-side ranking. This added model and network cost and made relevance hard to explain.
Elasticsearch already provides French and English analysis, field weighting, exact matching and
`search_as_you_type`, which cover the consumer use cases without a query-time model.

## Decision

Public consumer product search is lexical. No query-time or indexing-time text embedding is
computed, and no kNN clause or semantic diagnostic remains. The request fields `semanticSearch` and
`searchType` are accepted, deprecated and ignored. Stored product vectors stay in the `embedding`
field without being read, migrated or deleted; image embeddings are unaffected (see
[embedding services](../embedding.md)).

Reintroducing semantic or hybrid retrieval requires a new Paperclip issue plus both a judged
relevance benchmark and a production-shaped capacity benchmark. Experimental hybrid code is not kept
dormant in the production path.

## Consequences

Search costs no text model and no query vector. Removing the two deprecated request fields is a
breaking change of the front-api contract and needs its own coordinated release.
