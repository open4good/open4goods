<template>
  <div v-if="subsets.length" class="category-fast-filters">
    <div class="category-fast-filters__scroller">
      <div class="category-fast-filters__inner">
        <article
          v-for="group in groupedSubsets"
          :key="group.key"
          class="category-fast-filters__group"
          :aria-label="group.label"
        >
          <span class="category-fast-filters__group-label text-body-medium">
            {{ group.label }}
          </span>
          <v-chip-group
            class="category-fast-filters__chip-group"
            :model-value="getGroupSelection(group.key)"
            @update:model-value="
              value => onGroupSelectionChange(group.key, value)
            "
          >
            <template
              v-for="subset in group.subsets"
              :key="
                subset.id ??
                subset.caption ??
                subset.title ??
                subset.group ??
                'subset'
              "
            >
              <v-tooltip
                v-if="subset.description"
                location="bottom"
                :text="subset.description"
              >
                <template #activator="{ props: tooltipProps }">
                  <v-chip
                    v-bind="tooltipProps"
                    :value="subset.id"
                    :color="getSubsetStyle(group.key, subset).color"
                    :variant="getSubsetStyle(group.key, subset).variant"
                    rounded="pill"
                    class="category-fast-filters__chip"
                  >
                    <span class="category-fast-filters__chip-label">
                      {{ resolveSubsetLabel(subset, group.key) }}
                    </span>
                  </v-chip>
                </template>
              </v-tooltip>

              <v-chip
                v-else
                :value="subset.id"
                :color="getSubsetStyle(group.key, subset).color"
                :variant="getSubsetStyle(group.key, subset).variant"
                rounded="pill"
                class="category-fast-filters__chip"
              >
                <span class="category-fast-filters__chip-label">
                  {{ resolveSubsetLabel(subset, group.key) }}
                </span>
              </v-chip>
            </template>
          </v-chip-group>
        </article>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { VerticalSubsetDto } from '~~/shared/api-client'
import { useI18n } from 'vue-i18n'

/**
 * Quick filters of the category pages (DA phase 4, GOU-4708): one row, each
 * group title left of its pill chips; scrolls on mobile, wraps from 960 px.
 */
const props = defineProps<{
  subsets: VerticalSubsetDto[]
  activeSubsetIds: string[]
}>()

const emit = defineEmits<{
  'toggle-subset': [subsetId: string, active: boolean]
  reset: []
}>()

const loggedSubsets = new Set<string>()

const { t } = useI18n()

const subsets = computed(() => props.subsets ?? [])
const activeSubsetIds = computed(() => props.activeSubsetIds ?? [])

const DEFAULT_GROUP_KEY = 'ungrouped'

const subsetMap = computed(() => {
  return subsets.value.reduce<Record<string, VerticalSubsetDto>>(
    (accumulator, subset) => {
      if (subset.id) {
        accumulator[subset.id] = subset
      }
      return accumulator
    },
    {}
  )
})

const formatGroupLabel = (groupKey: string) => {
  return groupKey
    .split(/[-_\s]+/)
    .filter(Boolean)
    .map(segment => segment.charAt(0).toUpperCase() + segment.slice(1))
    .join(' ')
}

const resolveGroupLabel = (groupKey: string): string => {
  if (!groupKey || groupKey === DEFAULT_GROUP_KEY) {
    return t('category.fastFilters.groupDefault')
  }

  const translationKey = `category.fastFilters.groups.${groupKey}`
  const translated = t(translationKey)

  if (translated !== translationKey) {
    return translated
  }

  return formatGroupLabel(groupKey)
}

const getGroupKey = (subset: VerticalSubsetDto | undefined | null): string => {
  return subset?.group ?? DEFAULT_GROUP_KEY
}

const groupedSubsets = computed(() => {
  const groups = new Map<
    string,
    { key: string; label: string; subsets: VerticalSubsetDto[] }
  >()

  subsets.value.forEach(subset => {
    if (!subset) {
      return
    }

    const key = getGroupKey(subset)
    if (!groups.has(key)) {
      groups.set(key, { key, label: resolveGroupLabel(key), subsets: [] })
    }

    groups.get(key)?.subsets.push(subset)
  })

  return Array.from(groups.values())
})

const isSubsetActive = (subset: VerticalSubsetDto): boolean => {
  return subset.id != null && activeSubsetIds.value.includes(subset.id)
}

const getGroupSelection = (groupKey: string): string | null => {
  const group = groupedSubsets.value.find(entry => entry.key === groupKey)
  if (!group) {
    return null
  }

  const activeSubset = group.subsets.find(
    subset => subset.id && isSubsetActive(subset)
  )
  return activeSubset?.id ?? null
}

const normalizeSelectionValue = (value: unknown): string | null => {
  if (Array.isArray(value)) {
    return normalizeSelectionValue(value[0])
  }

  if (typeof value === 'string') {
    return value.length ? value : null
  }

  if (value == null) {
    return null
  }

  return String(value)
}

