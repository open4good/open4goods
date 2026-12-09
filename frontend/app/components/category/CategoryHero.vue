<template>
  <PageBanner
    v-if="designV1Enabled"
    class="category-hero--v1"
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
    <template v-if="description" #intro>
      <MDC :value="description" />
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
      </div>
      <div
        v-if="rightInfoCard?.body"
        class="category-hero__info-body text-body-medium"
      >
        <MDC :value="rightInfoCard.body" />
      </div>
    </template>
  </PageBanner>
  <HeroSurface
    v-else
    tag="section"
    class="category-hero"
    :class="`category-hero--${variant}`"
    :aria-labelledby="headingId"
    data-testid="category-hero"
    variant="halo"
  >
    <v-sheet
      class="category-hero__wrapper"
      :class="{
        'category-hero__wrapper--solo': !hasInfoCard && !shouldShowImage,
        'category-hero__wrapper--info': hasInfoCard,
      }"
      elevation="0"
    >
      <div class="category-hero__content">
        <div class="category-hero__copy">
          <h1 :id="headingId" class="category-hero__title">
            {{ title }}
          </h1>
          <CategoryNavigationBreadcrumbs
            v-if="heroBreadcrumbs.length"
            v-bind="heroBreadcrumbProps"
            class="category-hero__breadcrumbs animate-in-up"
            style="--delay: 120ms"
          />
          <div v-if="description" class="category-hero__description">
            <MDC :value="description" />
          </div>

          <CategoryNavigationSubcategoryChips
            v-if="subcategories?.length"
            :subcategories="subcategories"
            :parent-url="parentUrl"
            class="category-hero__subcategory-chips animate-in-up"
            style="--delay: 200ms"
          />

          <v-row
            density="comfortable"
            class="category-hero__actions-row animate-in-up"
            style="--delay: 240ms"
          >
            <v-col cols="12" class="flex-grow-1">
              <slot name="actions" />
            </v-col>
          </v-row>
        </div>
      </div>

      <aside
        v-if="hasInfoCard"
        class="category-hero__info-card animate-in-up"
        style="--delay: 200ms"
      >
        <v-avatar
          class="category-hero__info-icon"
          color="surface-primary-120"
          size="40"
        >
          <v-icon :icon="infoCardIcon" size="22" />
        </v-avatar>
        <h2 v-if="rightInfoCard?.title" class="category-hero__info-title">
          {{ rightInfoCard.title }}
        </h2>
        <div v-if="rightInfoCard?.body" class="category-hero__info-body">
          <MDC :value="rightInfoCard.body" />
        </div>
      </aside>

      <div
        v-else-if="shouldShowImage"
        class="category-hero__media"
        aria-hidden="true"
      >
        <v-img
          :src="image ?? undefined"
          alt=""
          class="category-hero__image"
          cover
        >
          <template #placeholder>
            <v-skeleton-loader type="image" class="h-100" />
          </template>
        </v-img>
      </div>
    </v-sheet>
  </HeroSurface>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  CategoryBreadcrumbItemDto,
  VerticalSubCategoryDto,
  VerticalSubCategoryHeroBlockDto,
} from '~~/shared/api-client'

import CategoryNavigationBreadcrumbs from '~/components/category/navigation/CategoryNavigationBreadcrumbs.vue'
import CategoryNavigationSubcategoryChips from '~/components/category/navigation/CategoryNavigationSubcategoryChips.vue'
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
    image?: string | null
    breadcrumbs?: CategoryBreadcrumbItemDto[]
    eyebrow?: string | null
    showImage?: boolean
    rightInfoCard?: VerticalSubCategoryHeroBlockDto | null
    subcategories?: VerticalSubCategoryDto[] | null
    parentUrl?: string | null
    variant?: 'editorial' | 'browser'
    // DA v1 only (designV1Enabled): the page picks the gradient, never the component for all its uses.
    banner?: 'plain' | 'gradient'
    meta?: string | null
  }>(),
  {
    description: null,
    image: null,
    breadcrumbs: () => [],
    eyebrow: null,
    showImage: true,
    rightInfoCard: null,
    subcategories: null,
    parentUrl: null,
    variant: 'editorial',
    banner: 'plain',
    meta: null,
  }
)

