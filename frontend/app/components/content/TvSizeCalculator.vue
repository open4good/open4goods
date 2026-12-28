<template>
  <section
    class="tv-size-calculator"
    :aria-labelledby="titleId"
    data-test="tv-size-calculator"
  >
    <component
      :is="`h${headingLevel}`"
      :id="titleId"
      class="tv-size-calculator__title"
      data-test="tv-size-title"
    >
      {{ t('blog.tvSizeCalculator.title') }}
    </component>

    <div class="tv-size-calculator__form">
      <div class="tv-size-calculator__field">
        <label :for="distanceId">
          {{ t('blog.tvSizeCalculator.distanceLabel') }}
        </label>
        <input
          :id="distanceId"
          v-model="distanceInput"
          class="tv-size-calculator__input"
          type="number"
          inputmode="decimal"
          step="0.1"
          :min="TV_DISTANCE_MIN_M"
          :max="TV_DISTANCE_MAX_M"
          :aria-invalid="distanceInvalid"
          :aria-describedby="hintId"
          data-test="tv-size-distance"
        />
        <p
          :id="hintId"
          class="tv-size-calculator__hint"
          :class="{ 'tv-size-calculator__hint--error': distanceInvalid }"
        >
          {{
            t('blog.tvSizeCalculator.distanceHint', {
              min: TV_DISTANCE_MIN_M,
              max: TV_DISTANCE_MAX_M,
            })
          }}
        </p>
      </div>

      <fieldset class="tv-size-calculator__field tv-size-calculator__radios">
        <legend>{{ t('blog.tvSizeCalculator.resolutionLabel') }}</legend>
        <label v-for="option in RESOLUTIONS" :key="option">
          <input
            v-model="resolution"
            type="radio"
            :name="radioName"
            :value="option"
            :data-test="`tv-size-resolution-${option}`"
          />
          {{ t(`blog.tvSizeCalculator.resolution.${option}`) }}
        </label>
      </fieldset>
    </div>

    <div
      class="tv-size-calculator__result"
      aria-live="polite"
      aria-atomic="true"
      data-test="tv-size-result"
    >
      <p class="tv-size-calculator__range">
        {{
          t('blog.tvSizeCalculator.range', {
            minInches: result.minInches,
            maxInches: result.maxInches,
            minCm: formatNumber(result.minCm),
            maxCm: formatNumber(result.maxCm),
          })
        }}
      </p>
      <p class="tv-size-calculator__recommended">
        <strong>{{
          t('blog.tvSizeCalculator.recommended', {
            inches: result.recommendedInches,
          })
        }}</strong>
        <span v-if="result.beyond">
          {{ t(`blog.tvSizeCalculator.beyond.${result.beyond}`) }}
        </span>
      </p>
      <p class="tv-size-calculator__dimensions">
        {{
          t('blog.tvSizeCalculator.dimensions', {
            width: formatNumber(result.widthCm),
            height: formatNumber(result.heightCm),
          })
        }}
      </p>
    </div>

    <NuxtLink
      v-if="link"
      :to="link.url"
      class="tv-size-calculator__link"
      data-test="tv-size-link"
      @click="onLinkClick"
    >
      {{ link.label }}
    </NuxtLink>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useAnalytics } from '~/composables/useAnalytics'
import { useCategories } from '~/composables/categories/useCategories'
import { getLazyHydrationCachedData } from '~/utils/_lazy-hydration-cached-data'
import {
  computeTvSize,
  TV_DEFAULT_RESOLUTION,
  TV_DISTANCE_DEFAULT_M,
  TV_DISTANCE_MAX_M,
  TV_DISTANCE_MIN_M,
  TV_SIZE_SUBCATEGORY,
  type TvResolution,
} from '~/utils/tv-size'

/**
 * Viewing distance → TV size calculator (GOU-2713), used in a blog article through
 * `::tv-size-calculator{default-distance="3" default-resolution="4k" heading-level="3"}`
 * (see shared/utils/blog-product-widget.ts). The default result is computed during setup, so it is
 * in the SSR HTML; the inputs recompute it reactively on the client.
 */
const props = withDefaults(
  defineProps<{
    defaultDistance?: number
    defaultResolution?: TvResolution
    /** Title level, for the heading outline of the page: 2 before the first H2. Same look. */
    headingLevel?: 2 | 3
  }>(),
  {
    defaultDistance: TV_DISTANCE_DEFAULT_M,
    defaultResolution: TV_DEFAULT_RESOLUTION,
    headingLevel: 3,
  }
)

const RESOLUTIONS: TvResolution[] = ['4k', 'full-hd']
const TRACK_DEBOUNCE_MS = 800
const TV_VERTICAL = 'tv'

const { t, locale } = useI18n()
const { trackEvent } = useAnalytics()
const { fetchCategoryById } = useCategories()

