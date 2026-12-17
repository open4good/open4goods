<template>
  <div class="the-hero-menu">
    <!-- Desktop menu: in the server HTML, hydrated only on a desktop viewport -->
    <DesktopMenuOnMediaQuery />

    <!-- Mobile menu command -->
    <div class="d-flex justify-end d-md-none">
      <v-btn
        icon
        :aria-label="t('siteIdentity.menu.openLabel')"
        @click="$emit('toggle-drawer')"
      >
        <v-icon :icon="mdiMenu" />
      </v-btn>
    </div>
  </div>
</template>

<script setup lang="ts">
import { mdiMenu } from '@mdi/js'
import { hydrateOnMediaQuery } from 'vue'
import { useI18n } from 'vue-i18n'
import { useDisplay } from 'vuetify'
import {
  defineLazyHydratedComponent,
  hydrateOnFirst,
  hydrateWhen,
  useLeftRenderedTheme,
} from '~/utils/_lazy-hydrated-component'

const { t } = useI18n()
const { thresholds } = useDisplay()
const leftRenderedTheme = useLeftRenderedTheme()

defineEmits<{
  'toggle-drawer': []
}>()

// The desktop menu is hidden under the `md` threshold (`d-none d-md-block`): hydrating it there cost the
// mobile its mega menus, search and category navigation script with the page (GOU-4339). It hydrates
// once the viewport reaches that threshold, or when the page leaves the theme of the server HTML: Vue
// patches classes only once hydrated, the hidden menu kept `v-theme--nudger-v1` in dark.
const DesktopMenuOnMediaQuery = defineLazyHydratedComponent(
  () => import('./TheHeroMenuDesktop.vue'),
  hydrateOnFirst(
    hydrateOnMediaQuery(`(min-width: ${thresholds.value.md}px)`),
    hydrateWhen(leftRenderedTheme)
  )
)
</script>
