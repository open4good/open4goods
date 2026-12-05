<template>
  <section class="release-timeline" aria-labelledby="release-timeline-title">
    <h2 id="release-timeline-title" class="release-timeline__title">
      {{ t('releases.history.title') }}
    </h2>
    <ol class="release-timeline__list">
      <li
        v-for="release in releases"
        :key="release.slug"
        class="release-timeline__node"
      >
        <span class="release-timeline__pin" aria-hidden="true" />
        <v-expansion-panels elevation="0">
          <v-expansion-panel class="release-timeline__panel" rounded="lg">
            <v-expansion-panel-title class="release-timeline__head">
              <span class="release-timeline__heading">
                <span class="release-timeline__name">{{ release.name }}</span>
                <time
                  v-if="release.publishedAt"
                  class="release-timeline__date"
                  :datetime="release.publishedAt"
                >
                  {{ formatReleaseDate(release.publishedAt, locale) }}
                </time>
                <span v-if="release.summary" class="release-timeline__summary">
                  {{ release.summary }}
                </span>
                <span class="release-timeline__bar" aria-hidden="true">
                  <i
                    v-for="section in release.sections"
                    :key="section.key"
                    :class="`release-timeline__bar--${section.key}`"
                    :style="{ flexGrow: section.items.length }"
                  />
                </span>
                <span class="release-timeline__legend">
                  {{ legend(release) }}
                </span>
              </span>
            </v-expansion-panel-title>
            <v-expansion-panel-text>
              <template v-for="section in release.sections" :key="section.key">
                <v-expansion-panels
                  v-if="section.key === 'maintenance'"
                  class="release-timeline__maintenance"
                  elevation="0"
                >
                  <v-expansion-panel
                    bg-color="surface-muted-contrast"
                    rounded="lg"
                  >
                    <v-expansion-panel-title>
                      {{ sectionHeading(section) }}
                    </v-expansion-panel-title>
                    <v-expansion-panel-text>
                      <ReleaseItemList :items="section.items" />
                    </v-expansion-panel-text>
                  </v-expansion-panel>
                </v-expansion-panels>
                <template v-else>
                  <h3 class="release-timeline__section">
                    {{ sectionHeading(section) }}
                  </h3>
                  <ReleaseItemList :items="section.items" />
                </template>
              </template>
            </v-expansion-panel-text>
          </v-expansion-panel>
        </v-expansion-panels>
      </li>
    </ol>
    <p class="release-timeline__more">
      <a href="https://github.com/open4good/open4goods/releases">
        {{ t('releases.history.more') }}
      </a>
    </p>
  </section>
</template>

<script setup lang="ts">
import ReleaseItemList from './ReleaseItemList.vue'
import { formatReleaseDate } from '~/utils/_release-notes'
import type { ReleaseNoteSection, ReleaseNoteSummary } from '~~/types/releases'

defineProps<{ releases: ReleaseNoteSummary[] }>()

const { t, locale } = useI18n()

const sectionHeading = (section: ReleaseNoteSection): string =>
  `${t(`releases.sections.${section.key}.title`)} (${section.items.length})`

const legend = (release: ReleaseNoteSummary): string =>
  release.sections
    .map(section =>
      t(`releases.sections.${section.key}.count`, section.items.length)
    )
    .join(' · ')
</script>

<style scoped lang="sass">
.release-timeline__title
  margin: 40px 0 12px
  font-size: 1.375rem

.release-timeline__list
  position: relative
  margin: 0
  padding: 0 0 0 28px
  list-style: none

  &::before
    content: ''
    position: absolute
    inset-inline-start: 9px
    top: 8px
    bottom: 8px
    width: 2px
    background: rgba(var(--v-border-color), var(--v-border-opacity))

.release-timeline__node
  position: relative
  margin-bottom: 14px

.release-timeline__pin
  position: absolute
  inset-inline-start: -26px
  top: 18px
  width: 16px
  height: 16px
  border: 3px solid rgb(var(--v-theme-brand-gradient-mid))
  border-radius: 50%
  background: rgb(var(--v-theme-surface))

.release-timeline__panel
  border: 1px solid rgba(var(--v-border-color), var(--v-border-opacity))

.release-timeline__heading
  display: flex
  flex-wrap: wrap
  align-items: center
  gap: 6px 12px
  font-weight: 400

.release-timeline__name
  font-size: 1.125rem
  font-weight: 800
  font-variant-numeric: tabular-nums

.release-timeline__date,
.release-timeline__legend
  color: rgb(var(--v-theme-text-neutral-soft))

.release-timeline__summary,
.release-timeline__bar,
.release-timeline__legend
  flex-basis: 100%

.release-timeline__summary
  color: rgb(var(--v-theme-text-neutral-secondary))
  line-height: 1.5

.release-timeline__bar
  display: flex
  gap: 2px
  max-width: 420px
  height: 8px
  overflow: hidden
  border-radius: 999px

  i
    display: block

.release-timeline__bar--features
  background: rgb(var(--v-theme-brand-gradient-start))

.release-timeline__bar--fixes
  background: rgb(var(--v-theme-impact-tone-mid-text))

.release-timeline__bar--performance
  background: rgb(var(--v-theme-brand-gradient-end))

.release-timeline__bar--maintenance
  background: rgba(var(--v-theme-text-neutral-soft), 0.5)

.release-timeline__legend
  font-size: 0.8125rem

.release-timeline__section
  margin: 18px 0 4px
  font-size: 0.9375rem

.release-timeline__maintenance
  margin-top: 16px

.release-timeline__more
  margin-top: 16px
  font-weight: 600

  a
    color: rgb(var(--v-theme-link-on-surface))
    text-decoration-color: rgb(var(--v-theme-link-underline))
    text-decoration-thickness: 2px
    text-underline-offset: 3px
</style>
