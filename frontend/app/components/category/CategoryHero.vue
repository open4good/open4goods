<template>
  <PageBanner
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
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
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
    breadcrumbs?: CategoryBreadcrumbItemDto[]
    rightInfoCard?: VerticalSubCategoryHeroBlockDto | null
    subcategories?: VerticalSubCategoryDto[] | null
    parentUrl?: string | null
    // The page picks the gradient, never the component for all its uses.
    banner?: 'plain' | 'gradient'
    meta?: string | null
  }>(),
  {
    description: null,
    breadcrumbs: () => [],
    rightInfoCard: null,
    subcategories: null,
    parentUrl: null,
    banner: 'plain',
    meta: null,
  }
)

const headingId = useId()
const { t } = useI18n()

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
