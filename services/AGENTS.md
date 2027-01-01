# Services - Agents Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)  
> This guide documents conventions for all microservices under `/services/`.

---

## 1. Overview

All microservices in this directory follow the root [AGENTS.md](../AGENTS.md) conventions. This guide consolidates common patterns and documents service-specific details.

---

## 2. Common Technology Stack

| Component | Standard |
|-----------|----------|
| **JDK** | Java 21 |
| **Framework** | Spring Boot 4.x |
| **Build tool** | Maven (part of multi-module reactor) |
| **Testing** | JUnit 5, AssertJ |

---

## 3. Standard Directory Structure

All services follow this layout:

```
services/<service-name>/
├─ src/main/java          ← Service implementation
├─ src/main/resources     ← Configuration and assets
├─ src/test/java          ← Unit tests
└─ pom.xml                ← Maven configuration
```

---

## 4. Build and Test Commands

### From a service directory

```bash
# Build and install
mvn --offline clean install

# Run tests only
mvn --offline test
```

### From repository root

```bash
# Build specific service with dependencies
mvn --offline -pl services/<service-name> -am clean install

# Test specific service
mvn --offline -pl services/<service-name> test
```

---

## 5. Service-Specific Guides

Each service has unique responsibilities and may have specific conventions beyond the common patterns above.

### brand

**Purpose**: Brand resolution and scoring logic reused across applications.

**Key Responsibilities**:
- Resolve brand names from product data
- Calculate brand reputation scores
- Maintain brand database
- Provide brand enrichment APIs

---

### captcha

**Purpose**: Handles captcha verification.

**Key Responsibilities**:
- Integrate with captcha providers (reCAPTCHA, hCaptcha, etc.)
- Verify captcha tokens
- Rate limiting and abuse prevention

**Security Guidelines**:
- Never log captcha tokens or user responses
- Implement token expiration validation
- Use environment variables for API keys

---

### contribution

**Purpose**: Manages user contributions to product data.

**Key Responsibilities**:
- Accept user-submitted product information
- Validate and moderate contributions
- Track contribution history
- Reward/gamification logic

---

### evaluation

**Purpose**: Product evaluation and scoring logic.

**Key Responsibilities**:
- Calculate product scores across multiple dimensions
- Aggregate ratings and reviews
- Apply evaluation algorithms
- Generate comparative assessments

---

### favicon

**Purpose**: Favicon fetching and caching service.

**Key Responsibilities**:
- Fetch favicons from merchant websites
- Cache favicon images
- Provide fallback icons
- Optimize icon formats and sizes