const uid = useId()
const titleId = `tv-size-title-${uid}`
const distanceId = `tv-size-distance-${uid}`
const hintId = `tv-size-hint-${uid}`
const radioName = `tv-size-resolution-${uid}`

const distanceInput = ref<number | string>(props.defaultDistance)
const resolution = ref<TvResolution>(props.defaultResolution)

const distanceValue = computed(() => Number(distanceInput.value))
const distanceInvalid = computed(
  () =>
    !Number.isFinite(distanceValue.value) ||
    distanceValue.value < TV_DISTANCE_MIN_M ||
    distanceValue.value > TV_DISTANCE_MAX_M
)
const result = computed(() =>
  computeTvSize(distanceValue.value, resolution.value)
)

const formatNumber = (value: number) =>
  new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 }).format(
    value
  )

type CalculatorCategory = {
  verticalHomeUrl?: string
  subCategories: { id?: string; slug?: string }[]
}

// Same source as GuideProductGrid: the category detail gives `verticalHomeUrl` and the sub-category slugs.
// Only those are kept: the full TV category weighed 95 KB in the page payload (GOU-4321).
const { data: category } = await useAsyncData<CalculatorCategory | null>(
  'tv-size-calculator:category',
  async () => {
    try {
      const tv = await fetchCategoryById(TV_VERTICAL)
      return {
        verticalHomeUrl: tv.verticalHomeUrl,
        subCategories: (tv.subCategories ?? []).map(({ id, slug }) => ({
          id,
          slug,
        })),
      }
    } catch (error) {
      console.error('Failed to load the TV category for the calculator', error)
      return null
    }
  },
  // Hydrated on scroll in a blog article: reuse the server result (GOU-3778).
  { getCachedData: getLazyHydrationCachedData }
)

// A size without an exposed sub-category links to the TV category page, with a label that says so (GOU-5413).
const link = computed(() => {
  const home = category.value?.verticalHomeUrl?.replace(/^\/+|\/+$/g, '')
  if (!home) {
    return null
  }
  const subcategoryId = TV_SIZE_SUBCATEGORY[result.value.recommendedInches]
  const slug =
    subcategoryId &&
    category.value?.subCategories
      .find(({ id }) => id === subcategoryId)
      ?.slug?.trim()
      .replace(/^\/+/, '')
  return slug
    ? { url: `/${home}/${slug}`, label: t('blog.tvSizeCalculator.link') }
    : { url: `/${home}`, label: t('blog.tvSizeCalculator.linkAll') }
})

const track = (action: 'calcul' | 'clic_sous_categorie') =>
  trackEvent('calculateur_tv', {
    props: {
      action,
      taille: result.value.recommendedInches,
      resolution: result.value.resolution,
    },
  })

// Not immediate: nothing is sent at render, only after a change by the user.
let debounceTimer: ReturnType<typeof setTimeout> | undefined
watch([distanceInput, resolution], () => {
  clearTimeout(debounceTimer)
  if (distanceInvalid.value) {
    return
  }
  debounceTimer = setTimeout(() => track('calcul'), TRACK_DEBOUNCE_MS)
})
onBeforeUnmount(() => clearTimeout(debounceTimer))

const onLinkClick = () => track('clic_sous_categorie')
</script>

<style scoped lang="sass">
.tv-size-calculator
  margin: var(--space-24) 0
  padding: var(--space-16)
  border: 1px solid rgba(var(--v-theme-on-surface), 0.2)
  border-radius: var(--radius-card, 12px)
  background: rgb(var(--v-theme-surface))
  color: rgb(var(--v-theme-on-surface))

  &__title
    margin: 0 0 var(--space-12)
    // Size of a `.docs-prose h3` at both levels: an h2 of the article is bigger (GOU-4617).
    font-size: clamp(1.3rem, 2vw, 1.6rem)

  &__form
    display: flex
    flex-wrap: wrap
    gap: var(--space-16) var(--space-32)

  &__field
    display: flex
    flex-direction: column
    gap: var(--space-4)
    border: 0
    padding: 0
    margin: 0

  &__input
    min-height: 44px
    width: 8rem
    padding: 0 var(--space-12)
    border: 1px solid rgba(var(--v-theme-on-surface), 0.5)
    border-radius: var(--radius-control, 8px)
    background: transparent
    color: inherit
    font: inherit

    &[aria-invalid="true"]
      border-color: rgb(var(--v-theme-error))

  &__hint
    margin: 0
    font-size: var(--font-size-small)
    opacity: 0.8

    &--error
      color: rgb(var(--v-theme-state-error-text))
      opacity: 1

  &__radios label
    display: flex
    align-items: center
    gap: var(--space-8)
    min-height: 44px

  &__result
    margin-top: var(--space-16)

    p
      margin: var(--space-4) 0

  &__link
    display: inline-block
    margin-top: var(--space-8)
    font-weight: 600
</style>