const resolveSubsetLabel = (
  subset: VerticalSubsetDto,
  groupKey?: string
): string => {
  if (!subset.title && !subset.caption && import.meta.server) {
    const cacheKey = subset.id ?? subset.group ?? 'unknown'
    if (!loggedSubsets.has(cacheKey)) {
      console.error('Category subset is missing a display label.', {
        subsetId: subset.id,
        group: subset.group,
      })
      loggedSubsets.add(cacheKey)
    }
  }

  let label =
    subset.title ?? subset.caption ?? subset.id ?? subset.group ?? 'subset'

  // Special handling for Impact score labels to strip the "Impact" prefix
  if (groupKey === 'impactscore') {
    label = label.replace(/^Impact\s+/i, '')
  }

  return label
}

const getSubsetStyle = (
  groupKey: string,
  subset: VerticalSubsetDto
): {
  color: string | undefined
  variant: 'flat' | 'outlined' | 'tonal'
} => {
  const isActive = isSubsetActive(subset)

  if (groupKey === 'impactscore') {
    const label = resolveSubsetLabel(subset, groupKey).toLowerCase()

    // Map labels to colors: High (Red), Low (Green), Medium (Blue)
    let color = undefined
    if (label.includes('faible')) {
      color = 'success' // Green
    } else if (label.includes('élevé') || label.includes('eleve')) {
      color = 'error' // Red
    } else if (label.includes('moyen')) {
      color = 'info' // Blue
    }

    if (isActive) {
      return { color: color ?? 'primary', variant: 'flat' }
    } else if (color) {
      // For inactive impact scores, show them with color but outlined or tonal?
      // User said "solid design" potentially implies they want them always colored?
      // "Use red / green / blue scale colors for respectiv badges."
      // Typically filters are outlined when inactive.
      // Let's use the color for the text/border (outlined) when inactive, and solid when active.
      // ACTUALLY, "solid design" + "use red/green/blue" might mean they want them to look like badges even when not selected?
      // Or maybe just when selected.
      // Standard behavior: Outlined when inactive (grey or colored border), Flat when active.
      // Let's stick to: Inactive = Outlined (default color or specific?), Active = Flat (Specific Color).
      // WAIT, "Stylise, moderniz, solid design" -> Maybe they want them always solid?
      // But standard chips usually toggle.
      // If I make them always solid, how do I show selection?
      // Maybe opacity or a checkmark?
      // Let's try: Active = Solid Color. Inactive = Outlined with that color?
      // Let's try to pass the specific color to the active state.
      // If inactive, let's keep it neutral or maybe tonal.
      // Let's assume standard behavior:
      // Active: Flat Error/Success/Info
      // Inactive: Outlined (Neutral) OR Outlined (Color).
      // Let's go with Active = Colored Flat.
      return { color: color, variant: 'outlined' }
    }
  }

  return {
    color: isActive ? 'primary' : undefined,
    variant: isActive ? 'flat' : 'outlined',
  }
}

const emitToggle = (subset: VerticalSubsetDto, desired: boolean) => {
  if (!subset.id) {
    return
  }

  emit('toggle-subset', subset.id, desired)
}

const onGroupSelectionChange = (groupKey: string, value: unknown) => {
  const nextValue = normalizeSelectionValue(value)
  const currentValue = getGroupSelection(groupKey)

  if (nextValue == null) {
    if (currentValue) {
      const subset = subsetMap.value[currentValue]
      if (subset) {
        emitToggle(subset, false)
      }
    }
    return
  }

  if (nextValue === currentValue) {
    const subset = subsetMap.value[nextValue]
    if (subset) {
      emitToggle(subset, false)
    }
    return
  }

  const subset = subsetMap.value[nextValue]
  if (subset) {
    emitToggle(subset, true)
  }
}
</script>

<style scoped lang="sass">
.category-fast-filters
  display: flex
  align-items: center
  width: 100%

  &__scroller
    flex: 1 1 auto
    display: flex
    align-items: center
    overflow-x: auto
    scrollbar-width: thin
    scrollbar-color: rgba(var(--v-theme-border-subtle), 0.6) transparent
    scroll-behavior: smooth
    padding: var(--space-4) 0

    &::-webkit-scrollbar
      height: 6px

    &::-webkit-scrollbar-track
      background: transparent

    &::-webkit-scrollbar-thumb
      background-color: rgba(var(--v-theme-border-subtle), 0.6)
      border-radius: var(--radius-pill, 999px)

  &__inner
    display: flex
    align-items: center
    gap: var(--space-16)

  &__group
    flex: 0 0 auto
    display: flex
    align-items: center
    gap: var(--space-8)
    min-width: 0

  &__group-label
    white-space: nowrap
    color: rgb(var(--v-theme-text-secondary))

  &__chip-group
    display: flex
    flex-wrap: nowrap
    gap: var(--space-8)
    min-width: 0

    :deep(.v-chip-group__container)
      display: contents

  &__chip
    flex: 0 0 auto

  &__chip.v-chip--variant-outlined
    border-color: rgb(var(--v-theme-border-control))

  &__chip-label
    font-weight: 600

  &__chip-group :deep(.v-chip--variant-flat)
    box-shadow: var(--shadow-1, 0 12px 20px -14px rgba(var(--v-theme-shadow-primary-600), 0.45))
    font-weight: 600
    color: rgb(var(--v-theme-on-primary))

@media (min-width: 960px)
  .category-fast-filters__scroller
    overflow: visible

  .category-fast-filters__inner
    flex-wrap: wrap
    row-gap: var(--space-8)
    column-gap: var(--space-24)
</style>
