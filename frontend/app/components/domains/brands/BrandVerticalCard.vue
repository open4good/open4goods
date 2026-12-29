<template>
  <v-card
    tag="section"
    variant="outlined"
    rounded="lg"
    class="brand-vertical-card"
    :aria-labelledby="headingId"
  >
    <v-card-item>
      <h2 :id="headingId" class="text-title-large">{{ verticalLabel }}</h2>
    </v-card-item>

    <v-card-text>
      <dl class="brand-vertical-card__facts">
        <div class="brand-vertical-card__fact">
          <dt>{{ t('brands.page.manufacturer') }}</dt>
          <dd data-test="brand-manufacturer">
            {{ manufacturerName ?? t('brands.page.unknownCompany') }}
          </dd>
        </div>
        <div v-if="groupName" class="brand-vertical-card__fact">
          <dt>{{ t('brands.page.group') }}</dt>
          <dd data-test="brand-group">{{ groupName }}</dd>
        </div>
        <div class="brand-vertical-card__fact">
          <dt>{{ t('brands.page.score') }}</dt>
          <dd data-test="brand-score">
            <ImpactScore
              v-if="score"
              :score="score.average ?? 0"
              :fraction-digits="2"
              variant="badge"
              :show-methodology="false"
            />
            <template v-else>
              <span class="font-weight-semibold">{{
                t('brands.page.insufficientData')
              }}</span>
              <span class="brand-vertical-card__hint">{{
                t('brands.page.insufficientDataHint', {
                  min: vertical.minRatedProducts,
                })
              }}</span>
            </template>
          </dd>
        </div>
        <div v-if="rankLabel" class="brand-vertical-card__fact">
          <dt>{{ t('brands.page.rank') }}</dt>
          <dd data-test="brand-rank">{{ rankLabel }}</dd>
        </div>
        <div v-if="verticalAverageLabel" class="brand-vertical-card__fact">
          <dt>{{ t('brands.page.verticalAverage') }}</dt>
          <dd data-test="brand-vertical-average">
            {{ verticalAverageLabel }}
          </dd>
        </div>
        <div class="brand-vertical-card__fact">
          <dt>{{ t('brands.page.products') }}</dt>
          <dd data-test="brand-product-count">{{ productCount }}</dd>
        </div>
      </dl>

      <p class="brand-vertical-card__method">
        {{
          brandParts.length
            ? t('brands.page.methodWithBrandPart')
            : t('brands.page.method')
        }}
        <NuxtLink
          to="/impact-score"
          class="brand-vertical-card__link"
          data-test="brand-method-link"
          >{{ t('brands.page.methodLink') }}</NuxtLink
        >
      </p>
      <!-- Brand part of the ImpactScore (GOU-4409): apart from the Baromètre SAV
           block, absent while no brand criterion is active in the category. An
           excluded or absent brand gets a line without brand part (GOU-4469). -->
      <p
        v-for="part in brandParts"
        :key="part.key"
        class="brand-vertical-card__method"
        data-test="brand-part"
      >
        {{ part.text }}
        <NuxtLink
          :to="brandPartHref"
          class="brand-vertical-card__link"
          data-test="brand-part-link"
          >{{ t('components.impactScore.brandPart.brandPage.link') }}</NuxtLink
        >
      </p>
    </v-card-text>

    <!-- Best rated product pages of the brand (GOU-5589): plain links that a
         search engine follows, unlike the hash of the filtered category. -->
    <v-card-text
      v-if="topProducts.length"
      class="brand-vertical-card__top pt-0"
      data-test="brand-top-products"
    >
      <h3 :id="topHeadingId" class="brand-vertical-card__top-title">
        {{ t('brands.page.topProducts.title') }}
      </h3>
      <ol :aria-labelledby="topHeadingId" class="brand-vertical-card__top-list">
        <li
          v-for="product in topProducts"
          :key="product.fullSlug"
          class="brand-vertical-card__top-item"
        >
          <a
            :href="product.fullSlug"
            class="brand-vertical-card__link"
            data-test="brand-top-product-link"
            >{{ product.name }}</a
          >
          <span
            class="brand-vertical-card__top-score"
            :aria-label="
              t('brands.page.topProducts.scoreLabel', {
                score: product.score,
              })
            "
            >{{ product.score }}/20</span
          >
        </li>
      </ol>
    </v-card-text>

    <v-card-actions v-if="productsPath" class="px-4 pb-4">
      <NuxtLink
        :to="productsPath"
        class="brand-vertical-card__link brand-vertical-card__link--strong"
        data-test="brand-products-link"
      >
        {{
          t(
            'brands.page.productsLink',
            { count: productCount, brand: brandName },
            productCount
          )
        }}
      </NuxtLink>
    </v-card-actions>

    <!-- Apart from the score, under a rule (GOU-4413, decision 4 of GOU-3433). -->
    <v-divider />
    <v-card-text>
      <BrandManufacturingSection
        :sites="vertical.manufacturing"
        :vertical-id="vertical.verticalId ?? 'unknown'"
      />
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import BrandManufacturingSection from '~/components/domains/brands/BrandManufacturingSection.vue'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import { buildCategoryHash } from '~/utils/_category-filter-state'
import {
  BRAND_PART_SECTION_ID,
  barometerEditionYear,
  formatBrandPartShare,
  resolveBrandPartGap,
} from '~/utils/_impact-score-brand-part'
import type {
  BrandServiceBarometerDto,
  BrandVerticalDto,
} from '~~/shared/api-client'
import { resolveEcoscorePath } from '~~/shared/utils/localized-routes'

