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
  margin: var(--space-24) 0
  padding: var(--space-16)
  border-radius: var(--radius-card, 8px)
  background: rgb(var(--v-theme-surface-primary-050))
  text-align: center

.key-figure__value
  margin: 0
  font-size: var(--font-size-title-1)
  font-weight: 700
  line-height: 1.2
  color: rgb(var(--v-theme-accent-primary-highlight))
  overflow-wrap: anywhere

.key-figure__caption
  display: flex
  flex-direction: column
  gap: var(--space-4)
  margin-top: var(--space-8)

.key-figure__label
  color: rgb(var(--v-theme-text-primary))

.key-figure__source
  font-size: var(--font-size-small)
  color: rgb(var(--v-theme-text-secondary))
</style>
