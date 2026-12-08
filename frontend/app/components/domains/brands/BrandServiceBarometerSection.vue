<template>
  <v-card
    v-if="editions.length"
    tag="section"
    variant="outlined"
    rounded="lg"
    class="brand-barometer"
    aria-labelledby="brand-barometer-title"
    data-test="brand-barometer"
  >
    <v-card-item>
      <h2 id="brand-barometer-title" class="text-title-large">
        {{ t('brands.barometer.title') }}
      </h2>
      <p
        class="brand-barometer__notice text-body-medium"
        data-test="brand-barometer-notice"
      >
        {{ t('brands.barometer.notice') }}
      </p>
      <p
        v-if="publisherBrand"
        class="brand-barometer__notice text-body-medium"
        data-test="brand-barometer-publisher"
      >
        {{ t('brands.barometer.publisherBrand', { brand: brandName }) }}
      </p>
    </v-card-item>

    <v-card-text>
      <section
        v-for="edition in editions"
        :key="edition.key"
        class="brand-barometer__edition"
        data-test="brand-barometer-edition"
      >
        <h3
          class="text-title-large font-weight-semibold"
          data-test="brand-barometer-edition-label"
        >
          {{ edition.label }}
        </h3>
        <p
          v-if="edition.publishedAt"
          class="brand-barometer__meta text-body-medium"
        >
          {{ t('brands.barometer.publishedAt') }}
          <time
            :datetime="edition.publishedAt.iso"
            data-test="brand-barometer-published-at"
            >{{ edition.publishedAt.label }}</time
          >
        </p>
        <ul class="brand-barometer__list">
          <li
            v-for="family in edition.families"
            :key="family.key"
            class="brand-barometer__family"
            data-test="brand-barometer-family"
          >
            <span
              class="brand-barometer__family-name"
              data-test="brand-barometer-family-name"
              >{{ family.label }}</span
            >
            <dl class="brand-barometer__notes">
              <div
                v-for="note in family.notes"
                :key="note.key"
                class="brand-barometer__note"
                :data-test="`brand-barometer-${note.key}`"
              >
                <dt>
                  {{
                    t('brands.barometer.noteLabel', {
                      label: t(`brands.barometer.notes.${note.key}`),
                    })
                  }}
                </dt>
                <dd>
                  {{
                    note.value === null
                      ? t('brands.barometer.notPublished')
                      : t('brands.barometer.noteValue', { value: note.value })
                  }}
                </dd>
              </div>
            </dl>
            <span class="brand-barometer__source text-body-medium">
              <a
                :href="family.url"
                target="_blank"
                rel="noopener"
                class="brand-barometer__link"
                data-test="brand-barometer-source"
                >{{
                  t('brands.barometer.sourceLink', { family: family.label })
                }}</a
              >
              <template v-if="family.retrievedAt">
                ·
                {{ t('brands.barometer.retrievedAt') }}
                <time
                  :datetime="family.retrievedAt.iso"
                  data-test="brand-barometer-retrieved-at"
                  >{{ family.retrievedAt.label }}</time
                >
              </template>
            </span>
          </li>
        </ul>
      </section>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import {
  type BrandSourceDate,
  toBrandSourceDate,
} from '~/utils/_brand-source-date'
import { toExternalHttpUrl } from '~/utils/_external-url'
import type { BrandServiceBarometerDto } from '~~/shared/api-client'

// Fnac Darty Baromètre SAV (GOU-4001): information only, as published. The three
// notes stay separate, without Nudger colour; they never change the ImpactScore
// nor the brand score.
const props = defineProps<{
  barometer: BrandServiceBarometerDto[]
  brandName: string
  publisherBrand?: boolean
}>()

const { t, te, locale } = useI18n()

type NoteKey = 'reliability' | 'repairability' | 'durability'
const NOTE_KEYS: NoteKey[] = ['reliability', 'repairability', 'durability']

interface DisplayedFamily {
  key: string
  label: string
  notes: { key: NoteKey; value: number | null }[]
  url: string
  retrievedAt: BrandSourceDate | null
}

interface DisplayedEdition {
  key: string
  label: string
  publishedAt: BrandSourceDate | null
  families: DisplayedFamily[]
}

const toNote = (value: number | null | undefined): number | null =>
  typeof value === 'number' && Number.isFinite(value) ? value : null

// Family ids come from the referential ("lave-linge-hublot"); a family without
// label in the locale is shown from its id, hyphens read as spaces.
const familyLabel = (family: string): string => {
  const key = `brands.barometer.families.${family}`
  if (te(key)) {
    return t(key)
  }
  const words = family.replace(/[-_]+/g, ' ').trim()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

// "9ᵉ édition, 2026": the year is the edition id when it is one, else the
// publication year.
const editionLabel = (entry: BrandServiceBarometerDto, edition: string) => {
  const publishedYear = toBrandSourceDate(entry.publishedAt, 'en')?.iso.slice(
    0,
    4
  )
  const year = /^\d{4}$/.test(edition) ? edition : (publishedYear ?? edition)
  const number = entry.editionNumber
  return typeof number === 'number' && number > 0
    ? t('brands.barometer.edition', { number, year }, number)
    : t('brands.barometer.editionWithoutNumber', { year })
}

// Entries come most recent edition first, then by family (front-api). An entry
// without http(s) source or without any note shows nothing.
const editions = computed<DisplayedEdition[]>(() => {
  const byEdition = new Map<string, DisplayedEdition>()
  for (const entry of props.barometer) {
    const edition = entry.edition?.trim()
    const family = entry.family?.trim()
    const url = toExternalHttpUrl(entry.url)
    const notes = NOTE_KEYS.map(key => ({ key, value: toNote(entry[key]) }))
    if (!edition || !family || !url || notes.every(n => n.value === null)) {
      continue
    }
    let displayed = byEdition.get(edition)
    if (!displayed) {
      displayed = {
        key: edition,
        label: editionLabel(entry, edition),
        publishedAt: toBrandSourceDate(entry.publishedAt, locale.value),
        families: [],
      }
      byEdition.set(edition, displayed)
    }
    displayed.families.push({
      key: family,
      label: familyLabel(family),
      notes,
      url,
      retrievedAt: toBrandSourceDate(entry.retrievedAt, locale.value),
    })
  }
  return [...byEdition.values()]
})
</script>

<style scoped lang="sass">
.brand-barometer
  &__notice,
  &__meta
    margin: 4px 0 0
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__edition + &__edition
    margin-top: 16px

  &__list
    display: grid
    gap: 16px
    margin: 8px 0 0
    padding: 0
    list-style: none

  &__family
    display: grid
    gap: 4px
    color: rgb(var(--v-theme-text-neutral-strong))

  &__family-name
    font-weight: 600

  &__notes
    display: flex
    flex-wrap: wrap
    gap: 4px 16px
    margin: 0

  &__note
    display: flex
    gap: 4px

    dd
      margin: 0
      font-weight: 600

  &__source
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__link
    color: rgb(var(--v-theme-primary))
    text-decoration: underline
</style>
