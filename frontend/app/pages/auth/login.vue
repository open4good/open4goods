<template>
  <div>
    <PageBanner
      :title="t('auth.login.title')"
      :heading-id="headingId"
      :breadcrumbs="breadcrumbs"
      :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
    >
      <template v-if="isGoogleSsoEnabled" #intro>
        <p>{{ t('auth.login.intro') }}</p>
      </template>
    </PageBanner>
    <!-- Vuetify props and classes only: a style of this page would link the content sheet (config/style-chunks.ts). -->
    <v-container v-if="isGoogleSsoEnabled" fluid class="page-column py-6 px-4">
      <v-row>
        <v-col cols="12" sm="6" md="4">
          <v-btn
            variant="outlined"
            block
            height="48"
            prepend-icon="mdi-google"
            :href="googleSignInHref"
            data-testid="google-sign-in"
          >
            {{ t('auth.google.signIn') }}
          </v-btn>
        </v-col>
      </v-row>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { isSafeRedirectTarget } from '~~/shared/utils/_safe-redirect'

// Async: a static import would move the banner stylesheet to other CSS chunks (config/style-chunks.ts).
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t } = useI18n()
const route = useRoute()
const config = useRuntimeConfig()

const canonicalUrl = useCanonicalUrl()

const headingId = useId()
const breadcrumbs = computed(() => [
  { title: t('navigation.home'), link: '/' },
  { title: t('auth.login.title') },
])

const isGoogleSsoEnabled = computed(() => config.public.googleSsoEnabled)
const googleSignInHref = computed(
  () => `/auth/google?redirect=${encodeURIComponent(resolveRedirectTarget())}`
)

useHead(() => ({
  link: canonicalUrl.value
    ? [
        {
          rel: 'canonical',
          href: canonicalUrl.value,
        },
      ]
    : [],
}))

useSeoMeta({
  title: () => String(t('auth.login.seoTitle')),
  ogUrl: () => canonicalUrl.value || undefined,
})

const resolveRedirectTarget = () => {
  const redirectQuery = route.query.redirect

  if (Array.isArray(redirectQuery)) {
    const firstValidTarget = redirectQuery.find(
      (candidate): candidate is string => isSafeRedirectTarget(candidate)
    )
    if (firstValidTarget) {
      return firstValidTarget
    }
  }

  if (isSafeRedirectTarget(redirectQuery)) {
    return redirectQuery
  }

  const redirectedFrom = route.redirectedFrom?.fullPath

  if (isSafeRedirectTarget(redirectedFrom)) {
    return redirectedFrom
  }

  return '/'
}
</script>
