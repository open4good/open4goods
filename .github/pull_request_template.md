## Why

<!-- The problem or need. Link the issue if there is one, e.g. "Closes #123". -->

## What

<!-- What changes. Add screenshots for a visible change. -->

## Tests

<!-- What you ran and what you checked by hand. Say what was not tested. -->

## Checklist

<!-- See AGENTS.md: https://github.com/open4good/open4goods/blob/main/AGENTS.md#7--pull-request-checklist
     Leave a box unchecked and say why if it does not apply. -->

- [ ] `mvn --offline clean install` passes locally
- [ ] Tests added or updated, in the existing test class or spec when one covers the behaviour
- [ ] `./scripts/lint.sh` passes locally
- [ ] Documentation updated (`AGENTS.md`, README, ADR, public API Javadoc, configuration metadata)
