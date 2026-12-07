<script setup lang="ts">
import { mdiCheck, mdiContentCopy } from '@mdi/js'
import { useClipboard } from '@vueuse/core'

/**
 * Read-only value (install URL, command or config snippet) rendered as SSR
 * text with a copy-to-clipboard button. Line breaks and indentation are kept
 * and long lines wrap, so the whole value stays visible on a phone.
 */
const props = defineProps<{
  /** Text shown and copied as is */
  value: string
  /** Visible label above the value */
  label: string
}>()

const { t } = useI18n()
const { copy, copied } = useClipboard({ legacy: true })
</script>

<template>
  <div class="ai-copy-field">
    <div class="ai-copy-field__header">
      <span class="ai-copy-field__label text-body-small">{{
        props.label
      }}</span>
      <v-btn
        class="ai-copy-field__button"
        size="small"
        variant="tonal"
        :prepend-icon="copied ? mdiCheck : mdiContentCopy"
        :aria-label="
          t('aiAssistantPage.copy.ariaLabel', { label: props.label })
        "
        @click="copy(props.value)"
      >
        {{
          copied
            ? t('aiAssistantPage.copy.copied')
            : t('aiAssistantPage.copy.action')
        }}
      </v-btn>
    </div>
    <pre
      class="ai-copy-field__value"
      data-testid="ai-copy-field-value"
    ><code>{{ props.value }}</code></pre>
    <span class="ai-copy-field__status" aria-live="polite">
      {{ copied ? t('aiAssistantPage.copy.copied') : '' }}
    </span>
  </div>
</template>

<style scoped lang="sass">
.ai-copy-field
  display: flex
  flex-direction: column
  gap: 4px

.ai-copy-field__header
  display: flex
  align-items: center
  justify-content: space-between
  gap: 8px

.ai-copy-field__label
  font-weight: 600

.ai-copy-field__button
  flex: 0 0 auto
  text-transform: none

.ai-copy-field__value
  margin: 0
  padding: 8px 12px
  border: thin solid rgba(var(--v-border-color), var(--v-border-opacity))
  border-radius: 8px
  background: rgba(var(--v-theme-on-surface), 0.04)
  font-size: 0.8125rem
  line-height: 1.5
  white-space: pre-wrap
  overflow-wrap: anywhere

.ai-copy-field__status
  position: absolute
  width: 1px
  height: 1px
  overflow: hidden
  clip: rect(0, 0, 0, 0)
  white-space: nowrap
</style>
