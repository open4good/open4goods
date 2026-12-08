<template>
  <section class="impact-score-available-criteria">
    <header class="impact-score-available-criteria__header">
      <v-chip
        class="impact-score-available-criteria__eyebrow"
        color="accent-primary-highlight"
        variant="tonal"
      >
        {{ t('impactScorePage.availableCriteria.eyebrow') }}
      </v-chip>
      <h2 class="impact-score-available-criteria__title">
        {{ t('impactScorePage.availableCriteria.title') }}
      </h2>
      <p class="impact-score-available-criteria__subtitle">
        {{ t('impactScorePage.availableCriteria.subtitle') }}
      </p>
    </header>

    <ImpactScoreCriteriaPanel :columns="{ sm: 4, md: 4, lg: 4 }" />
  </section>
</template>

<script setup lang="ts">
import ImpactScoreCriteriaPanel from '~/components/impact-score/ImpactScoreCriteriaPanel.vue'

const { t } = useI18n()
</script>

<style scoped>
.impact-score-available-criteria {
  display: grid;
  gap: var(--space-24);
}

.impact-score-available-criteria__header {
  display: grid;
  gap: var(--space-12);
}

.impact-score-available-criteria__eyebrow {
  width: fit-content;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  font-weight: 700;
}

.impact-score-available-criteria__title {
  margin: 0;
  font-size: var(--font-size-title-2);
  color: rgb(var(--v-theme-text-primary));
}

.impact-score-available-criteria__subtitle {
  margin: 0;
  color: rgb(var(--v-theme-text-secondary));
}
</style>
