<template>
  <div class="opensource-page">
    <PageHeader
      variant="hero-standard"
      :title="t('opensource.hero.title')"
      :subtitle="t('opensource.hero.subtitle')"
      description-bloc-id="webpages:opensource:hero-description"
      background="image"
      background-image-asset-key="openSourceBackground"
      surface-variant="halo"
      layout="2-columns"
      container="lg"
      :primary-cta="heroPrimaryCta"
      :cta-group-label="heroCtaGroupLabel"
      show-media
      media-type="card"
      :hero-card="heroInfoCard"
      heading-level="h1"
      schema-type="AboutPage"
      :og-image="ogImageUrl"
    />

    <OpensourcePillarsSection
      :eyebrow="t('opensource.pillars.eyebrow')"
      :title="t('opensource.pillars.title')"
      description-bloc-id="webpages:opensource:pillars-intro"
      :cards="pillarCards"
      :feedback-callout="feedbackCallout"
    />

    <OpensourceContributionSection
      :eyebrow="t('opensource.contribution.eyebrow')"
      :title="t('opensource.contribution.title')"
      description-bloc-id="webpages:opensource:contribute-intro"
      :steps="contributionSteps"
    />

    <OpensourceResourcesSection
      :eyebrow="t('opensource.resources.eyebrow')"
      :title="t('opensource.resources.title')"
      description-bloc-id="webpages:opensource:resources-intro"
      :resources="resourceLinks"
      :contact="contactCta"
      :opendata-callout="opendataCallout"
    />

    <v-container class="opensource-live" fluid>
      <v-row class="g-4" align="stretch">
        <v-col cols="12" md="4">
          <v-card class="opensource-version-card h-100" color="surface-glass">
            <v-card-title class="d-flex align-center justify-space-between">
              <div class="text-body-large text-uppercase font-weight-semibold">
                {{ t('opensource.live.version.title') }}
              </div>
              <v-chip
                class="opensource-version-card__status"
                color="primary"
                variant="tonal"
                size="small"
              >
                {{ t('opensource.live.version.status') }}
              </v-chip>
            </v-card-title>
            <v-card-text>
              <div
                v-if="currentVersion"
                class="text-headline-small font-weight-bold"
                data-testid="opensource-current-version"
              >
                {{ currentVersion }}
              </div>
              <div class="text-body-medium mt-2 text-medium-emphasis">
                {{ t('opensource.live.version.subtitle') }}
              </div>
              <template v-if="hasReleases">
                <v-divider class="my-4" />
                <div class="d-flex align-center ga-3">
                  <v-btn
                    :to="localePath('releases')"
                    variant="text"
                    color="primary"
                    class="px-0 text-none"
                  >
                    <template #prepend>
                      <v-icon icon="mdi-source-repository" size="32" />
                    </template>
                    <span class="text-body-medium">
                      {{ t('opensource.live.version.description') }}
                    </span>
                  </v-btn>
                </div>
              </template>
            </v-card-text>
          </v-card>
        </v-col>

        <v-col cols="12" md="8">
          <v-card class="opensource-reports-card h-100" color="surface-glass">
            <!-- v-card-title and v-card-subtitle are nowrap by default: text-wrap lets them wrap at 390 px (GOU-4014) -->
            <v-card-title class="d-flex flex-column align-start text-wrap pb-0">
              <div class="text-body-small text-uppercase">
                {{ t('opensource.live.eyebrow') }}
              </div>
              <div class="text-title-large font-weight-bold">
                {{ t('opensource.live.title') }}
              </div>
            </v-card-title>
            <!-- The subtitle already renders at medium emphasis (opacity): no text-medium-emphasis on top -->
            <v-card-subtitle
              class="text-body-medium text-wrap pb-2"
              data-testid="opensource-live-subtitle"
            >
              {{ t('opensource.live.subtitle') }}
            </v-card-subtitle>

            <v-tabs
              v-model="activeReportTab"
              align-tabs="center"
              bg-color="primary"
              stacked
              grow
            >
              <v-tab
                v-for="report in liveReportTabs"
                :key="report.value"
                :value="report.value"
              >
                <v-icon :icon="report.icon" size="28" class="mb-1" />
                {{ report.label }}
              </v-tab>
            </v-tabs>

            <v-tabs-window v-model="activeReportTab">
              <v-tabs-window-item
                v-for="report in liveReportTabs"
                :key="report.value"
                :value="report.value"
              >
                <v-card flat>
                  <v-card-text>
                    <div class="text-body-medium text-medium-emphasis mb-3">
                      {{ report.description }}
                    </div>
                    <div class="opensource-report-frame">
                      <iframe
                        :src="report.src"
                        :title="report.label"
                        loading="lazy"
                        referrerpolicy="no-referrer"
                      />
                    </div>
                  </v-card-text>
                </v-card>
              </v-tabs-window-item>
            </v-tabs-window>
          </v-card>
        </v-col>
      </v-row>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { isRouteInEdition } from '~~/shared/utils/edition-indexing'
