<script setup lang="ts">
import { computed, defineAsyncComponent, useSlots } from 'vue'
import HeroEducationCard from '~/components/shared/ui/HeroEducationCard.vue'
import TextContent from '~/components/domains/content/TextContent.vue'
import type { PageHeaderProps, PageHeaderEmits } from './types'
import { useHeaderSeo } from './composables/useHeaderSeo'
import { useHeaderA11y } from './composables/useHeaderA11y'
import { useHeaderLayout } from './composables/useHeaderLayout'

// Async: a static import would move the banner stylesheet to other CSS chunks (config/style-chunks.ts).
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

/**
 * Unified Page Header Component
 *
 * SEO-ready, accessible page header rendered as the DA v1 page banner, with structured data (JSON-LD),
 * ARIA and i18n. The variant, background, parallax, eyebrow, secondary CTA and animation props are no
 * longer drawn; they stay declared so that the pages passing them do not leak HTML attributes.
 *
 * @see /docs/page-header-audit-report.md
 */

const props = withDefaults(defineProps<PageHeaderProps>(), {
  // Layout defaults
  variant: 'hero-standard',
  layout: 'single-column',
  contentAlign: 'start',
  container: 'lg',
  maxWidth: undefined,

  // Content defaults
  subtitle: undefined,
  descriptionBlocId: undefined,
  descriptionHtml: undefined,
  meta: undefined,

  // Height defaults
  minHeight: null,
  paddingY: null,

  // CTA defaults
  primaryCta: undefined,
  ctaGroupLabel: undefined,

  // Media defaults
  showMedia: false,
  mediaType: 'image',
  heroCard: undefined,

  // SEO defaults
  headingLevel: 'h1',
  headingId: undefined,
  breadcrumbs: () => [],
  schemaType: 'WebPage',
  ogImage: undefined,

  // A11y defaults
  ariaLabel: undefined,
  ariaDescribedBy: undefined,
})

const emit = defineEmits<PageHeaderEmits>()

// === Composables ===
const { headingLabelId } = useHeaderA11y({
  headingId: props.headingId,
  ariaLabel: props.ariaLabel,
  ariaDescribedBy: props.ariaDescribedBy,
  ctaGroupLabel: props.ctaGroupLabel,
})

useHeaderSeo({
  title: props.title,
  subtitle: props.subtitle,
  description: props.descriptionHtml,
  headingLevel: props.headingLevel,
  schemaType: props.schemaType,
  breadcrumbs: props.breadcrumbs,
  ogImage: props.ogImage,
})

const { hasMediaColumn } = useHeaderLayout({
  variant: props.variant,
  layout: props.layout,
  contentAlign: props.contentAlign,
  container: props.container,
  maxWidth: props.maxWidth,
  minHeight: props.minHeight,
  paddingY: props.paddingY,
})

// === DA v1 banner (docs/design/bandeau-en-tete.md, choice 9 A) ===
// Every PageHeader renders the common white banner with a rule: no eyebrow, no background, one action;
// the media column moves under the banner.
// A banner titled h2 or lower sits under the h1 of its page (`/questions`), not under the app bar: detached.
const { t } = useI18n()
const slots = useSlots()

const bannerBreadcrumbs = computed(() =>
  props.breadcrumbs.length
    ? props.breadcrumbs.map(item => ({ title: item.label, link: item.href }))
    : [{ title: t('navigation.home'), link: '/' }, { title: props.title }]
)
// Read at render, not in a `computed`: `useSlots()` is not reactive, so a computed would keep the slots of the
// first render and drop a slot the page adds later (`/comparer` back link once the products load, GOU-4690).
const hasBannerIntro = () =>
  Boolean(
    slots.subtitle ||
    slots.description ||
    props.subtitle ||
    props.descriptionBlocId ||
    props.descriptionHtml
  )
const hasBannerAction = () =>
  Boolean(slots.actions || slots.default || props.primaryCta)
// Shown in a 2 or 3 columns layout only.
const hasBannerMedia = () =>
  props.showMedia &&
  hasMediaColumn.value &&
  (Boolean(slots.media) ||
    (props.mediaType === 'card' && Boolean(props.heroCard)))

// === Event Handlers ===
const handlePrimaryCta = () => {
  emit('cta:primary')
}
</script>

<template>
  <div class="page-header--v1">
    <PageBanner
      :title="title"
      :heading-id="headingLabelId"
      :heading-level="headingLevel"
      :detached="headingLevel !== 'h1'"
      :breadcrumbs="bannerBreadcrumbs"
      :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
      :meta="meta"
    >
      <template v-if="hasBannerIntro()" #intro>
        <slot name="subtitle">
          <p v-if="subtitle">{{ subtitle }}</p>
        </slot>
        <slot name="description">
          <TextContent v-if="descriptionBlocId" :bloc-id="descriptionBlocId" />
          <!-- eslint-disable-next-line vue/no-v-html -->
          <div v-else-if="descriptionHtml" v-html="descriptionHtml" />
        </slot>
      </template>
      <template v-if="hasBannerAction()" #action>
        <!-- One action only: actions slot, then default slot, then primaryCta. -->
        <slot v-if="$slots.actions" name="actions" />
        <slot v-else-if="$slots.default" />
        <v-btn
          v-else-if="primaryCta"
          :href="primaryCta.href"
          :aria-label="primaryCta.ariaLabel"
          :target="primaryCta.target"
          :rel="primaryCta.rel"
          color="primary"
          variant="flat"
          @click="handlePrimaryCta"
        >
          {{ primaryCta.label }}
        </v-btn>
      </template>
    </PageBanner>
    <v-container v-if="hasBannerMedia()" class="page-header__v1-media">
      <slot name="media">
        <HeroEducationCard v-if="heroCard" v-bind="heroCard" />
      </slot>
    </v-container>
  </div>
</template>
