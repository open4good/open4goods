<script setup lang="ts">
import type { DeepReadonly } from 'vue'
import { computed, nextTick, onMounted, ref, toRefs, watch } from 'vue'
import { useTheme } from 'vuetify'
import NudgeToolWizard from '~/components/nudge-tool/NudgeToolWizard.vue'
import CategoryBadgesRow from '~/components/shared/navigation/CategoryBadgesRow.vue'
import SearchSuggestField from '~/components/search/SearchSuggestField.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import type { VerticalConfigDto } from '~~/shared/api-client'
import HomeHeroHighlights from '~/components/home/sections/HomeHeroHighlights.vue'

import {
  useHeroBackgroundAsset,
  useThemedAsset,
} from '~~/app/composables/useThemedAsset'

const isHeroImageLoaded = ref(false)
const hasMounted = ref(false)
const heroReadyFallbackDelayMs = 900

const props = defineProps<{
  searchQuery: string
  minSuggestionQueryLength: number
  verticals?: readonly DeepReadonly<VerticalConfigDto>[]
  heroImageLight?: string
  heroImageDark?: string
  partnersCount?: number
  openDataMillions?: number
  productsCount?: number
  categoriesCount?: number
  impactScoreProductsCount?: number
  impactScoreCategoriesCount?: number
  productsWithoutVerticalCount?: number
  reviewedProductsCount?: number
  aiSummaryRemainingCredits?: number
  heroBackgroundI18nKey?: string
  shouldReduceMotion?: boolean
}>()

const emit = defineEmits<{
  'update:searchQuery': [value: string]
  submit: []
  'select-category': [payload: CategorySuggestionItem]
  'select-product': [payload: ProductSuggestionItem]
}>()

const theme = useTheme()
const heroBackgroundAsset = useHeroBackgroundAsset()
const { te, tm } = useI18n()
// DA v1 (designV1Enabled, choice 1 A): the hero sits on the gradient of the category banner, without photo,
// veil or image skeleton (docs/design/bandeau-en-tete.md); the photo is then never requested (GOU-4093).
const isDesignV1 = useRuntimeConfig().public.designV1Enabled === true

const resolveString = (key: string): string => {
  if (!key) {
    return ''
  }

  if (!te(key)) {
    return ''
  }

  const raw = tm(key)

  if (typeof raw === 'string') {
    return raw
  }

  if (typeof raw === 'number') {
    return String(raw)
  }

  return ''
}

const resolveList = (key: string): string[] => {
  if (!key) {
    return []
  }

  const raw = tm(key)

  if (Array.isArray(raw)) {
    return raw.filter(item => typeof item === 'string') as string[]
  }

  return []
}

const resolveHeroKey = (path: string) =>
  path.startsWith('home.') ? path : `home.${path}`

const resolveSearchPlaceholder = () => {
  const placeholders = resolveList('home.hero.search.placeholders')
  if (placeholders.length) {
    return placeholders
  }

  const placeholder = resolveString('home.hero.search.placeholder')
  return placeholder ? [placeholder] : []
}

const searchQueryValue = computed(() => props.searchQuery)

const { minSuggestionQueryLength } = toRefs(props)
const shouldReduceMotion = computed(() => Boolean(props.shouldReduceMotion))
const wizardVerticals = computed(() => props.verticals ?? [])
const heroRevealReady = ref(false)
const heroRevealVisible = ref(false)
const heroRevealClasses = computed(() => ({
  'is-ready': heroRevealReady.value,
  'is-visible': heroRevealVisible.value,
}))

const updateSearchQuery = (value: string) => {
  emit('update:searchQuery', value)
}

const showHeroSkeleton = computed(() => !isHeroImageLoaded.value)
const heroBackgroundI18nKey = computed(
  () => props.heroBackgroundI18nKey?.trim() || 'hero.background'
)
const heroBackgroundI18nValue = computed(() =>
  resolveString(resolveHeroKey(heroBackgroundI18nKey.value))
)

