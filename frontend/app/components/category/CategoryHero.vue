<template>
  <PageBanner
    class="category-hero--v1"
    :class="{
      'category-hero--compact': compact,
      'category-hero--reduced': reduced,
    }"
    data-testid="category-hero"
    :tone="banner"
    :title="title"
    :heading-id="headingId"
    :breadcrumbs="heroBreadcrumbs"
    :breadcrumb-aria-label="t('category.hero.breadcrumbAriaLabel')"
    :meta="meta"
    :chips="bannerChips"
    :chips-aria-label="
      t('categories.navigation.verticals.subcategoriesAriaLabel')
    "
  >
    <template v-if="sentence || description" #intro>
      <p v-if="sentence" class="category-hero__sentence">{{ sentence }}</p>
      <MDC v-else-if="description" :value="description" />
    </template>
    <template v-if="hasInfoCard" #aside>
      <div class="category-hero__info-heading">
        <v-icon
          class="category-hero__info-icon"
          :icon="infoCardIcon"
          size="24"
        />
        <h2
          v-if="rightInfoCard?.title"
          class="category-hero__info-title text-title-large"
        >
          {{ rightInfoCard.title }}
        </h2>
        <button
          v-if="compact && rightInfoCard?.body"
          type="button"
          class="category-hero__info-toggle"
          :class="{ 'category-hero__info-toggle--unused': !infoOverflows }"
          :aria-expanded="infoExpanded"
          :aria-controls="infoBodyId"
          :aria-label="
            t(
              infoExpanded
                ? 'category.hero.infoCardCollapse'
                : 'category.hero.infoCardToggle'
            )
          "
          data-testid="category-hero-info-toggle"
          @click="infoExpanded = !infoExpanded"
        >
          <v-icon
            class="category-hero__info-toggle-icon"
            icon="mdi-chevron-down"
            size="20"
          />
        </button>
      </div>
      <div
        v-if="rightInfoCard?.body"
        :id="compact ? infoBodyId : undefined"
        ref="infoBody"
        class="category-hero__info-body text-body-medium"
        :class="{ 'category-hero__info-body--expanded': infoExpanded }"
      >
        <MDC :value="rightInfoCard.body" />
      </div>
    </template>
  </PageBanner>
</template>

<script setup lang="ts">
import { useResizeObserver } from '@vueuse/core'
import { computed, onMounted, ref, useId, useTemplateRef } from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  CategoryBreadcrumbItemDto,
  VerticalSubCategoryDto,
  VerticalSubCategoryHeroBlockDto,
} from '~~/shared/api-client'

import PageBanner from '~/components/shared/hero/PageBanner.vue'
import type { PageBannerChip } from '~/components/shared/hero/PageBanner.vue'

type HeroBreadcrumbItem = {
  title: string
  link?: string
}

const props = withDefaults(
  defineProps<{
    title: string
    description?: string | null
    // One plain sentence in place of the description, never cut (GOU-5129).
    sentence?: string | null
    breadcrumbs?: CategoryBreadcrumbItemDto[]
    rightInfoCard?: VerticalSubCategoryHeroBlockDto | null
    subcategories?: VerticalSubCategoryDto[] | null
    parentUrl?: string | null
    // The page picks the gradient, never the component for all its uses.
    banner?: 'plain' | 'gradient'
    meta?: string | null
    // DA phase 4, lot 4b (GOU-4714), under 600 px: the visible trail stops at the parent page (HTML and JSON-LD
    // keep it whole) and the info card folds to 2 lines. At every width, a toggle of its heading row opens the card
    // when its text is cut (GOU-4817).
    compact?: boolean
    // Tighter gaps under the title, for a sub-category that keeps its description and card (GOU-5129).
    reduced?: boolean
  }>(),
  {
    description: null,
    sentence: null,
    breadcrumbs: () => [],
    rightInfoCard: null,
    subcategories: null,
    parentUrl: null,
    banner: 'plain',
    meta: null,
    compact: false,
    reduced: false,
  }
)

const headingId = useId()
// Derived, not a second useId(): the ids of the page stay those of the DA v1 render when `compact` is off.
const infoBodyId = `${headingId}-info`
const infoExpanded = ref(false)
const { t } = useI18n()

// GOU-4817: the toggle is offered at every width, only when the clamped text is cut (2 lines under 600 px, 3
// above). Measured while folded: once open, the body is no longer clamped. The button is rendered hidden until then,
// so that it never moves the title at hydration. A web font swap can cut a text without resizing the clamped box:
// measured again once the fonts are loaded.
const infoBodyElement = useTemplateRef<HTMLElement>('infoBody')
const infoOverflows = ref(false)
const measureInfoOverflow = () => {
  const body = infoBodyElement.value
  if (body && !infoExpanded.value) {
    infoOverflows.value = body.scrollHeight > body.clientHeight + 1
  }
}
onMounted(() => {
  if (props.compact) {
    measureInfoOverflow()
    void document.fonts?.ready.then(measureInfoOverflow)
  }
})
useResizeObserver(
  () => (props.compact ? infoBodyElement.value : null),
  measureInfoOverflow
)