import { normalizeLocale } from '~~/shared/utils/localized-routes'
import PageHeader from '~/components/shared/header/PageHeader.vue'
import OpensourcePillarsSection from '~/components/domains/opensource/OpensourcePillarsSection.vue'
import OpensourceContributionSection from '~/components/domains/opensource/OpensourceContributionSection.vue'
import OpensourceResourcesSection from '~/components/domains/opensource/OpensourceResourcesSection.vue'

interface PillarCardDisplay {
  icon: string
  title: string
  descriptionBlocId: string
  action?: {
    label: string
    href: string
    ariaLabel: string
    target?: string
    rel?: string
  }
}

interface ContributionStepDisplay {
  title: string
  descriptionBlocId: string
  icon: string
}

interface ResourceLinkDisplay {
  icon: string
  title: string
  descriptionBlocId: string
  href: string
  ariaLabel: string
  target?: string
  rel?: string
}

interface ContactCtaDisplay {
  title: string
  descriptionBlocId: string
  ctaLabel: string
  ctaHref: string
  ctaAriaLabel: string
}

interface HeroInfoCardDisplay {
  icon: string
  title: string
  bodyHtml?: string
  items: { icon?: string; text: string }[]
}

interface FeedbackCalloutDisplay {
  title: string
  description: string
  points: string[]
  ctaLabel: string
  ctaHref: string
  ctaAriaLabel: string
}

interface OpendataCalloutDisplay {
  title: string
  description: string
  ctaLabel: string
  ctaHref: string
  ctaAriaLabel: string
}

definePageMeta({
  ssr: true,
})

const { t, locale } = useI18n()
const edition = computed(() => normalizeLocale(locale.value))
const hasReleases = computed(() => isRouteInEdition('releases', edition.value))
const requestURL = useRequestURL()
const localePath = useLocalePath()
// Same source as the footer badge (LatestReleaseBadge): the latest published release
const { data: latestRelease } = await useLatestRelease()
const currentVersion = computed(() => latestRelease.value?.name ?? '')
const activeReportTab = ref('frontend-coverage')

const heroPrimaryCta = computed(() => ({
  label: String(t('opensource.hero.primaryCta.label')),
  ariaLabel: `${String(t('opensource.hero.primaryCta.label'))} : ${String(t('opensource.hero.primaryCta.ariaLabel'))}`,
  href: 'https://github.com/open4good/open4goods',
  icon: 'mdi-github',
  color: 'primary',
  variant: 'flat' as const,
  target: '_blank',
  rel: 'noopener',
}))

const heroCtaGroupLabel = computed(() =>
  String(t('opensource.hero.ctaGroupLabel'))
)

const heroInfoCard = computed<HeroInfoCardDisplay>(() => ({
  icon: 'mdi-source-branch',
  title: String(t('opensource.hero.infoCard.title')),
  bodyHtml: `<strong>${String(t('opensource.hero.infoCard.highlight'))}</strong> ${String(t('opensource.hero.infoCard.description'))}`,
  items: [
    {
      icon: 'mdi-checkbox-marked-circle-outline',
      text: String(t('opensource.hero.infoCard.items.openLicenses')),
    },
    {
      icon: 'mdi-checkbox-marked-circle-outline',
      text: String(t('opensource.hero.infoCard.items.collaborativeReviews')),
    },
    {
      icon: 'mdi-checkbox-marked-circle-outline',
      text: String(t('opensource.hero.infoCard.items.sharedGovernance')),
    },
  ],
}))

const pillarCards = computed<PillarCardDisplay[]>(() => [
  {
    icon: 'mdi-source-branch-sync',
    title: String(t('opensource.pillars.cards.transparency.title')),
    descriptionBlocId: 'webpages:opensource:pillars-transparency',
    action: {
      label: String(t('opensource.pillars.cards.transparency.cta')),
      ariaLabel: `${String(t('opensource.pillars.cards.transparency.cta'))} : ${String(t('opensource.pillars.cards.transparency.ariaLabel'))}`,
      href: 'https://github.com/open4good/open4goods',
      target: '_blank',
      rel: 'noopener',
    },
  },
  {
    icon: 'mdi-earth-arrow-right',
    title: String(t('opensource.pillars.cards.methodology.title')),
    descriptionBlocId: 'webpages:opensource:pillars-methodology',
    action: {
      label: String(t('opensource.pillars.cards.methodology.cta')),
      ariaLabel: `${String(t('opensource.pillars.cards.methodology.cta'))} : ${String(t('opensource.pillars.cards.methodology.ariaLabel'))}`,
      href: localePath('impact-score'),
    },
  },
])

const contributionSteps = computed<ContributionStepDisplay[]>(() => [
  {
    title: String(t('opensource.contribution.steps.setup.title')),
    descriptionBlocId: 'webpages:opensource:contribute-setup',
    icon: 'mdi-console',
  },
  {
    title: String(t('opensource.contribution.steps.issues.title')),
    descriptionBlocId: 'webpages:opensource:contribute-issues',
    icon: 'mdi-lightbulb-on-outline',
  },
  {
    title: String(t('opensource.contribution.steps.share.title')),
    descriptionBlocId: 'webpages:opensource:contribute-share',
    icon: 'mdi-heart-outline',
  },
])

