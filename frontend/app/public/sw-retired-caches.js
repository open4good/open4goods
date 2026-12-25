// Imported by the service worker (`workbox.importScripts`, nuxt.config.ts). Until GOU-5141 the worker kept images, API
// answers, fonts and CDN files in these caches: they are removed from the browsers that still hold them. Workbox only
// cleans its own precache.
const RETIRED_CACHES = [
  'nudger-images',
  'nudger-api',
  'nudger-font-styles',
  'nudger-font-files',
  'nudger-static-cdn',
]

self.addEventListener('activate', event => {
  event.waitUntil(Promise.all(RETIRED_CACHES.map(name => caches.delete(name))))
})
