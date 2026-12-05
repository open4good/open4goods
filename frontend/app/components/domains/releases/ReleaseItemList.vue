<template>
  <ul class="release-item-list">
    <li
      v-for="(item, index) in items"
      :key="`${item.pullRequest ?? 'item'}-${index}`"
      class="release-item-list__item"
    >
      <span class="release-item-list__title">{{ item.title }}</span>
      <a
        v-if="item.url && item.pullRequest"
        class="release-item-list__pr"
        :href="item.url"
        :aria-label="t('releases.pullRequest', { number: item.pullRequest })"
      >
        #{{ item.pullRequest }}
      </a>
    </li>
  </ul>
</template>

<script setup lang="ts">
import type { ReleaseNoteItem } from '~~/types/releases'

defineProps<{ items: ReleaseNoteItem[] }>()

const { t } = useI18n()
</script>

<style scoped lang="sass">
.release-item-list
  list-style: none
  margin: 0
  padding: 0

.release-item-list__item
  display: flex
  gap: 12px
  justify-content: space-between
  align-items: baseline
  padding: 9px 0
  border-bottom: 1px solid rgba(var(--v-border-color), var(--v-border-opacity))

  @media (max-width: 600px)
    flex-direction: column
    gap: 2px

.release-item-list__title
  flex: 1

.release-item-list__pr
  padding: 1px 8px
  border-radius: 999px
  background: rgb(var(--v-theme-surface-muted-contrast))
  color: rgb(var(--v-theme-link-on-surface))
  font-size: 0.85em
  font-weight: 700
  font-variant-numeric: tabular-nums
  white-space: nowrap
  text-decoration: none

  &:hover
    text-decoration: underline
    text-decoration-color: rgb(var(--v-theme-link-underline))
</style>
