<template>
  <div class="doc-browser-filters">
    <div class="doc-browser-filters__header">
      <h3 class="text-title-large font-weight-semibold">
        {{ t('docs.search.filtersTitle') }}
      </h3>
      <v-progress-circular
        v-if="searchPending"
        indeterminate
        size="20"
        width="2"
        color="primary"
        :aria-label="t('docs.search.loading')"
      />
    </div>

    <div class="doc-browser-filters__results" aria-live="polite" role="status">
      {{ t('docs.search.results', { count: resultCount }) }}
    </div>

    <div v-if="tagFilterEnabled" class="doc-browser-filters__tags">
      <p class="text-body-medium font-weight-semibold mb-2">
        {{ t('docs.search.tagsLabel') }}
      </p>
      <v-chip-group
        v-model="internalSelectedTags"
        multiple
        column
        class="doc-browser-filters__chips"
      >
        <v-chip
          v-for="tag in tags"
          :key="tag"
          :value="tag"
          class="doc-browser-filters__chip"
          size="small"
          variant="tonal"
          color="primary"
          :filter="designV1Enabled"
        >
          {{ tag }}
        </v-chip>
      </v-chip-group>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
const props = defineProps<{
  tags: string[]
  selectedTags: string[]
  tagFilterEnabled: boolean
  resultCount: number
  searchPending: boolean
}>()

const emit = defineEmits<{
  (event: 'update:selectedTags', value: string[]): void
}>()

const { t } = useI18n()
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

const internalSelectedTags = computed({
  get: () => props.selectedTags,
  set: value => emit('update:selectedTags', value),
})
</script>

<style scoped>
.doc-browser-filters {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 0.75rem;
  margin-bottom: 1rem;
}

.doc-browser-filters__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.doc-browser-filters__results {
  color: rgb(var(--v-theme-text-neutral-secondary));
}

/* DA v1 (GOU-4210, same rule as the card tags of GOU-4211): a selected tag takes `primary`, a fill (#00DE9F),
   never text; it reads `text.secondary` and shows its check (`filter`), so the selection never rests on colour. */
.v-theme--nudger-v1 .doc-browser-filters__chip,
.v-theme--dark-v1 .doc-browser-filters__chip {
  color: rgb(var(--v-theme-text-neutral-secondary)) !important;
}
</style>
