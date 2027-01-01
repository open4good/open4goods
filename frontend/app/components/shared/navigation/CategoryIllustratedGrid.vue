<template>
  <nav
    v-if="items.length"
    class="category-illustrated-grid"
    v-bind="cutoutAttrs"
    :aria-label="ariaLabel ?? t('components.categoryIllustratedGrid.ariaLabel')"
  >
    <ul class="category-illustrated-grid__list">
      <li v-for="item in items" :key="item.url">
        <NuxtLink :to="item.url" class="category-illustrated-grid__card">
          <span class="category-illustrated-grid__media" aria-hidden="true">
            <img
              v-if="item.cutout"
              class="category-illustrated-grid__cutout"
              :src="item.cutout.src"
              alt=""
              :width="item.cutout.width"
              :height="item.cutout.height"
              decoding="async"
            />
            <img
              v-else-if="item.image"
              :src="item.image"
              alt=""
              width="72"
              height="72"
              decoding="async"
            />
            <v-icon v-else :icon="item.icon" size="32" />
          </span>
          <span class="category-illustrated-grid__label">{{ item.title }}</span>
        </NuxtLink>
      </li>
    </ul>
  </nav>
</template>

<script setup lang="ts">
// Illustrated grid of the rated categories (DA phase 4, C2, GOU-4707): one server-rendered link per enabled
// vertical, for /categories (lot 4), the empty search state (lot 5) and the home page (lot 7). It takes the
// verticals the page already loads and makes no call of its own.
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { resolveEcoscorePath } from '~~/shared/utils/localized-routes'
import { isRatedVertical } from '~/utils/rated-verticals'

type CategoryIllustratedGridVertical = Pick<
  VerticalConfigDto,
  | 'id'
  | 'enabled'
  | 'order'
  | 'verticalHomeUrl'
  | 'verticalHomeTitle'
  | 'imageSmall'
  | 'mdiIcon'
>

const props = defineProps<{
  verticals: readonly CategoryIllustratedGridVertical[]
  ariaLabel?: string
  /** Links to the method page of each category instead of the category itself (/impact-score, GOU-5335). */
  toMethodPages?: boolean
  /**
   * Tiles of the "Vitrine" home page (GOU-5944): a cut-out product by vertical id, the usual image or icon
   * without one. The tiles are styled by HomeVitrineBanner.vue, so that the other pages load neither image nor style.
   */
  cutoutOf?: (
    verticalId: string | undefined
  ) => { src: string; width: number; height: number } | undefined
}>()

const { t, locale } = useI18n()

const resolveUrl = (verticalHomeUrl: string | undefined): string =>
  (props.toMethodPages && resolveEcoscorePath(verticalHomeUrl, locale.value)) ||
  `/${verticalHomeUrl?.trim().replace(/^\/+/, '')}`

// A vertical left out of the order goes last, as in the prototype (GOU-4593).
const UNORDERED = Number.MAX_SAFE_INTEGER

// Rated means enabled: a disabled vertical (hidden launch) or one without a home page is left out
// (`isRatedVertical`, shared with the pages that put a heading above the grid).
const items = computed(() =>
  props.verticals
    .filter(isRatedVertical)
    .map(vertical => ({
      id: vertical.id,
      order: vertical.order ?? UNORDERED,
      url: resolveUrl(vertical.verticalHomeUrl),
      title: vertical.verticalHomeTitle?.trim(),
      cutout: props.cutoutOf?.(vertical.id),
      image: vertical.imageSmall,
      icon: vertical.mdiIcon || 'mdi-shape-outline',
    }))
    .sort((a, b) => a.order - b.order)
)

// Read by the grid of HomeVitrineBanner.vue: one row, or two balanced ones.
const cutoutAttrs = computed(() =>
  props.cutoutOf
    ? {
        style: {
          '--category-count': items.value.length,
          '--category-half': Math.ceil(items.value.length / 2),
        },
      }
    : {}
)
</script>

<style scoped lang="sass">
// Styles kept in the component: Nuxt inlines them in the server render of the page that renders it
// (CTO condition 3 of GOU-4593, no global sheet).
.category-illustrated-grid
  &__list
    display: grid
    grid-template-columns: repeat(3, minmax(0, 1fr))
    gap: var(--space-8)
    margin: 0
    padding: 0
    list-style: none

  &__card
    display: flex
    flex-direction: column
    align-items: center
    gap: var(--space-4)
    height: 100%
    padding: var(--space-8) var(--space-4) var(--space-12)
    border: 1px solid rgb(var(--v-theme-border-subtle))
    border-radius: var(--radius-card, 16px)
    background: rgb(var(--v-theme-surface-card))
    color: rgb(var(--v-theme-text-primary))
    text-align: center
    text-decoration: none
    transition: box-shadow var(--duration-short) var(--ease-standard)

    &:hover
      box-shadow: var(--shadow-2, 0 4px 12px rgba(var(--v-theme-shadow-primary-600), 0.1))

    &:focus-visible
      outline: 2px solid rgb(var(--v-theme-focus-ring))
      outline-offset: 2px

  &__media
    display: grid
    place-items: center
    width: 56px
    height: 56px
    color: rgb(var(--v-theme-text-accent))

    img
      width: 100%
      height: 100%
      object-fit: contain

  &__label
    font-size: var(--font-size-small)
    font-weight: 600
    line-height: 1.25

@media (min-width: 600px)
  .category-illustrated-grid__list
    grid-template-columns: repeat(auto-fill, minmax(120px, 1fr))
    gap: var(--space-12)

@media (min-width: 1200px)
  .category-illustrated-grid__list
    grid-template-columns: repeat(9, minmax(0, 1fr))

  .category-illustrated-grid__media
    width: 72px
    height: 72px
</style>
