<template>
  <v-app>
    <PageLoadingOverlay />
    <The-main-menu-container @toggle-drawer="toggleDrawer" />

    <!-- Mobile menu: rendered in SSR so its links are in the HTML Googlebot mobile indexes -->
    <v-navigation-drawer
      v-if="isMobileNavigation"
      v-model="drawer"
      location="start"
      :temporary="isMobileNavigation"
      :scrim="isMobileNavigation"
      :width="drawerWidth"
      floating
      class="mobile-menu-drawer"
      :style="drawerInlineStyles"
    >
      <MobileMenuOnOpen @close="drawer = false" />
    </v-navigation-drawer>

    <v-main class="app-main-adjust">
      <slot />
    </v-main>

    <TheMainFooter>
      <template #footer>
        <TheMainFooterContent />
      </template>
    </TheMainFooter>

    <div class="panels-stack">
      <CategoryComparePanel v-if="showComparePanel" />
    </div>

    <PwaOfflineNotice />
    <PwaInstallPrompt />
  </v-app>
</template>

<script setup lang="ts">
import { useTheme } from 'vuetify'
import { defineLazyHydratedComponent } from '~/utils/_lazy-hydrated-component'
import {
  RENDERED_THEME_STATE_KEY,
  type VuetifyThemeName,
} from '~~/shared/constants/theme'

const drawer = useState('mobileDrawer', () => false)
const theme = useTheme()
const renderedTheme = useState<VuetifyThemeName | undefined>(
  RENDERED_THEME_STATE_KEY
)

// Closed on load: the menu stays in the server HTML but hydrates at the first opening of the drawer.
// Hydrating it with the page cost about 430 ms of CPU on a mobile (GOU-4321). It also hydrates when the
// page leaves the theme of the server HTML (dark system without cookie, toggle): Vue patches classes
// only once hydrated, the closed menu kept `v-theme--nudger-v1` in dark.
const mustHydrateMobileMenu = () =>
  drawer.value || theme.global.name.value !== renderedTheme.value
const MobileMenuOnOpen = defineLazyHydratedComponent(
  () => import('~/components/shared/menus/The-mobile-menu.vue'),
  hydrate => {
    if (mustHydrateMobileMenu()) {
      hydrate()
      return
    }
    const stop = watch(mustHydrateMobileMenu, mustHydrate => {
      if (mustHydrate) {
        stop()
        hydrate()
      }
    })
    return stop
  }
)
const route = useRoute()
const device = useDevice()
const display = useDisplay()

const showComparePanel = computed(() => {
  const routeName = route.name?.toString() ?? ''
  return !routeName.startsWith('compare')
})

const toggleDrawer = () => {
  drawer.value = !drawer.value
}

const isMobileNavigation = computed(
  () => device.isMobileOrTablet || display.mdAndDown.value
)
const drawerWidth = computed(() => (isMobileNavigation.value ? 320 : 360))
const drawerInlineStyles = computed(() => ({
  paddingBottom: isMobileNavigation.value
    ? 'calc(env(safe-area-inset-bottom) + 24px)'
    : '24px',
}))

watch(
  () => isMobileNavigation.value,
  isMobileView => {
    if (!isMobileView) {
      drawer.value = false
    }
  },
  { immediate: true }
)
</script>

<style scoped lang="sass">
.panels-stack
  position: fixed
  inset-inline-end: 1.5rem
  inset-block-end: 1.5rem
  display: flex
  flex-direction: column
  align-items: flex-end
  gap: 1rem
  z-index: 900
  pointer-events: none
  width: min(400px, calc(100% - 3rem))

  @media (max-width: 600px)
    inset-inline: 1rem
    inset-block-end: 1rem
    width: calc(100% - 2rem)

.app-main-adjust
  padding-top: 64px !important

  @media (max-width: 959px)
    padding-top: 56px !important

.mobile-menu-drawer
  padding-top: calc(env(safe-area-inset-top) + 8px)
</style>
