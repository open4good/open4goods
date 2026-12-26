<template>
  <section
    class="brand-manufacturing"
    :aria-labelledby="headingId"
    data-test="brand-manufacturing"
  >
    <h3 :id="headingId" class="text-title-large font-weight-semibold">
      {{ t('brands.manufacturing.title') }}
    </h3>
    <p class="brand-manufacturing__notice">
      {{ t('brands.manufacturing.notice') }}
    </p>

    <ul v-if="sites.length" class="brand-manufacturing__list">
      <li
        v-for="(site, index) in sites"
        :key="index"
        class="brand-manufacturing__site"
        data-test="brand-manufacturing-site"
      >
        <span
          class="brand-manufacturing__place"
          data-test="brand-manufacturing-place"
          >{{ site.place }}</span
        >
        <span
          class="brand-manufacturing__confidence"
          data-test="brand-manufacturing-confidence"
          >{{ t(`brands.manufacturing.confidence.${site.confidence}`) }}</span
        >
        <ul class="brand-manufacturing__sources">
          <li
            v-for="(source, sourceIndex) in site.sources"
            :key="sourceIndex"
            data-test="brand-manufacturing-source"
          >
            {{ t('brands.manufacturing.source') }}
            <a
              :href="source.url"
              target="_blank"
              rel="noopener"
              class="brand-manufacturing__link"
              data-test="brand-manufacturing-source-link"
              >{{ source.label }}</a
            >
            · {{ t('brands.manufacturing.license') }}
            <a
              v-if="source.licenseUrl"
              :href="source.licenseUrl"
              target="_blank"
              rel="noopener license"
              class="brand-manufacturing__link"
              data-test="brand-manufacturing-license"
              >{{ source.license }}</a
            >
            <span v-else data-test="brand-manufacturing-license">{{
              source.license
            }}</span>
            <template v-if="source.retrievedAt">
              · {{ t('brands.manufacturing.retrievedAt') }}
              <time
                :datetime="source.retrievedAt.iso"
                data-test="brand-manufacturing-date"
                >{{ source.retrievedAt.label }}</time
              >
            </template>
          </li>
        </ul>
      </li>
    </ul>
    <p
      v-else
      class="brand-manufacturing__unknown"
      data-test="brand-manufacturing-unknown"
    >
      {{ t('brands.manufacturing.unknown') }}
    </p>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import {
  type BrandSourceDate,
  toBrandSourceDate,
} from '~/utils/_brand-source-date'
import { countryName } from '~/utils/_country-format'
import { toExternalHttpUrl } from '~/utils/_external-url'
import {
  type BrandManufacturingSiteDto,
  BrandManufacturingSiteDtoConfidenceEnum,
} from '~~/shared/api-client'

// Manufacturing block of a brand vertical (GOU-4413, lot 3 of GOU-3433): where the
// manufacturer or its group makes this category, as front-api resolved it. Information
// only, apart from the score; no map, no distance, nothing about the visitor's location.
const props = defineProps<{
  sites: BrandManufacturingSiteDto[] | undefined
  verticalId: string
}>()

const { t, locale } = useI18n()

const KNOWN_CONFIDENCES = new Set<string>(
  Object.values(BrandManufacturingSiteDtoConfidenceEnum)
)
// Licence text of the referential that is a French sentence, not a licence name (GOU-5360).
const PUBLISHED_BY_COMPANY = 'Données publiées par la société'
const ALPHA2 = /^[A-Za-z]{2}$/

interface DisplayedSource {
  label: string
  url: string
  license: string
  licenseUrl: string | null
  retrievedAt: BrandSourceDate | null
}

interface DisplayedSite {
  place: string
  confidence: BrandManufacturingSiteDtoConfidenceEnum
  sources: DisplayedSource[]
}

const headingId = computed(() => `brand-manufacturing-${props.verticalId}`)

// The referential writes the source titles in French: another language shows the
// domain of the source instead (GOU-5360).
const showsSourceTitle = computed(
  () => new Intl.Locale(locale.value).language === 'fr'
)

// A source shows only with an http(s) link and a licence; a site shows only with a
// known confidence, an ISO country and at least one such source. Anything else is
// left out, never guessed: with no site left, the block says "inconnu".
const toSource = (
  source: BrandManufacturingSiteDto['sources']
): DisplayedSource[] =>
  (source ?? []).flatMap(item => {
    const url = toExternalHttpUrl(item.url)
    const license = item.license?.trim()
    if (!url || !license) {
      return []
    }
    return [
      {
        label:
          (showsSourceTitle.value && item.label?.trim()) ||
          new URL(url).hostname,
        url,
        license:
          license === PUBLISHED_BY_COMPANY
            ? t('brands.manufacturing.publishedByCompany')
            : license,
        licenseUrl: toExternalHttpUrl(item.licenseUrl),
        retrievedAt: toBrandSourceDate(item.retrievedAt, locale.value),
      },
    ]
  })

const sites = computed<DisplayedSite[]>(() =>
  (props.sites ?? []).flatMap(site => {
    const confidence = site.confidence
    const country = site.country?.trim()
    if (
      !confidence ||
      !KNOWN_CONFIDENCES.has(confidence) ||
      !country ||
      !ALPHA2.test(country)
    ) {
      return []
    }
    const sources = toSource(site.sources)
    if (!sources.length) {
      return []
    }
    const countryLabel = countryName(country, locale.value)
    // A merchant-declared country is a country only: no city, even if one came along.
    const city =
      confidence === BrandManufacturingSiteDtoConfidenceEnum.GroupFactory
        ? site.city?.trim()
        : null
    return [
      {
        place: city
          ? t('brands.manufacturing.place', { city, country: countryLabel })
          : countryLabel,
        confidence,
        sources,
      },
    ]
  })
)
</script>

<style scoped lang="sass">
.brand-manufacturing
  color: rgb(var(--v-theme-text-neutral-strong))

  &__notice
    margin: 4px 0 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__list
    display: grid
    gap: 12px
    margin: 12px 0 0
    padding: 0
    list-style: none

  &__site
    display: flex
    flex-direction: column
    gap: 2px

  &__place
    font-weight: 600

  &__confidence
    font-size: 0.875rem

  &__sources
    margin: 0
    padding: 0
    list-style: none
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  // Theme primary (#00DE9F) is under 4.5:1 on white: links use the strong text token.
  &__link
    color: rgb(var(--v-theme-text-neutral-strong))
    text-decoration: underline

  &__unknown
    margin: 12px 0 0
</style>
