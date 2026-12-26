<template>
  <nav class="impact-score-toc" aria-labelledby="impact-score-toc-title">
    <p id="impact-score-toc-title" class="impact-score-toc__title">
      {{ t('impactScorePage.toc.title') }}
    </p>
    <ul class="impact-score-toc__list">
      <li v-for="item in items" :key="item.id">
        <a :href="`#${item.id}`" class="impact-score-toc__link">
          {{ item.label }}
        </a>
      </li>
    </ul>
  </nav>
</template>

<script setup lang="ts">
// « Sur cette page » of the method pages (DA phase 4, lot 8, GOU-5335): plain anchors, in the server HTML.
defineProps<{ items: { id: string; label: string }[] }>()

const { t } = useI18n()
</script>

<style scoped>
.impact-score-toc {
  padding-block: var(--space-8);
  border-bottom: 1px solid rgb(var(--v-theme-border-subtle));
}

.impact-score-toc__title {
  margin: 0;
  font-size: var(--font-size-small);
  font-weight: 600;
  color: rgb(var(--v-theme-text-secondary));
}

/* One scrolling row on a phone, never a wider page. */
.impact-score-toc__list {
  display: flex;
  gap: var(--space-4) var(--space-16);
  margin: 0;
  padding: 0;
  list-style: none;
  overflow-x: auto;
  white-space: nowrap;
  scrollbar-width: none;
}

.impact-score-toc__link {
  display: inline-flex;
  align-items: center;
  min-height: 32px;
  font-weight: 600;
  color: rgb(var(--v-theme-text-link));
}

/* Inside: the scrolling row clips an outer outline. */
.impact-score-toc__link:focus-visible {
  outline: 2px solid rgb(var(--v-theme-focus-ring));
  outline-offset: -2px;
}

/* Fixed columns: rows that wrap by text width change when the web font arrives and move the page (CLS 0.5). */
@media (min-width: 840px) {
  .impact-score-toc__list {
    display: grid;
    grid-template-columns: repeat(4, max-content);
    overflow: visible;
  }
}
</style>