const resolveHeroBackgroundSource = (value?: string): string | undefined => {
  if (!value) {
    return undefined
  }

  const trimmed = value.trim()
  if (!trimmed) {
    return undefined
  }

  if (trimmed.startsWith('/') || trimmed.startsWith('http')) {
    return trimmed
  }

  return undefined
}

const heroBackgroundOverridePath = computed(() => {
  const value = heroBackgroundI18nValue.value?.trim()

  if (!value || value.startsWith('/') || value.startsWith('http')) {
    return undefined
  }

  return value
})
const heroBackgroundOverrideAsset = useThemedAsset(heroBackgroundOverridePath)
const heroBackgroundOverride = computed(
  () =>
    resolveHeroBackgroundSource(heroBackgroundI18nValue.value) ??
    heroBackgroundOverrideAsset.value
)
const heroBackgroundSrc = computed(() => {
  const themedAsset = heroBackgroundOverride.value?.trim()

  if (themedAsset) {
    return themedAsset
  }

  const fallbackAsset = heroBackgroundAsset.value?.trim()
  if (fallbackAsset) {
    return fallbackAsset
  }

  /* Hydration mismatch fix: Always use light theme default during SSR and initial render. */
  /* Only switch to theme-aware value after hydration completes to avoid mismatch. */
  const lightImage = props.heroImageLight?.trim()
  const darkImage = props.heroImageDark?.trim()

  if (!hasMounted.value) {
    return lightImage ?? ''
  }

  const isDarkMode = Boolean(theme.global.current.value.dark)
  return isDarkMode ? (darkImage ?? '') : (lightImage ?? '')
})

const animatedSubtitle = computed(() =>
  resolveString('home.hero.animatedSubtitle')
)

const handleHeroImageLoad = () => {
  isHeroImageLoaded.value = true
}

onMounted(async () => {
  // Mark as mounted to enable theme-aware rendering without hydration mismatch
  hasMounted.value = true

  // Ensure the DOM is fully mounted and initial state (opacity: 0) is rendered
  await nextTick()

  window.setTimeout(() => {
    if (!isHeroImageLoaded.value) {
      isHeroImageLoaded.value = true
    }
  }, heroReadyFallbackDelayMs)

  if (shouldReduceMotion.value) {
    heroRevealReady.value = true
    heroRevealVisible.value = true
    return
  }

  // Set ready state (transition enabled, but still hidden)
  heroRevealReady.value = true

  // Wait for the next frame to ensure the browser registers the 'ready' state
  window.requestAnimationFrame(() => {
    // And another frame to trigger the transition
    window.requestAnimationFrame(() => {
      heroRevealVisible.value = true
    })
  })
})

watch(shouldReduceMotion, value => {
  if (value) {
    heroRevealReady.value = true
    heroRevealVisible.value = true
  }
})

const handleSubmit = () => {
  emit('submit')
}

const handleCategorySelect = (payload: CategorySuggestionItem) => {
  emit('select-category', payload)
}

const handleProductSelect = (payload: ProductSuggestionItem) => {
  emit('select-product', payload)
}

const scrollToNext = () => {
  if (!import.meta.client) return
  const element = document.getElementById('home-essentials')
  if (element) {
    element.scrollIntoView({ behavior: 'smooth' })
  }
}

/* Preload removed: The hero image is loaded eagerly with fetchpriority="high",
   making the link preload redundant and causing browser warnings about unused preloads. */
</script>

