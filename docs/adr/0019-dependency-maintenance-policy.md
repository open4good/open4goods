---
title: "ADR 0019: Dependency maintenance and release policy"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0019: Dependency maintenance and release policy

## Context

Renovate maintains dependency versions while retaining human review as the
safety boundary. Green CI is required evidence for a merge, not permission to
merge automatically. No ADR or product API change is required for ordinary
dependency maintenance.

## Decision

### Renovate policy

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
- Frontend lock-file maintenance is a separate, labelled maintenance PR.
- Renovate creates PRs immediately so the PR-only CI workflow can run. Automerge
  is disabled for all updates.
- Docker and Compose changes remain review-gated until PR CI also builds the
  affected runtime images; they are not candidates for a future automerge policy
  before that prerequisite is met.
- Major updates stay ungrouped, create one PR per skipped major version, and
  require a Dependency Dashboard checkbox before their PR is created.
- Vulnerability fixes are urgent, ungrouped, and manually reviewed. They bypass
  the normal schedule and ordinary PR/branch limits. They need the repository's
  Dependabot alerts to stay enabled; `osvVulnerabilityAlerts` completes them for
  direct dependencies. Do not set a root `branchConcurrentLimit`: it would also
  cap the security branches. Security PRs skip the dashboard approval of the Nuxt
  toolchain, but the vuetify `allowedVersions` hold can filter a fix that only
  exists in 4.3 or later.

### Review and release procedure

1. Review the Dependency Dashboard every week. An "Errored" section, or updates
   without any PR, means that Renovate is blocked: find the cause. Approve a major
   update there only when it is ready for a dedicated review.
2. Review each Renovate PR, its changelog, and all applicable CI results. Merge
   it manually only after the evidence is satisfactory.
3. Treat security PRs independently from the ordinary queue. Review and merge
   them manually as soon as their validation is acceptable.
4. Dependency changes reach `main` only through that manual review, and
   Renovate automerge stays disabled. The weekly Paperclip routine
   "Dependances Renovate" (Dev, Tuesday) checks the
   Dependency Dashboard, reviews and merges the ordinary groups through a QA
   sub-issue and lists major updates for the CTO.

### Validation expectations

- Validate `renovate.json` with JSON parsing and Renovate's config validator.
- Confirm the Dependency Dashboard holds majors for approval, security fixes
  appear immediately, and no more than eight ordinary grouped branches exist,
  and its "Errored" section is empty.
- For generated frontend updates, run `pnpm install --frozen-lockfile`, typecheck, unit tests, and E2E.
  Retain the existing backend, worker, Compose, corpus, and secret-scan CI gates.
- Confirm Renovate PR metadata reports automerge as disabled.