const headingId = useId()
const { t } = useI18n()
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

const breadcrumbs = computed(() => props.breadcrumbs ?? [])
const hasInfoCard = computed(
  () =>
    Boolean(props.rightInfoCard?.title?.trim()) ||
    Boolean(props.rightInfoCard?.body?.trim())
)
const infoCardIcon = computed(
  () => props.rightInfoCard?.mdiIcon?.trim() || 'mdi-information-outline'
)
const shouldShowImage = computed(() => Boolean(props.image && props.showImage))
const variant = computed(() => props.variant)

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

const heroBreadcrumbProps = computed(() => ({
  items: heroBreadcrumbs.value,
  ariaLabel: t('category.hero.breadcrumbAriaLabel'),
}))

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

.category-hero
  position: relative
  display: block
  margin-bottom: var(--space-32)

  &__wrapper
    position: relative
    display: grid
    grid-template-columns: minmax(0, 1fr)
    gap: var(--space-24)
    overflow: hidden
    min-height: clamp(160px, 26vw, 240px)
    background: rgba(var(--v-theme-surface-glass), 0.92)
    color: rgb(var(--v-theme-text-neutral-strong))
    padding: clamp(1.5rem, 4vw + 1rem, 3rem)
    border-radius: 0
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.4)
    backdrop-filter: blur(18px)

  &__wrapper--solo
    justify-items: center
    text-align: center

  &__content
    display: flex
    flex-direction: column
    gap: var(--space-16)
    max-width: none
    width: 100%

  &__wrapper--solo &__content
    max-width: 840px
    align-items: center

  &__breadcrumbs
    display: inline-flex
    color: rgba(var(--v-theme-text-neutral-secondary), 0.9)

    :deep(.category-navigation-breadcrumbs)
      color: inherit

    :deep(.category-navigation-breadcrumbs__separator)
      color: rgba(var(--v-theme-text-neutral-secondary), 0.85)

    :deep(.category-navigation-breadcrumbs__current)
      color: rgba(var(--v-theme-text-neutral-strong), 1)

    :deep(.category-navigation-breadcrumbs__link)
      color: inherit

    :deep(.category-navigation-breadcrumbs__link--interactive:hover),
    :deep(.category-navigation-breadcrumbs__link--interactive:focus-visible)
      color: rgba(var(--v-theme-text-neutral-strong), 0.95)
      text-decoration: underline

  &__eyebrow
    display: inline-flex
    align-items: center
    gap: var(--space-8)
    padding: var(--space-4) var(--space-12)
    border-radius: var(--radius-pill, 999px)
    background: rgba(var(--v-theme-accent-supporting), 0.15)
    color: rgb(var(--v-theme-text-neutral-strong))
    font-size: 0.75rem
    letter-spacing: 0.08em
    text-transform: uppercase

  &__title
    margin: 0
    font-weight: 700
    font-size: clamp(2rem, 2vw + 1.25rem, 2.75rem)
    line-height: 1.1

  &__copy
    display: flex
    flex-direction: column
    gap: var(--space-12)
    align-items: flex-start

  &__wrapper--solo &__copy,
  &__wrapper--info &__copy
    align-items: center
    text-align: center

  &__wrapper--solo &__description,
  &__wrapper--info &__description
    text-align: center

  &__description
    margin: 0
    font-size: 1.05rem
    line-height: 1.6
    color: rgba(var(--v-theme-text-neutral-secondary), 0.95)

    :deep(p)
      margin: 0

    :deep(strong)
      color: rgb(var(--v-theme-text-neutral-strong))
      font-weight: 700

  &__info-card
    align-self: center
    display: flex
    flex-direction: column
    gap: var(--space-12)
    padding: var(--space-16)
    border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.42)
    border-radius: var(--radius-card, 8px)
    background: rgba(var(--v-theme-surface-default), 0.78)
    box-shadow: var(--shadow-1, 0 18px 42px -32px rgba(var(--v-theme-shadow-primary-600), 0.5))

  &__info-icon
    color: rgb(var(--v-theme-action-secondary))
    box-shadow: var(--shadow-1, 0 10px 24px -18px rgba(var(--v-theme-shadow-primary-600), 0.55))

  &__info-title
    margin: 0
    font-size: 1rem
    line-height: 1.35
    font-weight: 700
    color: rgb(var(--v-theme-text-neutral-strong))

  &__info-body
    font-size: 0.95rem
    line-height: 1.55
    color: rgba(var(--v-theme-text-neutral-secondary), 0.96)

    :deep(p)
      margin: 0

    :deep(p + p)
      margin-top: var(--space-12)

    :deep(strong)
      color: rgb(var(--v-theme-text-neutral-strong))
      font-weight: 700

  &__media
    position: relative
    flex: 0 0 auto
    display: flex
    align-items: center
    justify-content: center
    overflow: hidden
    background: rgba(var(--v-theme-hero-overlay-soft), 0.12)
    transform: scale(0.6)
    transform-origin: center

  &__image
    height: 100%
    min-height: 180px
    width: 100%