/** Filter field of the category page brand facet. */
const BRAND_FIELD = 'attributes.referentielAttributes.BRAND'

const props = defineProps<{
  vertical: BrandVerticalDto
  brandName: string
  /** Baromètre SAV notes of the brand (`BrandDto.serviceBarometer`). */
  serviceBarometer: BrandServiceBarometerDto[]
  /** Brand of the distributor that publishes the barometer (`BrandDto.barometerPublisherBrand`). */
  publisherBrand: boolean
}>()

const { t, te, locale } = useI18n()

const headingId = computed(
  () => `brand-vertical-${props.vertical.verticalId ?? 'unknown'}`
)
const verticalLabel = computed(
  () => props.vertical.verticalName ?? props.vertical.verticalId ?? ''
)
const manufacturerName = computed(
  () => props.vertical.manufacturer?.name ?? null
)
const groupName = computed(() => props.vertical.group?.name ?? null)
const score = computed(() => props.vertical.score ?? null)
const productCount = computed(() => props.vertical.productCount ?? 0)

// Fixed fraction digits and locale: same string on the server and the client.
const formatScore = (value: number): string =>
  new Intl.NumberFormat(locale.value, {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value)

const rankLabel = computed(() => {
  const rank = score.value?.rank
  const total = score.value?.rankedBrandCount
  return rank && total
    ? t('brands.page.rankValue', { rank, total }, rank)
    : null
})

const verticalAverageLabel = computed(() => {
  const average = props.vertical.verticalAverage
  return typeof average === 'number' && Number.isFinite(average)
    ? `${formatScore(average)}/20`
    : null
})

// Category page with its brand facet set to every raw BRAND value merged into this brand
// (case variants, synonyms), so that it lists the productCount products (GOU-3501).
// Hash state read by CategoryPage; the canonical name is the fallback.
const brandTerms = computed(() => {
  const values = (props.vertical.brandValues ?? []).filter(
    value => value.trim().length > 0
  )
  return values.length ? values : props.brandName ? [props.brandName] : []
})

const productsPath = computed(() => {
  const homeUrl = props.vertical.verticalHomeUrl
  if (!homeUrl || !brandTerms.value.length) {
    return null
  }

  return `/${homeUrl}${buildCategoryHash({
    filters: {
      filters: [
        { field: BRAND_FIELD, operator: 'term', terms: brandTerms.value },
      ],
    },
  })}`
})

const topHeadingId = computed(() => `${headingId.value}-top`)

// Already chosen and ordered by front-api (ImpactScore, active offer, page in the sitemap, one per model).
const topProducts = computed(() =>
  (props.vertical.topProducts ?? [])
    .filter(
      product =>
        Boolean(product.fullSlug?.startsWith('/')) &&
        Boolean(product.name?.trim()) &&
        typeof product.impactScore === 'number' &&
        Number.isFinite(product.impactScore)
    )
    .map(product => ({
      name: product.name as string,
      fullSlug: product.fullSlug as string,
      score: formatScore(product.impactScore as number),
    }))
)

const brandParts = computed(() =>
  (props.vertical.brandCriteria ?? []).map((entry, index) => {
    const sourceKey = `components.impactScore.brandPart.sources.${entry.source}`
    const source = te(sourceKey) ? t(sourceKey) : (entry.source ?? '')
    const edition = entry.edition?.trim()
    if (!edition) {
      return {
        key: entry.criterion ?? String(index),
        text: t('components.impactScore.brandPart.brandPage.noEdition', {
          source,
        }),
      }
    }
    const editionLabel = t('components.impactScore.brandPart.editionYear', {
      year: barometerEditionYear(edition, entry.publishedAt),
    })
    // Excluded or absent brand: its products get no brand value (GOU-4469).
    const gap = resolveBrandPartGap(
      {
        publisherBrand: props.publisherBrand,
        serviceBarometer: props.serviceBarometer,
      },
      props.vertical.verticalId,
      edition
    )
    const text = gap
      ? t(`components.impactScore.brandPart.brandPage.${gap}`, {
          brand: props.brandName,
          source,
          edition: editionLabel,
        })
      : t('components.impactScore.brandPart.brandPage.line', {
          brand: props.brandName,
          source,
          edition: editionLabel,
          weight: formatBrandPartShare(entry.weight, locale.value) ?? '',
        })
    return { key: entry.criterion ?? String(index), text }
  })
)

// "Part marque" section of the category methodology page.
const brandPartHref = computed(() => {
  const ecoscorePath = resolveEcoscorePath(
    props.vertical.verticalHomeUrl,
    locale.value
  )
  return ecoscorePath
    ? `${ecoscorePath}#${BRAND_PART_SECTION_ID}`
    : '/impact-score'
})
</script>

<style scoped lang="sass">
.brand-vertical-card
  height: 100%

  &__facts
    display: grid
    gap: 12px
    margin: 0

  &__fact
    display: flex
    flex-wrap: wrap
    align-items: baseline
    justify-content: space-between
    gap: 4px 16px

    dt
      color: rgb(var(--v-theme-text-neutral-secondary))

    dd
      margin: 0 0 0 auto
      color: rgb(var(--v-theme-text-neutral-strong))
      text-align: right

  &__hint
    display: block
    max-width: 32ch
    margin-left: auto
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))

  // Theme primary (#00DE9F) is under 4.5:1 on white: links use the strong text token.
  &__link
    color: rgb(var(--v-theme-text-neutral-strong))
    text-decoration: underline

    &--strong
      font-weight: 600

  &__top-title
    margin: 0 0 var(--space-8)
    font-size: var(--font-size-body)
    font-weight: 600
    color: rgb(var(--v-theme-text-neutral-strong))

  &__top-list
    display: grid
    gap: var(--space-8)
    margin: 0
    padding-left: var(--space-24)

  &__top-item
    overflow-wrap: anywhere

  &__top-score
    margin-left: var(--space-8)
    white-space: nowrap
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__method
    margin: 16px 0 0
    font-size: 0.875rem
    color: rgb(var(--v-theme-text-neutral-secondary))
</style>
