<template>
  <div>
  <!-- PROTOTYPE GOU-4593 (lot 9) : bandeau commun, h1 à gauche, une action. -->
  <PageBanner
    v-if="protoPlanche.on.value"
    tone="plain"
    heading-id="login-title"
    :title="$t('auth.login.title')"
    :breadcrumbs="[{ title: 'Accueil', link: '/' }, { title: $t('auth.login.title') }]"
  >
    <template #intro><p>Connectez-vous avec votre compte Google.</p></template>
  </PageBanner>
  <v-container :class="{ 'proto-login': protoPlanche.on.value }" style="max-width: 400px">
    <h1
      v-if="!protoPlanche.on.value"
      class="text-title-large font-weight-bold mb-6 text-center"
    >
      {{ $t('auth.login.title') }}
    </h1>
    <template v-if="isGoogleSsoEnabled">
      <v-btn
        variant="outlined"
        block
        prepend-icon="mdi-google"
        :href="googleSignInHref"
        data-testid="google-sign-in"
      >
        {{ $t('auth.google.signIn') }}
      </v-btn>
    </template>
  </v-container>
  </div>
</template>

<script setup lang="ts">
// PROTOTYPE GOU-4593 (lot 9).
const protoPlanche = useProtoPlanche()

import { isSafeRedirectTarget } from '~~/shared/utils/_safe-redirect'

definePageMeta({
  // Per-visitor page: kept out of shared caches (GOU-2700).
  htmlCache: false,
})

const { t } = useI18n()
const route = useRoute()
const config = useRuntimeConfig()

const canonicalUrl = useCanonicalUrl()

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
