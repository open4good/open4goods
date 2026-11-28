<template>
  <div class="ai-assistant-page">
    <PageHeader
      variant="hero-standard"
      :eyebrow="t('aiAssistantPage.hero.eyebrow')"
      :title="t('aiAssistantPage.hero.title')"
      :subtitle="t('aiAssistantPage.hero.subtitle')"
      layout="single-column"
      container="lg"
      heading-level="h1"
      :primary-cta="primaryCta"
      :og-image="ogImageUrl"
    />

    <v-container class="ai-assistant-page__content" max-width="1100">
      <section
        id="exemple"
        class="ai-assistant-page__section"
        aria-labelledby="ai-assistant-example-title"
      >
        <h2 id="ai-assistant-example-title" class="ai-assistant-page__title">
          {{ t('aiAssistantPage.example.title') }}
        </h2>
        <p class="ai-assistant-page__lead">
          {{ t('aiAssistantPage.example.intro') }}
        </p>
        <ul class="ai-assistant-page__facts">
          <li v-for="key in FACT_KEYS" :key="key">
            <v-icon
              :icon="mdiCheckCircleOutline"
              size="18"
              color="primary"
              class="me-2"
              aria-hidden="true"
            />
            {{ t(`aiAssistantPage.facts.${key}`) }}
          </li>
        </ul>
        <AiAssistantExampleChat />
      </section>

      <section
        id="installer"
        class="ai-assistant-page__section"
        aria-labelledby="ai-assistant-install-title"
        data-testid="ai-assistant-install"
      >
        <h2 id="ai-assistant-install-title" class="ai-assistant-page__title">
          {{ t('aiAssistantPage.install.title') }}
        </h2>
        <p class="ai-assistant-page__lead">
          {{ t('aiAssistantPage.install.intro') }}
        </p>
        <p class="ai-assistant-page__note">
          {{ t('aiAssistantPage.install.clientParam') }}
        </p>

        <div
          v-for="group in CLIENT_GROUPS"
          :key="group"
          class="ai-assistant-page__group"
        >
          <h3 class="ai-assistant-page__group-title">
            {{ t(`aiAssistantPage.install.groups.${group}.title`) }}
          </h3>
          <p class="ai-assistant-page__note">
            {{ t(`aiAssistantPage.install.groups.${group}.intro`) }}
          </p>
          <v-row>
            <v-col
              v-for="client in clientsByGroup[group]"
              :key="client.id"
              cols="12"
              :md="group === 'chat' ? 4 : 6"
            >
              <AiAssistantInstallCard
                :client="client"
                :install-url="buildMcpInstallUrl(mcpServerUrl, client.slug)"
              />
            </v-col>
          </v-row>
        </div>

        <v-card
          class="ai-assistant-page__other"
          variant="tonal"
          rounded="lg"
          data-testid="ai-assistant-other-client"
        >
          <v-card-item>
            <v-card-title tag="h3" class="ai-assistant-page__group-title mb-0">
              {{ t('aiAssistantPage.install.other.title') }}
            </v-card-title>
          </v-card-item>
          <v-card-text class="ai-assistant-page__other-body">
            <p class="mb-0">{{ t('aiAssistantPage.install.other.text') }}</p>
            <AiAssistantCopyField
              :value="genericServerUrl"
              :label="t('aiAssistantPage.install.urlLabel')"
            />
          </v-card-text>
        </v-card>
      </section>

      <section
        id="outils"
        class="ai-assistant-page__section"
        aria-labelledby="ai-assistant-tools-title"
        data-testid="ai-assistant-tools"
      >
        <h2 id="ai-assistant-tools-title" class="ai-assistant-page__title">
          {{ t('aiAssistantPage.tools.title') }}
        </h2>
        <p class="ai-assistant-page__lead">
          {{ t('aiAssistantPage.tools.intro') }}
        </p>
        <v-row>
          <v-col v-for="tool in TOOLS" :key="tool.key" cols="12" sm="6" lg="4">
            <v-card class="ai-assistant-page__tool" variant="flat" rounded="lg">
              <v-card-item>
                <template #prepend>
                  <v-avatar color="primary" variant="tonal" size="40">
                    <v-icon :icon="tool.icon" aria-hidden="true" />
                  </v-avatar>
                </template>
                <v-card-title tag="h3" class="ai-assistant-page__tool-title">
                  {{ t(`aiAssistantPage.tools.items.${tool.key}.title`) }}
                </v-card-title>
              </v-card-item>
              <v-card-text>
                {{ t(`aiAssistantPage.tools.items.${tool.key}.text`) }}
              </v-card-text>
            </v-card>
          </v-col>
        </v-row>
      </section>

      <section
        id="transparence"
        class="ai-assistant-page__section"
        aria-labelledby="ai-assistant-transparency-title"
        data-testid="ai-assistant-transparency"
      >
        <h2
          id="ai-assistant-transparency-title"
          class="ai-assistant-page__title"
        >
          {{ t('aiAssistantPage.transparency.title') }}
        </h2>
        <v-row>
          <v-col
            v-for="item in transparencyItems"
            :key="item.key"
            cols="12"
            md="4"
          >
            <v-card
              class="ai-assistant-page__transparency"
              variant="outlined"
              rounded="lg"
            >
              <v-card-item>
                <template #prepend>
                  <v-avatar color="primary" variant="tonal" size="40">
                    <v-icon :icon="item.icon" aria-hidden="true" />
                  </v-avatar>
                </template>
                <v-card-title tag="h3" class="ai-assistant-page__tool-title">
                  {{
                    t(`aiAssistantPage.transparency.items.${item.key}.title`)
                  }}
                </v-card-title>
              </v-card-item>
              <v-card-text class="ai-assistant-page__transparency-text">
                <p
                  v-for="paragraph in item.paragraphs"
                  :key="paragraph"
                  class="mb-2"
                >
                  {{
                    t(
                      `aiAssistantPage.transparency.items.${item.key}.${paragraph}`
                    )
                  }}
                </p>
                <NuxtLink
                  v-if="item.link"
                  class="ai-assistant-page__link"
                  :to="item.link"
                >
                  {{ t(`aiAssistantPage.transparency.items.${item.key}.link`) }}
                </NuxtLink>
              </v-card-text>
            </v-card>
          </v-col>
        </v-row>
      </section>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import {
  mdiCalendarClockOutline,
  mdiCheckCircleOutline,
  mdiCompareHorizontal,
  mdiFileDocumentOutline,
  mdiFormatListNumbered,
  mdiHelpCircleOutline,
  mdiLinkVariant,
  mdiRecycle,
  mdiShapeOutline,
  mdiShieldLockOutline,
  mdiStarOutline,
} from '@mdi/js'
import { computed } from 'vue'

