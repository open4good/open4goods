import type { Plugin } from 'vue'
import Hotjar from 'vue-hotjar'

import { defineNuxtPlugin, useCookie, useRuntimeConfig } from '#imports'
import {
  HOTJAR_RECORDING_COOKIE_NAME,
  isHotjarRecordingCookieEnabled,
} from '~~/shared/utils/hotjar-recording'
import { isQuestionTrackingUrl } from '~~/shared/utils/question-tracking-url'
import { isDoNotTrackEnabled } from '~/utils/do-not-track'

type HotjarPublicConfig = {
  enabled: boolean
  mode?: 'always' | 'never' | 'query'
  siteId: number
  snippetVersion: number
}

const isValidSiteId = (siteId: number): boolean =>
  Number.isFinite(siteId) && siteId > 0

export default defineNuxtPlugin({
  name: 'hotjar-recording',
  setup(nuxtApp) {
    if (isDoNotTrackEnabled()) {
      return
    }

    // The tracking token of a question is a credential (GOU-2996). Hotjar reads
    // `location.href` and follows client-side URL changes, with no way to
    // rewrite them, so it never runs on the tracking page.
    if (isQuestionTrackingUrl(window.location.pathname)) {
      return
    }

    const runtimeConfig = useRuntimeConfig()
    const hotjarConfig = runtimeConfig.public.hotjar as
      HotjarPublicConfig | undefined

    if (!hotjarConfig) {
      return
    }

    if (hotjarConfig.mode === 'never') {
      return
    }

    if (!isValidSiteId(hotjarConfig.siteId)) {
      return
    }

    if (hotjarConfig.mode !== 'always') {
      const hotjarCookie = useCookie(HOTJAR_RECORDING_COOKIE_NAME)

      if (!isHotjarRecordingCookieEnabled(hotjarCookie.value)) {
        return
      }
    }

    nuxtApp.vueApp.use(Hotjar as Plugin, {
      id: String(hotjarConfig.siteId),
      isProduction: hotjarConfig.mode !== 'never',
      snippetVersion: hotjarConfig.snippetVersion,
    })

    // Once Hotjar runs, reaching the tracking page is a full page load: the new
    // document skips Hotjar, and the history never holds the token while it runs.
    nuxtApp.$router.beforeEach(to => {
      if (!isQuestionTrackingUrl(to.path)) {
        return
      }
      window.location.assign(to.fullPath)
      return false
    })
  },
})
