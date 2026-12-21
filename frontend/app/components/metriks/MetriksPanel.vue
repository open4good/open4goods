<script setup lang="ts">
/**
 * Card frame of the /metriks pages (GOU-4828): border, radius, padding and background around the tables, lists and
 * texts a page writes itself. Class, test id and other attributes land on the card. Rendered by /metriks only, so its
 * styles go to the `styles-admin` sheet.
 */
</script>

<template>
  <v-card class="metriks-panel" flat>
    <slot />
  </v-card>
</template>

<style scoped lang="sass">
.metriks-panel
  padding: var(--space-16, 16px) var(--space-20, 20px)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: 16px
  background: rgb(var(--v-theme-surface-card))
</style>
