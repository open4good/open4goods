# Nudger Frontend - Agent Guide (Nuxt 4 / Vue 3 / Vuetify)

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)  
> This guide **extends** the root conventions with frontend-specific rules for Nuxt 4, Vue 3, and Vuetify.

## Guardrails

- Only implement what is explicitly requested; ask for clarification before expanding scope.
- If you spot a regression risk, pause and ask a question instead of guessing.
- Frontend code must respect the existing layering: composables talk to Nuxt server routes, and those routes rely on generated OpenAPI services. Never call downstream services directly from the browser.

## Stack & Tooling

- **Framework**: Nuxt 4 with Vue 3 `<script setup lang="ts">`.
- **UI**: Vuetify 3 (via `vuetify-nuxt-module`) plus Nuxt modules for i18n, image, fonts, icons, Pinia, VueUse, MCP, etc.
- **Node**: >= 20.x, **Package manager**: `pnpm`, at the version of the `packageManager` field of `frontend/package.json`.
- Generated OpenAPI client lives under `shared/api-client/` and must stay in sync with `front-api`.
  - `pnpm generate:api` reads the production spec (`https://front-api.nudger.fr/v3/api-docs/front`): a new
    front-api contract is consumed after the release train that ships it. The script formats the
    output with prettier (`pnpm format:api`); never edit generated files by hand.
  - Doc: [docs/backend-services.md](Doc-services-usage)

## Everyday Commands (use `--offline` flag by default)

