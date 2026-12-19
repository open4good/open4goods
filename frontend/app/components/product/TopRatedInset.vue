<template>
  <!--
    PROTOTYPE GOU-4526, NOT FOR MERGE. "Top rated" inset of DA lot 3, placed after the standfirst of
    articles and guides. Reuses the list card B of lot 2 (ListProductGrid, ListProductCard) and the
    note of the Foundations lot through GuideProductGrid; renders nothing without product.
      A: scrolling row of 3 compact cards.
      B: 2 full cards stacked, then a link to the full ranking of the category.
  -->
  <aside
    class="top-rated-inset"
    :class="`top-rated-inset--${variant}`"
    :aria-labelledby="titleId"
    data-test="top-rated-inset"
  >
    <GuideProductGrid
      :vertical="vertical"
      :top="variant === 'a' ? 3 : 2"
      sort="ecoscore"
      require-offers
      hide-when-empty
      distinct-models
      rated-only
      :see-all-category="variant === 'b'"
      :see-all-label="variant === 'b' ? seeAllLabel : undefined"
      :list-page-type="pagetype"
      tracking-placement="top-rated-inset"
      class="top-rated-inset__grid"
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
        <!-- Charter, "Texte d'affiliation": one sentence, three facts, link to the ranking policy. -->
        <p class="top-rated-inset__disclosure">
          {{ t('topRatedInset.disclosure') }}
          <NuxtLink :to="rankingPolicyPath" class="top-rated-inset__policy">
            {{ t('topRatedInset.rankingPolicy') }}
          </NuxtLink>
        </p>
      </template>
    </GuideProductGrid>
  </aside>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import GuideProductGrid from '~/components/product/GuideProductGrid.vue'
import { useCategories } from '~/composables/categories/useCategories'
import { getLazyHydrationCachedData } from '~/utils/_lazy-hydration-cached-data'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const props = withDefaults(
  defineProps<{
    vertical: string
    variant?: 'a' | 'b'
    pagetype?: 'article' | 'guide'
    /** Plural name of the category (guides know it); fetched from the category otherwise. */
    categorytitle?: string
  }>(),
  { variant: 'a', pagetype: 'article', categorytitle: undefined }
)

const { t, locale } = useI18n()
const { fetchCategoryById } = useCategories()
const titleId = `top-rated-inset-${useId()}`
const rankingPolicyPath = computed(() =>
  resolveLocalizedRoutePath('ranking-and-listing', locale.value)
)

// The render day is read on the server and kept in the payload: no hydration mismatch at midnight.
const { data: header } = await useAsyncData<{ name: string; day: string }>(
  () => `top-rated-inset-category:${props.vertical}:${props.categorytitle ?? ''}`,
  async () => {
    const day = new Intl.DateTimeFormat(locale.value, {
      day: 'numeric',
      month: 'long',
      year: 'numeric',
      timeZone: 'Europe/Paris',
    }).format(new Date())
    if (props.categorytitle?.trim()) {
      return { name: props.categorytitle.trim(), day }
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
  { getCachedData: getLazyHydrationCachedData }
)

const category = computed(() => header.value?.name || '')

// Charter (docs/design/ton-editorial.md): a title is "the name of a thing, not a slogan"; E1 asks for a
// figure with its unit, source and date rather than a qualifier (the lead under the title).
const title = computed(() =>
  category.value
    ? t('topRatedInset.title', { category: category.value })
    : t('topRatedInset.titleNoCategory')
)
// Charter, "Boutons et libellés": 1 to 4 words; the title above names the category.
const seeAllLabel = computed(() => t('topRatedInset.seeAll'))

const formatCount = (value: number) =>
  new Intl.NumberFormat(locale.value).format(value)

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
.top-rated-inset
  margin: var(--space-24) 0

  // No product (no rated product with an offer): no box, no margin, no orphan heading.
  &:not(:has(.list-product-grid))
    display: none

  // The frame only exists when the grid has cards: an empty inset leaves no box.
  :deep(.guide-product-grid:has(.list-product-grid))
    margin: 0
    padding: var(--space-16)
    background: rgb(var(--v-theme-surface-muted))
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-card)

  :deep(.guide-product-grid:not(:has(.list-product-grid)))
    display: none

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

// A: one row of 3 compact cards that scrolls sideways; the next card peeks out (one card and a
// part under 560 px, two from 560 px). No compare button: the model name gets its width.
.top-rated-inset--a
  container: top-rated-inset / inline-size

.top-rated-inset--a :deep(.list-product-card__compare)
  display: none

.top-rated-inset--a :deep(.list-product-card__body)
  padding-right: 0

.top-rated-inset--a :deep(.list-product-grid)
  grid-template-columns: none
  grid-auto-flow: column
  grid-auto-columns: 86%
  gap: var(--space-12)
  overflow-x: auto
  overscroll-behavior-x: contain
  scroll-snap-type: x mandatory
  padding-bottom: var(--space-4)

.top-rated-inset--a :deep(.list-product-grid__cell)
  scroll-snap-align: start

@container top-rated-inset (min-width: 560px)
  .top-rated-inset--a :deep(.list-product-grid)
    grid-auto-columns: calc((100% - var(--space-12)) / 2)
</style>
