<script setup lang="ts">
import { h } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BlogArticleDocument } from '~~/shared/utils/blog-document'
import {
  toBlogProductWidget,
  toBlogTvSizeCalculator,
} from '~~/shared/utils/blog-product-widget'
import { createContentComponents } from '~/components/docs/content-components'

import GuideProductGrid from '~/components/product/GuideProductGrid.vue'
import TvSizeCalculator from '~/components/content/TvSizeCalculator.vue'
import NudgeToolAssistantWizard from '~/components/nudge-tool/NudgeToolAssistantWizard.vue'

/**
 * Blog article body rendered from its `blog` collection document (MDC chain, GOU-3260), with the
 * component map of the buying guides. The blog widgets keep the validated values and the options
 * of the HTML chain (TheArticle.vue, splitBlogBody), so both chains render the same components.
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
    ? h(GuideProductGrid, {
        vertical: widget.vertical,
        subcategory: widget.subcategory,
        top: widget.top,
        requireOffers: true,
        hideWhenEmpty: true,
        seeAllCategory: true,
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
  return h(TvSizeCalculator, {
    defaultDistance: calculator.distance,
    defaultResolution: calculator.resolution,
  })
}

// `::nudger-assistant` or the former `[assistant]` paragraph, a `nudger-assistant` element in the document.
const BlogAssistant = () =>
  props.showAssistant
    ? h('div', { class: 'my-8' }, [
        h(NudgeToolAssistantWizard, {
          assistantId: props.assistantId,
          assistantCategoryId: props.assistantCategoryId,
          compact: true,
        }),
      ])
    : null

const components = {
  ...createContentComponents(),
  GuideProductGrid: BlogProductWidget,
  TvSizeCalculator: BlogTvSizeCalculator,
  NudgerAssistant: BlogAssistant,
}
</script>

<template>
  <ContentRenderer :value="document" :components="components" />
</template>
