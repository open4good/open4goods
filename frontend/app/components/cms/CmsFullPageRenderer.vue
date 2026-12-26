<template>
  <div
    class="cms-page"
    :class="{ 'cms-page--wide': isWideLayout, 'cms-page--flat': flat }"
  >
    <PageBanner
      :title="effectivePageTitle"
      :heading-id="headingId"
      :breadcrumbs="bannerBreadcrumbs"
      :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
    >
      <template v-if="effectiveMetaDescription" #intro>
        <p>{{ effectiveMetaDescription }}</p>
      </template>
    </PageBanner>
    <v-progress-linear
      v-if="pending"
      color="primary"
      indeterminate
      class="cms-page__loader"
      :aria-label="t('cms.page.loading')"
      role="status"
    />

    <v-container
      v-if="!pending"
      :class="containerClass"
      :max-width="containerMaxWidth"
      :fluid="isFluidContainer"
    >
      <div
        class="cms-page__layout"
        :class="{
          'cms-page__layout--with-sidebar': hasSidebar,
          'cms-page__layout--wide': isWideLayout,
        }"
      >
        <aside v-if="hasSidebar" class="cms-page__sidebar">
          <slot name="sidebar" />
        </aside>

        <v-sheet class="cms-page__content" elevation="0" rounded="xl">
          <div v-if="error" class="cms-page__error" role="alert">
            <v-alert type="error" variant="tonal" border="start" prominent>
              {{ t('cms.page.error') }}
            </v-alert>
            <v-btn color="action-secondary" variant="tonal" @click="refresh">
              {{ t('common.actions.retry') }}
            </v-btn>
          </div>

          <div
            v-else
            class="cms-page__html"
            role="article"
            :aria-label="t('cms.page.contentAria')"
          >
            <!-- eslint-disable-next-line vue/no-v-html -->
            <div class="cms-sandbox" v-html="htmlContent" />
          </div>
        </v-sheet>
      </div>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, useSlots } from 'vue'
import { useI18n } from 'vue-i18n'

import { useFullPage } from '~/composables/cms/useFullPage'

// Async: a static import would move the banner stylesheet to other CSS chunks (config/style-chunks.ts).
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

type BreadcrumbInput = {
  title?: string | null
  link?: string | null
}

const props = defineProps<{
  pageId: string | null
  fallbackTitle?: string | null
  fallbackDescription?: string | null
  breadcrumbs?: BreadcrumbInput[] | null
  layoutVariant?: 'default' | 'wide'
  // Text on the page background, without the card, in the page column of the banner (legal notice, GOU-5341).
  flat?: boolean
}>()

const { t } = useI18n()
const slots = useSlots()

const resolvedPageId = computed(() => props.pageId?.trim() ?? null)

if (!resolvedPageId.value) {
  throw createError({ statusCode: 404, statusMessage: 'CMS page not found' })
}

const {
  width,
  pageTitle,
  metaTitle,
  metaDescription,
  htmlContent,
  pending,
  error,
  refresh,
} = await useFullPage(resolvedPageId)

const effectivePageTitle = computed(
  () => pageTitle.value || props.fallbackTitle || ''
)
const effectiveMetaDescription = computed(
  () => metaDescription.value || props.fallbackDescription || ''
)

const rawBreadcrumbs = computed(() => props.breadcrumbs ?? [])

const heroBreadcrumbs = computed(() => {
  const items = rawBreadcrumbs.value
    .map(item => ({
      title: item?.title?.trim() ?? '',
      link: item?.link?.trim() ?? '',
    }))
    .filter(item => item.title.length)

  return items.map((item, index) => ({
    title: item.title,
    link: index === items.length - 1 ? undefined : item.link || undefined,
  }))
})

const hasHeroBreadcrumbs = computed(() => heroBreadcrumbs.value.length > 0)

// DA v1: white banner with a rule (docs/design/bandeau-en-tete.md): the page breadcrumb, else Accueil › title,
// and the description as intro; no hero image.
const headingId = useId()

const bannerBreadcrumbs = computed(() =>
  hasHeroBreadcrumbs.value
    ? heroBreadcrumbs.value
    : [
        { title: t('navigation.home'), link: '/' },
        { title: effectivePageTitle.value },
      ]
)

const hasSidebar = computed(() => Boolean(slots.sidebar))

const isWideLayout = computed(
  () => (props.layoutVariant ?? 'default') === 'wide'
)

const canonicalUrl = useCanonicalUrl()