.category-hero--browser
  margin-bottom: 0

  .category-hero__wrapper
    min-height: clamp(132px, 12vw, 176px)
    padding: clamp(1rem, 2vw, 1.5rem) clamp(1rem, 3vw, 2rem)
    border-inline: 0
    border-radius: 0
    background: rgba(var(--v-theme-surface-default), 0.96)
    backdrop-filter: none

  .category-hero__copy
    gap: var(--space-8)

  .category-hero__title
    font-size: clamp(1.55rem, 1.15vw + 1.2rem, 2.25rem)
    line-height: 1.08

  .category-hero__description
    max-width: 980px
    font-size: 0.96rem
    line-height: 1.45

    :deep(p)
      display: -webkit-box
      overflow: hidden
      -webkit-line-clamp: 2
      -webkit-box-orient: vertical

  .category-hero__subcategory-chips
    max-width: 100%

  .category-hero__actions-row
    display: none

  .category-hero__info-card
    padding: var(--space-16)
    gap: var(--space-8)
    box-shadow: none

  .category-hero__info-body
    display: -webkit-box
    overflow: hidden
    -webkit-line-clamp: 3
    -webkit-box-orient: vertical
    font-size: 0.9rem
    line-height: 1.45

@media (min-width: 960px)
  .category-hero__wrapper
    grid-template-columns: minmax(0, 1fr) clamp(200px, 22vw, 320px)
    align-items: stretch
    gap: clamp(1.25rem, 3vw, 3rem)

  .category-hero__media
    display: flex
    grid-column: 2

  .category-hero__content
    grid-column: 1
    align-self: center

  .category-hero__info-card
    grid-column: 2

  .category-hero__copy
    align-items: flex-start
    text-align: left

  .category-hero__description
    text-align: left

  .category-hero__wrapper--solo .category-hero__copy,
  .category-hero__wrapper--info .category-hero__copy
    align-items: center
    text-align: center

  .category-hero__wrapper--solo .category-hero__description,
  .category-hero__wrapper--info .category-hero__description
    text-align: center

  .category-hero--browser .category-hero__wrapper
    grid-template-columns: minmax(0, 1fr) minmax(220px, 300px)

  .category-hero--browser .category-hero__wrapper--solo
    justify-items: start
    text-align: left

  .category-hero--browser .category-hero__wrapper--solo .category-hero__content
    max-width: none
    align-items: flex-start

  .category-hero--browser .category-hero__wrapper--solo .category-hero__copy,
  .category-hero--browser .category-hero__wrapper--info .category-hero__copy
    align-items: flex-start
    text-align: left

  .category-hero--browser .category-hero__wrapper--solo .category-hero__description,
  .category-hero--browser .category-hero__wrapper--info .category-hero__description
    text-align: left

@media (max-width: 959px)
  .category-hero__media
    display: none

  .category-hero__info-card
    width: 100%

  .category-hero--browser .category-hero__wrapper
    min-height: 0
    padding: var(--space-16)

  .category-hero--browser .category-hero__description :deep(p)
    -webkit-line-clamp: 3

.animate-in-up
  animation: animate-in-up var(--duration-long) var(--ease-enter) both
  animation-delay: var(--delay, 0ms)

@keyframes animate-in-up
  from
    opacity: 0
    transform: translateY(12px)
  to
    opacity: 1
    transform: translateY(0)

@media (prefers-reduced-motion: reduce)
  .animate-in-up
    animation: none
    opacity: 1
    transform: none
</style>
