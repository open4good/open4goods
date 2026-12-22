<script setup lang="ts">
import { computed, defineAsyncComponent, h } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BlogArticleDocument } from '~~/shared/utils/blog-document'
import {
  toBlogProductWidget,
  toBlogTvSizeCalculator,
} from '~~/shared/utils/blog-product-widget'
import { createContentComponents } from '~/components/docs/content-components'
import { defineLazyHydratedComponent } from '~/utils/_lazy-hydrated-component'
import {
  insertAfterStandfirst,
  resolveTopRatedInsetVertical,
  topRatedInsetNode,
} from '~~/shared/utils/top-rated-inset'

// The widgets sit in the text, under the first screen: kept in the server HTML, hydrated on scroll.
// Hydrating their cards with the page delayed the rendering of the text (GOU-4321). The names
// differ from the components': Nuxt resolves a component name used in `h()` to the component itself.
const ProductGridOnScroll = defineLazyHydratedComponent(
  () => import('~/components/product/GuideProductGrid.vue')
)
const TvSizeCalculatorOnScroll = defineLazyHydratedComponent(
  () => import('~/components/content/TvSizeCalculator.vue')
)
// Behind `topRatedInsetEnabled`: never prefetched (`config/manifest-preload.ts`).
const TopRatedInsetOnScroll = defineLazyHydratedComponent(
  () => import('~/components/product/TopRatedInset.vue')
)
const AssistantWizardAsync = defineAsyncComponent(
  () => import('~/components/nudge-tool/NudgeToolAssistantWizard.vue')
)

/**
 * Blog article body rendered from its `blog` collection document (GOU-3260), with the component
 * map of the buying guides. The blog widgets render their components with validated values.
 */
const props = defineProps<{
  document: BlogArticleDocument
  assistantId?: string | null
  assistantCategoryId?: string | null
  showAssistant: boolean
}>()

const { t } = useI18n()
const runtimeConfig = useRuntimeConfig()

type DirectiveAttrs = Record<string, unknown>

const text = (value: unknown): string | undefined =>
  value === undefined || value === null ? undefined : String(value)

// `::guide-product-grid{vertical subcategory top}`: dropped when its values are invalid.
const BlogProductWidget = (attrs: DirectiveAttrs) => {
  const widget = toBlogProductWidget({
    vertical: text(attrs.vertical),
    subcategory: text(attrs.subcategory),
    top: text(attrs.top),
  })
  return widget
    ? h(ProductGridOnScroll, {
        vertical: widget.vertical,
        subcategory: widget.subcategory,
        top: widget.top,
        requireOffers: true,
        hideWhenEmpty: true,
        seeAllCategory: true,
        listPageType: 'article',
        title: t('blog.article.productWidget.title'),
        class: 'article-product-widget',
        'data-test': 'article-product-widget',
      })
    : null
}

// `::tv-size-calculator{default-distance default-resolution heading-level}`: bad values fall back to the
// defaults.
const BlogTvSizeCalculator = (attrs: DirectiveAttrs) => {
  const calculator = toBlogTvSizeCalculator({
    distance: text(attrs['default-distance'] ?? attrs.defaultDistance),
    resolution: text(attrs['default-resolution'] ?? attrs.defaultResolution),
    headingLevel: text(attrs['heading-level'] ?? attrs.headingLevel),
  })
  return h(TvSizeCalculatorOnScroll, {
    defaultDistance: calculator.distance,
    defaultResolution: calculator.resolution,
    headingLevel: calculator.headingLevel,
  })
}

// `::nudger-assistant`, a `nudger-assistant` element in the document.
const BlogAssistant = () =>
  props.showAssistant
    ? h('div', { class: 'my-8' }, [
        h(AssistantWizardAsync, {
          assistantId: props.assistantId,
          assistantCategoryId: props.assistantCategoryId,
          compact: true,
        }),
      ])
    : null

// `top-rated-inset` node inserted by `renderedDocument`.
const BlogTopRatedInset = (attrs: DirectiveAttrs) => {
  const vertical = text(attrs.vertical)
  return vertical
    ? h(TopRatedInsetOnScroll, { vertical, pageType: 'article' })
    : null
}

// "Top rated" inset of DA lot 3 (GOU-4642): after the standfirst, for the vertical of the first
// product widget of the article; none, no inset.
const renderedDocument = computed(() => {
  const nodes = props.document.body?.value ?? []
  const vertical = runtimeConfig.public.topRatedInsetEnabled
    ? resolveTopRatedInsetVertical({ pageType: 'article', body: nodes })
    : null
  if (!vertical) {
    return props.document
  }
  return {
    ...props.document,
    body: {
      ...props.document.body,
      value: insertAfterStandfirst(nodes, topRatedInsetNode({ vertical })),
    },
  }
})

const components = {
  ...createContentComponents(),
  TopRatedInset: BlogTopRatedInset,
  GuideProductGrid: BlogProductWidget,
  TvSizeCalculator: BlogTvSizeCalculator,
  NudgerAssistant: BlogAssistant,
}
</script>

<template>
  <ContentRenderer :value="renderedDocument" :components="components" />
</template>
