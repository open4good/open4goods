<template>
  <figure v-if="value" class="key-figure">
    <p class="key-figure__value">{{ value }}</p>
    <figcaption class="key-figure__caption">
      <span v-if="label" class="key-figure__label">{{ label }}</span>
      <span v-if="sourceText" class="key-figure__source">{{ sourceText }}</span>
    </figcaption>
  </figure>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

/** `::key-figure{value label source date}` block: one highlighted figure with its source. */
const props = withDefaults(
  defineProps<{
    value?: string
    label?: string
    source?: string
    date?: string
  }>(),
  { value: '', label: '', source: '', date: '' }
)

const { t } = useI18n()

const sourceText = computed(() => {
  const source = [props.source, props.date].filter(Boolean).join(', ')
  return source ? t('docs.blocks.keyFigure.source', { source }) : ''
})
</script>

<style scoped lang="sass">
.key-figure
  margin: 1.5rem 0
  padding: 1rem 1.25rem
  border-radius: 8px
  background: rgb(var(--v-theme-surface-primary-050))
  text-align: center

.key-figure__value
  margin: 0
  font-size: 2.25rem
  font-weight: 700
  line-height: 1.2
  color: rgb(var(--v-theme-accent-primary-highlight))
  overflow-wrap: anywhere

.key-figure__caption
  display: flex
  flex-direction: column
  gap: 0.25rem
  margin-top: 0.5rem

.key-figure__label
  color: rgb(var(--v-theme-text-neutral-strong))

.key-figure__source
  font-size: 0.875rem
  color: rgb(var(--v-theme-text-neutral-secondary))
</style>
