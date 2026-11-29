# Product-repository Service

> **Service Guide**: See [/services/AGENTS.md](../AGENTS.md#product-repository) for detailed guidance.

**Purpose**: Stores and retrieves product data.

**Index settings**: `model/src/main/resources/product-settings.json` fixes `index.mapping.exclude_source_vectors=false` at index creation (Elasticsearch ≥ 9.1 otherwise drops `embedding` from `_source`, so a full rewrite would lose it). An existing index is not modified.
