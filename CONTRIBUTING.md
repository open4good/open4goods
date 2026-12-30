# Contributing to open4goods

Thanks for your interest. Bug reports, ideas, documentation and code are all welcome.

## Report a bug or suggest something

- [Open an issue](https://github.com/open4good/open4goods/issues/new/choose): pick a template or start from a
  blank issue.
- From the website, you can also use [nudger.fr/feedback](https://nudger.fr/feedback).
- Security vulnerability: do not open a public issue,
  [report it privately](https://github.com/open4good/open4goods/security/advisories/new).

Issues are public: never post passwords, tokens or personal data.

## Run the project

- [Software requirements](README.md#software-requirements).
- [Running locally (offline mode)](README.md#running-locally-offline-mode): front API and frontend, without any
  token.
- [Other modes](README.md#run-in-dev-mode), with Elasticsearch and Docker.

## Test your change

The `AGENTS.md` files hold the conventions and commands, for people as much as for AI coding agents:

- [Build and test](AGENTS.md#6--build--test): Maven, integration tests, lint suite and pre-push hook.
- [Frontend guide](frontend/AGENTS.md), including [testing](frontend/AGENTS.md#testing--hardening).
- The `AGENTS.md` nearest to the files you change may add rules: see the
  [list of module guides](AGENTS.md#10--module-specific-guides).

## Propose a pull request

1. Fork the repository and create a branch from `main`.
2. Follow [Conventional Commits](https://www.conventionalcommits.org/) for commit messages.
3. Go through the [pull request checklist](AGENTS.md#7--pull-request-checklist).
4. Open the pull request against `main` and fill in the template.

The `PR gate` check must pass. A maintainer reviews the pull request and merges it.

The project is distributed under the terms of the [LICENSE](LICENSE) file.
