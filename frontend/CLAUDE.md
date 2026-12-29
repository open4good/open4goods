# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Development Commands

### Package Manager

This project uses `pnpm` as the package manager. All commands should be run with `pnpm`.

### Essential Commands

- `pnpm dev` - Start development server (http://localhost:3000)
- `pnpm build` - Production build
- `pnpm build:ssr` - Production build with increased memory (NODE_OPTIONS='--max-old-space-size=8192')
- `pnpm typecheck` - Type check (vue-tsc), blocking in CI
- `pnpm preview` - Serve production build locally
- `pnpm lint` - Run ESLint
- `pnpm lint:fix` - Run ESLint and fix issues + Prettier formatting
- `pnpm format` - Run Prettier formatting
- `pnpm format:check` - Check Prettier formatting
- `pnpm test` - Run Vitest tests
- `pnpm generate:api` - Regenerate OpenAPI client from remote spec

### Prerequisites

- Node.js >=20
- pnpm 10.12.1 (install with `npm install -g pnpm@10.12.1`)

## Architecture Overview

This is a **Nuxt 3** frontend application built with **Vue 3** and **TypeScript**. Key architectural patterns:

### Core Stack

- **Nuxt 3** - Meta-framework with SSR/SSG support
- **Vue 3** with Composition API and `<script setup>`
- **TypeScript** - Type safety throughout
- **Vuetify** - Material Design component library
- **Pinia** - State management
- **Vitest** - Testing framework

### Project Structure

```
├── app/                # Nuxt application source (components, pages, layouts, stores)
│   ├── components/     # Reusable UI components (auto-imported)
│   ├── pages/          # File-based routing
│   ├── layouts/        # Page layout wrappers
│   ├── stores/         # Pinia stores (useAuthStore, ...)
│   ├── composables/    # Composition API hooks
│   ├── assets/         # Static assets, SASS files
│   ├── plugins/        # Nuxt plugins
│   └── utils/          # Client-side helper utilities
├── shared/             # Code shared between client and server
│   ├── api-client/     # Generated OpenAPI client and typed service wrappers
│   ├── constants/      # Shared constants
│   └── utils/          # Cross-cutting helpers (sanitizers, etc.)
├── server/             # Server API endpoints and utilities
├── i18n/               # Internationalization resources
└── public/             # Static public assets
```

### Key Patterns

#### Authentication & Authorization

- JWT-based auth with HTTP-only cookies
- Roles stored in `useAuthStore` (decoded from JWT)
- Common roles: `ROLE_SITEEDITOR`, `XWIKIADMINGROUP`
- Use `useAuth()` composable for role checks

#### API Integration

- OpenAPI-generated client in `shared/api-client/` (regenerate with `pnpm generate:api`)
  - Doc: [docs/backend-services.md](Doc-services-usage)
- Server-side auth headers injected via `MACHINE_TOKEN`
- Runtime config for API URLs and tokens

#### Content Management

- `<TextContent>` component for dynamic HTML blocs from backend
- Content editing available to users with editor roles
- XWiki-style content blocs with prefixed CSS

#### Internationalization

- One edition live today, `fr-FR` on nudger.fr. SEO decision D4 (English retired) is abolished: editions are
  a market plus a language on their own domain (`de-AT` on nudger.at, `fr-BE` on nudger.be next), see ADR 0025. `no_prefix`
  strategy: today the host alone gives the edition; the second language of a domain will be a path prefix
  (`nudger.be/nl/`), decided but not coded. No silent fallback to another language: an untranslated page is `noindex` without hreflang.
  hreflang is emitted only towards pages that exist and are indexable in the other edition.
- See [docs/internationalisation.md](docs/internationalisation.md)

### Environment Variables

Key variables in `.env`:

- `API_URL` - Backend API URL (default: http://localhost:8082)
- `TOKEN_COOKIE_NAME` - JWT cookie name (default: access_token)
- `REFRESH_COOKIE_NAME` - Refresh token cookie name
- `MACHINE_TOKEN` - Server-to-server auth token
- `EDITOR_ROLES` - Comma-separated editor roles

### Code Conventions

- Use `<script setup lang="ts">` in all components
- Prefer `useFetch`/`useAsyncData` for SSR-friendly data fetching
- Use path aliases: `@/components`, `@/stores`, etc.
- ESLint configured with Vue/TypeScript rules, Prettier for formatting
- Tests colocated as `*.spec.ts` files

### Route Configuration

- Admin routes (`/admin/**`) render on the server: only it reads the session cookies (`httpOnly`), hence the 403 and the renewal of an expired session (`server/middleware/admin-session.ts`)
- Blog routes use SWR caching (60s)
- File-based routing with dynamic segments

### Build & Deployment

- SSR: `pnpm build` prerenders no page; `/offline` (`server/routes/offline.get.ts`) and the sitemaps are rendered at request time (no static generation)
- Nitro preset: `node-cluster`, sized by `NITRO_CLUSTER_WORKERS` (see `docs/operations/frontend-ssr-cluster.md`)
- Husky git hooks run lint and tests on commit

### Vuetify

- Responsive block control must be done at the level of the parent components: pages or layouts: via v-row and v-col

# Mcp servers

- Check that the Nuxt mcp server is running and if not, launch it on port 3000.
- Always use the nuxt mcp server to better understand the structure and best practices of Nuxt js
