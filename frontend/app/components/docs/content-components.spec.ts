import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'

import ContentBarChart from '~/components/content/ContentBarChart.vue'
import {
  SafeDocsContentLink,
  createContentComponents,
} from '~/components/docs/content-components'

/** Renders a Markdown link the way <ContentRenderer> does: props plus the link text as default slot. */
const renderLink = (href: string, text: string) =>
  mountSuspended(
    defineComponent({
      setup() {
        const { a: Link } = createContentComponents()
        return () => h(Link, { href }, () => text)
      },
    })
  )

describe('content components', () => {
  it('keeps the text of an internal link (GOU-3372)', async () => {
    const wrapper = await renderLink('/blog/quelle-taille-de-tv', 'cet article')

    const link = wrapper.get('a.docs-content-link')
    expect(link.attributes('href')).toBe('/blog/quelle-taille-de-tv')
    expect(link.text()).toBe('cet article')
  })

  it('keeps the text of an external link opened in a new tab', async () => {
    const wrapper = await renderLink('https://www.ademe.fr', "l'ADEME")

    const link = wrapper.get('a.docs-content-link')
    expect(link.text()).toBe("l'ADEME")
    expect(link.attributes('target')).toBe('_blank')
    expect(link.attributes('rel')).toBe('noopener noreferrer')
  })

  it('downloads a data file instead of routing to it (GOU-5654)', async () => {
    const wrapper = await renderLink('/data/etude/tableau.csv.zip', 'le CSV')

    const link = wrapper.get('a.docs-content-link')
    expect(link.attributes('href')).toBe('/data/etude/tableau.csv.zip')
    expect(link.attributes('download')).toBe('')
    expect(link.attributes('target')).toBeUndefined()
  })

  it('shares the safe link with the docs renderers', () => {
    expect(createContentComponents().a).toBe(SafeDocsContentLink)
  })

  it('renders the bar charts of the blog and the guides (GOU-3264)', () => {
    expect(createContentComponents()['bar-chart']).toBe(ContentBarChart)
  })
})
