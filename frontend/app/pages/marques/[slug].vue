<template>
  <v-container class="py-6 py-md-10" max-width="1100">
    <h1 class="text-headline-large mb-4">{{ brandName }}</h1>
    <p class="brand-page__intro mb-8">
      {{ t('brands.page.intro', { brand: brandName }) }}
    </p>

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
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import BrandCommitmentsSection from '~/components/domains/brands/BrandCommitmentsSection.vue'
import BrandNewsSection from '~/components/domains/brands/BrandNewsSection.vue'
import BrandRecallsSection from '~/components/domains/brands/BrandRecallsSection.vue'
import BrandServiceBarometerSection from '~/components/domains/brands/BrandServiceBarometerSection.vue'
import BrandVerticalCard from '~/components/domains/brands/BrandVerticalCard.vue'
import { useCanonicalUrl } from '~/composables/useCanonicalUrl'
import { buildBrandJsonLd } from '~/utils/brand-jsonld'
import type { BrandDto } from '~~/shared/api-client'

// Brand page of GOU-3433 (GOU-3475), opened on GOU-4662: a page served (200) is a
// brand rated in at least one enabled vertical, hence indexable; front-api answers
// 404 for any other brand. Off, brandPagesEnabled answers 404.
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

// front-api normalizes the requested slug and answers with the canonical one
// (GOU-4747): /marques/LG answers 301 to /marques/lg, query kept. An unknown
// brand, whatever its case, already answered 404 above.
if (data.value.slug && data.value.slug !== slug) {
  await navigateTo(
    {
      path: `/marques/${encodeURIComponent(data.value.slug)}`,
      query: route.query,
    },
    { redirectCode: 301, replace: true }
  )
}

const brandName = computed(() => data.value?.name ?? slug)
// The slug returned by front-api, not the URL one.
const canonicalSlug = computed(() => data.value?.slug || slug)
const canonicalUrl = useCanonicalUrl(
  () => `/marques/${encodeURIComponent(canonicalSlug.value)}`
)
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
  ogUrl: () => canonicalUrl.value ?? undefined,
})

useHead(() => ({
  link: canonicalUrl.value
    ? [{ rel: 'canonical', href: canonicalUrl.value }]
    : [],
  script: [
    {
      key: 'brand-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(
        buildBrandJsonLd({ name: brandName.value, url: canonicalUrl.value })
      ),
    },
  ],
}))
</script>

<style scoped lang="sass">
.brand-page__intro
  max-width: 70ch
  color: rgb(var(--v-theme-text-neutral-secondary))
</style>
