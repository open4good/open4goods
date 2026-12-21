<template>
  <!--
    "Top rated" inset of DA lot 3, variant B (GOU-4526, GOU-4642): after the standfirst of an article
    or a guide, the 2 best Impact Scores of the category with an offer, on the unchanged list card B
    of lot 2, then the link to the full ranking. The grid is the `aside`: no product, no element.
  -->
  <GuideProductGrid
    tag="aside"
    class="top-rated-inset"
    :aria-labelledby="titleId"
    data-test="top-rated-inset"
    :vertical="vertical"
    :top="2"
    sort="ecoscore"
    require-offers
    hide-when-empty
    distinct-models
    rated-only
    see-all-category
    :see-all-label="t('topRatedInset.seeAll')"
    :list-page-type="pageType"
    :tracking-placement="TOP_RATED_INSET_PLACEMENT"
  >
    <template #header="{ products, total }">
      <h2 :id="titleId" class="top-rated-inset__title">
        {{ title }}
      </h2>
      <p class="top-rated-inset__lead">
        {{ lead(products.length, total) }}
      </p>
    </template>
    <template #footer>
      <!-- Charter rule I1: one sentence, three facts, link to the ranking policy. -->
      <p class="top-rated-inset__disclosure">
        {{ t('topRatedInset.disclosure') }}
        <NuxtLink :to="rankingPolicyPath" class="top-rated-inset__policy">
          {{ t('topRatedInset.rankingPolicy') }}
        </NuxtLink>
      </p>
    </template>
  </GuideProductGrid>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import GuideProductGrid from '~/components/product/GuideProductGrid.vue'
import { useCategories } from '~/composables/categories/useCategories'
import { getLazyHydrationCachedData } from '~/utils/_lazy-hydration-cached-data'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import {
  TOP_RATED_INSET_PLACEMENT,
  formatTopRatedInsetDay,
} from '~~/shared/utils/top-rated-inset'

const props = withDefaults(
  defineProps<{
    vertical: string
    pageType?: 'article' | 'guide'
    /** Plural name of the category (a guide knows it); read from the category otherwise. */
    categoryTitle?: string
  }>(),
  { pageType: 'article', categoryTitle: undefined }
)

const { t, locale } = useI18n()
const { fetchCategoryById } = useCategories()
const titleId = `top-rated-inset-${useId()}`
const rankingPolicyPath = computed(() =>
  resolveLocalizedRoutePath('ranking-and-listing', locale.value)
)

// The day is read once at render and kept in the payload: no hydration mismatch around midnight.
const { data: header } = await useAsyncData<{ name: string; day: string }>(
  () => `top-rated-inset-header:${props.vertical}:${props.categoryTitle ?? ''}`,
  async () => {
    const day = formatTopRatedInsetDay(new Date(), locale.value)
    const name = props.categoryTitle?.trim()
    if (name) {
      return { name, day }
    }
    try {
      const category = await fetchCategoryById(props.vertical)
      return {
        name:
          category.verticalHomeTitle?.trim() ||
          category.verticalMetaTitle?.trim() ||
          '',
        day,
      }
    } catch {
      return { name: '', day }
    }
  },
  // Hydrated on scroll: reuse the server result (GOU-3778).
  { getCachedData: getLazyHydrationCachedData }
)

// Charter (docs/design/ton-editorial.md): a title names a thing, it is not a slogan.
const title = computed(() =>
  header.value?.name
    ? t('topRatedInset.title', { category: header.value.name })
    : t('topRatedInset.titleNoCategory')
)

const formatCount = (value: number) =>
  new Intl.NumberFormat(locale.value).format(value)

// Rule E1: a figure with its unit and its date rather than a qualifier.
const lead = (shown: number, total: number | null) =>
  total && total > shown
    ? t(
        'topRatedInset.lead',
        { shown, total: formatCount(total), day: header.value?.day ?? '' },
        shown
      )
    : t('topRatedInset.leadNoTotal')
</script>

<style scoped lang="sass">
// Variant B only: the grid of the list cards is unchanged, the inset only frames it.
.top-rated-inset.guide-product-grid
  margin: var(--space-24) 0
  padding: var(--space-16)
  background: rgb(var(--v-theme-surface-muted))
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: var(--radius-card)

.top-rated-inset
  &__title
    margin: 0 0 var(--space-4)
    font-size: var(--font-size-title-3)
    font-weight: 700
    line-height: 1.3
    color: rgb(var(--v-theme-text-primary))

  &__lead
    margin: 0 0 var(--space-12)
    font-size: var(--font-size-small)
    line-height: 1.4
    color: rgb(var(--v-theme-text-secondary))

  &__disclosure
    margin: var(--space-8) 0 0
    font-size: var(--font-size-caption)
    line-height: 1.4
    color: rgb(var(--v-theme-text-secondary))

  &__policy
    color: rgb(var(--v-theme-text-link))

  :deep(.guide-product-grid__see-all)
    margin-top: var(--space-8)
    text-align: left
</style>
