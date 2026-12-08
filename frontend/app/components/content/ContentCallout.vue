<template>
  <aside
    class="content-callout"
    :class="`content-callout--${variant}`"
    :aria-labelledby="titleId"
  >
    <p :id="titleId" class="content-callout__title">{{ title }}</p>
    <div class="content-callout__body">
      <slot />
    </div>
    <p v-if="$slots.footer" class="content-callout__footer">
      <slot name="footer" />
    </p>
  </aside>
</template>

<script setup lang="ts">
import { useId } from 'vue'

/** Boxed block of a Markdown body (blog and guides): titled frame shared by `::key-takeaways` and `::our-pick`. */
defineProps<{
  title: string
  variant: 'key-takeaways' | 'our-pick'
}>()

const titleId = `content-callout-${useId()}`
</script>

<style scoped lang="sass">
.content-callout
  margin: var(--space-24) 0
  padding: var(--space-16)
  border-left: 4px solid rgb(var(--v-theme-accent-primary-highlight))
  border-radius: var(--radius-card, 8px)
  background: rgb(var(--v-theme-surface-primary-050))
  color: rgb(var(--v-theme-text-primary))

  &--our-pick
    border-left-color: rgb(var(--v-theme-accent-supporting))

.content-callout__title
  margin: 0 0 var(--space-8)
  font-weight: 700

.content-callout__body
  > :deep(:first-child)
    margin-top: 0

  > :deep(:last-child)
    margin-bottom: 0

.content-callout__footer
  margin: var(--space-12) 0 0
  font-size: var(--font-size-small)
  color: rgb(var(--v-theme-text-secondary))
</style>
