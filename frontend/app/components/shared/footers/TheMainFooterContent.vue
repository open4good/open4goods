<script lang="ts" setup>
import {
  mdiAccountGroupOutline,
  mdiArrowRight,
  mdiBullhornOutline,
  mdiDatabaseOutline,
  mdiEmailOutline,
  mdiGithub,
  mdiHandshakeOutline,
  mdiLinkedin,
  mdiMessageTextOutline,
  mdiPackageVariantClosed,
  mdiPostOutline,
  mdiRecordCircleOutline,
  mdiScaleBalance,
  mdiShieldLockOutline,
  mdiSortVariant,
  mdiStar,
} from '@mdi/js'
import type { RouteLocationRaw } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useCookie, useRuntimeConfig } from '#app'

import { useFooterLogoAsset } from '~~/app/composables/useThemedAsset'
import LatestReleaseBadge from '~/components/domains/releases/LatestReleaseBadge.vue'
import { useVerticalsLinks } from '~/composables/categories/useVerticalsLinks'

import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'
import { isRouteInEdition } from '~~/shared/utils/edition-indexing'
import {
  HOTJAR_RECORDING_COOKIE_NAME,
  isHotjarRecordingCookieEnabled,
} from '~~/shared/utils/hotjar-recording'

type FooterLink = {
  label: string
  to?: RouteLocationRaw
  href?: string
  target?: string
  rel?: string
  icon?: string
}

const { t, locale } = useI18n()
const currentLocale = computed(() => normalizeLocale(locale.value))
const blogPath = computed(() =>
  resolveLocalizedRoutePath('blog', currentLocale.value)
)
const hasBlog = computed(() => isRouteInEdition('blog', currentLocale.value))
const hasReleases = computed(() =>
  isRouteInEdition('releases', currentLocale.value)
)
const feedbackPath = computed(() =>
  resolveLocalizedRoutePath('feedback', currentLocale.value)
)
const categoriesPath = computed(() =>
  resolveLocalizedRoutePath('categories', currentLocale.value)
)
const releasesPath = computed(() =>
  resolveLocalizedRoutePath('releases', currentLocale.value)
)
const currentYear = computed(() => new Date().getFullYear())
const linkedinUrl = computed(() => String(t('siteIdentity.links.linkedin')))

const highlightLinks = computed<FooterLink[]>(() => [
  {
    label: t('siteIdentity.footer.highlightLinks.ecoscore'),
    to: resolveLocalizedRoutePath('/impact-score', currentLocale.value),
    icon: mdiStar,
  },
  {
    label: t('siteIdentity.footer.highlightLinks.allProducts'),
    to: categoriesPath.value,
    icon: mdiPackageVariantClosed,
  },
  {
    label: t('siteIdentity.footer.highlightLinks.aiAssistant'),
    to: resolveLocalizedRoutePath('ai-assistant', currentLocale.value),
    icon: mdiMessageTextOutline,
  },
])

const resourceLinks = computed<FooterLink[]>(() => [
  {
    label: t('siteIdentity.footer.comparator.links.openData'),
    to: '/opendata',
    icon: mdiDatabaseOutline,
  },
  {
    label: t('siteIdentity.footer.comparator.links.relay'),
    to: resolveLocalizedRoutePath('relay-nudger', currentLocale.value),
    icon: mdiBullhornOutline,
  },
  {
    label: t('siteIdentity.footer.comparator.links.openSource'),
    to: '/opensource',
    icon: mdiGithub,
  },
  {
    label: t('siteIdentity.footer.comparator.links.rankingPolicy'),
    to: resolveLocalizedRoutePath('ranking-and-listing', currentLocale.value),
    icon: mdiSortVariant,
  },
  {
    label: t('siteIdentity.footer.comparator.links.privacy'),
    to: resolveLocalizedRoutePath('data-privacy', currentLocale.value),
    icon: mdiShieldLockOutline,
  },
  {
    label: t('siteIdentity.footer.comparator.links.legal'),
    to: resolveLocalizedRoutePath('legal-notice', currentLocale.value),
    icon: mdiScaleBalance,
  },
])