- `pnpm install`
- `pnpm dev` - Run the dev server (http://localhost:3000)
- `pnpm build`
- `pnpm lint`, `pnpm lint:fix`
- `pnpm test`
- `pnpm typecheck` - `vue-tsc -b` over the Nuxt 4 project references of `tsconfig.json`: `app`, `server`, `shared` and `node` (`nuxt.config.ts`), all generated in `.nuxt/` by `nuxt prepare`. Extra compiler options and the ambient declarations of `types/` are set in `nuxt.config.ts` (`typescript.tsConfig`, `nodeTsConfig`), not in `tsconfig.json`. **Blocking**: 0 error since GOU-3178, checked by `frontend-pr.yml` (PR gate and merge queue). Fix the types instead of hiding them: no `any` nor `@ts-expect-error` without a comment that gives the reason. `typescript.typeCheck` stays `false`: the CI step already runs vue-tsc, `nuxt build` does not repeat it.

## Project Structure Highlights

- `app/pages/` - File-based routing (kebab-case filenames). Pages may include lightweight structural wrappers (`<div>`, `<v-container>`, `<v-row>`, etc.) but complex UI should live in components under `app/components/`.
- `app/components/` - Reusable UI building blocks. Prefer PascalCase filenames, but existing `The-hero-*` components remain until refactored; do not rename them casually.
- `app/composables/` - Reusable logic (`useFoo`). Keep them SSR-safe and free of DOM-specific code.
- `app/layouts/`, `app/stores/`, `app/plugins/`, `app/assets/`, `app/utils/` - Follow Nuxt conventions.
- `server/` - Nuxt server routes and middleware that wrap OpenAPI clients.
- `shared/` - Code shared between client and server (generated clients, utils, constants).
- Theme-scoped visuals (logos, hero/parallax backgrounds, textures) live under `app/assets/themes/<theme>/` with `common/` fallbacks-resolve them via `useThemedAsset`/`useThemeAsset` so light/dark switching stays consistent. `PageHeader` draws no background (DA v1 banner): a themed asset is resolved lazily, after hydration, so never use one for an above-the-fold image (late LCP element, GOU-3586). Exception: the header and footer logos (`useLogoAsset`, `useFooterLogoAsset`) are static imports in the entry, so the server HTML carries the header logo (GOU-4894); add no other asset there.

## Coding Conventions

- Use Composition API with `<script setup lang="ts">`; avoid class-style components.
- Prefer `ref`, `computed`, `watch`, `useState`, `useFetch`, `useAsyncData`, etc. via Nuxt auto-imports.
- Type everything: rely on interfaces/types; avoid `any`. Use discriminated unions or type guards when needed.
- Keep code SSR-friendly (guard against `window`/`document`).
- Format dates rendered during SSR with an explicit `timeZone` (`Intl.DateTimeFormat`, `getUTC*`): the server runs in UTC and the browser in the user's zone, so an implicit zone causes hydration mismatches.
- `n` of `useI18n` reuses its `Intl.NumberFormat` from one server render to the next (`app/plugins/number-formats.server.ts`, GOU-5162): vue-i18n creates one at each call with inline options. Prefer `n(value, { ... })` to a new `Intl.NumberFormat` in a component.
- `h3` is declared in `package.json` at the version Nitro 2 uses (1.x). Without it, the unit tests resolve the 2.x of `@nuxt/test-utils`, whose API differs (GOU-5481): raise it only with Nitro.
- To write a date, use `Intl.DateTimeFormat` or `formatLocalizedDay`; for the years and months between two dates, `elapsedDuration` (`shared/utils/elapsed-duration.ts`, GOU-5481). No date library: `date-fns` blocked the first product page of each worker for 6 s (GOU-4969).
- A component hydrated late is defined with `defineLazyHydratedComponent(() => import(...))` (`app/utils/_lazy-hydrated-component.ts`, `hydrateOnVisible` with a 200 px margin by default), not `defineAsyncComponent({ hydrate })`: Vue does not patch classes at hydration, so a section hydrated after a theme change (dark system without cookie, toggle) kept the theme class of the server HTML (`v-theme--nudger-v1` in dark, GOU-4086). The helper hydrates it in the theme the server rendered (`RENDERED_THEME_STATE_KEY`, written by `app/plugins/vuetify-theme.ts`), then lets it follow the page theme once mounted. It renders the section as its root, not in a `VThemeProvider` fragment, so the section root keeps the scoped styles of the parent (GOU-4087). Inside the app Suspense, Vue waits for the chunk of such a section before ending the app hydration. A section rendered on the server passes its source path as third argument (`{ module: 'components/product/X.vue' }`, GOU-5637): the helper then resolves at once, takes the section out of the `modulepreload` of the page, downloads it after `onNuxtReady` and hydrates it when visible, as the three late sections of the product page do. `tests/ci/product-lazy-sections.spec.ts` holds their chunks and fails when the app hydration waits for them, when one is preloaded, when their server HTML is incomplete without JavaScript, or when a table-of-contents link or a first click lands wrong. It also serves the HTML of a product page with pauses and fails when the hero moves (GOU-5927): under 960 px the order of `ProductHero.vue` is not the order of its HTML, so a block stays hidden until the ones placed above it are parsed. A new block of the hero goes before `.product-hero__actions`, always rendered last.
- A Pinia state read from the browser storage (`useLocalStorage`) is returned through `skipHydrate`: otherwise Pinia writes the empty state of the server over the storage at every page load. A control rendered on the server that shows it keeps the server state until `onMounted`, as `useProductCompareSelection` does (GOU-5569, checked by `tests/ci/compare-selection.spec.ts`). The comparison panel opens over the cards: it lets the pointer through until it is open (`expand-transition-enter-active`), otherwise a click whose release lands on it is lost (GOU-5951, same spec).
- A component hydrated late runs its setup after the app hydration has ended, when Nuxt no longer reads the server payload by default. Its `useAsyncData` passes `getCachedData: getLazyHydrationCachedData` (`app/utils/_lazy-hydration-cached-data.ts`); otherwise it refetches and renders its loading state over the server HTML: "Hydration completed but contains mismatches" (GOU-3778).
- Every call to `/api` that may run during SSR, reads included, goes through the client of the request (`app/plugins/csrf-fetch.ts`): it signs the unsafe calls, and marks the render as degraded on a 5xx or a network error, so that the incomplete page is sent `no-store` (GOU-4961). Capture it at setup (`const { $fetch: csrfFetch } = useNuxtApp()`); it keeps working after an `await`, when the ambient Nuxt context is gone (GOU-1226). A bare `$fetch` reaches the same client: `server/plugins/render-fetch.ts` finds the one of the current render, even when several renders run at once. Never use `useRequestFetch`, nor `useFetch` which calls it on the server: their failures mark nothing, and ESLint refuses them. During SSR, the client sends the host of the page as `x-forwarded-host` with every call to a relative `/api` URL, from which the server route reads the edition (GOU-5344): a new call has nothing to pass. It sends no other header of the visitor. `tests/ci/edition-ssr-calls.spec.ts` fails when a call of a nudger.be render reaches front-api without `edition=fr-BE`. `tests/ci/degraded-ssr-cache.spec.ts` checks it on the build, with two renders at once. The server never sets the `csrf_token` cookie: SSR calls use a per-render token kept in `event.context`, and the browser client creates the cookie right before its first unsafe call (GOU-2700). Never set a cookie on a page response. A bare `$fetch` is read from `globalThis` at each call because the `imports:sources` hook of `nuxt.config.ts` removes Nuxt's auto-import of it (GOU-4843): never import `$fetch` from `#imports` or `#build/fetch`, that client sends no token.
- A page never needs a new API call to hydrate: what its setup awaits comes from `useAsyncData` or from a state filled during SSR. A bare `await` of a client method runs again in the browser, and its failure throws the page away. `useCategories().selectCategoryBySlug` reads the category of the payload while hydrating (GOU-5437, checked by `tests/ci/hydration-api-failure.spec.ts`). The product page keeps in its payload only the category fields it reads (`useAsyncData('product-category-<slug>')`, `app/utils/_product-page-category.ts`, GOU-5637): a new field read by the page is added there, or it is empty after hydration. The admin section loads the full config in the browser.
- During SSR, awaits in a row add up in the first byte. Start a `useAsyncData` that does not depend on the previous one before it, and await it where its data is read (events of `ProductPage.vue`, GOU-5161; order checked by `tests/ci/degraded-ssr-cache.spec.ts`). Vue waits for a started one even when the setup then throws: a 404 is as slow as the slowest call already sent.
- In a server route, recognise an error of `$fetch` with `isOfetchError` (`server/utils/ofetch-error.ts`), never with `instanceof FetchError`: the production build holds two copies of ofetch, and an error of the client of a render comes from the other one (GOU-4888). ESLint refuses the import in `server/**`; `tests/ci/front-api-error-status.spec.ts` checks the five auth routes on the build.
- Joined offers (ADR 0027, GOU-5504): each route of `server/api/products/` that returns products or counts them passes `joinedOffers` to `useProductService`; `resolve` and `fields/*` do not, and `opendata/explore` does not either. An offer with `twinGtin` comes from another barcode of the product, while histories, trends and usual prices stay those of the page: `resolveShownTrend` shows no trend for it and `getPriceVerdict` gives no verdict when it is the headline offer or the best new one, so the hero and the price section say nothing of the price. A component that compares an offer with a history follows the same rule, and a projection of the offers keeps `twinGtin` (`_search-result-payload.ts`).
- Keep composables thin; delegate heavy logic to server routes or shared utilities.
- Offer conditions go through `shared/utils/offer-condition.ts`, never a comparison with `OCCASION`: second-hand is every condition other than `NEW`, refurbished included (GOU-4579). The label comes from the condition of the offer shown; pages and links filter on `OCCASION` alone, and the `products/cards` and `products/search` server routes widen it to `REFURBISHED` and merge both facet counts.
- All static texts must be internationalised
- Also update or write tests (component-level tests) if pertinent, in the existing spec of the behaviour first (see "Testing & hardening")

## Vuetify & Styling Guidance

- Always prefer using vuetify components
- Design must be thinked mobile first, and be responsiv.
- Default to Vuetify props, layout grid (`v-container`, `v-row`, `v-col`), and theme tokens.
- Scoped SASS/CSS is allowed when Vuetify tokens alone cannot express the design (hero layouts, animations, etc.). Use BEM-style class names and keep selectors minimal.
- Global styles belong in `app/assets`. Avoid inline styles except for trivial tweaks.
- The reading styles of the blog, the guides and the docs pages (text, titles, lists, tables, images of the text, code) live in one sheet, `.docs-prose` (`app/assets/sass/components/_docs.sass`, GOU-3267). A renderer only sets its column width and its own exceptions (hidden duplicate `h1`); `tests/ci/docs-prose.spec.ts` checks that an article and a guide compute the same text and title styles and that a widget's product card images escape the prose image rule.
- `sizes` of `NuxtImg` takes the `@nuxt/image` syntax (`xs:360px lg:580px`, screens of `image.screens`), never the HTML one (`(max-width: 960px) 100vw, 560px`): the module keeps only its last value, without warning (GOU-5142). `100vw` offers only screen widths and their doubles: prefer the displayed width in px for a small image.
- Always mutualize styles when possible
- Vuetify utility classes and Material colours are generated only when the app uses them (`app/assets/sass/vuetify-settings.scss`, `app/assets/sass/base/_vuetify-colors.scss`, GOU-2934). A new class such as `mt-7`, `d-lg-flex` or `color="purple"` must be added there; `tests/vuetify-utilities.spec.ts` lists the missing ones. The same spec freezes the type scale (`TYPE_LEVELS`, `clamp()` included, GOU-3939) and fails on any v3 type class (`text-h*`, `text-body-1/2`, `text-caption`, `text-overline`, `text-subtitle-*`, `text-button`) in `app/`: use the v4 scale of `docs/design/typographie.md` (GOU-3938). Import Vuetify types with `import type` from `vuetify/components`: a value import of that barrel pulls the CSS of every component.
- Blocking CSS is grouped by the pages that render it (`config/style-chunks.ts`): `styles-core` (entry, layout, styles shared by content pages and the product page, Vuetify styles shared with the category page), `styles-catalog` (shared by product and category pages), `styles-product`, `styles-category`, `styles-listing` (app components shared by content pages and the category page only: results list, filters, category hero; GOU-3589), `styles-reading` (reading pages only: blog article, guides, docs and CMS pages, `READING_PAGE_MODULE`; a style they share with any other page, such as the page banner, goes to core, so that a reading page links two sheets; GOU-4320; the server writes it into the page at the place of its link instead of linking it, `server/plugins/inline-stylesheets.ts`, bundled from the client output as the `inline-stylesheets` server assets by the `nitro:config` hook of `nuxt.config.ts`: one blocking request on an article, GOU-4330), `styles-admin` (the `app/pages/metriks/**` pages only, Vuetify styles included: kept off the content sheet; a style shared with another page follows that page's rule, and /metriks has no budget; GOU-4792), `styles-compare` (the comparator only, kept off the content sheet; a style it shares with another page stays where a content page puts it; GOU-4981), `styles-home` (`pages/index.vue` only, both home pages; a style the home shares with any other page goes to core, so that it does not link the content sheet: 52 KB gzip instead of 67; GOU-5948), `styles-content`, `styles-on-demand` (rendered only by what a layout or the error page loads on demand, such as the v1 error page: off the core sheet; GOU-4007). `pnpm build && pnpm check:css` checks the sheet count and gzip budget of product, category, home, blog index, article, guide, content, search and comparator pages (two sheets at most for the reading pages), and the gzip budget of `styles-on-demand`. No page carries a `<link rel="prefetch">`: the `build:manifest` hook (`config/manifest-preload.ts`) turns it off for every chunk, on-demand code loads when it is used and links prefetch on interaction (GOU-5142, `tests/ci/first-visit-loading.spec.ts`).

### components mutualisation

- Always consider mutualising ui components
- For example, impact score visualisation must render through `~/components/shared/ui/ImpactScore.vue` to keep the UX consistent across the application. If you need additional behaviour, extend the component via props instead of duplicating markup.
- DA v1 note (`docs/design/note-et-score.md` § 2, 3 and 5): `~/components/shared/ui/ImpactScoreNote.vue` (round pastille, sizes `list`, `card`, `header`, colour from `positionLevel` through the `score.dot.*` roles; neutral without a category, dashed when not rated). It replaces `ImpactScore.vue` in the category and search rows, the table (size `list`) and `ProductCard` (size `card`, under the title, GOU-3885); `~/utils/_impact-score-note.ts` reads score, `positionLevel` (V1 included), rank and vertical id from the product. Suggestions, comparator and product header follow. The public method text "Que dit la couleur de la note ?" (§ 3) is the `#colour` section of `/impact-score` (`impactScorePage.colour.*`, word for word from the document), with `ImpactScoreNote` examples (GOU-4200).
- The frame of the note level ("dans les caves à vin notées") comes from `components.impactScoreNote.categories.<verticalId>` (`name`, plural, and the agreed words `rated`, `first` and `tiedFirst`), in `fr-FR` and `en-US`. A new vertical adds its key, otherwise its pastille stays neutral; `ImpactScoreNote.dom.spec.ts` checks every vertical YAML.

### DA v1 roles and scales (GOU-3854)

- `config/theme/palettes.ts` builds the palettes from `docs/design/outils/couleurs-roles.json` (single source, never copied): `nudger-v1` (light) and `dark-v1` (dark A) carry the 50 roles of `docs/design/couleurs.md` (38 + 7 `chart.*` + 5 `score.dot.*`), dots turned into dashes (`surface.page` → `rgb(var(--v-theme-surface-page))`), and give the old keys below the value of their role. They are the only Vuetify themes since GOU-4552, written out in full: Vuetify's own keys and variables are in the palettes, since Vuetify registers its own `light` and `dark` themes anyway, merges every theme with one of them, and `app/plugins/vuetify-theme.ts` drops both (`dropVuetifyDefaultThemes`, `shared/constants/theme.ts`). A key missing from a palette renders transparent and a new key wakes up every rule that reads it: `tests/plugins/vuetify-theme.spec.ts` compares the resolved `nudger-v1` and `dark-v1` with `tests/plugins/fixtures/vuetify-v1-themes.json`, taken on `main` before the removal of the old themes, keys, values, variables and the key order of `nudger-v1` (the order of the colour classes of the theme sheet, where the later of two classes of the same layer wins). A palette change updates the fixture in the same PR.
- `nudger-v1` sets Vuetify's `high-emphasis-opacity` to 1 and `medium-emphasis-opacity` to 0.8 (`nudgerV1Variables`, GOU-4012): `text-medium-emphasis`, hints and field labels (high x medium) pass 4.5:1 on the light surfaces, checked by `config/theme/palettes.dom.spec.ts`. Under the v1 themes, a colour that is a fill (`primary` = `action.bg`) is never text: links read `text-link`, a filled button `action-bg` with `text-on-action`. A tonal chip coloured `primary` (tag, status, selected filter or metric) keeps `color="primary"` and gets a class whose rule, scoped to `.v-theme--nudger-v1` and `.v-theme--dark-v1`, sets `text.secondary` (`rgb(var(--v-theme-text-neutral-secondary))`, GOU-4211, GOU-4210). In a `v-chip-group`, only the selected chip takes its `color`; a selected filter also shows its check (`filter`), so the selection never rests on colour alone.
- `app/plugins/vuetify-theme.ts` renders `nudger-v1` or `dark-v1` from the preference (`DESIGN_V1_THEME_NAMES`; the cookie still stores `light` or `dark`) and drops Vuetify's own `light` and `dark` themes before the render (GOU-4319, GOU-4552). Vuetify's theme sheet (`#vuetify-theme-stylesheet`) is rewritten by `server/plugins/vuetify-theme-stylesheet.ts`: the server copy keeps the variables and the two theme blocks, only the `bg-`/`text-`/`border-`/`on-` colour classes the page HTML carries, minified, at the end of `<head>` (53 KB instead of 163 KB on an article); the client writes the full sheet into the same element at hydration. `tests/ci/vuetify-theme-stylesheet.spec.ts` checks the 60 KB budget, the themes and that no colour class of the page is missing. A unit test that creates its own Vuetify instance passes `defaultTheme: 'nudger-v1'`: `light` and `dark` there are Vuetify's built-in themes, not ours. Automatic dark theme (GOU-3961): server and client start from the cookie only (light without it), so hydration matches the HTML. Once hydrated (`app:suspense:resolve`), a visitor without a cookie whose system preference differs gets the whole page switched and the cookie written (one year), marked `system` in `localStorage` (`open4goods-preferred-theme-source`) so that it keeps following the system; a cookie without that mark is the visitor's choice. The theme button (GOU-5114; `useThemeToggle()`, header and last line of the mobile drawer) writes that choice: it calls `$chooseTheme`, provided by the same plugin, the only place that writes the theme. The plugin also owns the two `theme-color` tags, one per system preference (`BROWSER_THEME_COLORS`): the HTML without a dark cookie is shared by the edge cache, so it never depends on a light cookie; once hydrated, both tags take the displayed theme. A third-party widget that reads its theme once (hCaptcha) takes `:key` on the theme. Never change the Vuetify theme before hydration: Vue does not patch the class of `.v-application` on a mismatch. Read the current theme through `themePreferenceFromVuetifyName`, not by comparing names to `light`. `dark-v1` also sets Vuetify's own surface keys (`surface-variant`, `surface-bright`, `surface-light`, light by default in a Vuetify dark theme: tooltips, flat chips) to `surface.raised`, with `text.primary` on them (GOU-3893). A state message on a filled surface (snackbar, alert, chip) takes `color="state-<state>-bg"`, never `color="success"` (or `warning`, `error`, `info`) filled: under the v1 those keys are the state text colours, light in dark A; the v1 themes set `on-state-<state>-bg` to `state.<state>.text` (GOU-4137). Themed assets (`config/theme/assets.ts`) have one set per preference, `light` and `dark`; the brand gradient logo is the dark logo (GOU-4203).
- ECharts colours (GOU-3970): an option never hard-codes a colour; it reads a `chart-*` key of the active theme through `useChartColors()` (`chartColor(key, alpha)`), so the chart follows the light and dark themes. Each key maps to a role of `couleurs-roles.json` (`chart.*`, `couleurs.md` rule 8, or `border.control` for neutral strokes; `CHART_KEYS` in `config/theme/palettes.ts`). Labels drawn on a chart use `chart-label` (a text role in v1), never a vivid colour. Set it on every visible text (`axisLabel`, `axisName`, legend `textStyle` and `inactiveColor`, `dataZoom.textStyle`, pie `label`) and `chart-neutral` on the axis and grid lines: a text or line without a colour takes the ECharts default grey, unreadable in dark (GOU-5149).
- Product radar (GOU-4911, GOU-4914): its axes carry numbers and the list under the chart gives the names, at every
  width; around the radar, the names are cut or, once wrapped, overlap from 9 axes. Its tooltip is
  placed in the part of the window the sticky and fixed bars leave free (GOU-4918), not with ECharts `confine` (the
  chart may be under these bars) nor `appendTo: 'body'` (misplaced on touch after a scroll).
- Raw attribute values of the scores (`ScoreView.attributeValue`, "8.4") are formatted at display only, with
  `formatAttributeText` (`app/utils/_number-formatting.ts`, GOU-4920): radar tooltip, "Pourquoi cette note" and the
  score details table. Keep the raw value upstream: numeric checks read it.
- Page banner (`docs/design/bandeau-en-tete.md`, GOU-3886): `components/shared/hero/PageBanner.vue` is the common v1 model (breadcrumb, left h1, one meta line, intro clamped to 2 lines, one action), tone `plain` (white with a rule) or `gradient` (category banner, `couleurs.md` § 4.2). `CategoryHero` renders it, with the tone given by the page (`banner="gradient"` on `CategoryPage.vue` only). `PageHeader` (search, compare, blog index and the other pages built on it) and `ImpactScoreHero` render it too (GOU-3887): no eyebrow, background image, animation or secondary CTA (`PageHeaderProps` still accepts the eyebrow and background props, unused), `subtitle`/`description` as the intro, `actions` or the default slot as the action, the `meta` prop as the meta line, `Accueil › title` as breadcrumb when the page gives none, and the media column moved under the banner; it reads its slots at render, not in a `computed` (`useSlots()` is not reactive), so a slot a page adds after loading still reaches the banner (`/comparer` back link, GOU-4690). The content templates render it too (GOU-4006): `TheArticle` (Accueil › Blog, author · date · reading time, the summary as intro; `pages/blog/[slug].vue` has no back button), `BuyingGuideRenderer` (Accueil › category, the category kept as a link by `breadcrumb-link-last`; the guide page builds its `BreadcrumbList` from the same trail, GOU-5011), `CmsFullPageRenderer` (its `flat` prop, off by default, puts the text on the page without the card, in the banner column and 72 characters a line at most: `/mentions-legales`, GOU-5341, and `/politique-confidentialite`, GOU-5963), `DocsPageRenderer` (over the content and the table of contents) and `/impact-score/versions`; the banner h1 replaces the header one. `/auth/login` renders it too (GOU-5341), with the intro only when the Google button is there; it has no scoped style, which would link `styles-content`. `app/error.vue` renders it too (GOU-4007), through `components/shared/error/ErrorPageV1.vue` loaded async so the entry chunk stays within its budget (when that chunk fails to load, `error.vue` renders its own section instead): the status message as meta, the description as intro and, on a 404, the search field as the action, the helper, the categories, the buttons and the debug details under it in the page column; eyebrow and status card go, and `v-main` keeps the app bar room after hydration. Its breadcrumb links are 24 px high (WCAG 2.5.8, GOU-4713), the 4 px taken from the gap under the breadcrumb. `tests/ci/page-matrix.spec.ts` checks the banner, one visible h1 per page, breadcrumb links of 24 px at least, the 213 px of the search banner at 1440 px for `/rechercher?q=lave-linge` (259 px without a query, measured with the v1 h1 on two lines; the v2 h1 takes one line, 209 px) and AA contrast of its texts (on the 404, of the category chips and buttons under it too, GOU-4141, and of the placeholder of its focused search, GOU-4147), light and dark, and that no list card of `/televiseurs` overflows its box or cuts its price or compare button at 1280 and 1440 px (GOU-4073, list card B since GOU-4362).
- Illustrated grid of the rated categories (DA phase 4, C2, GOU-4707): `components/shared/navigation/CategoryIllustratedGrid.vue`, one link per enabled vertical with a home page (`imageSmall`, or its `mdiIcon`), in the `order` of the verticals. It takes the `VerticalConfigDto[]` the page already loads and makes no call. Its styles stay in the component, which Nuxt inlines in the server render of the page that renders it, not in a global sheet (CTO condition of GOU-4593). Measured in GOU-4710: with `inlineStyles: false` the build does not inline them, `config/style-chunks.ts` puts them in `styles-core` since the home and the search page render it (0.2 KB gzip, GOU-5948). `/categories` (GOU-4715) and the empty search state (GOU-4710) render it, and the home page behind its flag (below).
- `CategoryFilterNumeric.vue` (GOU-5170) applies its own grid and keys to `v-range-slider` (no `step`, `no-keyboard`):
  Vuetify emits no `end` from the keyboard, and rounds to `step` a bound set by a bar or a link. Key presses are grouped
  into one filter (400 ms, Enter or loss of focus). The step comes from the baseline aggregation, as the bounds do.
- "Affiner votre choix" column of the category pages (GOU-5128): `CategoryFiltersSidebar` renders
  `components/category/refine/CategoryRefineColumn.vue`, on desktop and in the mobile drawer (`CategoryFiltersPanel`
  only without its `refine` prop, which `CategoryPage` always gives). `buildRefineColumn` (`app/utils/_category-refine.ts`, pure) turns `refineGroups` and the state of the page
  into choices: a sub-category is a bare `<a href>` on its category page and in the group of the page on a sub-category
  page, a filter in place elsewhere; `CategoryPage` adds the other choices to the address on a plain click. The folded
  filters come from `attributesConfig` (`app/utils/_refine-fields.ts`), not from the filters API, which leaves some out;
  one without value, or already offered by a group, is not shown. The numbers (`useRefineCounts`, `POST
/api/products/counts`) are asked by the browser while the column is on screen and the choices never wait for them. The
  collapsed state is in the cookie `refine-category-page-filters-collapsed`: keep this name, the Cloudflare rule looks
  for `category-page-filters-collapsed=true` in it (`docs/operations/html-edge-cache.md`).
  `tests/ci/category-refine-column.spec.ts` runs the column on the main server; the second one (`CI_FORMER_APP_PORT`,
  4103) keeps the other editions closed, for `edition-guides.spec.ts` and `edition-indexing.spec.ts`.
  The banner of a category (GOU-5129) is reduced to its trail, its title and one plain sentence
  (`category.hero.comparison`): the server total of the category, which the filters never change, and the
  `comparisonCriteria` of its YAML; no chips. Its former text is the `fallback-text` of `CategoryHubEditorial`, shown
  under the list only when the category has no hub file. A sub-category keeps its description and its card, with
  tighter gaps (`reduced`).
- Pages of the method (DA phase 4, lot 8). `/impact-score` (GOU-5335): neutral background, sections set apart by a
  line, `ImpactScoreToc` ("Sur cette page", plain anchors: a section added to the page goes in `SECTION_IDS` with its
  label in `impactScorePage.toc.items`), and `CategoryIllustratedGrid` with `to-method-pages`: the criteria are only on
  the method pages. `pickMethodologyVerticalFields` keeps the category configurations out of its `__NUXT_DATA__`: a
  field the page starts to read is added there.
  Method page of a category, `/{category}/ecoscore` (GOU-5337): title and sentence `category.ecoscorePage.hero`, and
  `CategoryImpactCriteriaTable` (criterion, description, weight). Every weight shown goes through `roundImpactWeights`
  (`app/utils/_impact-score-weights.ts`), so that the page adds up to 100 % and shows one value per criterion, and
  every name through `resolveImpactCriterionLabel` with its `scoreTitle`.
- Open data and team pages (DA phase 4, lot 9a, GOU-5340): the cards of `components/domains/opendata/` and
  `components/domains/team/` are flat (`surface-card`, one `border-subtle` rule, `--radius-card`, no shadow, no gradient),
  text and buttons on the left. Inside a card, a top rule separates the items, never a second card. The style lives in
  the component, not in the page. A biography is shown whole.
- Product shown in detail by the home page (GOU-5946): `GET /api/home/featured-product` answers the first valid product of
  `HOME_FEATURED_PRODUCTS` (`server/utils/home-featured-products.ts`: GTIN and cut-out image, 1100 px high, in
  `public/homepage/vitrine/`), or `null`. Valid: rated, and in fr-FR with a new offer in stock. It takes no parameter and
  returns only the fields shown, with the rules of the product page; outside fr-FR, no price nor count. One cache entry
  per edition, 5 minutes, without SWR (no expired price). front-api has 1.5 s for the whole list; a failure answers 503 and
  pauses the calls for 30 s, so a page calls it with `retry: 0`.
- Product and figures of the "Vitrine" home page (GOU-5946). `pages/index.vue` starts the call of the product before its
  other awaits, with the flag only; `HomeVitrineProduct` reads it through `useNuxtData('home-featured-product')`, writes each
  value as the product page does (`ImpactScoreNote`, `formatPrice`) and leaves out an unknown one; no product: the capture of
  a product page. `HomeVitrineFigures` opens a panel on words without its count (absent, zero) and outside fr-FR
  (GOU-5208, GOU-5346). The flat of a panel is the background of its text, so that `readContrastFailures` measures it. Under
  960 px the values keep more room under the mint shape than the 26 px the product moves.
- Home page (DA phase 4, lots 7a to 7c, GOU-4978, GOU-4982, GOU-5267).
  `components/home/sections/HomeBannerSection.vue` (slogan, one sentence, search with scan, `CategoryIllustratedGrid`)
  is the same at every width: one server render, no display class, no reveal animation. The "Acheter mieux" section
  then starts in the first screen at 1440 px, where its image is the LCP element: `HomeSolutionSection` shows a capture
  of a product page (`public/homepage/gain/nudger-verdict-{light,dark}-{1x,2x}.webp`, one `<img>` in the page theme, no
  price nor merchant in it) as `eager`, `fetchpriority="high"`, with its size, and its `SectionReveal` takes the `none`
  transition, otherwise the image waits for the hydration. `SectionReveal` starts as the server renders it and reads the
  motion preference once mounted; its CSS shows the content at once with `prefers-reduced-motion` (GOU-5284,
  `tests/ci/home-reduced-motion.spec.ts`). Under the "Acheter mieux" section, `HomeAssistantSection` renders its title on the
  server and asks for the code of `NudgeToolWizard` (`in-page`: no emoji, categories of the page) once its place enters
  the screen; the place keeps the measured height of the first step at each width, to measure again when that step
  changes. `in-page` also takes away the height and slide animations between steps, and keeps the former products,
  greyed, during a new search: what moves more than 500 ms after a click counts in the CLS (GOU-5062,
  `tests/ci/home-assistant.spec.ts`). `VWindow` ignores `transition`: set it on `VWindowItem`; `false` still leaves the
  former step in the flow for a few frames, so `in-page` hides every step but the active one in CSS (GOU-5113). The
  highlights show once (`#home-promises`, no emoji, texts of `home.promises`). A code scanned in the banner runs the
  search on a small screen (`scan-search-mobile` of `SearchSuggestField`) and opens `/<code>` otherwise.
- "Vitrine" home page (GOU-5944, mockup in `docs/design/maquettes/accueil/`), behind `homeVitrineEnabled`
  (`NUXT_PUBLIC_HOME_VITRINE_ENABLED`, off by default). `pages/index.vue` keeps the data, the SEO and the JSON-LD for both
  renders and loads `components/home/vitrine/HomeVitrine.vue` only with the flag: no code nor style of it otherwise
  (`styles-home-vitrine`). The shell holds the order of the sections. An element moves on scroll with `data-parallax-scroll`
  (banner) or `data-parallax` (other sections) (speed, from 960 px, `useHomeParallax`: one measure, again when the window or the page height changes) or
  `data-parallax-drift` (CSS `view()` timeline, under 960 px), never with reduced motion. The cut-out products come from
  `app/utils/home-vitrine-visuals.ts`; a category without one shows `imageSmall`, then its icon. The LCP element is a
  product of the banner from 960 px on. Below, these products are neither shown nor downloaded (`<picture>`, GOU-5948):
  it is the image of `HomeVitrineProduct` where the screen is tall enough to show it (412 x 915, 768 x 1024), else the
  title of the banner (390 x 844). That image is `lazy` with a `preload` limited to these screens. None of them is inside
  a `SectionReveal`, and the products of the banner are never `lazy`. The `home-vitrine` project of
  `playwright.ci.config.ts` runs the checks of `/` again with the flag on (port 4101).
  Assistant (`HomeVitrineAssistant`, GOU-5947): the categories are buttons of the server HTML. The code of
  `NudgeToolWizard` is asked for when the section enters the screen, and the wizard replaces the buttons at the click, on
  the category chosen: `initial-category-chosen` sends the `category` step once and brings the focus (without it,
  `initial-category-id` is the category of the page, not a choice). The place keeps the height of the tallest first
  question from the click on, also when the code is missing or 10 s late: measure it again when a question changes.
  `keep-scroll` leaves the page where a visitor has scrolled meanwhile. Guides (`HomeVitrineGuides`): every published
  guide, in full rows of two or three blocks for any number of categories, two blocks that touch never of the same
  colour (`layoutGuideWall`, five colours at least).
  Questions and search (`HomeVitrineQuestions`, GOU-5948): the answers are in native `<details>`, hence in the server
  HTML. The wine cooler overhangs the footer by 65 px at most, movement included: the footer's texts start there.
- Search page, lot 5b (GOU-4710). Without result, the h1 reads "Aucun résultat pour" and the query in French guillemets
  (`search.hero.noResultsHeading`), then one tip and `CategoryIllustratedGrid` instead of the icon and the link to the
  categories page; the verticals carry the fields of the grid (`pickSearchVerticalFields`, key
  `search-verticals`). The block is 60vh high at least: the footer text was the LCP
  element of the empty state at 1440 px, larger than a short h1. front-api returns 20 rated products at most
  (`GLOBAL_SEARCH_RATED_LIMIT` of `app/constants/search.ts`, `GLOBAL_SEARCH_LIMIT` of `SearchService`): at that count
  the meta reads "plus de 20 produits notés", without rated product it reads "N produits non notés" alone. A group
  counts the products it shows (4 or 8, under the limit). The accessories take the one-line header. Without a query:
  "Rechercher un produit", the catalogue counts in the same format, and "Produits les plus proposés" over the list
  (sorted by offers, rated or not). `tests/ci/search-page-v2.spec.ts` checks it on the default CI server.
- Search page (DA phase 4, lot 5a, GOU-4709; the only render since GOU-4712): `pages/search/index.vue` keeps
  its banner, search field and h1 (the LCP element), with French guillemets around the query (`search.hero.resultsHeading`: vue-i18n
  literal interpolation `{'\u00AB\u00A0'}`, since `text_replacements.py` forbids the guillemets in JSON) and the counts
  of the results as meta (rated, then not rated, none without results). Each category group is a `SearchResultGroup`
  (one-line header: category, count, "Voir la catégorie"); the products
  without category take the one-line `CategoryResultsToolbar`, and `CategoryResultsNote` follows the last list.
  Full width (choice B of GOU-4593): the root `search-page` sets `--layout-content-max-width` to `100vw`,
  read by the banner and `search-page__results` (1 200 px otherwise); the category pages set the same variable on
  their root (GOU-4714, below). The group header wraps its link to a second line rather than overflowing the
  category title; whether it wraps depends on the length of the title, not on a width ("Ordinateurs portables" wraps
  at 390 px, not at 1440 px).
- Address of a category (GOU-5082): the page and the `#state-` hash are the source of truth, and one gesture is one
  history entry. `CategoryPage` reads them in one watcher and writes them in another, together; a filter only changes
  its ref, never the route nor `pageNumber`. The default list (default view and sort, no filter) has an empty hash, and
  a link without `sort` shows the default one. A state read from the address writes nothing; a refused sort (GOU-4871)
  and the folded sections of the filters replace the entry. These writes carry `KEEP_SCROLL_STATE`, which
  `app/router.options.ts` reads to stay in place; a pagination link goes back to the top, and so does a
  `#state-` link from another page (GOU-5133). The server never sees the hash: the pagination links get it after
  hydration.
- Category and sub-category pages (DA phase 4, lot 4b, GOU-4714; the only render since GOU-4717): one-line `CategoryResultsToolbar`
  (no list search; a search term in the hash is ignored), and `CategoryResultsNote` under the list and its pagination (GOU-4817), with the "not rated" notice that stood above it.
  Full width as the search page (set on the root `category-page`, edge 16 then 24 px); the intro (two columns from
  960 px) and FAQ answers of the hub keep the reading width (GOU-5963), and the Top 5 links, the offer links of the price rows
  and their offers menu are 24 px targets (GOU-4817).
  Under 600 px `CategoryHero` `compact` hides the current page of the trail in CSS only (HTML and `BreadcrumbList`
  JSON-LD whole, `CategoryPage.spec.ts`) and folds the sub-category card to 2 lines (3 above). At every width, a
  button of its heading row opens the card when its text is cut, measured in the browser; otherwise the button keeps
  its room but stays hidden, out of the tab order (GOU-4817).
- `/categories` (DA phase 4, lot 4a, GOU-4715; the only render since GOU-4717): `PageBanner` `plain`
  (trail and JSON-LD unchanged, a live meta, the intro, the category search as the action), then
  `CategoryIllustratedGrid` of the rated categories the search keeps (enabled, with a home page), in the page column
  (`page-column`, GOU-4833), over "Parcourir les catégories", unchanged. The meta (`metaLive`, announced) reads
  "N catégories notées" without search; during a search it counts the categories found, rated or not, each once
  ("N résultats", "Aucun résultat"). `CategoryNavigationHero` remains on
  `/categories/<slug>` only, its content on the page column too (GOU-4955, `categoryHeroColumn` of the page sweep).
- Comparator (DA phase 4, lot 6, GOU-4977 and GOU-4981): `components/compare/CompareProductsHeader.vue` is the first
  section of `/comparer`. One column per product at
  every width (score with its criteria count and update date, brand, model, best new price, merchant link, used price
  as a merchant link, "Retirer"), then the landmarks (best
  score, lowest new price), the "different criteria" warning and the affiliation notice. A landmark needs two values,
  names a tie on the displayed value, and gives no best score on different criteria or across categories: at equal
  counts, the criteria themselves are compared (`resolveFilledCriteria`: weighted in the matrix of the category and
  filled in), the counts alone when the matrix does not match them. Above 960 px
  the columns are those of the table under it, and wrap with it when the window is too narrow (3 products under about
  1000 px, 4 under about 1230 px). A column is never narrower than its longest word, so that a reference
  is not cut; 4 products scroll sideways inside the header on a phone. The hash never reaches the server: `loading`
  starts true, the server sends the skeleton (`loading` prop, same boxes), and everything changes once, when the
  products and the category are loaded. To keep CLS at 0, the title is fixed, the meta line is reserved (category,
  linked to its page by the `metaLink` prop of `PageBanner`, and count) and the page fills the window in every state: add nothing above the header that appears after loading.
  Up to 960 px, the values of a row stand side by side, one column per product, without the product repeated in each
  cell (its name stays for assistive technologies). The rows of a section share its columns (`subgrid`), never narrower
  than their longest word: do not cut words to make them fit, a section too wide (4 products) scrolls sideways under
  its labels. Under 600 px the count and the date take their short form ("7 critères sur 8 · 23 déc."), the full text
  staying for assistive technologies. "Retirer" gives the focus to the one of the product that takes the place, or to
  the alert under two products. The "Meilleur prix neuf" row never falls back on a used price.
  The crown of a table row (frame, icon, text read) follows the landmarks (`resolveBestColumns`): two values at least,
  ties on the displayed value, and none when all the values are equal. No crown on the ImpactScore when the criteria
  differ, nor on any score or attribute row across categories: their scale and their better direction belong to a
  category. Prices and the number of offers keep theirs (`computeCategoryHighlightSet`).
- Moving a component from an old key to a role (GOU-3957): an old key renders the value of the role it maps to in `config/theme/palettes.ts` (`primary` → `action.bg`, `surface-muted` and `surface-ice-050` → `surface.page`, `surface-primary-050/080/100/120` → `surface.band`), so replacing it with that role changes nothing. Any other role is a visible change (`secondary` as text → `text-link`, tonal buttons → `outlined` in `action-secondary`, since `#00785F` on its own 12 % tint is 4.2:1): measure it with `docs/design/outils/contraste-textes.mjs`.
- Scales (`app/assets/sass/base/_tokens.sass`, `docs/design/echelles.md`): `--space-4` to `--space-64` (px names, `$spacers` unchanged), `--duration-*`, `--ease-*`, `--icon-16` to `--icon-32` and `--layout-content-max-width` (1200 px page column, `page-column`, with a 16 px gutter: content edge at 136 px at 1440 px; a full-width page, the search and the category pages, sets it to the window; the `plain` page banner centres its content in it, GOU-4010, as the `gradient` category banner and the category content, GOU-4020; a page content `v-container` joins it with the `page-column` class, from 1145 px, GOU-4021) and `--layout-reading-max-width` (600 px, the one width of a running text, never a `ch` value of the page, the two legal pages and the two-line intro of `PageBanner` aside; from 960 px a wide page fills the room beside it with columns, GOU-5963) everywhere; `--radius-*`, `--shadow-1` to `--shadow-3` and the `prefers-reduced-motion` rule under the theme classes `.v-theme--nudger-v1` and `.v-theme--dark-v1`. Their reads keep a fallback, `var(--radius-card, 24px)`, written without a literal `rgba(15, 23, 42, ...)`: the themes carry it as `legacy-slate` (`#0F172A`) and `legacy-gray-ink` (`#101828`), e.g. `var(--shadow-2, 0 12px 24px rgba(var(--v-theme-legacy-slate), 0.12))` (GOU-3968).

### Design token glossary

Keys from before the DA v1, still read by components. Each renders the value of its role (`config/theme/palettes.ts`, GOU-4552) or its own value; new code reads the role key. Use `rgb(var(--v-theme-<token>))` for solid fills and `rgba(var(--v-theme-<token>), <alpha>)` when translucency is needed.

| Token                      | Intent                                 | Role               | `nudger-v1` | `dark-v1` |
| -------------------------- | -------------------------------------- | ------------------ | ----------- | --------- |
| `hero-gradient-start`      | Primary hero gradient leading stop     | `gradient.start`   | `#00DE9F`   | `#00624C` |
| `hero-gradient-mid`        | Mid hero stop for translucent overlays | `gradient.end`     | `#00A1C2`   | `#005670` |
| `hero-gradient-end`        | Accent hero gradient stop              | `gradient.end`     | `#00A1C2`   | `#005670` |
| `hero-overlay-strong`      | Intense hero highlight overlays        | `text.on-gradient` | `#002B38`   | `#FFFFFF` |
| `hero-overlay-soft`        | Soft hero glassmorphism overlay        | `text.on-gradient` | `#002B38`   | `#FFFFFF` |
| `hero-pill-on-dark`        | Eyebrow/label tint on dark surfaces    | `text.on-gradient` | `#002B38`   | `#FFFFFF` |
| `surface-default`          | Default surface/background             | `surface.page`     | `#F4F4F4`   | `#0F1A1F` |
| `surface-muted`            | Muted section backgrounds              | `surface.page`     | `#F4F4F4`   | `#0F1A1F` |
| `surface-alt`              | Alternate neutral surface              | `surface.card`     | `#FFFFFF`   | `#16232A` |
| `surface-glass`            | Translucent cards / tiles              | `surface.card`     | `#FFFFFF`   | `#16232A` |
| `surface-glass-strong`     | Elevated glass cards (forms)           | `surface.raised`   | `#FFFFFF`   | `#1E2D35` |
| `surface-primary-050`      | Primary wash for empty states          | `surface.band`     | `#E6F6F1`   | `#143039` |
| `surface-primary-080`      | Subtle primary border/background       | `surface.band`     | `#E6F6F1`   | `#143039` |
| `surface-primary-100`      | Stronger primary-tinted fill           | `surface.band`     | `#E6F6F1`   | `#143039` |
| `surface-primary-120`      | Icon/avatar tint                       | `surface.band`     | `#E6F6F1`   | `#143039` |
| `surface-ice-050`          | Light ice wash for long sections       | `surface.page`     | `#F4F4F4`   | `#0F1A1F` |
| `surface-ice-100`          | Stronger ice gradient stop             | `surface.page`     | `#F4F4F4`   | `#0F1A1F` |
| `surface-muted-contrast`   | Neutral footer/metadata surface        | `surface.page`     | `#F4F4F4`   | `#0F1A1F` |
| `border-primary-strong`    | Brand-accented outlines                | `border.subtle`    | `#DDE3E5`   | `#2A3B43` |
| `shadow-primary-600`       | Brand-tinted drop shadow               | own value          | `#002B38`   | `#000000` |
| `text-neutral-strong`      | Primary body text                      | `text.primary`     | `#004A63`   | `#E9F0F2` |
| `text-neutral-secondary`   | Supporting body text                   | `text.secondary`   | `#3B5A65`   | `#B4C4CA` |
| `text-neutral-soft`        | Quiet helper text                      | `text.tertiary`    | `#576B73`   | `#93A7AE` |
| `text-on-accent`           | Text atop accent surfaces              | `text.on-action`   | `#004A63`   | `#004A63` |
| `accent-primary-highlight` | Brand highlight strokes/glows          | `text.link`        | `#006A86`   | `#67D2EC` |
| `accent-supporting`        | Secondary accent/CTA highlight         | `text.accent`      | `#00785F`   | `#00DE9F` |
| `brand-gradient-start`     | Brand green, kept in dark (/versions)  | own value          | `#00DE9F`   | `#00DE9F` |
| `brand-gradient-mid`       | Brand cyan, kept in dark               | own value          | `#00A1C2`   | `#00A1C2` |
| `brand-gradient-end`       | Brand blue, kept in dark               | own value          | `#0088D6`   | `#0088D6` |
| `brand-ink`                | Text on brand fills (pills, dots)      | `text.on-action`   | `#004A63`   | `#004A63` |
| `link-on-surface`          | Link text on cards (4.5:1)             | `text.link`        | `#006A86`   | `#67D2EC` |
| `link-underline`           | Link underline / outline accent        | own value          | `#00A1C2`   | `#00DE9F` |

## Naming & Organization

- Components: prefer PascalCase filenames (`HeroSection.vue`). Existing hyphenated names such as `The-hero-video.vue` are kept as-is; document any rename.
- Composables: `useFeature`, `useBlog`, etc.
- Stores: `useXStore` created via `defineStore`.
- Tests: extend the existing spec of the behaviour; a new `*.spec.ts` file, when none covers it, sits near the code under test (or in `tests/`).

## Testing & hardening

Every code that is produced MUST me validated using :

- `pnpm lint`
- `pnpm test` -> Can run partial tests if no shared components are updated
- `pnpm typecheck`
- `pnpm build`

No test pile-up (root `AGENTS.md` § 5, GOU-4806): no spec file per card. The common page sweep of that rule is
`tests/ci/page-matrix.spec.ts` (GOU-4809, "Browser check" below): a page, viewport or theme check goes there, and the
`*-v1` spec of a batch is merged into it or deleted once the batch's lab acceptance is done.

### Vitest environments

`vitest.config.mts` runs three projects (GOU-4808) on the same Vite config, the one Nuxt resolves
(aliases, auto-imports, Vue and Vuetify plugins, `mockNuxtImport`). They differ by test environment,
chosen by folder or suffix, never by a `// @vitest-environment` comment:

- `node`: the test files of `server/`, `shared/`, `scripts/`, `config/`, `i18n/`, `app/utils/`,
  `app/services/`, `tests/*.spec.ts` and `tests/ci/*.test.ts`;
- `happy-dom`: `*.dom.spec.ts`, a test that needs the DOM but not the Nuxt app (a component mounted
  with `@vue/test-utils`);
- `nuxt`: `*.nuxt.spec.ts` and every other test (`mountSuspended`, `registerEndpoint`, code that reads
  the Nuxt app, which fails elsewhere with `[nuxt] instance unavailable`).

Only `nuxt` boots the Nuxt app before each file (about 1 s per file on CI). Name a new test file
`*.dom.spec.ts` when it passes there; in a `node` folder, a test that needs the Nuxt app is named
`*.nuxt.spec.ts`. `vitest --project <name>` runs one of them.

In the `nuxt` project, the app starts in a `beforeAll`, after the mocks and the top level of the test file
(`@nuxt/test-utils` 4, GOU-4842):

- a mock of a module or composable that the app also uses extends the original, it never replaces it whole:
  spread `await importOriginal()` in `vi.mock` (`vue-i18n`, `vuetify`, `#app`, `@vueuse/core`), `original()`
  in `mockNuxtImport` (`useRouter`, `useRuntimeConfig`). A mocked `useRoute` gives a `path`. Otherwise the
  log shows `error caught during app initialization` and the app lacks Vuetify, i18n or the router;
- `mockNuxtImport('useI18n')` replaces the composable of `@nuxtjs/i18n` (since 10.8), not the one of `vue-i18n`:
  the component under test uses the auto-import, an explicit `import { useI18n } from 'vue-i18n'` escapes the mock;
- call `useNuxtApp()` and `useRuntimeConfig()`, and stub `$fetch`, in a hook or a test, not at the top of the
  file or of a `describe`.

### Browser check of the guides (CI)

`frontend-pr.yml` opens buying guides in Chromium on the production build, after `pnpm build`
(GOU-3078). It fails on a guide turned into a 404 at hydration, on an uncaught page error or a
`Hydration` console message, on an in-app navigation to a guide that does not load it through
`/api/docs/content`, and on a body hidden without JavaScript (effective opacity of the first
paragraph, ancestors included). It also opens the home page without JavaScript and fails unless
"Nos guides d'achat" has one link per published guide, under its front-matter title (GOU-4729). The guide titles come
from `VerticalConfigDto.guideTitles`: they travel as `[slug, title?]` in the `verticals-links` payload key, never in the
list state, and a guide without title falls back on `humanizeSlug`.

The folder of a guide gives its edition (`getGuideEdition`, GOU-5255): `guides/tv/x.md` is on nudger.fr,
`guides/tv/de/x.md` on the de-AT site. `tests/ci/edition-guides.spec.ts` proves it with a trial German guide,
`tests/ci/fixtures/guides/`, which only a build with `CI_TEST_GUIDES=true` contains: set it to run this spec locally,
never on a build that is deployed.

- `tests/ci/mobile-overflow.spec.ts` (GOU-3117) opens the home page, `/blog`, an article, a
  category, the guides, `/impact-score` and `/docs/ui/nudger-card` at 390 and 360 px
  (mobile profile) and fails when `documentElement.scrollWidth` exceeds `clientWidth`; the message
  names the rightmost elements. It also opens two pages of `/blog` without JavaScript: the server HTML
  must fit before hydration (GOU-4882). On the cards of the alternatives, of a guide widget and of a category, in
  French and German, it fails when the state of a price ("Occasion", "Gebraucht") takes two lines, when the prices
  of a card are not aligned, or when a price is cut or its merchant under 40 px (GOU-5775). The last two cards of
  the stub have the trend and the menu on each line: there, the merchant goes under the price when the line has less
  than 40 px left for it (GOU-5786).
- `tests/ci/hydration-api-failure.spec.ts` (GOU-5437) cuts `/api/categories*` in the browser (connection, 404, 429, 500,
  empty answer) on a sub-category, a guide and `/ecoscore`, and fails when the page differs from the one without
  JavaScript, or when a category call is sent at all. It also removes the category from the payload, so that the
  hydration does fail: the server page must stay, with the toast. An unknown page keeps its 404, on the server and after
  an in-app navigation.
- `tests/ci/page-matrix.spec.ts` (GOU-4809) loads each page x viewport x theme state once and plays all its checks,
  one step per check; the checks are in `page-matrix-checks.ts`. To cover a page, add it to the `paths` of a check in
  `COVERAGE`; a check that changes the page goes after the ones that read it in `CHECKS`. It fails:
  - App bar corners, at scroll 0, light and dark, 390 and 1440 px: when the rounded corners (`--app-bar-radius`) show
    another colour than the surface under the bar, read on pixels. The first full-width surface of a page runs under
    the bar by that height; a `PageBanner` that is not flush with the bar (in a container, under other content) takes
    the `detached` prop.
  - Automatic theme (GOU-3961): when a dark system without cookie leaves the home page or `/televiseurs` (390 and
    1440 px) with another theme class on `.v-application` or a `--v-theme-background` different from `:root`, when
    the cookie is not stored, when a light system changes anything, or when a `light` or `dark` cookie is not rendered
    as is. On a product page, when the cards of `#alternatives`, hydrated on scroll, keep another theme class than the
    page: dark system, `dark` cookie, and a switch made before they hydrate, both ways (GOU-4089). On the home page,
    when a rated category of the banner reads under 4.5:1 on its real background, light and dark, at 390 and 1440 px,
    at rest and with the last one hovered (GOU-3989, GOU-4982).
  - Theme button (GOU-5114), on the home page, `/televiseurs` and a product page, at 390 and 1440 px: when a click, both
    ways, leaves an element in the other theme once the page is scrolled, a `theme-color` or a logo of the other theme,
    or a choice lost on the next page against the system; and when the server HTML differs between no cookie and a
    `light` one.
  - Dark A (GOU-3893), with a dark theme cookie, on the home page, `/televiseurs`, a sub-category, a product page,
    search, comparator, `/impact-score` and an article, at 390 and 1440 px: on a light surface (fill or gradient stop
    of relative luminance over 0.25) and on a visible text under WCAG AA, outside the light kept on purpose (action
    colour, white frame of product photos, energy classes, note pastilles, active chip on the gradient, loaders). Same
    check on `/televiseurs`, a sub-category and a product page from a dark system without cookie, after scrolling, and
    on any element left with `v-theme--nudger-v1` (GOU-4086).
  - Header logo (GOU-4894), `/blog` with a light or dark cookie and the home page from a dark system without cookie, at
    390 and 1440 px: when the server HTML has no logo or the one of the other theme, or when the hydrated page does not
    show the logo of its theme.
  - Comparator columns (GOU-4981), on three recorded products at 390 px: when the values of a row stack up, when a word
    is cut or leaves its cell, when a link or a button is under 24 px, or when the page overflows.
  - Radar tooltip (GOU-4918), on a product page at 390, 1024 and 1440 px: when it is cut by the window, covered by a
    sticky or fixed bar, or lacks the name of an axis.
  - Partners carousel (GOU-5281), `/partenaires` from 390 to 1920 px: when, on any slide, a card leaves the frame or
    cuts its content, or when the height of the frame changes between slides.
  - Page banner: see `docs/design/bandeau-en-tete.md` and the "Page banner" rule above.
- `tests/ci/mobile-back-button.spec.ts` (GOU-5083), at 390 px: fails when back, with the mobile menu or a filter panel
  open, changes the page instead of closing it, when it drops a ticked filter, or when a closed menu still catches the
  next back. A new full-height `v-navigation-drawer` calls `useCloseOnBack(open)`: the component has no `closeOnBack`.
- `tests/ci/min-font-size.spec.ts` (GOU-3960) opens `/impact-score` and
  `/docs/ui/nudger-card` at 390 and 1440 px and fails on any visible text under 12 px
  (`docs/design/typographie.md` § 3); the message names the elements and their size.
- `tests/ci/docs-page-headings.spec.ts` (GOU-3993) opens three docs pages from different folders
  and fails on more than one `<h1>` in the server HTML or at 390 and 1440 px: `DocsPageRenderer`
  leaves the Markdown `# Title` out of the body (`withoutTitleHeading`, `app/utils/_docs-body.ts`),
  the header renders the title. At 1440 px "Sur cette page" must list every h2 and h3 with its
  visible label and anchor.
- `tests/ci/not-found-page.spec.ts` (GOU-3463) opens an unknown URL and fails unless it answers 404
  with the French title, the search form and links to the categories, without "Server Error".
- `tests/ci/client-tools.spec.ts` (GOU-4843) fails when a bare `$fetch` of the app posts without its CSRF token, when
  the assistant of the home page loads before its section is reached or skips the questions of the category, which
  come with its detail and not with the list (GOU-4982), when the service worker is
  registered before `load` or keeps anything but the offline page, when the update of an earlier worker leaves its caches
  or reloads the page (GOU-5141), when a navigation without network does not show the offline page
  (`server/routes/offline.get.ts`) with its French title and `lang="fr-FR"` (GOU-4892), or when the barcode scanner does not open on a phone.
- `tests/ci/home-assistant.spec.ts` (GOU-5062) goes through the assistant of the home page at 390 and 1440 px and fails
  when the CLS goes over 0.1 up to the products of a slow search, when two steps show in the same frame (GOU-5113),
  when the focus is not on the question after "Réessayer", or when Enter or Space does not choose a category
  (GOU-5087), or when going back from the products leaves the title of the step off screen at 390 px or moves a page
  that already shows it (GOU-5206).
- `tests/ci/assistant-dialog.spec.ts` (GOU-5211) opens the assistant in its dialog, from a category page at 390 px and
  from the header menu on a low screen, and fails when the wheel does not reach the last controls under the products, or
  when "Précédent" leaves the title of the step off screen or moves the page behind.
- `tests/ci/blocking-stylesheets.spec.ts` (GOU-4320) reads the server-rendered HTML of an article, a
  guide, the home, a category and a product page and fails unless each links exactly its sheets
  (core only for the article and the guide, whose reading sheet is written into the page before the
  theme sheet, GOU-4330): unlike `check:css`, it sees the sheets of the components the page renders.
- `tests/ci/product-ssr-payload.spec.ts` (GOU-3610) opens a TV product page (fixture
  `product-tv.json`) and fails when its `__NUXT_DATA__` carries the vertical config
  (`categories-current`, or `parser`, `referentials`, `nudgeToolConfig`, `matchingCategories`) or more than the name of the latest release, or when
  the H1, canonical or Product JSON-LD is missing, or when the Product JSON-LD description is not
  the meta description alone (GOU-4776), or when the time an offer was read
  differs between the server HTML and a browser in another zone (GOU-5032). It also fails when the server HTML
  of a product has another "Description" block than the Nudger text, else the merchant descriptions, else none
  (GOU-5105), or when a crumb of the category or sub-category is not a link or differs from the `BreadcrumbList`
  JSON-LD (GOU-5106). The sub-category comes from the loaded attributes, without a search; when several hold the
  product, `ATTRIBUTE_PRIORITY` of `app/utils/_product-sub-category.ts` decides: add there the attribute of a new
  kind of sub-category. It also fails when the reference products of the payload carry more than their name, brand,
  model, link and score values, or when `allAttributes` carries more than its conflicting entries
  (GOU-5635).
- `tests/ci/impact-score-v2.spec.ts` (GOU-5335) opens `/impact-score` and fails when the server HTML lacks an anchor or
  the method page of an open category, when `__NUXT_DATA__` exceeds 40 000 bytes or carries a category configuration,
  when a target is under 24 px or the page wider than the screen, when an anchor hides its title under the site header,
  or when `nudger.at` or `nudger.be` misses a text.
- `tests/ci/method-page-v2.spec.ts` (GOU-5337) opens `/televiseurs/ecoscore` and fails when the weights do not add up to
  100 % or differ between the three places, when a text falls under AA in light or dark (`/impact-score` too,
  `text-contrast.ts`), when a table scrolls sideways on a phone, or when an edition misses a text.
- `tests/ci/category-layout-shift.spec.ts` fails when the server HTML of three categories or a sub-category differs with
  the User-Agent or `CF-Device-Type` (GOU-5597). It also (GOU-3204) opens `/televiseurs` at 390 px with a
  desktop and a mobile User-Agent and fails on a layout shift of the results, quick filters or
  sort bar, a CLS of 0.1 or more, or a `Hydration` console message; at 1366 px it checks the
  filters column and the view toggle. At 1024, 1400 and 1920 px it fails when the sort select is
  narrower than 200 px (130 px at 390 px, 112 px at 360 px) or leaves the toolbar (GOU-4706: shrunk to 47 px).
  With filters at 360 px, `category-refine-column.spec.ts` fails when the sort value is cut (GOU-5646).
- `tests/ci/category-history.spec.ts` (GOU-5082) opens a category at 390 px. It fails when opening it or coming back to
  it grows `history.length`, when a filter, a sort or "clear the filters" adds more than one entry, when a pagination
  link loses the filters, when "back" does not find the list, its page and its position, or when a `#state-` link is
  rewritten. `page.goBack()` ignores the protection of Chrome against entries added without a gesture: only
  `history.length` shows them.
  `category-refine-column.spec.ts` holds the navigation (`tests/ci/hold-navigation.ts`, GOU-5164) and fails when a choice
  of the column picked then removed before its address is written comes back, adds an entry or scrolls the page. The filters, the sort and the page number change the address through `writeAddress` of `CategoryPage.vue` only.
- `tests/ci/categories-page-v2.spec.ts` (GOU-4715) opens `/categories` on the default CI server, at 390 and 1440 px. It fails when the white banner, its h1 or the count
  of the rated categories goes, when the grid of the rated categories leaves the vertical order or the first screen,
  when the category search stops filtering the grid, when its meta does not count the results ("1 résultat", "Aucun
  résultat", rated or not, GOU-4833), on a page error or a hydration message, on a target under 24 px, a CLS of 0.1 or
  more, an LCP element at 1440 px other than a text of the banner, and on a text of the banner or the grid, or the
  placeholder of the focused search, under AA, light and dark.
- `tests/ci/font-loading.spec.ts` (GOU-3881) opens `/televiseurs` and fails unless the only font
  requested is the preloaded variable Hanken Grotesk (`HankenGrotesk-var-400-700.woff2`, 28 KiB at
  most) and the H1 renders in a real 700. Fonts: one variable file (axis 400 to 700) plus its
  italic, not preloaded; weights are 400, 600 and 700 only (`docs/design/typographie.md`).
- The default CI server renders the DA v1 (GOU-4203) and sets `NUXT_CATEGORY_HUBS_PREVIEW=true`, as beta.
- `tests/ci/search-page-v2.spec.ts` (GOU-4710) runs on the default CI server. It fails when the first product of
  `lave-linge` is below 320 px at 390 px or 360 px at 1440 px, when the ranking criteria link is not under the list, when the accessories lose their one-line header,
  when the empty state of `zzqxwvk` does not give its tip and a link per rated category in the first screen at 390 px
  or loses the h1 as LCP element at 1440 px, on a CLS of 0.1 or more, and on a text of the empty state, the group
  headers or the ranking note under AA, light and dark. `tests/ci/page-matrix.spec.ts` reads the counts of the
  results in the meta of `/rechercher?q=lave-linge`, and its full width (choice B of GOU-4593): the banner and the
  results on the banner padding, 24 px at 1440 px.
- `tests/ci/vuetify-theme-stylesheet.spec.ts` (GOU-4319): on the home page, the reference article and `/televiseurs`, light and dark, it fails when the server theme sheet is outside `<head>`, over 60 000 characters, carries another theme than `nudger-v1` and `dark-v1`, or lacks a colour class an element of the page carries; after hydration, when the client sheet is not the full one, in the same element.
- `tests/ci/product-page-aa-v1.spec.ts` (GOU-4090) runs on the default build, light and dark, at 390
  and 1440 px, on two recorded product pages (`product-dishwasher-occasion.json`, `product-tv-no-offer.json`,
  `category-dishwasher.json`). It fails on a text under AA in the price verdict, the occasion chip, the method
  link, the not-rated block, the breadcrumb, the affiliate disclosure, the offer mentions and
  the report links (offer GOU-5032, specifications GOU-5600) and the "no new offer" block, measured
  against the worst stop of a gradient background, and on that block left light in dark A.
- `tests/ci/opendata-contrast-v1.spec.ts` (GOU-4091, GOU-5340) runs on the default build: `/opendata`, its GTIN,
  ISBN and impact pages, one category included (fixtures `opendata*.json`) and `/equipe` (`team.json`), light and dark, 390 and 1440 px. It
  fails on a visible text under WCAG AA (a text on a gradient is measured against each stop), on a page that scrolls
  sideways, on a category link not underlined, and on a team portrait or biography outside its card.
- `tests/ci/docs-browser-aa-v1.spec.ts` (GOU-4210) runs on the default build: the tag filters of
  `/docs-browser`, light and dark, 390 and 1440 px. It fails on a text under WCAG AA, measured against the
  effective background, a tonal chip's underlay included (a selected filter reads `text.secondary`, never
  #00DE9F, and shows its check).
- `tests/ci/blog-mdc-render.spec.ts` (GOU-3373) runs on the default build. It fails when the title,
  meta, canonical or JSON-LD of 5 articles are missing, when the H2/H3 anchors (body and served
  `toc`, widget titles aside, GOU-3388) do not match, on a 404 or a `Hydration` message, when the
  product widgets or the TV size calculator are missing, when the calculator title is not the first
  heading of the article, an H2 at the size of an H3 (GOU-4617), when an in-app navigation does not
  load the article through `/api/blog/articles` (parsed body, no `body`), and on a body hidden without
  JavaScript. It fails too
  when the server HTML of an article preloads another image than its featured image, with other URLs
  than its `<img>`, or renders a widget card image eager or with a high fetch priority (GOU-4313):
  the widgets render `CategoryProductCardGrid` with `priority-count="0"`. On the TV size article it fails
  when the `__NUXT_DATA__` payload exceeds 80 000 bytes or carries `attributesConfig` or `offersByCondition`,
  when a widget hydrates with the page instead of on scroll, refetches its data on the client, or stops
  responding once hydrated, and when the mobile menu of the closed drawer does not hydrate at the first
  opening (GOU-4321), and when a click on a data file link of an article (`/data/**`, `.csv` or `.zip`) does not download it (GOU-5654).
- Blog widgets and the mobile drawer menu (GOU-4321): `BlogArticleBody` renders `GuideProductGrid` and
  `TvSizeCalculator` through `defineLazyHydratedComponent` (hydrated on scroll), and the default layout
  hydrates the mobile menu when the drawer first opens or when the page leaves the theme of the server
  HTML (otherwise the closed menu keeps the light theme classes in dark); both stay in the server HTML. After a
  navigation, `useHydrateOrRemountWhen` mounts the menu afresh instead (GOU-5116): its search field and its active entry
  depend on the route, and the server HTML is the one of the arrival page. Use it for any part of a layout that hydrates
  late and reads the route; `tests/ci/mobile-menu-hydration.spec.ts` checks both directions. What such a part shows from
  a browser event (install entry of the menu, `beforeinstallprompt`) waits for its `onMounted`: the event may come
  before the hydration, and the server HTML never has it (GOU-5169). Their `useAsyncData`
  uses `getLazyHydrationCachedData`, and they keep in the payload only the fields they render. Do not give
  the local constant of such a wrapper the name of a component (`GuideProductGrid`): Nuxt resolves it to the
  component itself and the lazy hydration silently disappears.
- Desktop menu of the header (GOU-4339): `The-hero-menu.vue` keeps the mobile burger and renders
  `TheHeroMenuDesktop.vue` (hidden under the `md` threshold, 840 px with Vuetify 4) through
  `defineLazyHydratedComponent`, hydrated with `hydrateOnFirst(hydrateOnMediaQuery(...), hydrateWhen(useLeftRenderedTheme()))`
  (`app/utils/_lazy-hydrated-component.ts`): from `md` up, or when the page leaves the theme of the server HTML.
  Vue still downloads the chunk of a lazily hydrated component before it applies the strategy; a mobile runs
  neither its setup nor its `eager` mega menus. Those menus are not in the server HTML (Vuetify renders
  overlays on the client only). `tests/ci/desktop-menu-hydration.spec.ts` fails when the menu hydrates at
  390 px, when it does not hydrate at 1280 px or after a resize, when the mega menus, search or links stop
  working, when the navigation is fetched again, when a dark system leaves a light theme class in the menu, or when the
  theme button moves at hydration, overflows the header at 840 px (signed in or not) or loses its keyboard focus ring.
- Icons (GOU-4343): a literal `mdi-*` name is resolved by `app/plugins/vuetify-icons.ts`. The server reads
  the table `app/utils/mdi-icons.ts` and writes the path of each icon it renders into the payload
  (`useState('nudger:svg-icon-paths')`); the client hydrates from those paths and loads the table from its own
  chunk once idle, or as soon as an icon the server did not render needs it (it renders empty until then).
  Never import the table statically from the app. The build turns `import { mdiX } from '@mdi/js'` into a constant
  holding the path, in the module that imports it (`config/mdi-icon-modules.ts`): Rolldown puts a module in a single
  chunk, so a whole `@mdi/js` landed in the entry with the icons of every page (GOU-4343), and a module per icon gave
  one file of a few hundred bytes per icon shared by two chunks, 83 JavaScript files on a product page (GOU-5643).
  A shared path now costs a few dozen gzip bytes per module, and adding an icon renames only the chunks that use it
  and their importers. Do not group the icons with a `codeSplitting` group: the `mdi-icons` group of GOU-5637 saved
  one file more on a product page, but every chunk imports it by its hashed name, so a new shared icon renamed 48
  files of 268 (category pages and guides included) instead of 14. Do not group the other small chunks either: a
  group takes its modules away from the chunks Rolldown merges by itself, and every attempt cost from 2 % to 20 % more
  JavaScript for fewer files.
  `scripts/check-entry-chunk-size.mjs` (below) and `tests/ci/mdi-icon-hydration.spec.ts` fail when the table is back
  in the entry, when a visible icon is empty, when an icon of the server HTML changes its path, or on a hydration
  message; `tests/ci/first-visit-loading.spec.ts` fails when a phone loads more than 60 JavaScript files on a product
  page, or a file that holds icons only.
- JavaScript of every page (GOU-5266): `scripts/check-entry-chunk-size.mjs` weighs the entry with its static imports,
  recursively (265 KB gzip), and fails when one of them holds ECharts or the PDF reader. A `codeSplitting` group of
  `nuxt.config.ts` also takes the dependencies of its modules: a vendor group with a higher priority than `entry` takes
  Vue, and every page then loads that library before hydration. Keep the order styles, `entry`, vendors.
  `tests/ci/charts-on-demand.spec.ts` checks that pages without a chart do not download ECharts and that the charts of
  the product page, the guides and /metriks are drawn.
- Room of a chart (GOU-5661): ECharts loads after the hydration of its section, and `ClientOnly` drops its placeholder
  before that. The height is held by a frame around `ClientOnly`, present in the server HTML (`impact-radar__frame`,
  `product-price__chart-frame`), not by the chart nor its placeholder: otherwise the section shrinks while the code
  loads, and a click on the section bar lands beside its target. `tests/ci/product-lazy-sections.spec.ts` checks it.
- Weight of a product page (GOU-5638): `scripts/check-product-page-weight.mjs` holds four budgets, applied by
  `tests/ci/product-ssr-payload.spec.ts` to the server HTML of the TV product page of `product-tv.json`: HTML (545 KB)
  and `__NUXT_DATA__` (199 KB) uncompressed, linked scripts (`<script src>` and `modulepreload`, 55 files, 434 KB gzip).
  They are the values measured after GOU-5637 (518.4 KB, 189.1 KB, 52 files, 413.1 KB) plus about 5 %. Over budget:
  first look for what the change adds (a field the page does not read, a section no longer hydrated late, a library
  imported statically). If the weight is wanted, or if a change makes the page lighter or records the fixture again,
  read the measured values with `pnpm build && pnpm test:ci:browser product-ssr-payload -g GOU-5638`, set `max` to the
  value plus 5 %, update this paragraph and give the reason in the PR.
- Chunk names (GOU-5641): a chunk changes name only when its own code changes, so that a release leaves the other
  files in the browser cache (`immutable`, one year). The chunks import the entry as `#entry`, which an import map
  the server writes before any module script resolves (Nuxt `experimental.entryImportMap`, on by default). Nuxt drops
  it without a message when `vite.build.target` predates import maps: keep the JavaScript target at Safari 16.4 and
  Firefox 108 at least, the CSS one apart in `cssTarget` (GOU-4843). Without the map, every chunk that imports the
  entry embeds its hash and changes name with it, 184 of 293. `config/preload-css-hash.ts` puts the names of the style
  sheets a chunk preloads in its hash: Vite writes them into `__vite__mapDeps` after hashing, so a chunk kept its name
  with other bytes when a sheet changed. `scripts/check-stable-entry-import.mjs` (CI, after the build) fails when the
  server renders no import map or a chunk imports the entry by its file name; `tests/ci/entry-import-map.spec.ts`
  checks that the map comes before the modules, under no CSP, and that navigation loads `#entry` chunks. The entry
  still exports minified names, given in order: a new export of the entry renames the chunks that import it
  (`minifyInternalExports: false` would keep them, at +2.3 % of the JavaScript of a product page).
- Run it locally: `pnpm build`, then `pnpm test:ci:browser` (`playwright.ci.config.ts`, 4 workers, one app server for
  all of them). The browser resolves no host but `127.0.0.1` and `static.nudger.fr` (GOU-4809): a page that needs a
  third-party resource (merchant image) shows its fallback.
- front-api is replaced by `tests/ci/stub-front-api.mjs` (port 4107), which serves the fixtures of
  `tests/ci/fixtures/`, keyed by method and path (`method` of the fixture, GET by default; the product
  rows of `/televiseurs` come from the POST `/products/cards`, GOU-4073); any other route answers 404
  and is logged as `unstubbed`. A fixture with `match` answers only the requests whose JSON body (`match.body`) or
  query string (`match.params`) holds those values (GOU-4710): the searches of `lave-linge` and `zzqxwvk` and the
  filter counts of a search (`search-*.json`) share their routes. The Nuxt server
  (port 4108) gets it through `NUXT_API_URL`: `API_URL` is only read at build time. Its log and the
  Playwright traces are in the `guide-render-traces` artifact when the step fails.
- `tests/ci/edition-ssr-calls.spec.ts` (GOU-5344) starts its own app server (port 4102, `CI_EDITION_CALLS_APP_PORT`)
  behind a front-api that records the calls and relays the stub, which has no offer in fr-BE. It opens the main pages on
  nudger.be and fails when a call has another edition, or when a price or a merchant of the cards is in the HTML; on
  nudger.fr, they must still be there. Add to its `PAGES` a page with a new kind of server call.
- `tests/ci/edition-french-content.spec.ts` (GOU-5346) reads the server HTML of the home page, `/opensource` and the
  search page in each edition: outside fr-FR, no merchant nor product count in the home cards nor on the search page
  without a query (front-api counts the French market only, GOU-5358), no Breton flag, and no link to a page that
  `isRouteInEdition` leaves out (blog, releases). Put a link to such a page behind `isRouteInEdition`, never behind a
  list of editions of its own.
- A path written in a text of `de-AT.json` (`href` or `link`) is the path of that edition (`/kontakt`, not `/contact`):
  `i18n/locales/internal-links.spec.ts` fails on a link to a page that the edition does not have (GOU-5360).
- `tests/ci/front-api-error-status.spec.ts` (GOU-4888) starts its own app server (port 4109, `CI_ERROR_STATUS_APP_PORT`)
  and stub: 401, 404 and 500 from front-api through the auth routes, after a page render, then the session renewal in a
  browser whose clock is driven (`page.clock`, GOU-4887). Last, `/admin/questions` opened directly (GOU-4906): 200 with
  its list for an editor, expired session included, 403 for anyone else, never cacheable and `noindex`.
- Scroll a page through `scrollThrough` (`tests/ci/scroll-through.ts`, GOU-4835), not with a local loop: a page that
  stops answering for 10 s fails with its JavaScript stack and the CPU time of its renderer. A stack is a loop in our
  code: fix it. No stack and a CPU near 0 is the known freeze of Chromium (158, 159 and 161), mostly on the product
  page: the main thread waits in `window.scrollTo` for a compositor commit that never ends
  (`LayerTreeHost::WaitForCommitCompletion`).
- Put the body of a test that scrolls inside `replayOnFreeze` (`tests/ci/chromium-freeze.ts`, GOU-5582) and use the
  `page` and `context` it gives, never those of the test. On the known freeze only (no stack and at most 0.1 s of CPU
  over 2 s), it closes the page and runs the whole body once more in a new context. A second freeze, a failure in
  `runChecks` before the freeze and any other error stay red; `retries` stays at 0. Each replay is a row of the step
  summary of the build job, green run included (`tests/ci/chromium-freeze-reporter.ts`).
- `tests/ci/front-api-fixtures.test.ts` (Vitest) passes each fixture through the generated OpenAPI
  client and fails on a field the types do not know. In `tests/ci`, `*.spec.ts` are Playwright
  tests and `*.test.ts` Vitest tests.
- Add a guide: append its path and H1 to `GUIDES` in `tests/ci/guide-render.spec.ts`. For a new
  vertical, add its `/category/<id>` route to `ROUTES` in `tests/ci/record-front-api-fixtures.mjs`,
  then run `node tests/ci/record-front-api-fixtures.mjs` and commit the fixtures. File names as
  arguments record only those (`... product-tv.json`). Read through the site routes, the `Set`
  fields of the generated client arrive as `{}`: the script records them as empty arrays.

## Content readability report

- `pnpm content:readability` (`scripts/content-readability.mjs`) measures `content/blog/**` and the guides in `verticals/src/main/resources/guides/**` from their syntax tree (markdown-it plus MDC widgets): words, paragraph length, words between `h2`/`h3`, visuals (tables, images, widgets), table columns.
- Thresholds live in `config/content-readability.json` (provisional, final values come from the Growth writing skill, GOU-3060).
- Report mode only: the `content-readability` job of `frontend-pr.yml` writes the table in the step summary and the JSON as an artifact, and always exits 0. `--strict` (exit 1 over a threshold) is available but not enabled in CI.

## Design lint (hard-coded values, warnings)

- Rule of `docs/design/lint.md` (GOU-3880): colours, font sizes and spacings written by hand instead of theme tokens.
  Config: `stylelint.config.mjs` and `config/lint/` (syntaxes, ESLint block merged in `eslint.config.mjs`).
- `pnpm lint` shows the `[design/...]` ESLint warnings; `pnpm lint:style` lists the stylelint ones; `pnpm lint:design`
  prints the counter per family, label and directory (step summary of the `checks` job of `frontend-pr.yml`).
- Warnings only: they never fail lint or CI. Do not add new ones; prefer `var(--...)` or theme colours.
- Never run stylelint with `--fix`, even if it says "fixable": it would rewrite indented Sass as SCSS.

## Documentation Expectations

- Keep comments in English; translate legacy ones as you touch the file.

## I18n localisation

- Every static strings in .vue pages must be loacalized through the i18n resources.
- A new key goes in **every** loadable catalogue of `i18n/locales/` in the same PR: `scripts/translation/parity.py` (in `./scripts/lint.sh`) fails on a missing key, an extra key or a different placeholder, and `called-keys.spec.ts` on a call to a key that does not exist. Never pass a default text to `t()`, nor test `te()` to fall back to a hard-coded text: it would show one language on the site of another (ADR 0025).
- No `locale.startsWith('fr')`, `'fr' : 'en'` nor `'EUR'` in the code: the currency comes from `useMarketCurrency()`, a day from `formatLocalizedDay` (`shared/utils/localized-day.ts`), the language from `new Intl.Locale(locale).language`. See `docs/internationalisation.md`.
- Call `useI18n()` in a component `setup` only (or a composable called there). In a store, middleware or plugin, use
  `useNuxtApp().$i18n`: the auto-imported `useI18n()` throws there in dev mode (`@nuxtjs/i18n` 10.8).

## SEO metadata policy

- Every page must declare SEO metadata (title, description, Open Graph fields) and those strings have to be internationalised through the i18n resources. Twitter-specific tags are not allowed.

## Server-rendered HTML caching

- `server/plugins/html-cache-control.ts` sets `Cache-Control` on every rendered page: public (`s-maxage`) for anonymous visitors, `private, no-store` with an auth cookie, a dark theme cookie, a `Set-Cookie` or a page opt-out, `no-store` for errors and renders where an internal call failed (GOU-2700). See `docs/operations/html-edge-cache.md`.
- Anything that varies per visitor in the SSR of a public page must render client-side (`onMounted`, `<ClientOnly>`), or be covered by that policy and the Cloudflare rule. A page whose whole HTML is per visitor declares `definePageMeta({ htmlCache: false })`.
- The server HTML never depends on the device (GOU-5597): no `v-if`, style or `useState` from the User-Agent or
  `CF-Device-Type`, payload included, so that one stored page can serve every device. The server renders the desktop
  markup and a CSS media query on the `useDisplay()` threshold (Vuetify `lg` is 1145 px: `d-lg-none`,
  `d-none d-lg-flex`) shows or hides each control, otherwise the page jumps at hydration (GOU-3204, CLS 0.21 on
  `/televiseurs`). What a phone does not need leaves the DOM once the page is mounted, what only a phone needs is
  rendered then (`isDesktop`, `CategoryPage.vue`). Do not leave a `<ClientOnly>` in a grid or flex container with a gap:
  its empty server placeholder takes a slot. Check: `tests/ci/category-layout-shift.spec.ts`.

## SSR workers (Nitro `node-cluster`)

- The server bundle runs `NITRO_CLUSTER_WORKERS` worker processes (GOU-3590); without that variable Nitro forks one per CPU. Each worker has its own memory: module-level caches, `cachedEventHandler` storage and the Nuxt Content database (`:memory:`) are per worker. State that must be shared between requests (counter, rate limit, single cache) does not live in server memory. See `docs/operations/frontend-ssr-cluster.md`.
- The HTML of the two menus (`The-mobile-menu.vue`, `TheHeroMenuDesktop.vue`) is rendered once per worker and served from memory to the next anonymous renders with the same key (`<SsrHtmlCache :cache-key>`, `app/components/shared/SsrHtmlCache.ts`; engine `app/utils/_ssr-html-cache.ts`; server render `app/plugins/ssr-html-cache.server.ts`; GOU-5559). A hit writes again what the render left besides the HTML: component modules (styles and preloads), new `useState` and payload keys, icon paths noted with `noteSsrStateWrite`, and the `useId` counters. The key holds the host and edition, locale, rendered theme, display and device, matched routes, `useId` prefix and counters, plus the menu's own key (`app/utils/_menu-html-cache-key.ts`: active entries, shown parts). Nothing is read nor written for a signed-in visitor or a session cookie, with typed search text, without navigation or after a failed one, for a fragment with an async child or a teleport, or from a page that failed or was degraded. 48 entries per worker, 5 min as the navigation route. A new state written into an existing `useState` object inside a cached fragment calls `noteSsrStateWrite`, or a hit misses it. Something new in a menu that depends on the request goes into its key.

## Backend API authentication and caching guidelines

- Instantiate backend OpenAPI clients through `createBackendApiConfig()` from the shared API client utilities. The helper injects the `X-Shared-Token` header and fails fast when `MACHINE_TOKEN` is absent-never call `new Configuration()` directly.
- Keep the `MACHINE_TOKEN` runtime value synchronised with the backend's `front.security.shared-token` property; drift breaks machine-to-machine authentication. On beta and prod both come from the `O4G_MACHINE_TOKEN` GitHub Environment secret once it is set (`NUXT_MACHINE_TOKEN` and `MACHINE_TOKEN` lines of `/etc/open4goods/frontend.env`, rendered by `scripts/deploy/render-service-secrets.sh`, GOU-1041, GOU-1694); see `docs/operations/prod-service-secrets.md`.
- Every server route that returns backend data is domain-sensitive. Apply caching headers through `setEditionCacheHeaders(event, cacheControl)` from `server/utils/cache-headers` so both `Cache-Control` and the host-aware `Vary` header are set together. Do **not** set either header manually.
- A `cachedEventHandler` that calls it also passes `varies: EDITION_VARY_HEADERS` (same file): without it Nitro stores nothing, and says nothing (GOU-5160). Its `getKey` holds the edition. Nitro drops every character outside `\w` from the key: encode a free text such as a path. Add the route to `tests/ci/cached-routes.spec.ts`, which counts its front-api calls on the build.
- `/api/products/{gtin}` returns the product projected to what the product and compare pages read
  (`server/utils/product-page-projection.ts`, GOU-5635): reference products (`lowestScore`, `highestScore`,
  `globalBest`, `globalBetter`) keep their name, brand, model, link and score values, `allAttributes` its
  conflicting entries. The audit table of signed-in visitors loads every raw attribute after mount from
  `/api/products/{gtin}/attributes`. A new reader of another field of these objects adds it to the projection and
  to its test (`[gtin].dom.spec.ts`).
- The generated client decodes `uniqueItems` arrays into `Set`s (`externalIds.mpn`, `excludedCauses`, `sourcing.sources`...), which `JSON.stringify` writes as `{}`. `server/plugins/json-sets.ts` turns them into arrays in every JSON response (`setsToArrays`, `server/utils/sets-to-arrays.ts`), SSR calls included. A `cachedEventHandler` stores its body before that hook: return `setsToArrays(...)` from it (GOU-3824). Pages receive arrays: type such fields `Set<T> | T[]`.

## Listing cards

- Product listings (category grids, list and table views, guides, nudge tool,
  product alternatives) fetch `POST /api/products/cards`, which returns
  `ProductCardDto` items (about 4 KB each) instead of the full `ProductDto`
  (about 50 KB) of `/api/products/search` (GOU-2710).
- Check the body of every call with `satisfies ProductCardsPayload`
  (`shared/types/product-cards.ts`): `$fetch` does not type it, front-api ignores
  an unknown field (a sort outside `sorts` returns an unsorted list) and answers
  500 to an upper-case `order` (GOU-5009).
- `ProductCardDto` keeps the field names of `ProductDto`, so listing
  components keep their `ProductDto` props. A listing component must only read
  the fields listed in front-api `README.md` ("Listing cards"); a new need adds
  the field to the front-api card DTO.
- `ListingCardPayload.spec.ts` renders the card, list and table views from the
  front-api fixtures (full DTO and its card) and requires identical HTML.
- The search page (`/rechercher`) gets full products from `/api/products/search`
  and the global search: before they reach its payload, `slimSearchProduct`
  (`app/utils/_search-result-payload.ts`) keeps the same card fields (GOU-3610).
  `ListingCardPayload.spec.ts` also requires identical HTML from a slimmed product.
- List card of DA lot 2, variant B (GOU-4304, GOU-4357): `components/product/ListProductCard.vue` (96 x 96 image box,
  `ImpactScoreNote` size `list` under the name, one offer line through `ProductPriceRows` `limit`, the new one first,
  in a right column from 560 px, "Voir la fiche" without offer: the `#empty` slot of `ProductPriceRows`, shown when it
  has no line with a usable price, so the card never repeats its offer logic; GOU-4392) in `ListProductGrid.vue`, which sends
  `list-product-click`. The only list card of the listing pages since GOU-4544 (flag `listProductCardEnabled`
  removed): `CategoryPage.vue` renders it on mobile and desktop (the desktop table, `CategoryProductTable`, stays), the
  search page (`pages/search/index.vue`, result groups and global results, GOU-4358; table kept) and its accessories
  group (`SearchResultGroup.vue`, `pageType: 'search'`, GOU-4544), and `GuideProductGrid.vue` (guides and blog
  articles, GOU-4359; `product-widget-click` is still sent). Each imports `ListProductGrid` statically and passes only
  the props it declares. Its styles are in `styles-core` since GOU-4362 (category, search and reading pages render it;
  in `styles-on-demand`, a sheet linked in the server HTML, they were a second blocking request on an article,
  `tests/ci/blocking-stylesheets.spec.ts`). `CategoryProductCardGrid` remains for `ProductAlternatives` and
  `NudgeToolStepRecommendations`. Two views since GOU-5963, `list` and `table`: a shared link with another view opens
  the list. The table is a `v-data-table-server`: front-api sorts and cuts the pages, the client table sorted the page
  again on the displayed texts.
- Card of a line (GOU-5763, `front-api/README.md`, "One entry per line"): where front-api sends `offers.line`, a list
  card shows its lowest price ("dès", without merchant), its number of offers and, from two colours, `ProductLineColors`.
  Each price and each swatch leads to the page that has it. `ProductPriceRows`, `formatBestPrice`, `formatOffersCount` and
  the hero alternative read the line before the offers of the page: a reader that skips it shows another price than the one
  the list sorts by. Without `offers.line`, nothing changes. `tests/ci/category-lines.spec.ts` checks both.
- Cards rendered many times per page are plain HTML, not Vuetify components (GOU-5558, render CPU of a
  sub-category -20 to -26 %): `ProductCard`, `ProductPriceRows` and `CompareToggleButton` write the markup and classes
  of `v-btn` and `v-icon` themselves (icons from `@mdi/js` paths) and copy in scoped styles what `v-card` and `v-chip`
  gave them. Their tooltips and menus are created on first use (`useDeferredOverlay`: hover, keyboard focus, click or
  arrow key), then Vuetify handles them against that element. A change to these cards keeps the same pixels: compare
  screenshots of a sub-category and of the alternatives of a product page, light and dark, before and after.
- `CategoryPagination` is plain `NuxtLink` HTML too (GOU-5588). `buildPaginationItems` links the first and last pages, two
  neighbours on each side, the multiples of 50 and the near multiples of 5: every page of a category is within 4 clicks
  of the first one, up to 300 pages (`_pagination-items.spec.ts` walks the links). `tests/ci/category-pagination.spec.ts`
  checks the server HTML, the single `aria-current` and the width at 390 px.
- "Top rated" inset of DA lot 3 (GOU-4526 variant B, GOU-4641): after the standfirst (first top-level paragraph) of
  articles and guides, the top of the Impact Score ranking of the page's category. `shared/utils/top-rated-inset.ts`
  gives the insertion point and the category: the `vertical` of the first `::guide-product-grid` of an article (not its `tags`), `GuideContext.verticalId` for a
  guide; no category, no inset. It reuses `GuideProductGrid` with `trackingPlacement="top-rated-inset"`, sent as
  `placement` with `product-widget-click` and `list-product-click` so its clicks are not mixed with the widgets of the
  body, and `ratedOnly` (stopgap while the Impact Score sort of front-api ranks products not rated in V2 among the
  first ones). The grid gives its `header` and `footer` slots the `total` of the search.
  `components/product/TopRatedInset.vue` (GOU-4642) renders it: `GuideProductGrid` with `tag="aside"` is the inset
  itself, named by its h2 (`aria-labelledby`), and with `hideWhenEmpty` renders no element at all without product.
  2 list cards B unchanged, the lead dated at render in `Europe/Paris` ("1er" on the first of the month,
  `formatTopRatedInsetDay`), the affiliate sentence (rule I1) and "Voir le classement complet". `BlogArticleBody` and
  `BuyingGuideRenderer` insert its node, rendered on the server and hydrated on scroll. A grid with
  `trackingPlacement` provides it to its offer lines (`useOfferPlacement`): `product-redirect` and `affiliate-click`
  carry `placement = top-rated-inset` instead of `price-row`.

## Edition injection

The host decides the edition ([ADR 0025](../docs/adr/0025-market-and-edition.md)). The host map is configuration
(`NUXT_PUBLIC_EDITION_HOSTS`), never code: see `docs/internationalisation.md`. No new hard-coded `nudger.fr` or `fr-FR`.

Every downstream call should be wrapped in a thin service that:

1. Injects the runtime configuration with `createBackendApiConfig()` so the
   `X-Shared-Token` header is always present.
2. Accepts the caller's `edition` (`resolveEdition(rawHost)`, a tag such as `fr-FR`)
   and sends it to the backend as is.
3. Lazily instantiates the generated API so the client only exists on the
   server (or in Vitest) and can be reused across calls.
4. Guards against accidental client-side usage to keep secrets such as
   `MACHINE_TOKEN` out of the browser bundle.

## Admin access helpers

- Admin-only UI such as the category filters rely on `hasAdminAccess` from
  `shared/utils/_roles.ts`.
- `hasAdminAccess` compares the authenticated user's roles with
  `config.public.editRoles` (defaults to `ROLE_SITEEDITOR,XWIKIADMINGROUP`).
- Update the `EDITOR_ROLES` environment variable if new roles must be allowed;
  avoid hardcoding role names anywhere else.
- `/metriks` (GOU-4575) reads its figures live from api through `server/api/metriks/live.get.ts`, which
  sends `runtimeConfig.metriksApiKey` raw in `Authorization` to `metriksApiUrl` (server only); the page
  fetches it client-side, computes the cards in `app/utils/_metriks-overview.ts` and keeps the period in
  `?periode=1j|7j|28j`. Sub-pages render inside `components/metriks/MetriksShell.vue` (header, period, tabs,
  loader and load error of `/live` through `components/metriks/MetriksSourceFrame.vue`). A sub-page that does
  not read `/live` passes neither `live` nor `status` and `:period-selector="false"` when its figures have their
  own window. The tabs are not `exact`: Vuetify then compares the query too, and a URL without `?periode=`
  selected no tab (GOU-4577). `/metriks/revenus` and `/metriks/trafic` (GOU-4576) read the same response through
  `app/utils/_metriks-revenue.ts` and `_metriks-traffic.ts`: the total of the network table comes from
  `buildOverviewCards`, so it equals the overview card; a network in error reads "Indisponible" and is left out
  of the total with a mention. The clicks total of "Par page d'origine" counts every page of `originClicks`, those
  without a sale included: the note under the table explains the gap with its rows (GOU-5046). The tables render
  through `components/metriks/MetriksTable.vue` (scrolls inside its card at 390 px); the other sub-pages reuse it.
- The other `/metriks` sub-pages (GOU-4577) read the Metriks schema 2.0 events through
  `server/utils/metriks-events.ts`: `/api/metriks/{seo,seo-templates,functional,system,psi}` from api
  (`metriksApiUrl`, `metriksApiKey`) and `/api/metriks/css` from front-api (`apiUrl`, `metriksFrontApiKey`),
  key raw in `Authorization`. A success stays one hour in the Nitro cache (`defineCachedFunction`, no SWR); a
  missing key (503) or an upstream failure, non-JSON body included (502), throws, so it is never cached, and the
  page writes "Indisponible" with the name of the source (`components/metriks/MetriksSourceFrame.vue`), never 0.
  Plurals of the Search Console page take their choice from `pluralChoice` (`app/utils/_plural-choice.ts`), since
  vue-i18n 11 applies the English rule to every locale ("0 jours"). The Google CSS page names a vertical from the
  `useCategories()` list the footer already loaded, without fetching it, the id as fallback (GOU-4828).
  A page frames the content it writes itself with `components/metriks/MetriksPanel.vue` instead of copying the card
  styles.
- Server-side admin routes (e.g. `/api/metriks/**`) must call
  `requireAdminAccess(event)` from `server/utils/auth.ts` instead of trusting
  an unverified JWT: it checks the cookie named by
  `config.public.tokenCookieName`, verifies its HS256 signature and
  `token_use=access` (a refresh token is refused, GOU-4893), and checks
  `hasAdminAccess` on the `roles` claim, throwing 401/403 without a body
  otherwise.
- Session renewal (GOU-4887): the session cookies are `httpOnly`, never read them with `useCookie` in the browser. The
  server renders the expiry of the access token in the auth store (`expiresAt`, `null` for an anonymous visitor, past
  when only the refresh token is left), and `app/plugins/auth-refresh.client.ts` calls `POST /auth/refresh` once it has
  passed. That route sets the new cookies and returns the auth state, never a token. A 4xx of front-api drops both
  cookies and signs the page out; an outage (5xx, network: 502) keeps the session and the next check, a minute later,
  tries again. front-api reads the cookie `refresh-token` whatever `REFRESH_COOKIE_NAME` is (`auth-session.ts`).
- Read-only service session of the beta (GOU-4879, `docs/operations/beta-service-login.md`): `POST /auth/service`
  sets an access token with `ROLE_ADMIN_READ` and `amr=service`, without refresh token. It is refused everywhere
  except on the routes that pass `requireAdminAccess(event, { allowReadOnlySession: true })` (`metriks-auth`), in `GET`
  and `HEAD` only, and only while `betaAccessEnabled` is on. A page opens to it with `hasAdminReadAccess`
  (`useMetriksAccess`), never by adding the role to `EDITOR_ROLES`.
- `requireAdminAccess` needs the HS256 signing secret shared with front-api
  (`front.security.jwt-secret`). It reads `config.jwtSecret` (baked in at
  build time from `FRONT_SECURITY_JWT_SECRET`) and falls back to
  `process.env.FRONT_SECURITY_JWT_SECRET` read at request time, since Nuxt
  only overrides `jwtSecret` at runtime via `NUXT_JWT_SECRET`. **The
  `frontend-ssr` deployment must set `FRONT_SECURITY_JWT_SECRET` in its
  runtime environment, with the same value as front-api's
  `front.security.jwt-secret`** - otherwise every admin request fails with a 500. Once the `FRONT_API_JWT_SECRET` GitHub Environment secret is set,
  `scripts/deploy/render-service-secrets.sh` renders it into both
  (`/etc/open4goods/frontend.env` line and front-api config tree, GOU-1041,
  GOU-1694).

## When Unsure

- Prefer incremental changes aligned with existing code style and project architecture.
- Ask for clarification before introducing new patterns or deviating from these guardrails.

## Price verdict (GOU-3000, GOU-3205)

- `getPriceVerdict` (`app/utils/_product-verdict.ts`) compares the shown price with the usual price of `calculateUsualPrice`: the median of the shown offer's merchant in `offers.newMerchantHistory` (each merchant's prices, best or not) when it has 3 records there, uncapped (GOU-3215); otherwise, in `offers.newHistory` (best price), the median of the shown offer's merchant when it has 3 records, capped by the median of all records. Same cases as the MCP server in `app/utils/_usual-price-cases.json`. Without those records, no verdict ("Données insuffisantes", the price card is hidden): the median of all records is mostly marketplace placeholders. This rule sits behind `runtimeConfig.public.usualPriceMerchantOnly`, off by default in code, on in beta and prod (`NUXT_PUBLIC_USUAL_PRICE_MERCHANT_ONLY=true` in `open4goods-config`; GOU-3224: 74.8 % of products have 3 records of the shown merchant). Off, the usual price falls back on the median of all records, then on front-api's average (#3914). Same rule as `ProductViewMapper.usualPrice` and `mcp.usual-price-merchant-only` on the MCP server (on by default): change both together.

## Values of other barcodes (GOU-5506)

`attributes.twinAttributes` holds the values read under another barcode of the same product (`twinGtin`). Only the table of
`ProductAttributesSection` shows them, with a mention. Never merge them into `indexedAttributes`: the structured data, the
hero and the comparison read it.

## Variants of a phone (GOU-5764)

`base.variants` (front-api, GOU-5764; absent where the variants of a category are off, or before front-api is deployed)
feeds the swatches at the top of a phone page (`ProductVariantSelector`) and the price grid of its price section
(`ProductVariantGrid`). Both draw the rule of `utils/_product-variants.ts` (nearest variant with an offer, cells, lowest
price) with `ProductVariantLink`: never write it again in a component. New and second-hand prices never mix:
`useVariantBucket` holds one state for the swatches, the grid and the tabs of the buy box, the state of the headline
offer until the reader chooses. The price section hydrates late: the composable keeps the server state until each
component is mounted. The label of a colour stays visible beside its dot: `shade` only tints it, and
stays out when two shades share one label. `otherPage` links another page of the colour and capacity read, cheaper or
alone in sale, whose place among the swatches and the cells is taken by the page read. The selector and the grid load on
demand (`defineAsyncComponent`): import neither directly, every product page would download them.

## Similar model (GOU-5754)

`base.nearModel` (front-api, GOU-5753) is the page of the same brand and base model that the batch left separate. It is
one more card of `ProductVigilanceSection`, counted by `ProductVigilanceTeaser`; `resolveNearModelNotice`
(`app/utils/_near-model.ts`) is the only reader, for them and for the condition of the section in `ProductPage.vue`.
`UNPROVEN` never shows a compared value. `MEASURE` with the key `COLOR` means that only the colour differs: the notice
then says "same model, another colour" (GOU-5890). A `kind` it does not know, or an incomplete difference, gives the general
sentence. The values come formatted for the edition: add the unit, never parse them. Names and merchant titles are
interpolated, never `v-html`.

## ImpactScore version 3 (GOU-5826)

`app/utils/_impact-score-v3.ts` holds every rule; the pages and components only choose the place of the text.

- **Two conditions.** The words follow the product's own `methodologyVersion` (`isImpactScoreV3`): between a deployment
  and the next batch, a product of version 2 stands in a category of version 3. The ecoscore page follows the category
  (`isCategoryV3`). Version 2 keeps its texts, `components.impactScore.v2` and `why`.
- **Scale.** `ScoreView.frozen` is set as soon as the category is in version 3: the scale then comes from
  `impactScoreConfig.criteria` (`ProductImpactSubscoreScale`), never from `scoring.normalization`. No `criteria` on the
  product, or another `scaleRevision`: nothing is described. Bounds give one sentence, `grades` a table.
- **Weight.** On a product, the weight of a criterion is `resolveFrozenShare` (`maxPoints / 20`), never the one of the
  category: a criterion that does not apply leaves its weight to the others. A score of version 2 in a category of
  version 3 shows neither weight nor missing criteria, since the matrix is no longer its own.
- **Words.** "Better than X %" is the only scale: no level word (`rankOnly` of `ImpactScoreNote`, colour kept). Without a
  position (no rated offer), nothing is said of the other products.
- **Possible score.** Rounded outwards (`resolvePossibleRange`), only when a criterion is unknown.
- **Panel of a TV** and any criterion read in a table of codes: `valueLabel` ("OLED"), never its number; no radar axis
  and no chart for it (`isCodedCriterion`).
- **Register of corrections** (`/impact-score/versions`): `shared/utils/impact-score-corrections.ts` and
  `impactScoreVersionsPage.corrections.entries`. Shown once `IMPACT_SCORE_VERSIONS` has its `v3` entry. Add a line when
  wrong data is corrected, without naming a merchant or a brand.

## Relay page (GOU-4791)

- Page `/relayer-nudger` (`app/pages/relay-nudger/index.vue`, route `relay-nudger` of `LOCALIZED_ROUTE_PATHS`, so in the
  main-pages sitemap), linked from the footer next to "Open data". Static text of Growth (`relayNudger.*`), five lines
  to copy in `components/domains/relay/RelayCopyBlock.vue` (Clipboard API; the lines stay selectable when the copy
  fails). No catalogue volume in the text: `/opendata` carries the figures; `index.spec.ts` fails on a hard-coded
  "millions".

## Visitor questions funnel (ADR 0023, GOU-2818)

- Pages `/questions` (hub and form) and `/questions/suivi/{token}` (tracking), "Poser ma question" button on category and product pages. All of it sits behind `runtimeConfig.public.questionsEnabled` (`NUXT_PUBLIC_QUESTIONS_ENABLED=true`, beta only; same switch as `front.questions.enabled` on front-api: both must be enabled together, otherwise the front shows pages the API refuses). When `questionsEnabled` is false, the questions sitemap lists no URL. Routes `server/api/questions/**` proxy the generated `QuestionsApi` and forward the client IP.
- The tracking token is a credential: the tracking page is `noindex`, `no-store`, `Referrer-Policy: no-referrer`, disallowed in `robots.txt`, and `plugins/plausible-question-token.client.ts` rewrites it to `:token` in Plausible events. Never put it in another URL, log or event property.
- Plausible events: `question-submit`, `question-grill-shown`, `question-grill-answered`, `question-published-view` (`useQuestionsAnalytics`).

## Brand pages (GOU-3433 lot 1, GOU-3475)

- Page `/marques/{slug}` (`app/pages/marques/[slug].vue`, French file path like `/questions/suivi/{token}`: a route of
  `LOCALIZED_ROUTE_PATHS` would enter the main-pages sitemap). SSR from `GET /api/brands/{slug}`, which proxies
  front-api `GET /brands/{slug}` (`useBrandsService`, `public, max-age=3600`).
- No feature flag since GOU-5058: the page answers 200 for a brand front-api serves, 404 for any other.
- Sitemap `brand-pages.xml` (GOU-4663, `server/plugins/sitemap-brands.ts`): one `/marques/<slug>` per slug of front-api
  `GET /brands/slugs` (`useBrandsService().getBrandSlugs()`), the same path as the canonical.
  front-api down: 503, never an empty `<urlset>`; the module's SWR cache keeps serving the last good sitemap after a failed refresh.
- Incoming links (GOU-4664): the ImpactScore page of a category (`/<category>/ecoscore`) has a section "Marques
  notées dans cette catégorie" (`CategoryBrandRanking`, anchor `category-impact-brands`, with its navigation entry
  after the "Part marque" one), fed by `GET /api/brands?verticalId=`, which proxies front-api
  `GET /brands?verticalId=` (`useBrandsService().getBrandRanking()`, 400 without `verticalId`,
  `public, max-age=3600`). The brands keep the api order (rank, then name; equal scores
  share the rank), each with its mean ImpactScore on 20; a brand links to its page
  (`resolveLocalizedRoutePath('marques-slug', locale, { slug })`) only with the slug the api gives, never one built from
  its name, and stays plain text without it. A failed or empty ranking, or no brand with a slug, hides the section. The ranking rule is in
  `docs/business/ranking-and-listing-disclosure.md`. The product page links its brand on a "Marque :" line under the h1
  (`ProductHero`), only with `identity.brandSlug`; without it, no line, the h1 names the brand. Build a link to a brand
  page with `resolveLocalizedRoutePath('marques-slug', locale, { slug })`: its path depends on the edition.
- Time limit of a front-api call a page can do without: `AbortSignal.timeout()` on the generated client, in the service
  (`BRAND_RANKING_TIMEOUT_MS`), not `timeout` on the page's `$fetch('/api/...')`: during SSR Nitro calls the route in
  process and ignores the signal. The route answers 503, so the HTML without the block is not cached; the page calls it
  with `retry: 0`, since ofetch sends a GET again after a 503.
- Indexability (GOU-4662, CTO rule): a page served (200) is a brand rated in at least one enabled vertical, hence
  indexable; front-api answers 404 for any other brand. No intermediate `noindex` state: the page sets no `robots`
  meta. The canonical is absolute, `useCanonicalUrl('/marques/<slug>')` with the slug **returned by front-api**
  (`data.slug`), never the URL one, so an upper-case or alternative slug points to the canonical page; `og:url`
  repeats it.
- Structured data: one `Brand` JSON-LD (`buildBrandJsonLd`, `app/utils/brand-jsonld.ts`) with `name` and `url` (the
  canonical) only, nothing that the page does not show. Never an `aggregateRating`: the ImpactScore is not a customer
  review. `brand-page.spec.ts` checks the absent `noindex`, the canonical and the JSON-LD fields.
- One block per vertical (`BrandVerticalCard`): manufacturer and group, score (`ImpactScore` badge) or "Données
  insuffisantes" under `minRatedProducts`, rank, vertical mean, rated products with a link to the category page whose
  brand facet holds every raw value of `brandValues` (canonical name as fallback; hash state of `buildCategoryHash`,
  GOU-3501), method sentence linking to `/impact-score`. `CategoryFilterTerms` checks an option when any selected term
  has its normalised label, and unchecking it clears them all.
- Lot 3 (GOU-4413): under each vertical block, past a rule, `BrandManufacturingSection` ("Fabrication") lists the
  sites of `manufacturing`: localised country name (`countryName`), city for a `group_factory` only, confidence label,
  then per source its link, licence (linked when `licenseUrl` is http(s)) and read date. A source without http(s) URL
  or licence, a site without ISO country, known confidence or such a source show nothing; with no site left, "Lieu de
  fabrication : inconnu" as is. No map, no distance, no visitor location, nothing on the product page.
- Lot 2 (GOU-3733), below the vertical blocks and apart from them, each with a sentence saying it changes neither the
  ImpactScore nor the brand score: `BrandCommitmentsSection` ("Engagements déclarés": per company, a neutral yes/no
  chip per known type, CDP grade from `detail`, source link and read date; an unknown type or a commitment without
  `url` shows nothing) and `BrandRecallsSection` ("Rappels de produits": date, product, RappelConso or Safety Gate,
  link to the official page, "N most recent out of `recallCount`" when truncated; no chip, icon or colour). Each block
  is absent when its list is empty. Dates are formatted in UTC so the server and the client render the same label.
- `BrandServiceBarometerSection` (GOU-4001), first of these blocks: "Baromètre SAV Fnac Darty" from `serviceBarometer`,
  by edition ("9ᵉ édition, 2026", publication date) then family, the three notes on 200 shown apart ("non publiée"
  when null, never 0), read date and one source link per family; no chip, icon or Nudger colour. Mention for a brand
  of `barometerPublisherBrand` (Proline). Family labels: `brands.barometer.families.<id>`, else the id with hyphens
  read as spaces; add the label of a new family id there. An entry without http(s) `url` or without any note shows
  nothing.
- `BrandNewsSection` (GOU-4475), last block, after the recalls: "Dans la presse" from `news` (front-api serves only
  articles reviewed by Goulven, under 12 months, 5 at most, most recent first; the order is kept). Per article: its
  original title as the link text (interpolated, never `v-html`; `target="_blank" rel="noopener nofollow"`), `domain`
  and `seenAt` as a short UTC date (`toBrandInstantDate`, full instant in `datetime`); no image, excerpt or summary.
  Under the list, a fixed mention says that they are neither controversies nor verified facts, collected via GDELT. A
  press article is never a controversy (those are the recalls): nothing in the score, commitments or recalls blocks.
  An article without title or http(s) URL shows nothing; the block is absent when `news` is empty or missing.
- Reserved first places (GOU-5744): the sentence shows only when front-api sends `reservedPlaces` (list sorted by
  descending ImpactScore, methodology page) or `placement` (product page). A coverage is displayed with
  `resolveCoveragePercent`, rounded down: 79.5 % never reads "80 %". On the category page, `CategoryReservedPlacesNote`
  sits between the list bar and the first product (GOU-5766); the "not rated" notice and the ranking criteria link
  stay in `CategoryResultsNote`, under the list and its pagination (GOU-4817). Both read the sort of the list on
  screen (`displayedSort`): until the browser picks its sort, `sortField` is null and the list is the server one,
  sorted with `CATEGORY_INITIAL_SORT`, so they are in the server HTML without a hydration mismatch. The
  `reservedPlaces` check of `tests/ci/page-matrix.spec.ts` holds it, on the stubbed televisions (rule on) and
  dishwashers (rule off). The mockup position of the first product (`category-refine-column.spec.ts`) is measured on
  the freezers, rule off; with the rule on, the first product comes 32 px at most under the sentence.
- Brand part of the ImpactScore (GOU-4409, study GOU-3874 § 7), rendered only from the fields front-api sends while a
  brand criterion is active for the vertical (`brandCriteria`, absent otherwise, so nothing shows). Methodology page
  `/{vertical}/ecoscore`: section "Part marque" (`CategoryImpactBrandPart`, anchor `category-impact-brand-part`, with
  its navigation entry): source and edition, reliability only, weight, 0-200 scale, exclusions, Fnac Darty bias, out
  of the coverage. Product page: card of `BRAND_RELIABILITY` (`ProductImpactSubscoreBrandSustainabilityCard`, fed
  by `ScoreView.brandCriterion` from `impactScore.brandCriteria`): value, family, edition, source, effective weight and
  "Donnée de marque, pas du produit", or "Pas de donnée de marque, poids reporté sur les critères du produit" without value; a score without
  brand criterion keeps the generic card. A brand criterion without value is never listed as missing product data.
  A brand criterion has no attribute config: its row in the details table, its card and its radar axis take their
  label from `components.impactScore.brandPart.criteria.<id>` (`resolveImpactCriterionLabel`, by criterion id), never
  its key; a new brand criterion adds its label in every locale. Without value, its row reads "Pas de donnée de
  marque" (`components.impactScore.brandPart.noValue`), not "Non renseigné" (GOU-4469). Its row and its card show
  the same score on 20, `brandCriterion.valueOn20` (14,6), never the `on20` the api rounds (15), through
  `resolveBrandCriterionScore`; the mean of the DIVERS group averages that value (GOU-4675).
  Brand page: one line per criterion under the method sentence of `BrandVerticalCard` (source, edition, weight, link
  to the "Part marque" section), apart from `BrandServiceBarometerSection`; the method sentence then no longer says
  that no brand criterion enters the score. A brand of `barometerPublisherBrand`, or without reliability note of the
  criterion's edition for a family covering the vertical in `serviceBarometer`, gets instead a line saying that its
  products have no brand part and that the weight goes to the product's criteria (`resolveBrandPartGap`, GOU-4469).
  Helpers in `app/utils/_impact-score-brand-part.ts`. That rule only approximates the api one
  (`BrandReliabilityResolver`) from `BrandDto`: the current line stays where the api gives no value for
  - a note only in a family without `routing` among several covering the vertical, which the api never routes a
    product to (the front does not see `routing`; latent, e.g. oven `cuisiniere-*`, `gaziniere`, none in the flag);
  - conflicting notes of the brand for the same family;
  - a brand excluded only by the api property `impactscore.brand-reliability-excluded-brands`;
  - a TV of the LED or OLED family the brand is not rated in.
- Never on this page: factory, distance, visitor geolocation (decisions of 02/12).

## Plausible return-visit marker (GOU-3241)

- `plugins/plausible-return-visit.client.ts` adds `retour_28j` (`oui` when the last visit is 1 to 28 days old, `non` otherwise) to the first pageview of the day, by completing the body of the automatic pageview (`@nuxtjs/plausible` 3.0.2 does not pass `customProperties`; a manual `trackPageview` would double it). Logic and tests: `utils/return-visit.ts`.
- localStorage keeps only `nudger_derniere_visite` = `AAAA-MM-JJ` (local date), written only when a pageview is really sent. When `plausible-guard.client.ts` disables Plausible, the key is neither read nor written. Storage errors give no property, never an exception.
- Off on `de-AT` (GOU-5304): the plugin stops before it touches `fetch`, so neither the key nor `retour_28j` exists there.
- The privacy policy (XWiki page `webpages:default:data-privacy:WebHome`) describes this marker: update it if the key or the window changes.

## Content review script (GOU-3085)

Manual tool (QA, post-deploy check), not wired in CI. Captures desktop (1440 px) and mobile (iPhone 13) screenshots of
absolute URLs (beta or prod) and checks: HTTP status, error page after hydration, mobile overflow, empty MDC widget,
`pageerror` / `console.error` / hydration warnings, title and `h1`. Exit code 1 if a check fails.

```bash
pnpm exec playwright install chromium   # once; cache in ~/.cache/ms-playwright
pnpm content:review <url...> [--out <dir>] [--no-screenshots]   # default --out content-review-output
```

Output: `<slug>-desktop.png`, `<slug>-mobile.png`, `<slug>-mobile-table-N.png`, `<slug>-mobile-widget-<name>-N.png`,
`report.json`, `report.md` (`content-review-output/` is git-ignored). Logic of the checks:
`scripts/content-review/checks.ts`, navigation: `scripts/content-review/navigation.ts` (both unit-tested).

- Navigation: `goto` until `load` (60 s), then `networkidle` for 15 s at most, then 1.5 s for hydration. If
  `networkidle` is not reached (analytics, long polling), the checks still run and the report adds an informative
  `note:` line per context (desktop, mobile); it does not fail the URL.

- Node 22.18 or later: `node cli.ts` relies on default type stripping (`engines` still accepts `>=20`).
- Beta: export `BETA_ACCESS_TOKEN` (sent as the `X-Nudger-Beta-Access` header), the same secret as the smoke scripts;
  the beta no longer accepts Basic auth (GOU-3905). It goes only to `https://beta.nudger.fr`
  (`scripts/content-review/beta-access.ts`) and is never printed in logs or reports.
- Beta admin pages (`/metriks`): export `NUDGER_BETA_SERVICE_TOKEN` too. `prepareBetaContext`
  (`scripts/content-review/beta-session.ts`, reusable by a Playwright script) then opens the read-only service session
  before the navigation, on the beta origin only (GOU-4879).
- Mobile overflow compares `scrollWidth` to the profile width (390 px), not `innerWidth`, which grows with the content
  on a mobile profile. The cited element is the rightmost one within `scrollWidth` (clipped carousels are ignored).
