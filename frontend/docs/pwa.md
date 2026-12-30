# Progressive Web App reference

This document explains how the Nudger Nuxt frontend is configured as a PWA and what to touch when shipping new capabilities.

## Manifest & metadata

- Each edition has its static manifest: `app/public/site.webmanifest` for `fr-FR`, `app/public/site.<edition>.webmanifest` for the others (`getEditionManifestPath`). It contains the product name, categories, shortcuts, screenshots and the link to all generated icons.
- `app/app.vue` links the manifest of the edition of the host. Update the `link` + `meta` entries of `app.head` in `nuxt.config.ts` whenever a new icon or theme color ships.
- A shortcut leads to a page of the edition (`/suche` for `de-AT`). `/search`, in the French manifest, redirects to the search page of the edition of the host (`server/routes/search.ts`).
- `pwa.manifest` is `false` in `nuxt.config.ts`: the file is served as is. Given to `@vite-pwa/nuxt`, the manifest would also enter the precache.

## Icon & screenshot pipeline

Icons and screenshots live under `app/public/pwa-assets`. Regenerate the set via Pillow whenever branding evolves:

```bash
pnpm exec python3 scripts/generate_pwa_assets.py
```

> The script writes transparent + maskable icons and the two store screenshots referenced by the manifest.

## Service worker & caching

The service worker does one thing: show the offline page when a navigation has no network. It keeps nothing else (Goulven's decision of 2026-12-24, GOU-5141): the precache of the whole application weighed 380 files and 2.6 MB on the first visit, for a page of 1.3 MB, and the HTTP cache of the browser already holds `/_nuxt/` and the images.

`@vite-pwa/nuxt` is registered in `nuxt.config.ts` with:

- `registerType: 'autoUpdate'`: the new service worker activates in the background, without a prompt.
- No reload on activation: `usePwaPrompt.ts` passes a no-op `onNeedReload`, because navigations are `NetworkOnly`: the page on screen comes from the server, not from the old worker's cache. The module's own plugin is off (`client.registerPlugin: false`), as it registers the worker a second time and reloads the page. `$pwa` is therefore not available, and `workbox.skipWaiting` and `workbox.clientsClaim` are set by hand: the module only sets them when its plugin is on.
- A tab left open on the previous release keeps working: the deployment keeps the `/_nuxt/` chunks of earlier builds: 14 days on beta, no limit in production (`docs/operations/frontend-asset-hardening.md`).
- Registration after the `load` event (`immediate: false` in `usePwaPrompt.ts`).
- A precache of one entry, `/offline`. `workbox.manifestTransforms` drops every file of the build, with what the module adds on its own (`_nuxt/builds/*.json`, the payloads); `workbox.additionalManifestEntries` adds the page.
- No runtime cache. `app/public/sw-retired-caches.js`, imported by the worker (`workbox.importScripts`), deletes at activation the five caches of the earlier workers: `nudger-images`, `nudger-api`, `nudger-font-styles`, `nudger-font-files` and `nudger-static-cdn`. Workbox removes the old precache entries itself; `cleanupOutdatedCaches` only handles the precaches of older Workbox versions. A runtime cache removed later goes on that list; one that comes back leaves it.
- A `NetworkOnly` navigation runtime rule that serves `server/routes/offline.get.ts` only when a page navigation actually fails.
- The server renders that offline page in the language of the edition of the host (`shared/utils/offline-page.ts`), without script; it is the same for every visitor of an edition. Its precache revision is the MD5 of the pages of every edition, computed in `nuxt.config.ts`: a change of text or style reaches the installed workers at their next update, without any constant to bump.
- No visited page is kept: without network, a document navigation or a reload only shows the offline page. No text (offline page, `pwa.*` keys) may promise a content or a price offline.
- Workbox's app-shell `navigateFallback` is disabled so the runtime navigation rule is not shadowed.

When touching caching rules adjust the `runtimeCaching` array near the top of `nuxt.config.ts`. `tests/ci/client-tools.spec.ts` checks the first visit, the update of an earlier worker and the navigation without network on the production build.

## Install & offline UX

- The composable `app/composables/usePwaPrompt.ts` wraps the `beforeinstallprompt` event and service-worker registration state.
- Nothing shows when the service worker is ready: the message covered the products and became the LCP (GOU-5474).
- UI entry points live in `app/components/pwa` and are mounted from the default layout + error layout so all routes share the same UX.
- All strings belong to `i18n/locales/*` under the `pwa.*` namespace.

### Offline indicator & responsive hints

- `app/components/pwa/PwaOfflineNotice.vue` renders a floating indicator instead of a blocking banner.
  - Desktop viewports show a permanent tooltip anchored to a warning icon in the top-right corner.
  - Mobile / PWA shells receive an inline pill with retry/close icons sized for touch.
- `app/composables/pwa/usePwaOfflineNoticeBridge.ts` still manages the shared dismissal state; the indicator simply consumes it together with `useDisplay()` from `nuxt-device` to react to viewport changes.

### Barcode scanner pipeline

- `app/components/pwa/PwaBarcodeScanner.vue` owns the capture logic.
  - It opens the camera once (rear camera when there is one) and reads a frame every 100 ms until it finds a code.
  - The reader is the native [`BarcodeDetector`](https://developer.mozilla.org/docs/Web/API/BarcodeDetector) when it supports EAN-13; otherwise the 1D reader of `@zxing/library`, loaded on demand. Both emit the same `decode` event.
  - Without a camera, or when access is refused, it shows the error message.
- `app/components/search/SearchSuggestField.vue` embeds the component inside the search dialog and forwards detections directly to the `/[gtin]` route.
- This keeps the scanner self-contained and ready for reuse (e.g. in future contribution flows).

### Notifications readiness

- `app/plugins/pwa-capabilities.client.ts` captures whether the browser supports the Notifications + Service Worker combo and stores the registration once it is ready.
- The state is SSR-safe and remains accessible from any component or store without leaking browser globals.

## Validation checklist

Before merging PWA-related work run the standard frontend checks:

```bash
pnpm lint
pnpm test
pnpm build
```

Additionally, confirm the PWA plugin output using Lighthouse (Chrome DevTools) or `pnpm build && pnpm preview` followed by a manual install test on desktop + Android.