<template>
  <HeroSurface
    tag="section"
    class="home-hero"
    :class="{ 'home-hero--gradient': isDesignV1 }"
    aria-labelledby="home-hero-title"
    variant="none"
    :bleed="true"
  >
    <div v-if="!isDesignV1" class="home-hero__background" aria-hidden="true">
      <v-fade-transition>
        <div v-if="showHeroSkeleton" class="home-hero__background-loader">
          <v-skeleton-loader
            type="image"
            class="home-hero__background-skeleton"
          />
        </div>
      </v-fade-transition>
      <img
        class="home-hero__background-media"
        :src="heroBackgroundSrc"
        alt=""
        fetchpriority="high"
        decoding="async"
        @load="handleHeroImageLoad"
      />
      <div class="home-hero__background-overlay" />
    </div>
    <v-container fluid class="home-hero__container">
      <div
        class="home-hero__inner home-reveal-group"
        :class="heroRevealClasses"
      >
        <v-row class="home-hero__layout" align="stretch" justify="center">
          <v-col
            cols="12"
            class="d-flex flex-column align-center text-center ga-4"
          >
            <v-slide-y-transition appear>
              <h1
                id="home-hero-title"
                class="home-hero__title home-reveal-item font-weight-bold"
                :style="{ '--reveal-delay': '0ms' }"
              >
                {{ resolveString('home.hero.title') }}
              </h1>
            </v-slide-y-transition>
            <v-slide-y-transition appear>
              <p
                v-if="animatedSubtitle"
                class="home-hero__title-animated-subtitle home-reveal-item"
                :style="{ '--reveal-delay': '300ms' }"
              >
                {{ animatedSubtitle }}
              </p>
            </v-slide-y-transition>
            <v-slide-y-transition appear>
              <p
                class="home-hero__title-subtitle home-reveal-item"
                :style="{ '--reveal-delay': '600ms' }"
              >
                {{ resolveList('home.hero.titleSubtitle')[0] }}
              </p>
            </v-slide-y-transition>
          </v-col>
        </v-row>
        <v-row justify="center" class="mt-0 home-hero__panel-row">
          <v-col cols="12" lg="10" xl="8" class="home-hero__panel-col">
            <v-sheet
              class="home-hero__panel home-reveal-item home-reveal-item--scale"
              color="transparent"
              elevation="0"
              :style="{ '--reveal-delay': '180ms' }"
            >
              <div class="home-hero__panel-content">
                <div class="home-hero__panel-top d-flex flex-column ga-4">
                  <div class="home-hero__search-card">
                    <form
                      class="home-hero__search"
                      role="search"
                      @submit.prevent="handleSubmit"
                    >
                      <SearchSuggestField
                        :model-value="searchQueryValue"
                        class="home-hero__search-input"
                        :label="resolveString('home.hero.search.label')"
                        :placeholder="resolveSearchPlaceholder()"
                        :aria-label="
                          resolveString('home.hero.search.ariaLabel')
                        "
                        :min-chars="minSuggestionQueryLength"
                        :enable-scan="true"
                        :scan-mobile="true"
                        :scan-desktop="true"
                        :enable-voice="true"
                        :voice-mobile="true"
                        :voice-desktop="true"
                        @update:model-value="updateSearchQuery"
                        @submit="handleSubmit"
                        @select-category="handleCategorySelect"
                        @select-product="handleProductSelect"
                      >
                        <!-- VField cancels a click whose target is not the focused element (GOU-4146): .stop keeps it away. -->
                        <template #append-inner>
                          <v-btn
                            class="home-hero__search-submit"
                            icon="mdi-arrow-right"
                            variant="plain"
                            rounded="0"
                            size="small"
                            type="submit"
                            :aria-label="resolveString('home.cta.searchSubmit')"
                            @click.stop
                          />
                        </template>
                      </SearchSuggestField>
                    </form>

                    <CategoryBadgesRow
                      :categories="wizardVerticals"
                      class="home-hero__badges"
                    />
                  </div>

                  <div class="home-hero__wizard-slot d-flex flex-column ga-4">
                    <ClientOnly>
                      <NudgeToolWizard :verticals="wizardVerticals" />
                      <template #fallback>
                        <v-skeleton-loader
                          class="home-hero__wizard-fallback"
                          type="card"
                        />
                      </template>
                    </ClientOnly>
                  </div>
                </div>

                <div class="home-hero__panel-bottom">
                  <HomeHeroHighlights
                    :partners-count="partnersCount"
                    :open-data-millions="openDataMillions"
                    :products-count="productsCount"
                    :categories-count="categoriesCount"
                    :impact-score-products-count="impactScoreProductsCount"
                    :impact-score-categories-count="impactScoreCategoriesCount"
                    :products-without-vertical-count="
                      productsWithoutVerticalCount
                    "
                    :reviewed-products-count="reviewedProductsCount"
                    :ai-summary-remaining-credits="aiSummaryRemainingCredits"
                    highlights-i18n-key="hero.highlightsCompact"
                    :highlights-fallback-keys="['home.hero.highlightsCompact']"
                    ai-summary-i18n-key="home.hero.aiSummaryCompact"
                    :enable-links="false"
                    scroll-target-id="home-promises"
                    variant="hero"
                  />
                </div>
              </div>
            </v-sheet>
          </v-col>
        </v-row>
      </div>
      <div
        class="home-hero__scroll-indicator d-flex flex-column align-center"
        @click="scrollToNext"
      >
        <v-btn
          icon="mdi-chevron-down"
          variant="text"
          :color="isDesignV1 ? undefined : 'white'"
          size="large"
          class="home-hero__scroll-btn"
          aria-label="Scroll to content"
        />
      </div>
    </v-container>
  </HeroSurface>