const communityLinks = computed<FooterLink[]>(() => [
  {
    label: t('siteIdentity.footer.community.links.team'),
    to: resolveLocalizedRoutePath('team', currentLocale.value),
    icon: mdiAccountGroupOutline,
  },
  {
    label: t('siteIdentity.footer.community.links.partners'),
    to: resolveLocalizedRoutePath('partners', currentLocale.value),
    icon: mdiHandshakeOutline,
  },
])

const feedbackLinks = computed<FooterLink[]>(() => [
  {
    label: t('siteIdentity.footer.feedback.links.feedback'),
    to: feedbackPath.value,
    icon: mdiMessageTextOutline,
  },
  {
    label: t('siteIdentity.footer.feedback.links.contact'),
    to: resolveLocalizedRoutePath('contact', currentLocale.value),
    icon: mdiEmailOutline,
  },
  {
    label: t('siteIdentity.footer.feedback.links.linkedin'),
    href: linkedinUrl.value,
    target: '_blank',
    rel: 'noopener nofollow',
    icon: mdiLinkedin,
  },
])

const footerLogo = useFooterLogoAsset()
const verticalLinks = await useVerticalsLinks()

const hotjarCookie = useCookie(HOTJAR_RECORDING_COOKIE_NAME, {
  watch: true,
})
const hotjarMode = useRuntimeConfig().public.hotjar.mode
// A browser may still hold the cookie after Hotjar was turned off.
const isRecording = computed(
  () =>
    hotjarMode !== 'never' && isHotjarRecordingCookieEnabled(hotjarCookie.value)
)
</script>

