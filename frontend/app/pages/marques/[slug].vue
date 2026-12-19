<template>
  <div>
  <!-- PROTOTYPE GOU-4593 (hors lot) : bandeau commun blanc à filet, nom de marque en casse de titre. -->
  <PageBanner
    v-if="protoPlanche.on.value"
    tone="plain"
    heading-id="brand-title"
    :title="protoBrandTitle"
    :breadcrumbs="[{ title: 'Accueil', link: '/' }, { title: 'Marques' }, { title: protoBrandTitle }]"
    :meta="protoBrandMeta"
  >
    <template #intro>
      <p>{{ t('brands.page.intro', { brand: protoBrandTitle }) }}</p>
    </template>
  </PageBanner>
  <v-container class="py-6 py-md-10" max-width="1100">
    <template v-if="!protoPlanche.on.value">
      <h1 class="text-headline-large mb-4">{{ brandName }}</h1>
      <p class="brand-page__intro mb-8">
        {{ t('brands.page.intro', { brand: brandName }) }}
      </p>
    </template>

    <v-row v-if="verticals.length">
      <v-col
        v-for="vertical in verticals"
        :key="vertical.verticalId"
        cols="12"
        md="6"
        data-test="brand-vertical"
      >
        <BrandVerticalCard
          :vertical="vertical"
          :brand-name="brandName"
          :service-barometer="serviceBarometer"
          :publisher-brand="data?.barometerPublisherBrand === true"
        />
      </v-col>
    </v-row>
    <p v-else data-test="brand-empty">{{ t('brands.page.empty') }}</p>

    <!-- Information only, under the score blocks and apart from them (GOU-3733, GOU-4001). -->
    <BrandServiceBarometerSection
      v-if="serviceBarometer.length"
      :barometer="serviceBarometer"
      :brand-name="brandName"
      :publisher-brand="data?.barometerPublisherBrand === true"
      class="mt-8"
    />
    <BrandCommitmentsSection
      v-if="commitments.length"
      :commitments="commitments"
      class="mt-8"
    />
    <BrandRecallsSection
      v-if="recalls.length"
      :recalls="recalls"
      :recall-count="data?.recallCount"
      class="mt-8"
    />
    <!-- Press articles reviewed by Nudger, never controversies (GOU-4475). -->
    <BrandNewsSection v-if="news.length" :news="news" class="mt-8" />
  </v-container>
  </div>
</template>

<script setup lang="ts">
// PROTOTYPE GOU-4593 (hors lot) : bandeau de la page marque.
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import BrandCommitmentsSection from '~/components/domains/brands/BrandCommitmentsSection.vue'
import BrandNewsSection from '~/components/domains/brands/BrandNewsSection.vue'
import BrandRecallsSection from '~/components/domains/brands/BrandRecallsSection.vue'
import BrandServiceBarometerSection from '~/components/domains/brands/BrandServiceBarometerSection.vue'
import BrandVerticalCard from '~/components/domains/brands/BrandVerticalCard.vue'
import type { BrandDto } from '~~/shared/api-client'

const protoPlanche = useProtoPlanche()
const protoBrandTitle = computed(() => {
  const name = String(brandName.value ?? '')
  return name === name.toUpperCase() && name.length > 3
    ? name.charAt(0) + name.slice(1).toLowerCase()
    : name
})
const protoBrandMeta = computed(() => {
  const list = verticals.value ?? []
  const rated = list.reduce((sum, v) => sum + (v.score?.productCount ?? 0), 0)
  return `${list.length} catégories · ${rated} produits notés`
})

// Brand page of GOU-3433 lot 1 (GOU-3475): hidden launch. Off, it answers 404;
// on, it stays noindex and out of the sitemap until Goulven opens it in production.
const { t } = useI18n()
const route = useRoute()
const runtimeConfig = useRuntimeConfig()

if (!runtimeConfig.public.brandPagesEnabled) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Not Found',
    fatal: true,
  })
}

const slug = String(route.params.slug ?? '')
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const { data, error } = await useAsyncData<BrandDto>(`brand-${slug}`, () =>
  $fetch<BrandDto>(`/api/brands/${encodeURIComponent(slug)}`, {
    headers: requestHeaders,
  })
)

if (error.value || !data.value) {
  const statusCode = error.value?.statusCode === 404 ? 404 : 500
  throw createError({
    statusCode,
    statusMessage: statusCode === 404 ? 'Not Found' : 'Brand unavailable',
    fatal: true,
  })
}

const brandName = computed(() => data.value?.name ?? slug)
const verticals = computed(() => data.value?.verticals ?? [])
const commitments = computed(() => data.value?.commitments ?? [])
const recalls = computed(() => data.value?.recalls ?? [])
const serviceBarometer = computed(() => data.value?.serviceBarometer ?? [])
const news = computed(() => data.value?.news ?? [])

const seoTitle = computed(() =>
  t('brands.page.metaTitle', { brand: brandName.value })
)
const seoDescription = computed(() =>
  t('brands.page.metaDescription', { brand: brandName.value })
)

useSeoMeta({
  title: () => seoTitle.value,
  description: () => seoDescription.value,
  ogTitle: () => seoTitle.value,
  ogDescription: () => seoDescription.value,
  robots: 'noindex, nofollow',
})
</script>

<style scoped lang="sass">
.brand-page__intro
  max-width: 70ch
  color: rgb(var(--v-theme-text-neutral-secondary))
</style>
