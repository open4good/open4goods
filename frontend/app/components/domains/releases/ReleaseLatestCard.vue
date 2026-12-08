<template>
  <v-card
    tag="article"
    class="release-latest"
    rounded="lg"
    aria-labelledby="release-latest-title"
  >
    <div class="release-latest__band">
      <span class="release-latest__label">{{
        t('releases.latest.label')
      }}</span>
      <h2 id="release-latest-title" class="release-latest__name">
        {{ release.name }}
      </h2>
      <time
        v-if="release.publishedAt"
        class="release-latest__date"
        :datetime="release.publishedAt"
      >
        {{ formatReleaseDate(release.publishedAt, locale) }}
      </time>
    </div>

    <div class="release-latest__body">
      <p v-if="release.summary" class="release-latest__summary">
        {{ release.summary }}
      </p>

      <ul class="release-latest__stats">
        <li
          v-for="section in release.sections"
          :key="section.key"
          class="release-latest__stat"
          :class="`release-latest__stat--${section.key}`"
        >
          <strong>{{ section.items.length }}</strong>
          {{ ' ' }}
          <span>
            {{
              t(`releases.sections.${section.key}.label`, section.items.length)
            }}
          </span>
        </li>
      </ul>

      <template v-if="tabSections.length">
        <v-tabs
          v-model="activeTab"
          class="release-latest__tabs"
          slider-color="brand-gradient-start"
          :aria-label="t('releases.latest.changes', { name: release.name })"
        >
          <v-tab
            v-for="section in tabSections"
            :key="section.key"
            :value="section.key"
            class="release-latest__tab"
          >
            {{ t(`releases.sections.${section.key}.title`) }}
            <span class="release-latest__tab-count">
              {{ section.items.length }}
            </span>
          </v-tab>
        </v-tabs>

        <v-tabs-window v-model="activeTab">
          <v-tabs-window-item
            v-for="section in tabSections"
            :key="section.key"
            :value="section.key"
          >
            <ReleaseItemList :items="section.items" />
          </v-tabs-window-item>
        </v-tabs-window>
      </template>

      <v-expansion-panels
        v-if="maintenance"
        class="release-latest__maintenance"
        elevation="0"
      >
        <v-expansion-panel bg-color="surface-muted-contrast" rounded="lg">
          <v-expansion-panel-title>
            {{ t('releases.sections.maintenance.title') }}
            <span class="release-latest__tab-count ms-2">
              {{ maintenance.items.length }}
            </span>
          </v-expansion-panel-title>
          <v-expansion-panel-text>
            <ReleaseItemList :items="maintenance.items" />
          </v-expansion-panel-text>
        </v-expansion-panel>
      </v-expansion-panels>
    </div>
  </v-card>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

import ReleaseItemList from './ReleaseItemList.vue'
import { formatReleaseDate } from '~/utils/_release-notes'
import type { ReleaseNoteSummary } from '~~/types/releases'

const props = defineProps<{ release: ReleaseNoteSummary }>()

const { t, locale } = useI18n()

const tabSections = computed(() =>
  props.release.sections.filter(
    section => section.key !== 'maintenance' && section.items.length
  )
)
const maintenance = computed(() =>
  props.release.sections.find(
    section => section.key === 'maintenance' && section.items.length
  )
)

const activeTab = ref(tabSections.value[0]?.key)
</script>

<style scoped lang="sass">
.release-latest
  overflow: hidden

.release-latest__band
  display: grid
  grid-template-columns: 1fr auto
  align-items: end
  gap: 4px 16px
  padding: 22px 24px
  background: linear-gradient(120deg, rgb(var(--v-theme-brand-gradient-start)), rgb(var(--v-theme-brand-gradient-mid)) 55%, rgb(var(--v-theme-brand-gradient-end)))
  color: rgb(var(--v-theme-hero-overlay-strong))

.release-latest__label
  grid-column: 1 / -1
  justify-self: start
  padding: 2px 10px
  border-radius: 999px
  // text.on-inverse: #FFFFFF in the current themes, as hero-overlay-strong was; under light v1
  // hero-overlay-strong is #002B38, under the brand-ink text (1.54:1).
  background: rgb(var(--v-theme-text-on-inverse))
  color: rgb(var(--v-theme-brand-ink))
  font-size: 0.75rem
  font-weight: 700
  letter-spacing: 0.1em
  text-transform: uppercase

.release-latest__name
  margin: 0
  font-size: clamp(2.5rem, 8vw, 4rem)
  line-height: 1
  letter-spacing: -0.03em

.release-latest__name,
.release-latest__date
  text-shadow: 0 1px 2px rgba(var(--v-theme-brand-ink), 0.6)

.release-latest__date
  font-weight: 700

.release-latest__body
  padding: 20px 24px 24px

.release-latest__summary
  margin: 0 0 16px
  font-size: 1.125rem

.release-latest__stats
  display: flex
  flex-wrap: wrap
  gap: 10px
  margin: 0 0 18px
  padding: 0
  list-style: none

.release-latest__stat
  display: flex
  flex-direction: column
  min-width: 110px
  padding: 10px 14px
  border-radius: 12px
  font-size: 0.8125rem
  font-weight: 600

  strong
    font-size: 1.75rem
    line-height: 1

.release-latest__stat--features
  background: rgb(var(--v-theme-impact-tone-high-bg))
  color: rgb(var(--v-theme-impact-tone-high-text))

.release-latest__stat--fixes
  background: rgb(var(--v-theme-impact-tone-mid-bg))
  color: rgb(var(--v-theme-impact-tone-mid-text))

.release-latest__stat--performance,
.release-latest__stat--maintenance
  background: rgb(var(--v-theme-impact-tone-unrated-bg))
  color: rgb(var(--v-theme-impact-tone-unrated-text))

.release-latest__tabs
  border-bottom: 2px solid rgba(var(--v-border-color), var(--v-border-opacity))

.release-latest__tab
  font-weight: 700
  text-transform: none
  letter-spacing: 0

  &:not(.v-tab--selected)
    color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity))

  :deep(.v-tab__slider)
    height: 3px

.release-latest__tab-count
  margin-inline-start: 6px
  font-size: 0.8em
  font-weight: 600
  color: rgb(var(--v-theme-text-neutral-soft))

.release-latest__maintenance
  margin-top: 16px

@media (max-width: 600px)
  .release-latest__band,
  .release-latest__body
    padding-inline: 16px
</style>