<template>
  <v-container
    class="footer-container py-10"
    fluid
    role="group"
    aria-labelledby="footer-heading"
  >
    <p id="footer-heading" class="sr-only">
      {{ t('siteIdentity.footer.accessibleTitle') }}
    </p>

    <v-row class="g-8 footer-upper justify-center">
      <v-col cols="12" md="3">
        <div class="footer-panel d-flex flex-column ga-4">
          <div
            class="footer-section-title text-title-large font-weight-semibold"
          >
            {{ t('siteIdentity.footer.feedback.title') }}
          </div>

          <div class="footer-action-title text-title-large">
            <span>{{ t('siteIdentity.footer.feedback.cta') }}</span>
          </div>

          <nav
            class="d-flex flex-column ga-1 mt-2"
            :aria-label="t('siteIdentity.footer.feedback.title')"
          >
            <ul class="footer-list">
              <li
                v-for="link in feedbackLinks"
                :key="String(link.to ?? link.href ?? link.label)"
                class="footer-list-item"
              >
                <NuxtLink
                  :to="link.to"
                  :href="link.href"
                  class="py-1 px-2 d-flex align-center"
                  :class="{ 'text-decoration-none': true }"
                  :target="link.target"
                  :rel="link.rel"
                >
                  <v-icon
                    v-if="link.icon"
                    :icon="link.icon"
                    size="18"
                    class="me-2"
                  />
                  <span class="text-body-medium">{{ link.label }}</span>
                </NuxtLink>
              </li>
            </ul>
          </nav>
        </div>
      </v-col>

      <v-col cols="12" md="4">
        <div class="footer-panel d-flex flex-column ga-4">
          <div class="footer-action-title text-title-large">
            <span>{{ t('siteIdentity.footer.highlightLinks.title') }}</span>
          </div>
          <nav
            class="d-flex flex-column ga-1 mt-2"
            :aria-label="t('siteIdentity.footer.highlightLinks.title')"
          >
            <ul class="footer-list">
              <li
                v-for="link in highlightLinks"
                :key="String(link.to ?? link.href ?? link.label)"
                class="footer-list-item"
              >
                <NuxtLink
                  :to="link.to"
                  :href="link.href"
                  class="py-1 px-2 d-flex align-center"
                  :class="{ 'text-decoration-none': true }"
                >
                  <v-icon
                    v-if="link.icon"
                    :icon="link.icon"
                    size="18"
                    class="me-2"
                  />
                  <span class="text-body-medium">{{ link.label }}</span>
                </NuxtLink>
              </li>
            </ul>
          </nav>

          <div class="footer-action-title text-title-large">
            <span>{{ t('siteIdentity.footer.comparator.title') }}</span>
          </div>
          <nav
            class="d-flex flex-column ga-1 mt-2"
            :aria-label="t('siteIdentity.footer.comparator.title')"
          >
            <ul class="footer-list">
              <li
                v-for="link in resourceLinks"
                :key="String(link.to ?? link.href ?? link.label)"
                class="footer-list-item"
              >
                <NuxtLink
                  :to="link.to"
                  :href="link.href"
                  class="py-1 px-2 d-flex align-center"
                  :class="{ 'text-decoration-none': true }"
                >
                  <v-icon
                    v-if="link.icon"
                    :icon="link.icon"
                    size="18"
                    class="me-2"
                  />
                  <span class="text-body-medium">{{ link.label }}</span>
                </NuxtLink>
              </li>
            </ul>
          </nav>
        </div>
      </v-col>

      <v-col cols="12" md="4">
        <div class="footer-panel d-flex flex-column ga-4">
          <p class="footer-mission text-body-large mb-0">
            {{ t('siteIdentity.footer.mission') }}
          </p>

          <v-btn
            v-if="hasBlog"
            :to="blogPath"
            variant="text"
            :append-icon="mdiArrowRight"
            color="text-text-on-inverse"
            class="footer-link-btn px-0"
          >
            <template #prepend>
              <v-icon :icon="mdiPostOutline" size="18" class="me-2" />
            </template>
            {{ t('siteIdentity.footer.blogLink') }}
          </v-btn>

          <div
            class="footer-section-title text-title-large font-weight-semibold"
          >
            {{ t('siteIdentity.footer.community.title') }}
          </div>
          <nav
            class="d-flex flex-column ga-1 mt-2"
            :aria-label="t('siteIdentity.footer.community.title')"
          >
            <ul class="footer-list">
              <li
                v-for="link in communityLinks"
                :key="String(link.to ?? link.href ?? link.label)"
                class="footer-list-item"
              >
                <NuxtLink
                  :to="link.to"
                  :href="link.href"
                  class="py-1 px-2 d-flex align-center"
                  :class="{ 'text-decoration-none': true }"
                >
                  <v-icon
                    v-if="link.icon"
                    :icon="link.icon"
                    size="18"
                    class="me-2"
                  />
                  <span class="text-body-medium">{{ link.label }}</span>
                </NuxtLink>
              </li>
            </ul>
          </nav>
        </div>
      </v-col>
    </v-row>

    <nav
      v-if="verticalLinks.length"
      class="footer-verticals mt-8"
      :aria-label="t('siteIdentity.footer.verticals.title')"
    >
      <div class="footer-action-title text-title-large mb-2">
        {{ t('siteIdentity.footer.verticals.title') }}
      </div>
      <v-row dense>
        <v-col
          v-for="vertical in verticalLinks"
          :key="vertical.id"
          cols="12"
          sm="6"
          md="3"
        >
          <NuxtLink
            :to="vertical.href"
            class="footer-vertical-link text-body-medium font-weight-bold text-decoration-none"
          >
            {{ vertical.title }}
          </NuxtLink>
          <ul class="footer-list">
            <li
              v-for="subCategory in vertical.subCategories"
              :key="subCategory.id"
              class="footer-list-item"
            >
              <NuxtLink
                :to="subCategory.href"
                class="py-1 px-2 d-flex align-center text-decoration-none"
              >
                <span class="text-body-medium">{{ subCategory.title }}</span>
              </NuxtLink>
            </li>
          </ul>
        </v-col>
      </v-row>
    </nav>

    <v-divider class="my-8 footer-divider" color="text-text-on-inverse" />

    <v-row class="justify-center text-center footer-bottom">
      <v-col cols="12" class="d-flex flex-column align-center ga-4">
        <NuxtLink to="/" class="footer-logo-link d-inline-flex">
          <v-img
            :src="footerLogo"
            :alt="t('siteIdentity.footer.logoAlt')"
            width="40"
            height="40"
            class="footer-logo"
          />
        </NuxtLink>

        <p class="footer-meta mb-0 text-body-medium">
          {{ t('siteIdentity.footer.copyright', { year: currentYear }) }}
        </p>
        <LatestReleaseBadge
          v-if="hasReleases"
          class="footer-latest-badge"
          dense
          :scroll-target="releasesPath"
        />

        <v-chip
          v-if="isRecording"
          color="state-error-bg"
          variant="flat"
          size="small"
          class="font-weight-bold"
        >
          <v-icon start :icon="mdiRecordCircleOutline" class="mr-1" />
          {{ t('siteIdentity.footer.recordingEnabled') }}
        </v-chip>
      </v-col>
    </v-row>
  </v-container>