</template>

<style scoped lang="sass">
.home-hero
  position: relative
  overflow-x: clip
  overflow-y: visible
  min-height: 100dvh
  box-sizing: border-box
  --home-hero-padding: clamp(2.5rem, 7vw, 1.75rem)
  padding-block: var(--home-hero-padding)
  padding-top: calc(var(--home-hero-padding) + env(safe-area-inset-top))
  padding-bottom: calc(var(--home-hero-padding) + env(safe-area-inset-bottom))

.home-hero__background
  position: absolute
  inset: 0
  z-index: 0
  pointer-events: none
  height: 100%

.home-hero__background-loader
  position: absolute
  inset: 0
  z-index: 0
  display: flex
  align-items: center
  justify-content: center
  background: linear-gradient(135deg, rgba(var(--v-theme-hero-gradient-start), 0.12), rgba(var(--v-theme-hero-gradient-end), 0.18))

.home-hero__background-skeleton
  width: 100%
  height: 100%
  opacity: 0.45

.home-hero__background-media
  position: absolute
  inset: 0
  width: 100%
  height: 100%
  opacity: 0.98
  object-fit: cover

.home-hero__background-overlay
  position: absolute
  inset: 0
  height: 100%
  background: linear-gradient(
      180deg,
      rgba(0, 0, 0, 0.5) 0%,
      rgba(0, 0, 0, 0.1) 40%,
      transparent 100%
    ), radial-gradient(
      circle at 16% 24%,
      rgba(var(--v-theme-hero-gradient-start), 0.22),
      transparent 32%
    ), radial-gradient(
      circle at 78% 12%,
      rgba(var(--v-theme-hero-gradient-end), 0.24),
      transparent 36%
    ), linear-gradient(
      180deg,
      rgba(var(--v-theme-surface-page), 0.1) 0%,
      rgba(var(--v-theme-surface-page), 0.15) 35%,
      rgba(var(--v-theme-surface-page), 0.65) 100%
    )
  pointer-events: none

.home-hero__container
  padding-inline: clamp(1.5rem, 5vw, 4rem)
  position: relative
  z-index: 1
  min-height: 100%
  height: 100%

.home-hero__inner
  margin: 0 auto
  min-height: 100%
  display: flex
  flex-direction: column
  justify-content: center

.home-hero__layout
  --v-gutter-x: clamp(2rem, 5vw, 3.5rem)
  --v-gutter-y: clamp(2rem, 5vw, 3.5rem)

