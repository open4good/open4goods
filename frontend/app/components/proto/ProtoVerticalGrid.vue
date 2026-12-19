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
<!-- Styles in app/assets/css/proto-planche.css: the global sheet is in the server render, a component style chunk is not (CLS). -->