const containerClass = computed(() =>
  props.flat
    ? ['cms-page__container', 'page-column']
    : [
        'cms-page__container',
        `cms-page__container--${width.value}`,
        { 'cms-page__container--wide': isWideLayout.value },
      ]
)

const containerMaxWidth = computed(() => {
  if (isWideLayout.value || props.flat) {
    return undefined
  }

  switch (width.value) {
    case 'container':
      return 'lg'
    case 'container-semi-fluid':
      return 'xl'
    default:
      return undefined
  }
})

const isFluidContainer = computed(
  () => isWideLayout.value || props.flat || width.value === 'container-fluid'
)

useSeoMeta({
  title: () => metaTitle.value || effectivePageTitle.value,
  description: () => effectiveMetaDescription.value || undefined,
  ogTitle: () => metaTitle.value || effectivePageTitle.value,
  ogDescription: () => effectiveMetaDescription.value || undefined,
  ogUrl: () => canonicalUrl.value || undefined,
})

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
</script>

<style scoped lang="sass">
.cms-page
  display: flex
  flex-direction: column
  gap: clamp(2rem, 4vw, 4rem)
  background: rgb(var(--v-theme-surface-default))

.cms-page__loader
  margin-inline: auto
  width: min(900px, 90vw)

.cms-page__container
  padding-block: clamp(1.25rem, 2vw, 2rem)
  padding-inline: clamp(1rem, 4vw, 3rem)
  margin-inline: auto

.cms-page__container--container
  max-width: min(960px, 100%) !important

.cms-page__container--container-semi-fluid
  max-width: min(1560px, 100%) !important

.cms-page__container--wide
  max-width: min(1560px, 100%) !important

.cms-page--wide .cms-page__container
  max-width: min(1560px, 100%)
  margin-inline: auto

// `flat`: no card, the text on the edge of the banner above it.
.cms-page--flat
  gap: 0

  .cms-page__container
    padding: var(--space-24) var(--space-16)

  .cms-page__content
    padding: 0
    background: transparent
    border-radius: 0

  .cms-sandbox
    // About 72 characters of this text: `ch` is the width of a "0", wider than its average letter (as GOU-4817).
    :deep(:is(p, ul, ol))
      max-width: 52ch
      margin: 0 0 var(--space-16)

    :deep(:is(ul, ol))
      padding-inline-start: var(--space-24)

    :deep(li + li)
      margin-top: var(--space-8)

    :deep(h2)
      margin: var(--space-32) 0 var(--space-8)
      font-size: var(--font-size-title-2)
      font-weight: 700
      line-height: 1.25

    :deep(h3)
      margin: var(--space-24) 0 var(--space-8)
      font-size: var(--font-size-title-3)
      font-weight: 600
      line-height: 1.35

    :deep(> :first-child)
      margin-top: 0

.cms-page__layout
  display: grid
  // Without a sidebar, an implicit column grew to the longest word of the content (431 px on a 390 px screen, GOU-3580)
  grid-template-columns: minmax(0, 1fr)
  gap: var(--space-24)

.cms-page__layout--with-sidebar
  grid-template-columns: minmax(0, 1fr)

.cms-page__sidebar
  order: -1

.cms-page__content
  padding: clamp(1.75rem, 3vw, 3rem)
  background: rgb(var(--v-theme-surface-glass))
  min-height: 320px
  display: flex
  flex-direction: column
  gap: var(--space-24)

.cms-page__error
  display: flex
  flex-direction: column
  gap: var(--space-16)
  align-items: flex-start

.cms-page__html
  display: flex
  flex-direction: column
  gap: var(--space-24)
  overflow-wrap: anywhere

@media (min-width: 960px)
  .cms-page__layout
    gap: var(--space-32)

  .cms-page--flat .cms-page__container
    padding-block: var(--space-32)

  .cms-page__layout--with-sidebar
    grid-template-columns: clamp(220px, 26vw, 320px) minmax(0, 1fr)
    align-items: start

  .cms-page__layout--with-sidebar.cms-page__layout--wide
    grid-template-columns: minmax(260px, 320px) minmax(0, 1fr)
    column-gap: clamp(1.5rem, 3vw, 2rem)

  .cms-page__sidebar
    order: 0

@media (min-width: 1280px)
  .cms-page__layout--with-sidebar.cms-page__layout--wide
    grid-template-columns: minmax(280px, 320px) minmax(0, 1fr)
    column-gap: clamp(1.75rem, 3vw, 2.5rem)

@media (max-width: 959px)
  .cms-page__sidebar
    margin-bottom: var(--space-24)
    order: 0
</style>
