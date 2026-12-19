<template>
  <nav class="proto-vgrid" :aria-label="ariaLabel">
    <ul class="proto-vgrid__list">
      <li v-for="vertical in items" :key="vertical.id ?? vertical.verticalHomeUrl">
        <NuxtLink :to="`/${vertical.verticalHomeUrl}`" class="proto-vgrid__card">
          <span class="proto-vgrid__media" aria-hidden="true">
            <img
              v-if="vertical.imageSmall"
              :src="vertical.imageSmall"
              alt=""
              width="64"
              height="64"
              decoding="async"
            />
            <v-icon v-else :icon="vertical.mdiIcon || 'mdi-shape-outline'" size="32" />
          </span>
          <span class="proto-vgrid__label">{{ vertical.verticalHomeTitle }}</span>
        </NuxtLink>
      </li>
    </ul>
  </nav>
</template>

<script setup lang="ts">
// PROTOTYPE GOU-4593, NOT FOR MERGE. Illustrated grid of the rated categories, one entry per category, rendered
// on the server (crawlable links): home page (lot 7, Goulven's answer of 19/12) and category list (lot 4).
import { computed } from 'vue'

type ProtoVertical = {
  id?: string
  verticalHomeUrl?: string
  verticalHomeTitle?: string
  imageSmall?: string
  mdiIcon?: string
  order?: number
  enabled?: boolean
}

const props = withDefaults(
  defineProps<{ verticals: ProtoVertical[]; ariaLabel?: string }>(),
  { ariaLabel: 'Catégories notées' }
)

const items = computed(() =>
  props.verticals
    .filter(v => v?.verticalHomeUrl && v?.verticalHomeTitle && v.enabled !== false)
    .slice()
    .sort((a, b) => (a.order ?? 99) - (b.order ?? 99))
)
</script>

<style scoped lang="sass">
.proto-vgrid__list
  display: grid
  grid-template-columns: repeat(3, minmax(0, 1fr))
  gap: var(--space-8)
  margin: 0
  padding: 0
  list-style: none

.proto-vgrid__card
  display: flex
  flex-direction: column
  align-items: center
  gap: var(--space-4)
  height: 100%
  padding: var(--space-8) var(--space-4) var(--space-12)
  border: 1px solid rgb(var(--v-theme-border-subtle))
  border-radius: var(--radius-card, 16px)
  background: rgb(var(--v-theme-surface-card))
  color: rgb(var(--v-theme-text-primary))
  text-align: center
  text-decoration: none

  &:hover
    box-shadow: 0 4px 12px rgba(0, 43, 56, 0.1)

  &:focus-visible
    outline: 2px solid rgb(var(--v-theme-focus-ring))
    outline-offset: 2px

.proto-vgrid__media
  display: grid
  place-items: center
  width: 56px
  height: 56px
  color: rgb(var(--v-theme-text-accent))

  img
    width: 56px
    height: 56px
    object-fit: contain

.proto-vgrid__label
  font-size: 0.875rem
  font-weight: 600
  line-height: 1.25

@media (min-width: 600px)
  .proto-vgrid__list
    grid-template-columns: repeat(auto-fill, minmax(120px, 1fr))
    gap: var(--space-12)

@media (min-width: 1200px)
  .proto-vgrid__list
    grid-template-columns: repeat(9, minmax(0, 1fr))

  .proto-vgrid__media, .proto-vgrid__media img
    width: 72px
    height: 72px
</style>