import AiAssistantCopyField from '~/components/domains/ai-assistant/AiAssistantCopyField.vue'
import AiAssistantExampleChat from '~/components/domains/ai-assistant/AiAssistantExampleChat.vue'
import AiAssistantInstallCard from '~/components/domains/ai-assistant/AiAssistantInstallCard.vue'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import type { PageHeaderCta } from '~/components/shared/header/types'
import {
  AI_ASSISTANT_CLIENTS,
  type AiAssistantClient,
  type AiAssistantClientGroup,
} from '~/utils/ai-assistant-clients'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'
import {
  DEFAULT_MCP_SERVER_URL,
  buildMcpInstallUrl,
} from '~~/shared/utils/mcp-install'

/**
 * "Assistant IA" page: presents the public Nudger MCP server (ADR 0022) and how
 * to add it to an AI assistant. Every client gets its own install URL so the
 * server can attribute merchant clicks. The transparency block repeats the
 * rules of the "Assistants IA (serveur MCP)" section of the ranking page: keep
 * both in sync.
 */
definePageMeta({
  name: 'ai-assistant',
})

const CLIENT_GROUPS: readonly AiAssistantClientGroup[] = ['chat', 'developer']

const FACT_KEYS = ['free', 'noAccount', 'readOnly'] as const

const TOOLS = [
  { key: 'listCategories', icon: mdiShapeOutline },
  { key: 'searchProducts', icon: mdiFormatListNumbered },
  { key: 'getProduct', icon: mdiFileDocumentOutline },
  { key: 'compareProducts', icon: mdiCompareHorizontal },
  { key: 'findUsedAlternatives', icon: mdiRecycle },
  { key: 'priceAdvice', icon: mdiCalendarClockOutline },
  { key: 'explainImpactScore', icon: mdiHelpCircleOutline },
] as const

