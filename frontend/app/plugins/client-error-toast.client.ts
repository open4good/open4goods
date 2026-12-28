/**
 * A page the server rendered in 200 must never be swapped for error.vue when its hydration fails: the visitor would
 * lose the page, and a crawler that executes JavaScript would see the error page and its noindex. Whatever the error,
 * 404 included, the server HTML stays and a toast tells the visitor.
 *
 * Clearing the error is not enough (GOU-5437): Vue renders the component whose setup failed as an empty node, for
 * crawlers too, which Nuxt never shows the error page to. The hook runs before that render, so it puts a static copy
 * of the server HTML in place of the root. The app goes on in the detached root: links of the copy load their page
 * from the server.
 *
 * Pages the server itself failed to render, and errors born once the page is hydrated (in-app navigation to an unknown
 * page), keep the error page.
 */
export default defineNuxtPlugin(() => {
  // The plugin argument is typed without the injections (`$i18n`).
  const nuxtApp = useNuxtApp()
  const toastMessage = useState<string | null>('client-error-toast', () => null)
  const isServerPageValid =
    nuxtApp.payload.serverRendered && !nuxtApp.payload.error
  let isServerPageKept = false

  nuxtApp.hook('app:error', error => {
    if (isServerPageKept || !isServerPageValid || !nuxtApp.isHydrating) {
      return
    }

    isServerPageKept = true
    console.error('Hydration failed, server page kept', error)

    const root = document.getElementById('__nuxt')
    root?.replaceWith(root.cloneNode(true))
    toastMessage.value = nuxtApp.$i18n.t('common.errors.clientToast')

    // showError() has already set the error, Vue's error handler sets it after this hook: clear it both times, before
    // error.vue renders.
    watch(
      () => nuxtApp.payload.error,
      payloadError => {
        if (payloadError) {
          nuxtApp.payload.error = undefined
        }
      },
      { flush: 'sync', immediate: true }
    )
  })
})