**Security**: read a requested URL or a link found in a page with
`PublicWebClient` only ([module README](favicon/README.md#public-urls-only)).

---

### feedservice

**Purpose**: Loads affiliation feed definitions (Awin, Effinity, CJ, Kwanko,
TradeTracker, Webgains) and indexes their CSV and XML product feeds.

**Security**: catalog and feed URLs carry API keys (Awin, Effinity). Never log
them, nor put them in an exception message or a health detail: use
`FeedIndexingWorker.loggableFeedUrl(url)`, `RemoteFileCachingService.loggableUrl(url)`
or a provider/feed name; see the
[module README](feedservice/README.md#secrets-in-feed-urls).

**Key Responsibilities**:
- Load feed catalogs and datasource definitions per affiliation provider
- Index CSV and XML product feeds into data fragments (XML: StAX, DTD and
  entities refused, see the [module README](feedservice/README.md#xml-product-feeds))
- Expose programs, promotions, transactions and tracking links per provider
- Tell the line registry of the api (`FeedLineRegistry`, ADR 0030) the
  fingerprint of each line read; see the
  [module README](feedservice/README.md#feed-line-registry-gou-5704-adr-0030)

---

### github-feedback

**Purpose**: GitHub integration for user feedback and issue tracking.

**Key Responsibilities**:
- Create GitHub issues from user feedback
- Sync feedback status with GitHub
- Authenticate with GitHub API
- Map feedback categories to issue labels

**Configuration**:
- Requires GitHub personal access token
- Configure repository and label mappings

---

### icecat

**Purpose**: Integration with Icecat product catalog.

**Key Responsibilities**:
- Fetch product data from Icecat API
- Transform Icecat data to internal model
- Handle Icecat authentication
- Cache product specifications

**Configuration**:
- Requires Icecat API credentials
- Configure data synchronization schedules

---

### image-processing

**Purpose**: Image processing and optimization service.

**Key Responsibilities**:
- Resize and crop product images
- Generate thumbnails and responsive variants
- Optimize image formats (WebP, AVIF)
- Apply watermarks if needed
- Extract image metadata

**Performance**:
- Use async processing for large batches
- Implement queue-based architecture
- Monitor memory usage

---

### opendata

**Purpose**: Generates the public GTIN and ISBN datasets (CSV in ZIP, ODbL) and their manifests.

**Key Responsibilities**:
- Export the products from Elasticsearch with a minimal `_source` projection and bounded pages: a GTIN/ISBN pass over
  the whole catalogue, then an impact pass over the impact verticals only (GOU-2556), with INFO progress lines
- Write the zips in a temporary folder, check disk space and the row guard, then publish atomically
- Write `gtin-manifest.json`, `isbn-manifest.json` and `manifest.json` last (rows, bytes, sha256, fill rates)
- For a vertical in ImpactScore version 3 only, close its impact dataset with the stored ImpactScore and its detail
  (GOU-5828): read through `ImpactScoreBreakdown.ofStored` alone, never computed nor conditioned here, and the pass
  projects everything that method reads; a column once published keeps its name and its place
- Publish with that dataset its scale file (`impact-<vertical>-scale.json`), which goes with its zip: the public script
  `scripts/opendata/impactscore_recompute.py` computes each score again from the two files (GOU-5828)
- Expose the generation status, health and metrics; generation runs in the api only (GOU-2248)
- Publish the zips and manifests on R2 through its S3 API after a successful pass, disabled by default
  (`OpenDataPublisher`, GOU-2289): temporary key, read back and sha256, copy, `manifest.json` last, budget guard
- Never serve a file: downloads come from `data.nudger.fr`; `front-api` reads the published `manifest.json`
  (GOU-2290) and `ui` only answers 301 on the legacy URLs, without depending on this module

See [docs/architecture/opendata.md](../docs/architecture/opendata.md).

---

### product-repository

**Purpose**: Stores and retrieves product data.

**Key Responsibilities**:
- Persist product entities
- Provide CRUD operations for products
- Implement search and filtering
- Manage product relationships
- Handle product versioning

**Data Access**:
- Primary repository for product domain
- May use Elasticsearch, MongoDB, or relational DB
- Implement proper indexing strategies
- Build every `_source` projection with `ProductRepository.customSourceFilter` (or a named `ProductProjection`),
  never with `new FetchSourceFilter(true, includes, excludes)`: Spring Data Elasticsearch then sends
  `"_source": true` and drops the fields (GOU-2960). `SourceFilterFactoryGuardTest` fails otherwise.
- A product read through a projection is partial: write it back with a partial update
  (`bulkUpdateDocument`), never with `index`, `store` or the full indexation queue.

---

### prompt

**Purpose**: Interacts with generative AI using prompt templates.

**Key Responsibilities**:
- Manage AI prompt templates
- Execute prompts against LLM APIs (OpenAI, Anthropic, etc.)
- Handle prompt versioning
- Track token usage and costs
- Implement retry logic and fallbacks

**AI Guidelines**:
- All prompts must be versioned in `src/main/resources/prompts/`
- Use structured logging for token usage and costs
- Implement rate limiting per API key
- Never log full prompt responses (may contain PII)
- Cache responses when appropriate
- Monitor for prompt injection attempts

**Configuration**:
- Requires LLM API keys (environment variables)
- Configure model selection and parameters
- Set token limits and timeouts

---

### remotefilecaching

**Purpose**: Remote file fetching and caching service.

**Security**: cached files are named after the SHA-256 of their URL and URLs
are logged as scheme, host and port only, because URLs can carry API keys. Never
name a cache file, or log a URL, from the URL itself; see the
[module README](remotefilecaching/README.md#cache-file-names).

**Key Responsibilities**:
- Fetch remote files (images, documents, etc.)
- Implement multi-level caching (memory, disk, CDN)
- Handle cache invalidation
- Provide cache statistics
- Manage storage quotas

**Performance**:
- Use async downloads
- Implement circuit breakers for unreliable sources
- Monitor cache hit rates

---

### serialisation

**Purpose**: Data serialization and format conversion service.

**Key Responsibilities**:
- Convert between data formats (JSON, XML, CSV, etc.)
- Handle schema validation
- Provide serialization utilities
- Support versioned data formats

---

### embedding-djl

**Purpose**: Shared DJL-based embedding starter.

**Key Responsibilities**:
- Provide reusable auto-configuration for text embeddings.
- Centralise DJL model loading and health checks for downstream services.
- Expose configuration properties for local vs remote models so applications fail fast when assets are missing.

---

### brand-sites

**Purpose**: Reads the product pages of the brand sites (Bosch, Smeg) into a store on disk, with the reading rules of
ADR 0028 (robots.txt, one request per second, stop on refusal). See [brand-sites/AGENTS.md](brand-sites/AGENTS.md).

**Key Responsibilities**:
- One YAML file per brand, validated at start; no brand class
- HTTP client, extraction of the GTIN, reference and table rows, no presentation text
- Store `<root-folder>/brand-sites/<brand>/`, freshness, resume, suspension, report per session
- Never depends on `api`: the sessions run in `api`, outside the batch, behind `brand-sites.<brand>.enabled`

---

### reference-datasets

**Purpose**: Streams the open reference datasets with a GTIN or an ISBN and keeps one state
snapshot per source (ADR 0021). See [reference-datasets/AGENTS.md](reference-datasets/AGENTS.md).

**Key Responsibilities**:
- `ReferenceDatasetProvider` contract and the neutral `ReferenceRecord`
- State snapshot on disk, diff (new, changed, retried, removed) and `min-rows-ratio` guard
- `ReferenceImportReport` counters and `reference-datasets.<id>.*` settings
- Never depends on `api`: the projection onto products lives there

---

### wikidata-service

**Purpose**: Fetches and caches Wikidata entities to enrich products with multilingual names,
images, numerical attributes, and Wikipedia sitelinks.

**Key Responsibilities**:
- Search by GTIN (P3962) in an in-memory table of every Wikidata GTIN, loaded by one SPARQL query a day (GOU-4862)
- Brand + model SPARQL fallback when no GTIN is found, off by default
- Cache fetched entities in Elasticsearch (`wikidata-entities` index) with configurable refresh
- Parse: labels/aliases (multilingual), images (P18), videos (P10), official website (P856),
  release date (P577), numeric claims (width P2049, height P2048, mass P2067, depth P2660),
  and Wikipedia sitelinks
- Feed enriched data as `DataFragment` through the standard aggregator pipeline

**Configuration**:
```yaml
wikidata:
  user-agent: "myapp/1.0 (https://myapp.example; contact@myapp.example) Spring-RestClient"
  politeness-delay-ms: 300
  refresh-in-days: 30
  gtin-index-refresh-in-hours: 24     # table of every Wikidata GTIN, one SPARQL query per load
  sparql-max-concurrent-queries: 4   # SPARQL queries in flight, all threads; WDQS accepts 5 per client
  connect-timeout-ms: 5000
  read-timeout-ms: 15000              # whole response; WDQS itself gives up after 60 s with a 502
  circuit-breaker-failure-threshold: 20   # consecutive failed products before skipping; 0 disables
  circuit-breaker-open-duration-ms: 600000
  # off: 0 product found in 25 995 searches. Turning it on brings the slowness back: up to 5 SPARQL queries per
  # product, and the circuit breaker does not open while "not found" answers come between the failures (GOU-4862)
  brand-model-fallback-enabled: false
  languages: [en, fr, de, es, it]
```

**Security Guidelines**:
- Always set a contact-bearing User-Agent; clients without one can be blocked by Wikimedia
- Respect HTTP 429 / Retry-After; do not hammer the SPARQL endpoint (60 s/min quota, 5 parallel queries per
  client: `RestWikidataApiClient` caps them with `sparql-max-concurrent-queries`, GOU-3242)
- No API key required; Wikidata is openly accessible

---

## 6. Common Service Patterns

### 6.1 Configuration

All services should:
- Use `@ConfigurationProperties` for external configuration
- Provide sensible defaults
- Document all configuration properties in `additional-spring-configuration-metadata.json`
- Support environment variable overrides

### 6.2 Error Handling

- Use custom exceptions extending from common base exceptions
- Return RFC 9457 Problem Detail responses for REST APIs
- Log errors with appropriate severity levels
- Implement circuit breakers for external dependencies

### 6.3 Testing

- Write unit tests for business logic
- Use Testcontainers for integration tests requiring external services
- Mock external APIs in unit tests
- Maintain test coverage above 70%

### 6.4 Logging

- Use SLF4J with parameterized messages
- Include correlation IDs for distributed tracing
- Log at appropriate levels (DEBUG, INFO, WARN, ERROR)
- Never log sensitive data (passwords, tokens, PII)

### 6.5 Security

- Never hardcode credentials
- Use Spring Security where appropriate
- Validate all inputs
- Implement rate limiting for public APIs
- Follow OWASP security guidelines

---

## 7. Adding a New Service

When creating a new microservice:

1. **Create directory structure** following the standard layout
2. **Add to parent POM** in `/services/pom.xml`
3. **Create service-specific section** in this guide
4. **Document**:
   - Purpose (one-line description)
   - Key responsibilities
   - Specific conventions or guidelines
   - Configuration requirements
   - Security considerations (if applicable)
5. **Follow root conventions** from [AGENTS.md](../AGENTS.md)

---

## 8. Questions?

For service-specific questions, consult this guide first. For project-wide conventions, see the [root AGENTS.md](../AGENTS.md). For architectural decisions, open a GitHub Discussion.
