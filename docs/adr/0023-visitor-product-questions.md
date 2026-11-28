---
title: "ADR 0023: Visitor product questions answered by an agent CLI"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0023: Visitor product questions answered by an agent CLI

## Context

The goal is qualified traffic to affiliate links. Facts on 2026-11-28:

- Plausible, 29/10 to 27/11/2026: 226 visitors clicked an affiliate link, all from
  product pages. Blog and guide pages produced no direct click. chatgpt.com sent
  289 visitors and 64 of them clicked (22 %); Google sent 1,056 and 68 clicked (6 %).
  Visitors who asked an assistant first are the most qualified ones.
- The SEO audit of 2026-11-25 found about 19 % of product URLs indexed, with thin
  templated content and weak internal linking among the causes.
- Blog posts and guides are compiled into the Nuxt build: a new page needs a deploy.
- `api` runs as a bare JVM under systemd (`nudger-jvm@api`, default `KillMode`
  control-group, `TimeoutStopSec=60s`). Every prod release restarts it and kills
  its child processes. Its Unix user can read the config directory that holds the
  Elasticsearch, SMTP and API-key secrets.
- Agent CLIs differ in output format, schema enforcement, MCP config format, web
  tools and permission flags. The Agent Client Protocol does not standardise schema
  output or budgets, and its Java client is pre-1.0.
- Vendor terms, checked on 2026-11-28:
  - Anthropic does not permit routing requests "through Free, Pro, Max, or Ultra
    plan credentials on behalf of their users"
    (code.claude.com/docs/en/legal-and-compliance).
  - ChatGPT Plus and Pro are personal. ChatGPT Business seats belong to a single
    end user, and its agreement routes end-user products to the API. Codex allows one
    `auth.json` per runner, never shared across concurrent jobs.
  - GitHub: "your login may only be used by one person". Google does not address
    the case.
  - Gemini grounding results may only be displayed "to the end user who submitted
    the prompt", which excludes publishing them.
  - Anthropic requires citations when web search results are shown to end users.
- The `/prompt` page (front-api `AgentController` and `AgentService`) turns visitor
  prompts into GitHub issues that nothing consumes.

## Decision

1. **Feature.** A visitor asks a buying question about one of the enabled
   verticals. A short interactive grill follows. An agent writes an answer page, an
   editor validates it, and the page is published, indexed and linked. Questions
   outside the enabled verticals are refused and logged. French only.
2. **Ownership.**
   - front-api serves the public endpoints: submit, grill answers, tracking by an
     unguessable token. It verifies hCaptcha before any LLM call, limits each IP to
     3 questions a day, and suggests already published questions before submission.
     Editor endpoints require `ROLE_SITEEDITOR`.
   - An Elasticsearch index holds the request state and the article. States:
     submitted, grill ready, grill answered, generating, awaiting review, then
     published, rejected or expired. A grill unanswered for 7 days expires.
   - `api` orchestrates. It polls the index and claims a request with a lease that
     expires, so a dead `api` instance never strands a request. It enforces the caps
     (30 grill runs and 10 article runs a day, plus a monthly budget), sends runs to
     the runner, validates their output and retries once.
   - An **agent runner** container only executes a CLI run and returns its output.
     It holds provider credentials and no Nudger secret. Its egress is HTTPS plus the
     internal MCP port. CLI versions are pinned in its image. Each run gets a fresh
     home and working directory, shell and file tools are disabled, and a wall-clock
     timeout kills it.
   - The runner API is asynchronous. Submitting a run returns a run id, and a status
     endpoint serves the result, kept for 24 hours. `api` stores the run id in the
     request and, after a restart, resumes polling that run instead of starting a new
     one: a release neither loses a result nor bills a run twice.
3. **Two runs per question.** Both may search the web. The `mcp-server` of ADR 0022
   is the only source of Nudger data: no precomputed figure is injected into a
   prompt.
   - The grill run checks scope, reformulates the question and returns at most 5
     multiple-choice questions.
   - The article run returns JSON matching a schema: title, situation, lead answer,
     sections, dated Nudger figures with the tool that produced each, recommended
     GTINs, category and subcategory links, sources.
