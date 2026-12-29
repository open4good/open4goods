<template>
  <nav
    class="category-pagination"
    :aria-label="t('category.pagination.ariaLabel')"
  >
    <!--
      Plain links with the classes of `v-btn` (GOU-5558, GOU-5588): up to 20 per page. `aria-current` is always given:
      without it, RouterLink marks every page as the current one, as it compares the path without `?page=N`.
    -->
    <ul class="category-pagination__list">
      <li v-if="current > 1">
        <NuxtLink
          :to="buildTo(current - 1)"
          :prefetch="false"
          rel="prev"
          class="v-btn v-btn--icon v-btn--density-comfortable v-btn--size-default v-btn--variant-text"
          :aria-current="undefined"
          :aria-label="t('category.pagination.previous')"
        >
          <span class="v-btn__overlay" />
          <span class="v-btn__content">
            <i class="v-icon notranslate v-icon--size-default">
              <svg
                class="v-icon__svg"
                xmlns="http://www.w3.org/2000/svg"
                viewBox="0 0 24 24"
                role="img"
                aria-hidden="true"
              >
                <path :d="mdiChevronLeft" />
              </svg>
            </i>
          </span>
        </NuxtLink>
      </li>
      <li v-for="(item, index) in items" :key="`${item}-${index}`">
        <span v-if="item === null" class="category-pagination__ellipsis">
          …
        </span>
        <NuxtLink
          v-else
          :to="buildTo(item)"
          :prefetch="false"
          class="v-btn v-btn--density-comfortable v-btn--size-default category-pagination__page"
          :class="
            item === current
              ? 'v-btn--variant-flat bg-primary'
              : 'v-btn--variant-text'
          "
          :aria-current="item === current ? 'page' : undefined"
          :aria-label="t('category.pagination.page', { page: item })"
        >
          <span class="v-btn__overlay" />
          <span class="v-btn__content">{{ item }}</span>
        </NuxtLink>
      </li>
      <li v-if="current < length">
        <NuxtLink
          :to="buildTo(current + 1)"
          :prefetch="false"
          rel="next"
          class="v-btn v-btn--icon v-btn--density-comfortable v-btn--size-default v-btn--variant-text"
          :aria-current="undefined"
          :aria-label="t('category.pagination.next')"
        >
          <span class="v-btn__overlay" />
          <span class="v-btn__content">
            <i class="v-icon notranslate v-icon--size-default">
              <svg
                class="v-icon__svg"
                xmlns="http://www.w3.org/2000/svg"
                viewBox="0 0 24 24"
                role="img"
                aria-hidden="true"
              >
                <path :d="mdiChevronRight" />
              </svg>
            </i>
          </span>
        </NuxtLink>
      </li>
    </ul>
  </nav>
</template>

<script setup lang="ts">
import { mdiChevronLeft, mdiChevronRight } from '@mdi/js'
import type { RouteLocationRaw } from 'vue-router'
import { buildPaginationItems } from '~/utils/_pagination-items'

const props = defineProps<{
  length: number
  /** Current page, 1-based. */
  current: number
  /** Builds the crawlable target (`?page=N`) of a page. */
  buildTo: (page: number) => RouteLocationRaw
}>()

const { t } = useI18n()

const items = computed(() => buildPaginationItems(props.length, props.current))
</script>

<style scoped lang="sass">
.category-pagination
  display: flex
  justify-content: center

.category-pagination__list
  display: flex
  flex-wrap: wrap
  justify-content: center
  align-items: center
  gap: var(--space-4)
  list-style: none
  margin: 0
  padding: 0

.category-pagination__page
  min-width: 40px

.category-pagination__ellipsis
  padding-inline: var(--space-8)
</style>