// .home-hero__content styles now handled by utility classes: d-flex flex-column align-center text-center ga-4

.home-hero__eyebrow
  font-weight: 600
  letter-spacing: 0.08em
  text-transform: uppercase
  color: rgba(var(--v-theme-hero-gradient-end), 0.9)
  margin: 0

.home-hero__title
  font-size: clamp(2.2rem, 5vw, 3.8rem)
  line-height: 1.05
  margin: 0
  color: rgb(var(--v-theme-text-on-inverse))
  text-shadow: 0 2px 4px rgba(0,0,0,0.7), 0 6px 16px rgba(0,0,0,0.5), 0 0 30px rgba(0,0,0,0.3)

.home-hero__title-subtitle
  margin: clamp(0.65rem, 1.8vw, 1rem) auto 0
  color: rgba(var(--v-theme-text-on-inverse), 0.94)
  font-size: clamp(1.4rem, 2.8vw, 1.4rem)
  line-height: 1.4
  display: block
  text-shadow: 0 2px 4px rgba(0,0,0,0.7), 0 6px 16px rgba(0,0,0,0.5), 0 0 30px rgba(0,0,0,0.3)

.home-hero__title-animated-subtitle
  color: rgba(var(--v-theme-text-on-inverse), 0.9)
  font-size: clamp(1.2rem, 5vw, 1.8rem)
  text-shadow: 0 2px 4px rgba(0,0,0,0.7), 0 6px 16px rgba(0,0,0,0.5), 0 0 30px rgba(0,0,0,0.3)

// .home-hero__search styles now handled by utility classes

.home-hero__search-card
  display: flex
  flex-direction: column
  // Visuals removed to return to standalone search bar + badges below
  // background: rgba(var(--v-theme-surface-page), 0.9)
  // border-radius: clamp(1rem, 3vw, 1.5rem)
  // box-shadow: 0 12px 30px rgba(var(--v-theme-shadow-primary-600), 0.1)
  // padding: 0.75rem 0.5rem 0.25rem
  // border: 1px solid rgba(var(--v-theme-border-subtle), 0.15)
  gap: var(--space-8)

.home-hero__search-input
  border-radius: var(--radius-control, clamp(1.5rem, 4vw, 2rem))
  background: rgba(var(--v-theme-surface-page), 0.7) !important
  backdrop-filter: blur(12px)
  box-shadow: var(--shadow-1, 0 18px 30px rgba(var(--v-theme-shadow-primary-600), 0.15))
  border: 1px solid rgba(var(--v-theme-text-on-inverse), 0.1)


.home-hero__badges
  padding-inline: var(--space-16)
  // padding-bottom removed as card container is gone

.home-hero__search-submit
  box-shadow: none

.home-hero__panel
  background: rgb(var(--v-theme-surface-page))
  border-radius: var(--radius-card, clamp(1.5rem, 4vw, 2rem))
  box-shadow: var(--shadow-1, 0 4px 12px rgba(var(--v-theme-shadow-primary-600), 0.05))
  padding: clamp(2rem, 5vw, 3rem)
  margin-block-start: var(--space-16)
  width: 100%
  max-width: clamp(56rem, 82vw, 72rem)
  margin-inline: auto
  height: 100%
  display: flex
  flex-direction: column

// .home-hero__panel-grid and .home-hero__panel-block styles now handled by utility classes: d-flex flex-column ga-6, ga-4

.home-hero__wizard
  width: 100%

.home-hero__panel-row
  flex: 1
  align-items: stretch

.home-hero__panel-col
  display: flex

.home-hero__panel-content
  display: flex
  flex-direction: column
  gap: clamp(1.5rem, 4vw, 2.5rem)
  height: 100%
  width: 100%

.home-hero__panel-top
  width: 100%

.home-hero__panel-bottom
  margin-top: auto

