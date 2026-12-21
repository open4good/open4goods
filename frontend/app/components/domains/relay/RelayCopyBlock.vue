<template>
  <v-card
    class="relay-copy-block"
    variant="outlined"
    rounded="lg"
    data-testid="relay-copy-block"
  >
    <v-card-title class="relay-copy-block__header text-wrap">
      <h2 :id="titleId" class="relay-copy-block__title text-title-large">
        {{ title }}
      </h2>
      <v-btn
        class="relay-copy-block__button"
        variant="outlined"
        color="action-secondary"
        :prepend-icon="mdiContentCopy"
        data-testid="relay-copy-button"
        @click="copyLines"
      >
        {{ buttonLabel }}
      </v-btn>
    </v-card-title>
    <v-card-text>
      <ol class="relay-copy-block__lines" :aria-labelledby="titleId">
        <li v-for="(line, index) in lines" :key="index">{{ line }}</li>
      </ol>
      <p
        class="relay-copy-block__status"
        role="status"
        aria-live="polite"
        data-testid="relay-copy-status"
      >
        {{ statusMessage }}
      </p>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import { mdiContentCopy } from '@mdi/js'
import { computed, ref } from 'vue'

const props = defineProps<{
  title: string
  lines: readonly string[]
  buttonLabel: string
  copiedLabel: string
  failedLabel: string
}>()

const titleId = 'relay-copy-block-title'
const status = ref<'idle' | 'copied' | 'failed'>('idle')

const statusMessage = computed(() => {
  if (status.value === 'copied') {
    return props.copiedLabel
  }
  return status.value === 'failed' ? props.failedLabel : ''
})

// The lines stay plain, selectable text: when the Clipboard API is missing or
// refused, the visitor copies them by hand.
const copyLines = async () => {
  try {
    if (!navigator.clipboard?.writeText) {
      throw new Error('Clipboard API unavailable')
    }
    await navigator.clipboard.writeText(props.lines.join('\n'))
    status.value = 'copied'
  } catch {
    status.value = 'failed'
  }
}
</script>

<style scoped lang="sass">
.relay-copy-block__header
  display: flex
  flex-wrap: wrap
  align-items: center
  justify-content: space-between
  gap: 12px

.relay-copy-block__title
  margin: 0

.relay-copy-block__lines
  padding-left: 1.25rem
  line-height: 1.6
  user-select: text

  li + li
    margin-top: 6px

.relay-copy-block__status
  min-height: 1.5em
  margin: 12px 0 0
  color: rgb(var(--v-theme-text-neutral-secondary))
</style>
