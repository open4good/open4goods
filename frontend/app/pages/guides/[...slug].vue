<script setup lang="ts">
import BuyingGuideRenderer from '~/components/docs/BuyingGuideRenderer.vue'
import {
  resolveGuideDocPath,
  useDocsContent,
  type DocsDoc,
} from '~/composables/useDocsContent'
import { getEditionLanguage } from '~~/shared/utils/editions'
import { normalizeLocale } from '~~/shared/utils/localized-routes'

definePageMeta({ lazy: true })

const route = useRoute()
const requestURL = useRequestURL()
const { t, locale } = useI18n()
const { getDocByPath } = useDocsContent()

const rawSlug = route.params.slug
const slugSegments = Array.isArray(rawSlug)
  ? rawSlug.filter((s): s is string => typeof s === 'string')
  : typeof rawSlug === 'string'
    ? [rawSlug]
    : []

const guideSlug = slugSegments.join('/')

if (!guideSlug) {
  throw createError({
    statusCode: 404,
    message: 'Guide not found',
    fatal: false,
  })
}

// useAsyncData carries the server result to the browser: a bare `await` would run again at
// hydration and turn the rendered guide into a 404.
const guideDocPath = resolveGuideDocPath({
  verticalId: 'default',
  guideSlug,
  language: getEditionLanguage(normalizeLocale(locale.value)),
})
const { data: guideDoc } = await useAsyncData(`guide-doc:${guideDocPath}`, () =>
  getDocByPath({ path: guideDocPath })
)
const doc = (guideDoc.value ?? null) as DocsDoc | null

if (!doc) {
  throw createError({
    statusCode: 404,
    message: 'Guide not found',
    fatal: false,
  })
}

const canonicalPath = `/guides/${guideSlug}`
const canonicalUrl = new URL(canonicalPath, requestURL.origin).toString()

useSeoMeta({
  title: () => doc.title ?? guideSlug,
  description: () => doc.description ?? '',
  ogTitle: () => doc.title ?? guideSlug,
  ogDescription: () => doc.description ?? '',
  ogUrl: () => canonicalUrl,
})

useHead({
  link: [{ rel: 'canonical', href: canonicalUrl }],
})

const breadcrumbs = [{ title: t('buyingGuide.breadcrumbs.home'), to: '/' }]

const guideContext = {
  verticalId: 'default',
  categorySlug: 'guides',
  categoryPath: '/guides',
  categoryTitle: '',
}
</script>

<template>
  <BuyingGuideRenderer
    :doc="doc"
    :guide-context="guideContext"
    :breadcrumbs="breadcrumbs"
  />
</template>
