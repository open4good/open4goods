import { defineComponent, h, type FunctionalComponent } from 'vue'

import ContentBarChart from '~/components/content/ContentBarChart.vue'
import ContentFigure from '~/components/content/ContentFigure.vue'
import ContentProseImg from '~/components/content/ContentProseImg.vue'
import DocsContentLink from '~/components/docs/DocsContentLink.vue'
import ProductCardEmbed from '~/components/product/ProductCardEmbed.vue'
import ProductEmbed from '~/components/product/ProductEmbed.vue'
import BrandShareChart from '~/components/dataviz/BrandShareChart.vue'
import GuideProductGrid from '~/components/product/GuideProductGrid.vue'
import KeyFigure from '~/components/content/KeyFigure.vue'
import KeyTakeaways from '~/components/content/KeyTakeaways.vue'
import OurPick from '~/components/content/OurPick.vue'

type ContentLinkProps = { href?: string; target?: string; rel?: string }

/**
 * Markdown link opening external targets in a new tab. The link text is its default slot: without
 * it, every link renders empty (GOU-3372).
 */
export const SafeDocsContentLink: FunctionalComponent<ContentLinkProps> = (
  contentProps,
  { slots }
) => h(DocsContentLink, { ...contentProps, safeLinks: true }, slots)

/**
 * Component map handed to <ContentRenderer> by the buying guides, and by the blog articles with
 * the MDC chain (GOU-3260), which override some entries. One map per rendered document: the h1
 * counter below belongs to it.
 */
export function createContentComponents() {
  // The page already renders the document title as its single <h1>: the Markdown
  // body's own leading <h1> is dropped, any later one becomes an <h2>.
  let h1RenderCount = 0

  const MarkdownH1 = defineComponent({
    name: 'BuyingGuideMarkdownH1',
    setup(_, { attrs, slots }) {
      const isDuplicateTitle = h1RenderCount === 0
      h1RenderCount += 1

      return () => (isDuplicateTitle ? null : h('h2', attrs, slots.default?.()))
    },
  })

  return {
    ProductCardEmbed,
    ProductEmbed,
    BrandShareChart,
    GuideProductGrid,
    'bar-chart': ContentBarChart,
    figure: ContentFigure,
    img: ContentProseImg,
    KeyTakeaways,
    KeyFigure,
    OurPick,
    h1: MarkdownH1,
    a: SafeDocsContentLink,
  }
}
