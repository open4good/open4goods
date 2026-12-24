# Dependency maintenance and deployment runbook

## Purpose

Renovate maintains dependency versions while retaining human review as the
safety boundary. Green CI is required evidence for a merge, not permission to
merge automatically. No ADR or product API change is required for dependency
maintenance.

## Renovate policy

- Renovate extends `config:best-practices`, which pins Docker image and GitHub
  Action digests, enables configuration migration PRs, protects npm updates with
  a minimum release age, and maintains lock files weekly.
- Ordinary dependency branches and PRs are created every night before 06:00
  Europe/Paris time, lock-file maintenance on Mondays only. At most eight
  ordinary branches and PRs may be open at once.
- Maven versions are looked up on Google's mirror of Maven Central, because
  Central rate-limits the shared IPs of the Mend app. Reactor modules
  (`org.open4goods:*`) are excluded: a single 429 on them blocked every group.
- Non-major updates are grouped into four review domains: frontend npm, backend
  Maven, Python workers, and build/infrastructure (Dockerfiles, Compose, and
  GitHub Actions).
- `nuxt` in `frontend/` has its own "frontend nuxt" group, so that a Nuxt bump
  does not turn the whole frontend npm group red and gets its own review: a
  minor can change the bundler, the head tags and `$fetch` (see
  [Nuxt upgrades](#nuxt-upgrades)). Its Dependency Dashboard approval ended with
  the migration to Nuxt 4.7 (GOU-4843).
- Frontend lock-file maintenance is a separate, labelled maintenance PR.
- Renovate creates PRs immediately so the PR-only CI workflow can run. Automerge
  is explicitly disabled for all updates.
- Docker and Compose changes remain review-gated until PR CI also builds the
  affected runtime images. They are not candidates for a future automerge policy
  before that prerequisite is met.
- Major updates stay ungrouped, create one PR per skipped major version, and
  require a Dependency Dashboard checkbox before their PR is created.
- Vulnerability fixes are urgent, ungrouped, and manually reviewed. They bypass
  the normal schedule and ordinary PR/branch limits. They need the repository's
  Dependabot alerts to stay enabled; `osvVulnerabilityAlerts` completes them for
  direct dependencies. Do not set a root `branchConcurrentLimit`: it would also
  cap the security branches. The vuetify
  `allowedVersions` hold can still filter a security fix that only exists in 4.3
  or later.

## Review and release procedure

1. Review the Dependency Dashboard every week. An "Errored" section, or updates
   without any PR, means that Renovate is blocked: find the cause. Approve a major
   update there only when it is ready for a dedicated review.
2. Review each Renovate PR, its changelog, and all applicable CI results. Merge
   it manually only after the evidence is satisfactory.
3. Treat security PRs independently from the ordinary queue. Review and merge
   them manually as soon as their validation is acceptable.
4. Renovate stops updating a branch that has a human commit. Delete that branch
   once its PR is merged; GitHub does it by itself ("Automatically delete head
   branches").
5. Dependency changes reach `main` only through that manual review, then the
   merge queue and its required `PR gate` check (see the Merge section of
   [AGENTS.md](../../AGENTS.md)). This policy does not change the product API
   or require an ADR.

## Validation expectations

- Validate `renovate.json` with JSON parsing and Renovate's config validator.
- Confirm the Dependency Dashboard holds majors for approval, security fixes
  appear immediately, and no more than eight ordinary grouped branches exist,
  and its "Errored" section is empty.
- For generated frontend updates, run `pnpm install --frozen-lockfile`, typecheck, unit tests, and E2E.
  Retain the existing backend, worker, Compose, corpus, and secret-scan CI gates.
- Confirm Renovate PR metadata reports automerge as disabled.

## Nuxt upgrades

Before merging a Nuxt minor, compare the server HTML of the old and new builds
(title, robots, canonical, hreflang, JSON-LD, visible text) on the main page
types, then the `301` redirects and the `routeRules` headers. What Nuxt 4.4.8 to
4.7.1 changed without a build error (GOU-4843), each now set in
`frontend/nuxt.config.ts`:

- `$fetch` became an auto-import bound to Nuxt's own client: `imports:sources`
  removes it, otherwise the client POSTs lose their CSRF token.
- Setting `codeSplitting` drops Nuxt's default groups: the `entry` group is
  declared again, otherwise the entry is cut into 80 files.
- The default browser target of Vite 8 is higher: `build.target` keeps the one of
  Vite 7.
- The source web manifest is copied before the service worker is generated: listed
  twice in the precache, it emptied it. The precache now holds `/offline` alone.

`unhead` and `h3` are not direct dependencies: they follow Nuxt. `h3` stays on
1.x through `nitropack`, without an override.