const resourceLinks = computed<ResourceLinkDisplay[]>(() => [
  {
    icon: 'mdi-book-open-page-variant',
    title: String(t('opensource.resources.links.guide.title')),
    descriptionBlocId: 'webpages:opensource:resources-guide',
    href: 'https://github.com/open4good/open4goods#readme',
    ariaLabel: `${String(t('opensource.resources.links.guide.title'))} : ${String(t('opensource.resources.links.guide.ariaLabel'))}`,
    target: '_blank',
    rel: 'noopener',
  },
  {
    icon: 'mdi-table-check',
    title: String(t('opensource.resources.links.issues.title')),
    descriptionBlocId: 'webpages:opensource:resources-issues',
    href: 'https://github.com/open4good/open4goods/issues',
    ariaLabel: `${String(t('opensource.resources.links.issues.title'))} : ${String(t('opensource.resources.links.issues.ariaLabel'))}`,
    target: '_blank',
    rel: 'noopener',
  },
  ...(isRouteInEdition('blog', edition.value)
    ? [
        {
          icon: 'mdi-newspaper-variant-outline',
          title: String(t('opensource.resources.links.updates.title')),
          descriptionBlocId: 'webpages:opensource:resources-updates',
          href: localePath('blog'),
          ariaLabel: `${String(t('opensource.resources.links.updates.title'))} : ${String(t('opensource.resources.links.updates.ariaLabel'))}`,
        },
      ]
    : []),
])

const contactCta = computed<ContactCtaDisplay>(() => ({
  title: String(t('opensource.resources.contact.title')),
  descriptionBlocId: 'webpages:opensource:community-callout',
  ctaLabel: String(t('opensource.resources.contact.cta.label')),
  ctaHref: localePath('contact'),
  ctaAriaLabel: `${String(t('opensource.resources.contact.cta.label'))} : ${String(t('opensource.resources.contact.cta.ariaLabel'))}`,
}))

const feedbackCallout = computed<FeedbackCalloutDisplay>(() => ({
  title: String(t('opensource.resources.feedback.title')),
  description: String(t('opensource.resources.feedback.description')),
  points: [
    String(t('opensource.resources.feedback.points.bugs')),
    String(t('opensource.resources.feedback.points.features')),
    String(t('opensource.resources.feedback.points.votes')),
  ],
  ctaLabel: String(t('opensource.resources.feedback.cta.label')),
  ctaHref: localePath('feedback'),
  ctaAriaLabel: `${String(t('opensource.resources.feedback.cta.label'))} : ${String(t('opensource.resources.feedback.cta.ariaLabel'))}`,
}))

const opendataCallout = computed<OpendataCalloutDisplay>(() => ({
  title: String(t('opensource.resources.opendata.title')),
  description: String(t('opensource.resources.opendata.description')),
  ctaLabel: String(t('opensource.resources.opendata.cta.label')),
  ctaHref: localePath('opendata'),
  ctaAriaLabel: `${String(t('opensource.resources.opendata.cta.label'))} : ${String(t('opensource.resources.opendata.cta.ariaLabel'))}`,
}))

const liveReportTabs = computed(() => [
  {
    value: 'frontend-coverage',
    icon: 'mdi-vuejs',
    label: String(t('opensource.live.tabs.frontend.title')),
    description: String(t('opensource.live.tabs.frontend.description')),
    src: '/reports/test-coverage/frontend/index.html',
  },
  {
    value: 'backend-coverage',
    icon: 'mdi-alpha-b-box-outline',
    label: String(t('opensource.live.tabs.backend.title')),
    description: String(t('opensource.live.tabs.backend.description')),
    src: '/reports/test-coverage/backend/index.html',
  },
  {
    value: 'maven-site',
    icon: 'mdi-cog-outline',
    label: String(t('opensource.live.tabs.maven.title')),
    description: String(t('opensource.live.tabs.maven.description')),
    src: '/reports/maven-site/project-info.html',
  },
])

const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

// Note: SEO metadata (title, description, OG tags, canonical, JSON-LD)
// is now handled automatically by PageHeader component via useHeaderSeo composable
</script>

<style scoped lang="sass">
.opensource-page
  display: flex
  flex-direction: column

.opensource-live
  padding-top: 24px

.opensource-version-card
  .v-card-title
    gap: 8px

// DA v1 (GOU-4210, same rule as the docs tags of GOU-4211): `primary` is a fill (#00DE9F), never text.
.v-theme--nudger-v1 .opensource-version-card__status,
.v-theme--dark-v1 .opensource-version-card__status
  color: rgb(var(--v-theme-text-neutral-secondary)) !important

.opensource-report-frame
  position: relative
  border-radius: 12px
  overflow: hidden
  min-height: 420px
  background: rgba(var(--v-theme-surface-muted), 0.24)

  iframe
    border: 0
    width: 100%
    height: 100%
</style>
