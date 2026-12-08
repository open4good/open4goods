<template>
  <section class="impact-score-docs">
    <div class="impact-score-docs__header">
      <h2 class="text-headline-small font-weight-bold">
        {{ t('impactScorePage.docs.title') }}
      </h2>
      <p class="text-body-large text-medium-emphasis">
        {{ t('impactScorePage.docs.description') }}
      </p>
    </div>

    <DocCardsBrowser
      :prefilter-tags="['impact-score']"
      group-by="directory"
      sort="weight"
      :search-enabled="true"
      :tag-filter-enabled="true"
    />
  </section>
</template>

<script setup lang="ts">
import DocCardsBrowser from '~/components/docs/DocCardsBrowser.vue'

const { t } = useI18n()
</script>

<style scoped>
.impact-score-docs {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-24);
}

.impact-score-docs__header {
  display: grid;
  gap: var(--space-8);
}
</style>
