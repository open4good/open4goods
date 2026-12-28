---
title: "ADR 0015: Paperclip issue governance"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0015: Paperclip issue governance

Revised on 2026-11-28. The milestone, beta-mandate and promotion-gate machinery of the first version
(`beta_mandate.py`, phase labels, frozen promotions) was never qualified and was dropped at the
October 2026 reset.

## Context

The repository used to keep active tasks in WorkOrder YAML with local lifecycle tooling. Nudger now
has a Paperclip project and an agent team. Keeping tasks in both systems would give status and
blockers two owners.

## Decision

Paperclip's Nudger project owns active work. One issue holds the outcome, scope, acceptance
criteria and evidence; native blockers express dependencies; issue documents hold detailed plans.
ADRs and durable technical contracts stay in Git. Agent instructions, routines and live task state
stay in Paperclip.

Integration is separate from production deployment:

- A PR is merged after an independent review and green CI on its exact SHA. The review order (QA or
  CTO first) is set in the agents' instructions. One exception: the dependency patches that Renovate
  merges on green CI alone ([ADR 0019](0019-dependency-maintenance-policy.md)).
- A merge on `main` deploys beta (`testAndPublishBeta.yml`; the `BETA_DEPLOY_FREEZE` variable
  suspends it).
- Production is deployed by `releaseDeployProd.yml` (release tag or manual dispatch), through the
  daily release train run by Ops or an urgent release, once the owner has approved that release.
- An irreversible production write, a secret rotation or a new infrastructure expense needs its own
  owner approval.

## Consequences

The project board shows assignments, blockers and progress in one place. The owner approves
releases and sensitive operations, not each merge. A change to the review or release routine is made
in the Paperclip instructions; this ADR changes only when the split between Git and Paperclip, or
between integration and deployment, changes.
