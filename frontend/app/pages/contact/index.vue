<template>
  <div class="contact-page">
    <PageHeader
      variant="hero-standard"
      :title="pageTitle"
      :subtitle="t('contact.hero.subtitle')"
      heading-level="h1"
      :heading-id="'contact-hero-heading'"
      :eyebrow="t('contact.hero.eyebrow')"
      background="image"
      background-image-asset-key="contactBackground"
      surface-variant="pulse"
      container="xl"
    />

    <ContactFormCard
      :site-key="siteKey"
      :submitting="submitting"
      :success="success"
      :error-message="formError"
      :initial-subject="initialSubject"
      :initial-message="initialMessage"
      @submit="handleFormSubmit"
      @reset-feedback="handleResetFeedback"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { FetchError } from 'ofetch'
import type { ContactResponseDto } from '~~/shared/api-client'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import type { ContactFormPayload } from '~/components/domains/contact/ContactFormCard.vue'

definePageMeta({
  ssr: true,
})

const { t, te, locale } = useI18n()
const route = useRoute()
const runtimeConfig = useRuntimeConfig()
const requestURL = useRequestURL()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const siteKey = computed(() => runtimeConfig.public.hcaptchaSiteKey ?? '')
const submitting = ref(false)
const success = ref(false)
const formError = ref<string | null>(null)

const MAX_SUBJECT_LENGTH = 180
const MAX_MESSAGE_LENGTH = 1200
const MAX_TITLE_KEY_LENGTH = 160

const normalizePrefillValue = (value: unknown, maxLength: number) => {
  if (typeof value !== 'string') {
    return ''
  }

  const trimmed = value.trim()

  if (!trimmed) {
    return ''
  }

  return trimmed.slice(0, maxLength)
}

const initialSubject = computed(() =>
  normalizePrefillValue(route.query.subject, MAX_SUBJECT_LENGTH)
)
const initialMessage = computed(() =>
  normalizePrefillValue(route.query.message, MAX_MESSAGE_LENGTH)
)
const prefillTitleKey = computed(() =>
  normalizePrefillValue(route.query.titleKey, MAX_TITLE_KEY_LENGTH)
)
const titleOverride = ref<string | null>(null)
const pageTitle = computed(() =>
  titleOverride.value ? titleOverride.value : String(t('contact.hero.title'))
)
const linkedinUrl = computed(() => String(t('siteIdentity.links.linkedin')))

const applyTitleOverride = () => {
  if (!prefillTitleKey.value) {
    titleOverride.value = null
    return
  }
  if (!te(prefillTitleKey.value)) {
    titleOverride.value = null
    return
  }
  titleOverride.value = String(t(prefillTitleKey.value))
}

onMounted(() => {
  applyTitleOverride()
})

watch(
  prefillTitleKey,
  () => {
    if (!import.meta.client) {
      return
    }
    applyTitleOverride()
  },
  { immediate: false }
)

const canonicalUrl = computed(() =>
  new URL(
    resolveLocalizedRoutePath('contact', locale.value),
    requestURL.origin
  ).toString()
)

const siteName = computed(() => String(t('siteIdentity.siteName')))
const ogLocale = computed(() => locale.value.replace('-', '_'))
const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)
const ogImageAlt = computed(() => String(t('contact.seo.imageAlt')))

const fallbackErrorMessage = computed(() =>
  String(t('contact.form.feedback.genericError'))
)

const extractErrorMessage = (error: unknown): string => {
  if (error instanceof FetchError) {
    const data = error.data as {
      statusMessage?: string
      message?: string
    } | null

    if (data?.statusMessage) {
      return data.statusMessage
    }

    if (data?.message) {
      return data.message
    }

    if (error.message) {
      return error.message
    }
  }

  if (error instanceof Error && error.message) {
    return error.message
  }

  if (typeof error === 'string' && error.length > 0) {
    return error
  }

  return fallbackErrorMessage.value
}

const handleResetFeedback = () => {
  success.value = false
  formError.value = null
}

const handleFormSubmit = async (payload: ContactFormPayload) => {
  submitting.value = true
  success.value = false
  formError.value = null

  try {
    const response = await $fetch<ContactResponseDto>('/api/contact', {
      method: 'POST',
      headers: {
        ...requestHeaders,
        'content-type': 'application/json',
      },
      body: payload,
    })

    const isSuccess = response?.success ?? true
    success.value = isSuccess

    if (!isSuccess) {
      formError.value = fallbackErrorMessage.value
    }
  } catch (error) {
    console.error('Contact submission failed', error)
    success.value = false
    formError.value = extractErrorMessage(error)
  } finally {
    submitting.value = false
  }
}

const contactPageJsonLd = computed(() => ({
  '@context': 'https://schema.org',
  '@type': 'ContactPage',
  name: String(t('contact.seo.title')),
  description: String(t('contact.seo.description')),
  url: canonicalUrl.value,
  mainEntity: {
    '@type': 'Organization',
    name: siteName.value,
    url: new URL('/', requestURL.origin).toString(),
    logo: ogImageUrl.value,
    sameAs: [linkedinUrl.value].filter(Boolean),
  },
}))

useSeoMeta({
  title: () => String(t('contact.seo.title')),
  description: () => String(t('contact.seo.description')),
  ogTitle: () => String(t('contact.seo.title')),
  ogDescription: () => String(t('contact.seo.description')),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
  ogSiteName: () => siteName.value,
  ogLocale: () => ogLocale.value,
  ogImageAlt: () => ogImageAlt.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
  script: [
    {
      key: 'contact-page-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(contactPageJsonLd.value),
    },
  ],
}))
</script>

<style scoped lang="sass">
.contact-page
  display: flex
  flex-direction: column
  gap: 0
</style>