4. **Output validation in `api`.** The JSON matches the schema. Each GTIN exists, has
   an active offer and a rated ImpactScore, and products are ranked by ImpactScore or
   price only (ADR 0022). The text holds no merchant URL and no product price, and
   links only to categories and subcategories. Products appear only through widgets
   rendered from GTINs, so links returned by the MCP never reach the page.
5. **Provider adapters** sit behind one interface, without ACP. Version 1 ships Claude
   Code (`--bare`, `--tools`, `--json-schema`, `--max-budget-usd`) and Codex CLI
   (`--output-schema`, live web search). Gemini CLI waits for a shared web search and
   fetch MCP, because of its grounding terms. Models are configurable per run type.
6. **Billing.** Public traffic runs only on
   pay-per-use commercial terms (API key, Vertex, Bedrock) or with written approval
   from the vendor for another mode. Builds and beta tests use an API key.
7. **Publication.**
   - Server-rendered page at `/{vertical}/questions/{slug}`, plus a hub per vertical,
     a global `/questions` hub, a block on the category page and sitemap entries.
   - JSON-LD `Article` with Nudger as author and publisher, and the notice "Réponse
     rédigée avec l'aide d'une IA, vérifiée et validée par l'équipe Nudger" with the
     validation date.
   - Sources are listed with `rel="nofollow"`. No raw HTML is rendered.
   - Affiliate clicks carry `from=/questions/...`. That prefix joins the allow-list
     of `AffiliationService.sanitiseContentPath` and `affiliation-content-path.ts`.
8. **Editor validation** for every page: approve, reject with a reason, or regenerate
   with a note. Regeneration also works on a published page. No inline editing in
   version 1.
9. **Visitor data.** The question is never published verbatim: it is reformulated
   without identifying detail. Publication is the condition of the service, stated
   before submission. The optional email only notifies publication or refusal and is
   deleted once sent. No account.
10. **Rollout.** A feature flag enables the feature on beta. Prod stays disabled until
    point 6 is met.
11. `/prompt`, `AgentController`, `AgentService`, the `front.agent` configuration and
    the `/opensource` link to `/prompt` are deleted. Feedback stays.

## Considered options

- **Paperclip routine as the worker.** Rejected: the feature is a product component
  launched by `api`, independent of the agent fleet and of its quota.
- **Git as the store** (`api` opens a pull request, the merge is the validation, the
  release train publishes). Rejected: request state must live at runtime anyway, `api`
  would write to the public repository, and publication would lag 1 to 3 days.
- **CLI as a subprocess of `api`.** Rejected: the CLI would run as the `api` user next
  to its secrets, safety would rest on every vendor's flags, and each release would
  kill the runs in flight.
- **Nudger figures computed by `api` and injected into the prompt.** Rejected to keep
  one data path, which puts `mcp-server` on the critical path.
- **Grill from vertical criteria, or one short call through `services/prompt`.**
  Rejected in favour of the CLI, accepting a 20 to 60 s wait.
- **Stop criteria.** None: the feature ships. Funnel events are tracked.

## Consequences

- `mcp-server` needs, in a pull request of its own: category statistics, subcategories
  with their URLs, attribute and active-offer filters, technical attributes in
  `get_product`, and an internal listener without rate limiting for the runner. Then
  its deployment (ADR 0022 consequences).
- New infrastructure: the runner image and its compose service in `open4goods-config`,
  and provider keys as rows of `scripts/deploy/render-service-secrets.sh`.
- front-api rate limiting must be implemented: `front.rate-limit` exists but nothing
  enforces it.
- Codex live web search in `exec` mode is not confirmed by its documentation: check it
  when building the adapter.
- The ranking page ([ranking and listing disclosure](../business/ranking-and-listing-disclosure.md))
  must describe how Question pages select products.
- Cost ceiling at the caps: about 10 article runs a day at 1 to 2 USD each, under a
  monthly budget.