const breadcrumbs = computed(() => props.breadcrumbs ?? [])
const hasInfoCard = computed(
  () =>
    Boolean(props.rightInfoCard?.title?.trim()) ||
    Boolean(props.rightInfoCard?.body?.trim())
)
const infoCardIcon = computed(
  () => props.rightInfoCard?.mdiIcon?.trim() || 'mdi-information-outline'
)

const heroBreadcrumbs = computed<HeroBreadcrumbItem[]>(() => {
  const items = breadcrumbs.value
    .map(item => ({
      title: item.title?.trim().length
        ? item.title
        : item.link?.trim().length
          ? item.link
          : t('category.hero.missingBreadcrumbTitle'),
      link: item.link?.trim().length ? item.link : undefined,
    }))
    .filter(item => item.title.trim().length)

  if (!items.length) {
    return []
  }

  return items.map((item, index) => ({
    ...item,
    link: index === items.length - 1 ? undefined : item.link,
  }))
})

// v1 chips: « Tous » (current page) then every sub-category, scrolled sideways on mobile.
const bannerChips = computed<PageBannerChip[]>(() => {
  const parentUrl = props.parentUrl?.trim().replace(/\/+$/, '')
  if (!parentUrl || !props.subcategories?.length) {
    return []
  }

  return [
    {
      label: t('category.hero.allSubcategories'),
      to: parentUrl,
      current: true,
    },
    ...props.subcategories
      .filter(sub => Boolean(sub.slug?.trim()))
      .map(sub => ({
        label: sub.h1Title?.trim() || sub.slug || '',
        to: `${parentUrl}/${sub.slug?.trim().replace(/^\/+/, '')}`,
      })),
  ]
})

defineExpose({ headingId, t })
</script>

<style scoped lang="sass">
.category-hero--v1
  .category-hero__info-heading
    display: flex
    align-items: center
    gap: var(--space-8)
    margin-bottom: var(--space-8)

  .category-hero__info-icon
    flex: none
    color: rgb(var(--v-theme-text-accent))

  .category-hero__info-title
    color: rgb(var(--v-theme-text-primary))

  .category-hero__info-body
    display: -webkit-box
    overflow: hidden
    -webkit-line-clamp: 3
    -webkit-box-orient: vertical
    color: rgb(var(--v-theme-text-secondary))

// DA phase 4, lot 4b (GOU-4714), `compact`: the toggle opens the folded card (2 lines under 600 px, 3 above). It
// takes its room even when the text fits (GOU-4817), but stays out of sight, of the tab order and of the a11y tree.
.category-hero__info-toggle
  display: inline-flex
  align-items: center
  justify-content: center
  min-width: 24px
  min-height: 24px
  margin-inline-start: auto
  padding: 0
  border: 0
  border-radius: var(--radius-pill, 999px)
  background: transparent
  color: rgb(var(--v-theme-text-link))

  &:focus-visible
    outline: 2px solid rgb(var(--v-theme-focus-ring))
    outline-offset: 2px

  &[aria-expanded='true'] .category-hero__info-toggle-icon
    transform: rotate(180deg)

  &--unused
    visibility: hidden

.category-hero--compact .category-hero__info-body--expanded
  display: block
  overflow: visible

@media (max-width: 599.98px)
  .category-hero--compact
    // The current page of a trail of 3 items or more, and the divider before it.
    :deep(.category-navigation-breadcrumbs__item:nth-child(n + 3):last-child),
    :deep(.category-navigation-breadcrumbs__item:nth-child(n + 2):nth-last-child(2) .category-navigation-breadcrumbs__divider)
      display: none

    :deep(.page-banner__aside)
      padding: var(--space-12)

    .category-hero__info-body
      -webkit-line-clamp: 2

// GOU-5129. The doubled classes win over `PageBanner`: its clamp to 2 lines, its gaps. The title does not move.
.category-hero--v1 .category-hero__sentence.category-hero__sentence
  display: block

.category-hero--v1.category-hero--reduced
  padding-bottom: var(--space-12)

  :deep(.page-banner__intro)
    margin-top: var(--space-4)

  @media (max-width: 959.98px)
    :deep(.page-banner__inner)
      gap: var(--space-12)

  @media (min-width: 960px)
    padding-bottom: var(--space-16)

// Rules of the former hero that still style the sub-category card (colours: the block above).
.category-hero__info-icon
  box-shadow: var(--shadow-1, 0 10px 24px -18px rgba(var(--v-theme-shadow-primary-600), 0.55))

.category-hero__info-title
  margin: 0
  font-size: 1rem
  line-height: 1.35
  font-weight: 700

.category-hero__info-body
  font-size: 0.95rem
  line-height: 1.55

  :deep(p)
    margin: 0

  :deep(p + p)
    margin-top: var(--space-12)

  :deep(strong)
    color: rgb(var(--v-theme-text-neutral-strong))
    font-weight: 700
</style>
