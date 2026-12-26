import { defineNuxtPlugin, useRuntimeConfig } from '#imports'
import { detectAutomatedBrowser } from '~/utils/automated-browser'
import { isDoNotTrackEnabled } from '~/utils/do-not-track'
import { isLocalReferrer } from '~/utils/local-referrer'
import {
  getEditionFromHostname,
  getEditionLanguage,
} from '~~/shared/utils/editions'

export default defineNuxtPlugin({
  name: 'plausible-privacy-guard',
  order: -20,
  setup() {
    const runtimeConfig = useRuntimeConfig()

    if (import.meta.server) {
      return
    }

    const plausibleConfig = runtimeConfig.public.plausible || {}

    plausibleConfig.ignoredHostnames = Array.from(
      new Set([
        ...(plausibleConfig.ignoredHostnames ?? []),
        'localhost',
        '127.0.0.1',
      ])
    )

    if (
      isDoNotTrackEnabled() ||
      window.location.pathname.startsWith('/contrib/') ||
      isLocalReferrer(document.referrer) ||
      detectAutomatedBrowser(
        getEditionLanguage(
          getEditionFromHostname(window.location.hostname).edition
        )
      )
    ) {
      plausibleConfig.enabled = false
    }

    runtimeConfig.public.plausible = plausibleConfig
  },
})
