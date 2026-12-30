# open4goods - Agents Guide (Root)

This guide defines **project-wide conventions** for all human contributors **and AI coding agents** working on the open4goods repository.  
Adhering to these rules keeps every sub-project consistent, maintainable, and predictable for automated tools (LLMs included).

> **Where to look next**  
> Each sub-module (e.g. `/api`, `/services/*`) ships its own `agents.md` that may add or override rules.  
> The standards below are **mandatory everywhere** unless a module's guide explicitly says otherwise.

---

## 1  Technology stack

| Area            | Standard                           |
|-----------------|------------------------------------|
| **JDK**         | Java 21                            |
| **Framework**   | Spring Boot 4.x                    |
| **Build tool**  | Maven 3.9+ (reactor / multi-module) |
| **Testing**     | JUnit 5, AssertJ, Testcontainers   |

---

## 2  Standard package layout

Every module follows a *type-based* (layered) structure under  
`org.open4goods.<module>`:

```
org.open4goods.<module>
├─ config        ← @Configuration
├─ config.yml    ← @ConfigurationProperties, or yaml related configuration properties
├─ controller    ← @RestController / @Controller
├─ service       ← @Service
├─ repository    ← @Repository (Spring Data or custom DAO)
├─ dto           ← Records / simple POJOs for transport
├─ model         ← Domain entities / JPA @Entity
├─ util          ← Generic helpers (use sparingly)
└─ Application   ← <ModuleName>Application (@SpringBootApplication)
```

**Layering rule**

```
controller → service → repository
```

No class in a lower layer may depend on a higher one.

---

## 3  Naming conventions

| Layer / Role        | Suffix example                     |
|---------------------|------------------------------------|
| Main application    | `ApiApplication`                   |
| Controller          | `ProductController`                |
| Service (interface) | `ProductService`                   |
| Service impl        | `ProductServiceImpl` (or clearer)  |
| Repository          | `ProductRepository`, `ElasticProductRepository` |
| DTO                 | `ProductDto`, `CreateOrderRequest` |
| Config              | `WebSecurityConfig`                |
| Exception           | `ProductNotFoundException`         |

---

## 4  Spring stereotype usage

| Package        | Required annotation                             |
|----------------|-------------------------------------------------|
| `controller`   | `@RestController` (REST) or `@Controller` (MVC) |
| `service`      | `@Service`                                      |
| `repository`   | `@Repository` (or Spring Data interface)        |
| `config`       | `@Configuration` (+ `@ConfigurationProperties`) |
| Misc beans     | `@Component` (or a specialised stereotype)      |

- **Injection**: Constructor-based, `final` fields. Never use field injection.  
- **DTOs**: Prefer Java 21 records for immutability and zero boiler-plate.

---

## 5  Coding standards

- **Language features**: Records (except for Spring Boot config binding), sealed classes, pattern matching where useful.  
- **Error handling**: Custom exceptions + RFC 9457 / Problem-Detail responses.  
- **Logging**: SLF4J parameterised messages and structured logging.  
- **Tests**: Every feature or bug-fix gets a test at the level where the defect would occur. Elasticsearch query, mapping or projection → test on a real Elasticsearch (Testcontainers, `*IT`); JSON-LD, SEO, SSR → test on the rendered page; pure logic → unit test. A mock (Mockito) does not prove an integration: avoid it when it would replace the layer where the risk lies.  
- **No test pile-up** (decision of 21/12/2026, GOU-4806): (a) acceptance specs written for a batch (`*-v1` matrices, batch recipes) are merged into the common page sweep or deleted once the batch's own lab acceptance is done, like the old code they replaced; (b) a new test extends the existing test class or spec of the behaviour instead of creating one file per card; (c) no test reads Markdown prose, documentation or a CI workflow. QA checks this in review.
- **Javadoc**: Javadoc on the **public API** (public classes and methods exposed outside the module, contracts); keep it up-to-date when modifying them. No obligation on internal code.  
- **TODOs**: Resolve or raise an issue; none should remain in committed code. `PR gate` refuses a `TODO` or `FIXME` added in a `.java` file (`scripts/github/check_added_java_todos.py`).

---

## 6  Build & test

To compile **all modules**:

```bash
mvn --offline clean install
```

Maven 3.9 or later is required (Surefire 3.7 refuses older versions). After an update of the Maven
dependencies or plugins, run the first build once without `--offline` to fill the local cache.

The integration tests (`*IT`, Testcontainers, Docker required) only run with
the `it` profile, which binds the failsafe goals. In a PR, the job
"Integration tests" of `PR gate` runs them when the PR changes a module that
has some or one of its dependencies
([docs/operations/ci-workflows-status.md](docs/operations/ci-workflows-status.md)).

