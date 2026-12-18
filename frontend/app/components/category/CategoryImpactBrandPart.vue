<template>
  <!-- Brand part of the ImpactScore (GOU-4409, study GOU-3874 § 7): one block per
       active brand criterion of the category, from impactScoreConfig.brandCriteria. -->
  <div class="category-brand-part" data-test="category-brand-part">
    <div
      v-for="source in sources"
      :key="source.key"
      class="category-brand-part__source"
      data-test="category-brand-part-source"
    >
      <p>
        {{
          t('components.impactScore.brandPart.method.intro', {
            category: categoryLabel,
            source: source.label,
          })
        }}
      </p>
      <p v-if="source.edition" data-test="category-brand-part-edition">
        {{
          t('components.impactScore.brandPart.method.source', {
            source: source.label,
            edition: source.edition,
          })
        }}
        <template v-if="source.publishedAt">
          <time :datetime="source.publishedAt.iso">{{
            t('components.impactScore.brandPart.method.publishedAt', {
              date: source.publishedAt.label,
            })
          }}</time>
        </template>
        <a
          v-if="source.url"
          :href="source.url"
          target="_blank"
          rel="noopener"
          class="category-brand-part__link"
          data-test="category-brand-part-link"
          >{{ t('components.impactScore.brandPart.method.sourceLink') }}</a
        >
      </p>
      <p v-else data-test="category-brand-part-no-edition">
        {{
          t('components.impactScore.brandPart.method.noEdition', {
            source: source.label,
            category: categoryLabel,
          })
        }}
      </p>
      <ul class="category-brand-part__rules">
        <li>{{ t('components.impactScore.brandPart.method.indicator') }}</li>
        <li v-if="source.weight" data-test="category-brand-part-weight">
          {{
            t('components.impactScore.brandPart.method.weight', {
              weight: source.weight,
            })
          }}
        </li>
        <li>
          {{ t('components.impactScore.brandPart.method.normalisation') }}
        </li>
        <li>{{ t('components.impactScore.brandPart.method.exclusions') }}</li>
        <li>{{ t('components.impactScore.brandPart.method.bias') }}</li>
        <li>{{ t('components.impactScore.brandPart.method.coverage') }}</li>
      </ul>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { toBrandSourceDate } from '~/utils/_brand-source-date'
import { toExternalHttpUrl } from '~/utils/_external-url'
import {
  barometerEditionYear,
  formatBrandPartShare,
} from '~/utils/_impact-score-brand-part'
import type { ImpactScoreBrandSourceDto } from '~~/shared/api-client'

const props = defineProps<{
  brandCriteria: ImpactScoreBrandSourceDto[]
  categoryLabel: string
}>()

const { t, te, locale } = useI18n()

const sourceLabel = (source: string | undefined): string => {
  const key = `components.impactScore.brandPart.sources.${source}`
  return source && te(key) ? t(key) : (source ?? '')
}

const sources = computed(() =>
  props.brandCriteria.map((entry, index) => {
    const edition = entry.edition?.trim()
    return {
      key: entry.criterion ?? String(index),
      label: sourceLabel(entry.source),
      edition: edition
        ? t('components.impactScore.brandPart.editionYear', {
            year: barometerEditionYear(edition, entry.publishedAt),
          })
        : null,
      publishedAt: edition
        ? toBrandSourceDate(entry.publishedAt, locale.value)
        : null,
      url: edition ? toExternalHttpUrl(entry.url) : null,
      weight: formatBrandPartShare(entry.weight, locale.value),
    }
  })
)
</script>

<style scoped>
.category-brand-part {
  display: grid;
  gap: var(--space-24, 1.5rem);
}

.category-brand-part__source {
  display: grid;
  gap: var(--space-12, 0.75rem);
}

.category-brand-part__source p {
  margin: 0;
}

.category-brand-part__link {
  margin-left: 0.25rem;
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
}

.category-brand-part__rules {
  display: grid;
  gap: var(--space-8, 0.5rem);
  margin: 0;
  padding-left: var(--space-16, 1rem);
}
</style>
