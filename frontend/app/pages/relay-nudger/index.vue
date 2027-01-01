<template>
  <div class="relay-page">
    <PageHeader
      variant="hero-standard"
      :title="t('relayNudger.hero.title')"
      :subtitle="t('relayNudger.hero.subtitle')"
      layout="single-column"
      container="lg"
      heading-level="h1"
      :og-image="ogImageUrl"
    />

    <v-container class="relay-page__content" max-width="900">
      <p class="relay-page__paragraph">{{ t('relayNudger.intro') }}</p>

      <section
        id="parler-de-nudger"
        class="relay-page__section"
        aria-labelledby="parler-de-nudger-title"
        data-testid="relay-section-share"
      >
        <h2 id="parler-de-nudger-title" class="relay-page__section-title">
          {{ t('relayNudger.share.title') }}
        </h2>
        <ul class="relay-page__list">
          <li>
            {{ t('relayNudger.share.homeLabel') }}
            <a class="relay-page__link" :href="siteOrigin">{{ siteOrigin }}</a>
          </li>
          <li>
            {{ t('relayNudger.share.categoryLabel') }}
            <a class="relay-page__link" :href="categoryExampleUrl">
              {{ categoryExampleUrl }}
            </a>
            {{ t('relayNudger.share.categoryHint') }}
          </li>
          <li>{{ t('relayNudger.share.copyHint') }}</li>
          <li>
            {{ t('relayNudger.share.utmLabel', { domain: siteDomain }) }}
            <code class="relay-page__code">
              {{ t('relayNudger.share.utmPattern') }}
            </code>
            {{ t('relayNudger.share.utmHint') }}
          </li>
        </ul>
      </section>

      <section
        id="donnees-ouvertes"
        class="relay-page__section"
        aria-labelledby="donnees-ouvertes-title"
        data-testid="relay-section-data"
      >
        <h2 id="donnees-ouvertes-title" class="relay-page__section-title">
          {{ t('relayNudger.data.title') }}
        </h2>
        <p class="relay-page__paragraph">{{ t('relayNudger.data.text') }}</p>
        <ul class="relay-page__list">
          <li>
            {{ t('relayNudger.data.downloadLabel') }}
            <NuxtLink class="relay-page__link" to="/opendata">
              {{ t('relayNudger.data.downloadLink', { domain: siteDomain }) }}
            </NuxtLink>
          </li>
          <li>
            {{ t('relayNudger.data.attributionLabel') }}
            <code class="relay-page__code">
              {{ t('relayNudger.data.attribution') }}
            </code>
          </li>
        </ul>
      </section>

      <section
        id="nous-ecrire"
        class="relay-page__section"
        aria-labelledby="nous-ecrire-title"
        data-testid="relay-section-contact"
      >
        <h2 id="nous-ecrire-title" class="relay-page__section-title">
          {{ t('relayNudger.contact.title') }}
        </h2>
        <p class="relay-page__paragraph">
          {{ t('relayNudger.contact.text') }}
          <NuxtLink class="relay-page__link" :to="contactPath">
            {{ t('relayNudger.contact.link') }}
          </NuxtLink>
        </p>
      </section>

      <RelayCopyBlock
        :title="t('relayNudger.copy.title')"
        :lines="copyLines"
        :button-label="t('relayNudger.copy.button')"
        :copied-label="t('relayNudger.copy.copied')"
        :failed-label="t('relayNudger.copy.failed')"
      />
      <p class="relay-page__cited">
        {{ t('relayNudger.copy.citedPages') }}
        <NuxtLink class="relay-page__link" to="/opendata">
          {{ t('relayNudger.copy.opendataLink') }}</NuxtLink>,
        <NuxtLink class="relay-page__link" to="/opensource">
          {{ t('relayNudger.copy.opensourceLink') }}
        </NuxtLink>
      </p>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import RelayCopyBlock from '~/components/domains/relay/RelayCopyBlock.vue'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import {
  getEditionFromHostname,
  getEditionOrigin,
} from '~~/shared/utils/editions'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'

/**
 * "Relayer Nudger" page for associations, media and partners: links, a
 * five-line presentation to copy and the open data licence (GOU-4791, text of
 * the kit-relais document of GOU-4784). No volume figure: the open data page
 * carries them.
 */
definePageMeta({
  name: 'relay-nudger',
})

const COPY_LINE_KEYS = ['l1', 'l2', 'l3', 'l4', 'l5'] as const

const { t, locale } = useI18n()
const requestURL = useRequestURL()

/** Links and texts to copy name the site of the edition; the licence credit does not (GOU-5562). */
const siteOrigin =
  getEditionOrigin(getEditionFromHostname(requestURL.hostname).edition) ??
  requestURL.origin
const siteDomain = new URL(siteOrigin).host
const categoryExampleUrl = computed(() =>
  new URL(String(t('relayNudger.share.categoryPath')), siteOrigin).toString()
)

const currentLocale = computed(() => normalizeLocale(locale.value))

const copyLines = computed(() =>
  COPY_LINE_KEYS.map(key =>
    String(t(`relayNudger.copy.lines.${key}`, { domain: siteDomain }))
  )
)

const contactPath = computed(() =>
  resolveLocalizedRoutePath('contact', currentLocale.value)
)

const canonicalUrl = computed(() =>
  new URL(
    resolveLocalizedRoutePath('relay-nudger', currentLocale.value),
    requestURL.origin
  ).toString()
)

const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

useSeoMeta({
  title: () => String(t('relayNudger.seo.title')),
  description: () => String(t('relayNudger.seo.description')),
  ogTitle: () => String(t('relayNudger.seo.title')),
  ogDescription: () => String(t('relayNudger.seo.description')),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
}))
</script>

<style scoped lang="sass">
.relay-page
  display: flex
  flex-direction: column

.relay-page__content
  padding-top: 32px
  padding-bottom: 56px

.relay-page__section
  margin-bottom: 32px

.relay-page__section-title
  margin-bottom: 12px
  font-size: 1.375rem

.relay-page__paragraph
  max-width: var(--layout-reading-max-width)
  margin-bottom: 12px
  line-height: 1.6

.relay-page__list
  max-width: var(--layout-reading-max-width)
  padding-left: 1.25rem
  line-height: 1.6

  li + li
    margin-top: 8px

.relay-page__code
  overflow-wrap: anywhere

.relay-page__cited
  margin-top: 12px

.relay-page__link
  color: rgb(var(--v-theme-text-link))
  font-weight: 600
</style>
