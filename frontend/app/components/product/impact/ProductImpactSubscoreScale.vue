<template>
  <section
    v-if="importance || bounds || grades.length"
    class="impact-subscore-scale"
    data-test="subscore-scale"
  >
    <template v-if="importance">
      <h5 class="impact-subscore-scale__title">
        {{ t('product.impact.importanceTitle', { scoreName: score.label }) }}
      </h5>
      <p>{{ importance }}</p>
    </template>
    <template v-if="bounds || grades.length">
      <h5 class="impact-subscore-scale__title">
        {{ t('components.impactScore.v3.scale.title') }}
      </h5>
      <p v-if="bounds">{{ bounds }}</p>
      <table v-else class="impact-subscore-scale__grades">
        <thead class="d-sr-only">
          <tr>
            <th scope="col">{{ score.label }}</th>
            <th scope="col">{{ t('components.impactScore.v3.scale.note') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="{ grade, on20 } in grades" :key="grade">
            <th scope="row">{{ grade }}</th>
            <td>{{ n(on20) }}/20</td>
          </tr>
        </tbody>
      </table>
      <p>
        {{
          t('components.impactScore.v3.scale.fixed', {
            version: score.frozen?.version,
          })
        }}
      </p>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ScoreView } from './impact-types'
import { formatScaleBounds, resolveScaleGrades } from '~/utils/_impact-score-v3'

/** Scale of a criterion in version 3, as the API freezes it (GOU-5826). Without scale, nothing is described. */
const props = defineProps<{ score: ScoreView }>()

const { t, n, locale } = useI18n()

const importance = computed(
  () => props.score.importanceDescription?.trim() ?? ''
)
const bounds = computed(() =>
  formatScaleBounds(props.score.frozen?.config, {
    t,
    n,
    locale: locale.value,
    unit: props.score.frozen?.unit,
  })
)
const grades = computed(() => resolveScaleGrades(props.score.frozen?.config))
</script>

<style scoped>
.impact-subscore-scale {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 1rem;
  border-radius: 18px;
  font-size: 0.9rem;
  line-height: 1.6;
  color: rgb(var(--v-theme-text-secondary));
  background: rgba(var(--v-theme-surface-glass), 0.9);
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.05);
}

.impact-subscore-scale p {
  max-width: var(--layout-reading-max-width);
  margin: 0;
}

.impact-subscore-scale__title {
  margin: 0;
  font-size: 0.95rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
}

.impact-subscore-scale__grades {
  width: 100%;
  border-collapse: collapse;
}

.impact-subscore-scale__grades :is(th, td) {
  padding: 0.25rem 0;
  text-align: left;
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle));
}

.impact-subscore-scale__grades td {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
</style>
