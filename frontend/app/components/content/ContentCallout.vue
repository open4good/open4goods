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
  margin: 1.5rem 0
  padding: 1rem 1.25rem
  border-left: 4px solid rgb(var(--v-theme-accent-primary-highlight))
  border-radius: 8px
  background: rgb(var(--v-theme-surface-primary-050))
  color: rgb(var(--v-theme-text-neutral-strong))

  &--our-pick
    border-left-color: rgb(var(--v-theme-accent-supporting))

.content-callout__title
  margin: 0 0 0.5rem
  font-weight: 700

.content-callout__body
  > :deep(:first-child)
    margin-top: 0

  > :deep(:last-child)
    margin-bottom: 0

.content-callout__footer
  margin: 0.75rem 0 0
  font-size: 0.875rem
  color: rgb(var(--v-theme-text-neutral-secondary))
</style>
