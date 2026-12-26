import { reuseNumberFormats } from '~/utils/_cached-number-format'

/** Number formats kept from one server render to the next (GOU-5162). The browser has one i18n instance: no need. */
export default defineNuxtPlugin({
  name: 'number-formats',
  dependsOn: ['i18n:plugin'],
  setup(nuxtApp) {
    reuseNumberFormats(nuxtApp.$i18n)
  },
})