// Reserves the wizard height (506-534 px measured from 840 px up to Vuetify's `lg`
// breakpoint at 1145 px, 300 px beyond), shared by the fallback and the hydrated
// wizard, to avoid CLS on hydration. 1145 px matches `useDisplay().mobile`.
.home-hero__wizard-slot
  min-height: 320px

.home-hero__wizard-fallback
  flex: 1

@media (max-width: 959px)
  .home-hero
    min-height: auto
    padding-block: clamp(2rem, 10vw, 4rem)

  .home-hero__panel
    padding: clamp(1.25rem, 5vw, 2rem)
    height: auto

  .home-hero__panel-grid
    gap: clamp(1rem, 3vw, 1.5rem)

  .home-hero__media
    order: 1

  .home-hero__content
    order: 2

@media (min-width: 960px)
  .home-hero__panel-grid
    grid-template-columns: 1fr

  .home-hero__helper-row
    grid-template-columns: auto 1fr

  .home-hero__helpers
    margin-inline-start: var(--space-24)

  .home-hero__inner
    height: 100%

@media (min-width: 840px) and (max-width: 1144.98px)
  .home-hero__wizard-slot
    // the wizard is capped at the viewport height minus 32 px
    min-height: min(540px, calc(100vh - 32px))

@media (min-width: 1145px)
  .home-hero__wizard-slot
    min-height: 300px

@media (min-width: 1280px)
  .home-hero__panel-grid
    grid-template-columns: 1fr

@media (min-width: 90rem)
  .home-hero__panel
    max-width: clamp(60rem, 78vw, 74rem)

.home-hero__scroll-indicator
  position: absolute
  bottom: 2rem
  left: 50%
  transform: translateX(-50%)
  cursor: pointer
  z-index: 10
  animation: bounce 2s infinite

.home-hero__scroll-btn
  opacity: 0.8
  transition: opacity var(--duration-long) var(--ease-standard)
  &:hover
    opacity: 1

// DA v1 (choice 1 A, docs/design/couleurs.md § 4): same gradient tokens as `.page-banner--gradient`. Texts take
// `text.on-gradient`; the search field and the chips an opaque `surface.card` with a 1 px `text.on-gradient` outline.
.home-hero--gradient
  background: linear-gradient(120deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end)))
  // Runs under the rounded corners of the app bar. Painted outside the box: the hero keeps its `100dvh`.
  border-image: linear-gradient(120deg, rgb(var(--v-theme-gradient-start)), rgb(var(--v-theme-gradient-end))) 0 fill / 0 / var(--app-bar-radius) 0 0

  .home-hero__title,
  .home-hero__title-subtitle,
  .home-hero__title-animated-subtitle,
  .home-hero__scroll-btn
    color: rgb(var(--v-theme-text-on-gradient))
    text-shadow: none
    opacity: 1

  .home-hero__search-input
    background: rgb(var(--v-theme-surface-card)) !important
    backdrop-filter: none
    border-color: rgb(var(--v-theme-text-on-gradient))

  :deep(.category-badges-row__chip)
    background: rgb(var(--v-theme-surface-card)) !important
    border-color: rgb(var(--v-theme-text-on-gradient)) !important
    color: rgb(var(--v-theme-text-primary)) !important

  :deep(.category-badges-row__nav)
    color: rgb(var(--v-theme-text-on-gradient)) !important

  :deep(.category-badges-row__chip:focus-visible),
  :deep(.category-badges-row__nav:focus-visible),
  .home-hero__scroll-btn:focus-visible
    outline: 2px solid rgb(var(--v-theme-text-on-gradient))
    outline-offset: 2px

@keyframes bounce
  0%, 20%, 50%, 80%, 100%
    transform: translateX(-50%) translateY(0)
  40%
    transform: translateX(-50%) translateY(-10px)
  60%
    transform: translateX(-50%) translateY(-5px)
</style>