```bash
mvn -Pit verify -pl services/product-repository -am -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false
```

An `*IT` on Elasticsearch uses the container shared by the JVM (`@SharedElasticsearch`, module `test-support`)
rather than a `@Container` of its own; see [test-support/AGENTS.md](test-support/AGENTS.md).

Run the canonical lint suite before handoff:

```bash
./scripts/lint.sh
./scripts/lint.sh --fix
```

The suite covers Markdown/JSON text normalization, YAML, shell scripts, GitHub
Actions, Docker Compose, Dockerfiles when `hadolint` is installed, and the Nuxt
frontend lint checks. It does not build or generate the frontend.

The repository uses a tracked pre-push hook in `.githooks/pre-push`. Enable it
with:

```bash
git config core.hooksPath .githooks
```

## 6.1  Documentation policy

- Use [docs/README.md](docs/README.md) as the documentation entry point.
- Put significant architecture decisions in `docs/adr/` and link them from
  [docs/adr/README.md](docs/adr/README.md).
- Put shared designs and contracts in `docs/architecture/`.
- Put repeatable operational procedures in `docs/operations/`.
- Update the nearest durable document when code changes behavior, contracts,
  deployment, developer workflow, or AI-agent workflow.
- Markdown and JSON must use ASCII punctuation normalized by
  `scripts/python/text_replacements.py`. Generated release notes under
  `frontend/app/public/reports/` are excluded, as in `.yamllint`.

## 6.2  Service secrets

- Beta and prod secrets live in the `beta` / `prod` GitHub Environments of
  `open4good/open4goods`, never in this repository; they leave
  `open4goods-config` as they are rotated (D140, ADR-0006, GOU-1038).
- `scripts/deploy/render-service-secrets.sh` is the single table of what each
  service receives (Spring config tree file or env line). A new secret is a row
  of that table, mapped in the workflows that render its service, plus a
  property in the module's `RenderedSecretsConfigTreeTest` (which fails when a
  `tree` row has no consumer). A secret that must never reach prod is also
  listed in `BETA_ONLY_SECRETS` of the script. See
  [docs/operations/prod-service-secrets.md](docs/operations/prod-service-secrets.md).
- A password that must first change at its source (Elasticsearch, Kibana) or
  a compose infrastructure key is a `source` row, rendered only by
  `infraSecrets.yml` (`scripts/deploy/infra-secrets.sh`). See
  [docs/operations/infra-secrets-rotation.md](docs/operations/infra-secrets-rotation.md).

## 6.3  Legal questions

- Legal questions (licences, vendor terms, consumer law, legal pages) are
  handled by the owner in a separate cycle. Agents do not write legal analyses
  or legal-risk notes in this repository (docs, ADRs, comments).
- A legal question never blocks engineering work: ship behind a disabled flag
  or a dark launch. Enabling it in production is the owner's decision.

## 7  Pull-request checklist

1. Clear commit & PR description (**why** and **what**).  
2. `mvn --offline clean install` passes locally.  
3. Tests added/updated; coverage not reduced; no new test file when an existing class or spec covers the behaviour.  
4. `./scripts/lint.sh` passes locally.
5. Docs (agents.md, README, ADR, public-API Javadoc, spring-configuration-metadata.json) updated.

