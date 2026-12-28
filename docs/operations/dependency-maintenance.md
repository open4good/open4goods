# Dependency maintenance and deployment runbook

## Purpose

Renovate maintains dependency versions. Human review stays the safety boundary
for every update except patches at least 7 days old, which merge on green CI
alone (owner decision, 21/12/2026). No ADR or product API change is required for
dependency maintenance.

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
- Renovate creates PRs immediately so the PR-only CI workflow can run.
- **Automerge covers Maven and frontend npm patches only.** Patches have their own
  groups ("backend Maven patches", "frontend npm patches"). Renovate queues such a
  PR itself once every version it proposes is 7 days old and all its checks are
  green, on weekdays between 07:00 and 12:00 Europe/Paris, before the daily batch.
  The merge queue then runs `PR gate` again.
  - The 7 days cover the packages named in `package.json` and the POMs, not the
    transitive packages that an npm patch adds to the lock file.
  - `updateNotScheduled` is `true` on these two groups: outside the nightly
    schedule, Renovate otherwise skips an existing branch and never reaches its
    automerge.
  - Reviewed by hand, even for a patch: `0.x` versions, every package with `nuxt`
    in its name, VueUse, Shiki, vue-i18n, vitest and vuetify, which can break the
    build in a patch, and every minor, major, lock-file, Python, Docker and GitHub Actions
    update.
  - Renovate queues a PR again each morning if the merge queue rejects it. Fix its
    branch and merge it by hand (a human commit stops the automerge), or block the
    version with `allowedVersions`; Renovate reopens a grouped PR that is closed.
  - `platformAutomerge` stays `false`: the repository's auto-merge setting is off,
    and GitHub's own automerge would ignore the time window.
  - The Google mirror dates a Maven version from its copy, up to a few days after
    its release on Maven Central: the 7 days are a minimum.
  - To stop it, set `automerge` to `false` in the two patch rules of
    `renovate.json`.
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
2. Review each Renovate PR that is not automerged, its changelog, and all
   applicable CI results. Merge it manually only after the evidence is
   satisfactory. A patch PR still open after a week is red or blocked: treat it
   like the others.
3. Treat security PRs independently from the ordinary queue. Review and merge
   them manually as soon as their validation is acceptable.
4. Renovate stops updating a branch that has a human commit. Delete that branch
   once its PR is merged; GitHub does it by itself ("Automatically delete head
   branches").
5. Dependency changes reach `main` through that manual review or, for the two
   patch groups, through automerge; then the merge queue and its required
   `PR gate` check (see the Merge section of
   [AGENTS.md](../../AGENTS.md)). This policy does not change the product API
   or require an ADR.

## Validation expectations

- Validate `renovate.json` with JSON parsing and Renovate's config validator.
- Confirm the Dependency Dashboard holds majors for approval, security fixes
  appear immediately, and no more than eight ordinary grouped branches exist,
  and its "Errored" section is empty.
- For generated frontend updates, run `pnpm install --frozen-lockfile`, typecheck, unit tests, and E2E.
  Retain the existing backend, worker, Compose, corpus, and secret-scan CI gates.
- Confirm that Renovate PR metadata reports automerge as enabled on the two patch
  groups, and as disabled on every other PR.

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
