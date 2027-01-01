<template>
  <span
    class="product-color-swatch"
    :class="{ 'product-color-swatch--unknown': !tint }"
    :style="tint ? { '--product-color-swatch-tint': tint } : undefined"
    role="img"
    :aria-label="label"
    :title="label"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { resolveProductColorTint } from '~/utils/_product-color-tint'

/**
 * Colour dot of a phone (GOU-5763): drawing only, the parent holds the link or the button. An unknown colour is a
 * dashed empty dot, never a guessed tint.
 */
const props = defineProps<{
  /** `COLOR` code of the attribute (`BLUE`), `null` when unknown. */
  color: string | null
  /** French shade of the titles (`bleu nuit`): its own tint when it has one, else the tint of `color`. */
  shade?: string | null
  /** Colour in the language of the page: accessible name and tooltip. */
  label: string
}>()

const tint = computed(() => resolveProductColorTint(props.color, props.shade))
</script>

<style scoped lang="sass">
.product-color-swatch
  display: inline-block
  flex-shrink: 0
  width: 1.25rem
  height: 1.25rem
  background: var(--product-color-swatch-tint)
  // The ring keeps a white dot visible in light, a dark one in the dark theme.
  border: 1px solid rgb(var(--v-theme-border-control))
  border-radius: 50%
  // The dot is the information: keep it when the browser forces its colours.
  forced-color-adjust: none

  &--unknown
    background: transparent
    border-style: dashed
</style>
