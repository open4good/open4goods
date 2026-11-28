---
title: "ADR 0006: GitHub Environments and systemd runtime"
status: accepted
normative: true
audience: PROJECT_SCOPED
---

# ADR 0006: GitHub Environments and systemd runtime

Revised on 2026-11-28 to describe the running system. The first version planned to archive
`open4goods-config` and to run release directories under an `open4goods@.service` unit; neither
happened.

## Context

The private configuration repository `open4goods-config` mixed deployable structure, topology,
credentials and host scripts, and its process-name launcher once stopped the wrong process. The
public repository cannot inherit its history.

## Decision

Service secrets live in the `beta` and `prod` GitHub Environments of `open4good/open4goods`, never
in this repository. They leave `open4goods-config` as they are rotated (D140, campaign GOU-1038).
`scripts/deploy/render-service-secrets.sh` is the single table of what each service receives. The
workflows (`serviceSecrets.yml`, `testAndPublishBeta.yml`, `releaseDeployProd.yml`) render the
per-service files on the host, without publishing them as artifacts or logs. A password that must
first change at its source is rendered only by `infraSecrets.yml`.

`open4goods-config` keeps the non-secret environment configuration and the host scripts
(`publish-jars.sh`, `jvm-launch.sh`). Each Spring service runs under the `nudger-jvm@<service>`
systemd unit installed by `open4good/fleet`, which restarts it after a crash. A host without that
unit falls back to the former `nohup` launch.

Four affiliation credentials (Awin datafeed key, Kwanko token, TradeTracker passphrase, Effiliation
key) moved to the GitHub Environments with their current values, without regeneration (owner
decision of 2026-11-10).

## Consequences

Deployment is environment-scoped and auditable. A new secret is a row of the render table, its
mapping in the workflows that render its service, and a property in the module's
`RenderedSecretsConfigTreeTest`. See [prod service secrets](../operations/prod-service-secrets.md)
and [infra secrets rotation](../operations/infra-secrets-rotation.md).