</template>

<style lang="postcss" scoped>
.footer-container {
  max-width: none;
  width: 100%;
  padding-inline: clamp(24px, 6vw, 96px);
  color: rgb(var(--v-theme-text-on-inverse));
}

.footer-upper {
  position: relative;
  z-index: 1;
}

.footer-panel {
  padding: 24px;
  border-radius: 20px;
  background: rgba(var(--v-theme-text-on-inverse), 0.08);
  border: 1px solid rgba(var(--v-theme-text-on-inverse), 0.16);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  box-shadow: 0 18px 42px -24px rgba(var(--v-theme-shadow-primary-600), 0.35);
  height: 100%;
}

.footer-mission {
  line-height: 1.6;
  color: rgba(var(--v-theme-text-on-inverse), 0.96);
}

.footer-link-btn {
  justify-content: flex-start;
  text-transform: none;
  font-weight: 600;
  letter-spacing: 0.01em;
}

.footer-link-btn :deep(.v-btn__append) {
  opacity: 0.9;
}

.footer-action-title {
  display: inline-flex;
  align-items: center;
  font-weight: 600;
  letter-spacing: 0.01em;
  color: rgb(var(--v-theme-text-on-inverse));
}

.footer-section-title {
  color: rgb(var(--v-theme-text-on-inverse));
  text-transform: uppercase;
  letter-spacing: 0.08em;
}

.footer-list {
  list-style: none;
  padding: 0;
  margin: 0;
}

.footer-list-item {
  min-height: 32px;
  border-radius: 12px;
  transition: background-color 0.2s ease;
  color: inherit;
  text-decoration: none;
}

.footer-vertical-link {
  color: inherit;
  display: inline-block;
  padding: 4px 8px;
}

.footer-list-item > a {
  border-radius: 12px;
  color: inherit;
  text-decoration: none;
}

.footer-list-item:hover > a {
  background-color: rgba(var(--v-theme-text-on-inverse), 0.1);
  text-decoration: none;
}

.footer-bottom {
  position: relative;
  z-index: 1;
}

.footer-latest-badge {
  align-self: center;
}

.footer-logo {
  max-width: 160px;
  filter: drop-shadow(0 8px 18px rgba(var(--v-theme-shadow-primary-600), 0.45));
}

.footer-logo-link {
  transition: opacity 0.2s ease;
}

.footer-logo-link:hover {
  opacity: 0.85;
}

.footer-meta {
  color: rgba(var(--v-theme-text-on-inverse), 0.72);
}

/* DA v1: text.on-inverse opaque, 72 % is 4.25:1 on surface.inverse (docs/design/couleurs.md § 5). */
.v-theme--nudger-v1 .footer-meta,
.v-theme--dark-v1 .footer-meta {
  color: rgb(var(--v-theme-text-on-inverse));
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}
</style>
