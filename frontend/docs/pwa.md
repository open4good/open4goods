# Progressive Web App reference

This document explains how the Nudger Nuxt frontend is configured as a PWA and what to touch when shipping new capabilities.

## Manifest & metadata

- The manifest lives at `app/public/site.webmanifest`. It contains the product name, categories, shortcuts, screenshots and the link to all generated icons.
- Nuxt exposes it through `app.head.link` inside `nuxt.config.ts`. Update the `link` + `meta` entries whenever a new icon or theme color ships.
- The same manifest is injected into `@vite-pwa/nuxt` (see `nuxt.config.ts > pwa.manifest`). Keep both in sync by editing the JSON file only, then re-running `pnpm lint` to ensure type safety.

## Icon & screenshot pipeline

Icons and screenshots live under `app/public/pwa-assets`. Regenerate the set via Pillow whenever branding evolves:

```bash
pnpm exec python3 scripts/generate_pwa_assets.py
```

> The script writes transparent + maskable icons and the two store screenshots referenced by the manifest.

After regenerating assets run `pnpm lint` so the manifest import stays type-checked.

## Service worker & caching

`@vite-pwa/nuxt` is registered in `nuxt.config.ts` with:

- `registerType: 'autoUpdate'`: the new service worker activates in the background, without a prompt.
- No reload on activation: `usePwaPrompt.ts` passes a no-op `onNeedReload`, because navigations are `NetworkOnly`: the page on screen comes from the server, not from the old worker's cache. The module's own plugin is off (`client.registerPlugin: false`), as it registers the worker a second time and reloads the page. `$pwa` is therefore not available, and `workbox.skipWaiting` and `workbox.clientsClaim` are set by hand: the module only sets them when its plugin is on.
- A tab left open on the previous release keeps working: the deployment keeps the `/_nuxt/` chunks of earlier builds: 14 days on beta, no limit in production (`docs/operations/frontend-asset-hardening.md`).
- Workbox runtime caches for API calls (`NetworkFirst`) and media (`StaleWhileRevalidate`).
- A `NetworkOnly` navigation runtime rule that serves `server/routes/offline.get.ts` only when a page navigation actually fails.
- That offline page is prerendered, then precached in one version for every visitor: static French, without script, as `fr-FR` is the only edition online. Its precache revision is the MD5 of the built file, computed by Workbox (`globPatterns`): a change of text or style reaches the installed workers at their next update, without any constant to bump.
- No visited page is kept: without network, a document navigation or a reload only shows the offline page. No text (offline page, `pwa.*` keys) may promise a content or a price offline.
- Workbox's app-shell `navigateFallback` is disabled so the runtime navigation rule is not shadowed.

When touching caching rules adjust the `runtimeCaching` array near the top of `nuxt.config.ts`.

## Install & offline UX

- The composable `app/composables/usePwaPrompt.ts` wraps the `beforeinstallprompt` event and service-worker registration state.
- UI entry points live in `app/components/pwa` and are mounted from the default layout + error layout so all routes share the same UX.
- All strings belong to `i18n/locales/*` under the `pwa.*` namespace.

### Offline indicator & responsive hints

- `app/components/pwa/PwaOfflineNotice.vue` renders a floating indicator instead of a blocking banner.
  - Desktop viewports show a permanent tooltip anchored to a warning icon in the top-right corner.
  - Mobile / PWA shells receive an inline pill with retry/close icons sized for touch.
- `app/composables/pwa/usePwaOfflineNoticeBridge.ts` still manages the shared dismissal state; the indicator simply consumes it together with `useDisplay()` from `nuxt-device` to react to viewport changes.

### Barcode scanner pipeline

- `app/components/pwa/PwaBarcodeScanner.vue` owns the capture logic.
  - When supported, it uses the native [`BarcodeDetector`](https://developer.mozilla.org/docs/Web/API/BarcodeDetector) API tied to `useDevice()` to prioritise the rear camera in mobile shells.
  - If the detector or camera APIs are unavailable, it lazily loads the `vue-barcode-reader` stream component as a fallback and keeps emitting `decode` events with the normalised GTIN/EAN value.
- `app/components/search/SearchSuggestField.vue` embeds the component inside the search dialog and forwards detections directly to the `/[gtin]` route.
- This keeps the scanner self-contained and ready for reuse (e.g. in future contribution flows).

### Notifications readiness

- `app/plugins/pwa-capabilities.client.ts` captures whether the browser supports the Notifications + Service Worker combo and stores the registration once it is ready.
- The state is SSR-safe and remains accessible from any component or store without leaking browser globals.

### Runtime caching reference

In addition to the default image/API caches, `nuxt.config.ts` now pre-defines the following Workbox strategies:

1. `nudger-font-styles` - `StaleWhileRevalidate` for Google Fonts stylesheets.
2. `nudger-font-files` - `CacheFirst` for Google Fonts binaries with a one-year TTL.
3. `nudger-static-cdn` - `StaleWhileRevalidate` for JS/CSS fetched from `cdn.jsdelivr.net` or `unpkg.com`.

These extra caches keep typography and remote UI widgets available offline and reduce layout shifts when the network is flaky.

## Validation checklist

Before merging PWA-related work run the standard frontend checks:

```bash
pnpm lint
pnpm test
pnpm build
```

Additionally, confirm the PWA plugin output using Lighthouse (Chrome DevTools) or `pnpm build && pnpm preview` followed by a manual install test on desktop + Android.