const { t, locale } = useI18n()
const requestURL = useRequestURL()
const runtimeConfig = useRuntimeConfig()

const currentLocale = computed(() => normalizeLocale(locale.value))

const mcpServerUrl = computed(() =>
  String(runtimeConfig.public.mcpServerUrl || DEFAULT_MCP_SERVER_URL)
)

/** Endpoint without client slug, for assistants not listed on the page. */
const genericServerUrl = computed(() => {
  try {
    const url = new URL(mcpServerUrl.value)
    url.searchParams.delete('client')
    return url.toString()
  } catch {
    return DEFAULT_MCP_SERVER_URL
  }
})

const clientsByGroup = computed(() =>
  CLIENT_GROUPS.reduce(
    (groups, group) => {
      groups[group] = AI_ASSISTANT_CLIENTS.filter(
        client => client.group === group
      )
      return groups
    },
    {} as Record<AiAssistantClientGroup, AiAssistantClient[]>
  )
)

const rankingPolicyPath = computed(() =>
  resolveLocalizedRoutePath('ranking-and-listing', currentLocale.value)
)
const impactScorePath = computed(() =>
  resolveLocalizedRoutePath('/impact-score', currentLocale.value)
)

const transparencyItems = computed(() => [
  {
    key: 'affiliation',
    icon: mdiLinkVariant,
    paragraphs: ['p1', 'p2'],
    link: rankingPolicyPath.value,
  },
  {
    key: 'notRated',
    icon: mdiStarOutline,
    paragraphs: ['p1', 'p2'],
    link: impactScorePath.value,
  },
  {
    key: 'privacy',
    icon: mdiShieldLockOutline,
    paragraphs: ['p1', 'p2'],
    link: undefined,
  },
])

const primaryCta = computed<PageHeaderCta>(() => ({
  label: String(t('aiAssistantPage.hero.primaryCta.label')),
  ariaLabel: String(t('aiAssistantPage.hero.primaryCta.ariaLabel')),
  href: '#installer',
}))

const canonicalUrl = computed(() =>
  new URL(
    resolveLocalizedRoutePath('ai-assistant', currentLocale.value),
    requestURL.origin
  ).toString()
)

const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

useSeoMeta({
  title: () => String(t('aiAssistantPage.seo.title')),
  description: () => String(t('aiAssistantPage.seo.description')),
  ogTitle: () => String(t('aiAssistantPage.seo.title')),
  ogDescription: () => String(t('aiAssistantPage.seo.description')),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
}))
</script>

<style scoped lang="sass">
.ai-assistant-page
  display: flex
  flex-direction: column

.ai-assistant-page__content
  padding-top: 32px
  padding-bottom: 56px

.ai-assistant-page__section
  margin-bottom: 48px
  scroll-margin-top: 96px

.ai-assistant-page__title
  margin-bottom: 12px
  font-size: clamp(1.375rem, 3vw, 1.75rem)
  line-height: 1.3

.ai-assistant-page__lead
  max-width: 760px
  margin-bottom: 16px
  line-height: 1.6

.ai-assistant-page__note
  max-width: 760px
  margin-bottom: 16px
  font-size: 0.875rem
  line-height: 1.6
  color: rgb(var(--v-theme-text-neutral-secondary))

.ai-assistant-page__facts
  display: flex
  flex-wrap: wrap
  gap: 8px 24px
  margin: 0 0 24px
  padding: 0
  list-style: none

  li
    display: flex
    align-items: center
    font-weight: 600

.ai-assistant-page__group
  margin-bottom: 32px

.ai-assistant-page__group-title
  margin-bottom: 4px
  font-size: 1.125rem
  font-weight: 700
  white-space: normal

.ai-assistant-page__other-body
  display: flex
  flex-direction: column
  gap: 12px

.ai-assistant-page__tool,
.ai-assistant-page__transparency
  height: 100%

.ai-assistant-page__tool-title
  font-size: 1rem
  font-weight: 700
  line-height: 1.4
  white-space: normal

.ai-assistant-page__transparency-text
  line-height: 1.6

.ai-assistant-page__link
  color: inherit
  font-weight: 700
  text-decoration: underline
</style>
