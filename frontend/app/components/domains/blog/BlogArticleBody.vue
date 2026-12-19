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
import { useTopRatedInsetPrototype } from '~/composables/useTopRatedInsetPrototype'
import {
  firstWidgetVertical,
  insertAfterStandfirst,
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
// PROTOTYPE GOU-4526: "top rated" inset after the standfirst, server rendered, hydrated on scroll.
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

// `::tv-size-calculator{default-distance default-resolution}`: bad values fall back to the defaults.
const BlogTvSizeCalculator = (attrs: DirectiveAttrs) => {
  const calculator = toBlogTvSizeCalculator({
    distance: text(attrs['default-distance'] ?? attrs.defaultDistance),
    resolution: text(attrs['default-resolution'] ?? attrs.defaultResolution),
  })
  return h(TvSizeCalculatorOnScroll, {
    defaultDistance: calculator.distance,
    defaultResolution: calculator.resolution,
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

// PROTOTYPE GOU-4526: `top-rated-inset` node inserted by `renderedDocument`.
const BlogTopRatedInset = (attrs: DirectiveAttrs) => {
  const vertical = text(attrs.vertical)
  return vertical
    ? h(TopRatedInsetOnScroll, {
        vertical,
        variant: text(attrs.variant) === 'b' ? 'b' : 'a',
        pagetype: 'article',
      })
    : null
}

// PROTOTYPE GOU-4526: with the `nudger-proto-encart` cookie, the inset goes after the first
// paragraph, for the vertical of the first product widget of the article (none: no inset).
const insetVariant = useTopRatedInsetPrototype()
const renderedDocument = computed(() => {
  const variant = insetVariant.value
  const nodes = props.document.body?.value ?? []
  const vertical = variant ? firstWidgetVertical(nodes) : null
  if (!variant || !vertical) {
    return props.document
  }
  return {
    ...props.document,
    body: {
      ...props.document.body,
      value: insertAfterStandfirst(
        nodes,
        topRatedInsetNode({ vertical, variant, pagetype: 'article' })
      ),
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
