<template>
  <!-- Brands rated in the category (GOU-4664), from front-api GET /brands?verticalId=,
       in its order (rank, then name). A brand links to its page only through the
       slug front-api gives: never a slug built from the name. The {{ ' ' }} keep
       the spaces that Vue drops between tags separated by a newline. -->
  <div class="category-brand-ranking" data-test="category-brand-ranking">
    <p class="category-brand-ranking__intro">
      {{ t('category.ecoscorePage.brands.intro') }}
      <template v-if="minRatedProducts">
        {{
          t('category.ecoscorePage.brands.threshold', {
            min: minRatedProducts,
          })
        }}
      </template>
    </p>
    <ol
      class="category-brand-ranking__list"
      role="list"
      :aria-label="t('category.ecoscorePage.brands.listLabel')"
    >
      <li
        v-for="entry in entries"
        :key="entry.key"
        :value="entry.rank ?? undefined"
        class="category-brand-ranking__item"
        data-test="category-brand-ranking-item"
      >
        <span v-if="entry.rank" class="category-brand-ranking__rank"
          >{{ entry.rank }}.</span
        >
        {{ ' ' }}
        <NuxtLink
          v-if="entry.href"
          :to="entry.href"
          class="category-brand-ranking__link"
          data-test="category-brand-ranking-link"
          >{{ entry.name }}</NuxtLink
        >
        <span v-else class="category-brand-ranking__name">{{
          entry.name
        }}</span>
        {{ ' ' }}
        <span v-if="entry.score" class="category-brand-ranking__score">{{
          entry.score
        }}</span>
      </li>
    </ol>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BrandRankingEntryDto } from '~~/shared/api-client'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const props = defineProps<{
  brands: BrandRankingEntryDto[]
  /** Rated products a brand needs to hold a score (`BrandRankingDto.minRatedProducts`). */
  minRatedProducts?: number | null
}>()

const { t, locale } = useI18n()

// Two decimals, the precision front-api ranks on: with one, "2. X 12,4" then
// "3. Y 12,4" would contradict "same score, same rank". Fixed fraction digits
// and locale: same string on the server and the client.
const scoreFormat = computed(
  () =>
    new Intl.NumberFormat(locale.value, {
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    })
)

const entries = computed(() =>
  props.brands
    .map((entry, index) => {
      const name = entry.name?.trim() ?? ''
      const slug = entry.slug?.trim() ?? ''
      const average = entry.average
      return {
        key: slug || `${name}-${index}`,
        name,
        rank: typeof entry.rank === 'number' ? entry.rank : null,
        href: slug
          ? resolveLocalizedRoutePath('marques-slug', locale.value, { slug })
          : null,
        score:
          typeof average === 'number' && Number.isFinite(average)
            ? t('category.ecoscorePage.brands.score', {
                score: scoreFormat.value.format(average),
              })
            : null,
      }
    })
    .filter(entry => entry.name.length > 0)
)
</script>

<style scoped>
.category-brand-ranking {
  display: grid;
  gap: var(--space-16, 1rem);
}

.category-brand-ranking__intro {
  margin: 0;
}

.category-brand-ranking__list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
  gap: var(--space-8, 0.5rem) var(--space-24, 1.5rem);
  margin: 0;
  padding: 0;
  list-style: none;
}

.category-brand-ranking__item {
  display: flex;
  align-items: baseline;
  gap: var(--space-8, 0.5rem);
  min-width: 0;
}

.category-brand-ranking__rank,
.category-brand-ranking__score {
  color: rgb(var(--v-theme-text-secondary));
  font-variant-numeric: tabular-nums;
}

/* Same width for "9." and "10.": the names start on one line. */
.category-brand-ranking__rank {
  min-width: 3ch;
  text-align: right;
}

.category-brand-ranking__link {
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
  overflow-wrap: anywhere;
}

.category-brand-ranking__name {
  overflow-wrap: anywhere;
}

.category-brand-ranking__score {
  margin-left: auto;
  white-space: nowrap;
}
</style>