**Merge**: `main` uses a GitHub merge queue (ruleset `main merge queue (GOU-3132)`, squash, required check `PR gate`).
Once `PR gate` is green on the PR, queue it with the GraphQL `enqueuePullRequest` mutation, pinned to the reviewed
head SHA (`gh pr merge` fails with "Auto merge is not allowed": repository auto-merge is off; the REST merge endpoint
is refused):
`gh api graphql -f query='mutation($id:ID!,$sha:GitObjectID!){enqueuePullRequest(input:{pullRequestId:$id,expectedHeadOid:$sha}){mergeQueueEntry{position}}}' -f id="$(gh pr view <n> --json id -q .id)" -f sha=<reviewed head SHA>`.
The queue runs `PR gate` again on the PR rebuilt on top of `main` (`merge_group` event) and merges it if green; the
merged SHA is `gh pr view <n> --json mergeCommit -q .mergeCommit.oid` once `state` is `MERGED`. The branch does not
need to be up to date: no `gh pr update-branch` loops. A PR removed from the queue (red group) is fixed, then
queued again. Never `--admin`. Rollback: delete the ruleset and set `required_status_checks.strict` back to `true`.
**Merge when ready** (button on the PR page) works before `PR gate` is green, although repository auto-merge is off:
GitHub queues the PR once the gate passes. It is for the repository owner only, on a reviewed PR that gets no further
push: it is not pinned to a SHA, and a commit pushed afterwards by an account with write access leaves the PR armed
(checked on #4403), so that commit would merge unreviewed. Cancel it with **Disable auto-merge** on the PR. Agents
never use it: they queue with `enqueuePullRequest` after the review.
`PR gate` (`.github/workflows/pr-gate.yml`) runs on every PR and calls the Maven, frontend, lint and config
workflows that the changed paths need; see [docs/operations/ci-workflows-status.md](docs/operations/ci-workflows-status.md).

---

## 8  Rationale

A predictable, enforced structure lowers cognitive load for humans and gives large-language models a deterministic environment in which to operate. This accelerates onboarding, reduces bugs, and keeps architecture sound as we migrate monolith parts to independent Spring Boot services (see `services/*`).

## 9  Automated dependency updates

Dependencies for Maven modules, the Node project (`frontend`), and GitHub
Actions workflows are maintained by Renovate. Updates run nightly (before 06:00
Europe/Paris time); majors wait for a Dependency Dashboard approval, and patches at least 7 days old merge on green CI
alone. Policy: [ADR 0019](docs/adr/0019-dependency-maintenance-policy.md).

## 10  Module-Specific Guides

For detailed module-specific conventions, see:

- **Frontend**: [frontend/AGENTS.md](frontend/AGENTS.md) - Nuxt 4 / Vue 3 / Vuetify
- **Front API**: [front-api/AGENTS.md](front-api/AGENTS.md) - SpringDoc / OpenAPI
- **Agent runner**: [agent-runner/AGENTS.md](agent-runner/AGENTS.md) - Agent CLI runner, no Nudger secret (ADR 0023)
- **MCP server**: [mcp-server/AGENTS.md](mcp-server/AGENTS.md) - Public MCP tools for AI assistants (ADR 0022)
- **Services**: [services/AGENTS.md](services/AGENTS.md) - Service modules (19)
- **Core Modules**: [admin](admin/AGENTS.md), [api](api/AGENTS.md), [commons](commons/AGENTS.md), [model](model/AGENTS.md), [verticals](verticals/AGENTS.md)
- **UI (legacy)**: [ui/AGENTS.md](ui/AGENTS.md) - static.nudger.fr resources, sitemaps and open data redirect only

---

## 11  AI Search & Navigation (Java MCP Servers)

### Project MCP capabilities

For Nudger work, use Context7 for current library documentation, Nuxt and Vuetify for frontend
APIs, JavaLens for Java semantics, and the **Nudger** Plausible statistics connection for
traffic questions. The Maven CLI remains the build authority; no Maven MCP is required.
JavaLens on `main` helps initial orientation. For references affected by an issue, open the
issue worktree in the on-demand Java semantic connection, wait for indexing, then query that
workspace. If it is unavailable, state that a `main` result may miss the issue branch.

These are project guidelines for Paperclip agents and local coding assistants. Paperclip
connections, credentials and agent grants are managed in Paperclip, not by this file.
`.mcp.json` configures local assistants only and does not install tools in Paperclip. Agent
grants can span projects, so choose the connection for the issue's project. A future SEO
agent may carry DataForSEO as a role-specific connection; it is not part of every agent's
baseline. Ops uses its existing Remote ops connections for Java profiling on beta/prod.

To stop AI agents from trying to `grep` a massive Java project (which results in endless false positives for overloaded methods, interface implementations, or generic names), use system prompts or explicit triggering to force the use of compiler-level tools.

### 11.1  Frame prompts explicitly
Instead of asking:
> "Find where updateUser is called."

Say:
> "Use the JavaLens `find_references` tool to trace the call hierarchy of `UserService.updateUser` across the project. Do not use grep or plain text search."

### 11.2  Inject into System Instructions (`.clauderc` / Cursor Rules / System Prompts)
Add a rule to system instructions to correct model search bias:

```text
You are working on a large Java project. Do not use standard text-search (grep, ripgrep, find_in_files) to navigate code or find method usages. Text search creates false positives due to method overloading and interface implementations. You must prioritize the semantic Java MCP tools available to you (such as JavaLens or Java Class Analyzer) for navigating call structures, finding references, and decompiling dependencies.
```

By embedding this instruction, the AI agent relies on compiler-level accuracy rather than guessing with text searches.

---

> **Questions?**
> Open a GitHub Discussion or justify any deviation in your PR description.
