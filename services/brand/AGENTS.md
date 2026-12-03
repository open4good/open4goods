# Brand Service

> **Service Guide**: See [/services/AGENTS.md](../AGENTS.md#brand) for detailed guidance.

**Purpose**: Brand resolution and scoring logic reused across applications.

## Brand referential

- Production reads `brands-company-mapping.json` and `brands/{company-id}.json` from the `main` branch of
  `open4good/brands-company-mapping`. Schema changes stay additive: this loader ships to production
  before any JSON on `main` uses a new field.
- `company-id` is the brand-wide company. The optional `manufacturers` array
  (`[{ "categories": [vertical ids], "company-id", "sources": [] }]`) overrides it for the verticals it lists.
  `BrandService.manufacturer(brand, vertical)` returns that manufacturer and its group (`parentCompanyId`);
  `manufacturingSites(brand, vertical)` follows the same resolution.
