import { mountSuspended } from '@nuxt/test-utils/runtime'
import { parseMarkdown } from '#imports'
import { MDCRenderer } from '#components'
import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'

import { createContentComponents } from '~/components/docs/content-components'

/** Parses MDC source and renders it as <ContentRenderer> does (MDCRenderer), with the component map of the guides and the blog. */
const renderMarkdown = async (source: string) => {
  const { body } = await parseMarkdown(source)
  return mountSuspended(
    defineComponent({
      setup: () => () =>
        h(MDCRenderer, {
          body,
          // @ts-expect-error MDCRenderer types `components` as DefineComponent only, while ContentRenderer
          // passes it the same map (functional `a` included) and MDC renders functional components.
          components: createContentComponents(),
        }),
    })
  )
}

describe('KeyTakeaways', () => {
  it('frames the list under the "À retenir" title', async () => {
    const wrapper = await renderMarkdown('::key-takeaways\n- un\n- deux\n::')

    const aside = wrapper.get('aside.content-callout--key-takeaways')
    expect(aside.get('.content-callout__title').text()).toBe('À retenir')
    expect(aside.findAll('li').map(li => li.text())).toEqual(['un', 'deux'])
    expect(aside.attributes('aria-labelledby')).toBe(
      aside.get('.content-callout__title').attributes('id')
    )
  })
})

describe('KeyFigure', () => {
  it('shows the value, its label and its dated source', async () => {
    const wrapper = await renderMarkdown(
      '::key-figure{value="78 kWh" label="par an" source="ADEME" date="2026"}\n::'
    )

    expect(wrapper.get('.key-figure__value').text()).toBe('78 kWh')
    expect(wrapper.get('.key-figure__label').text()).toBe('par an')
    expect(wrapper.get('.key-figure__source').text()).toBe(
      'Source : ADEME, 2026'
    )
  })

  it('renders nothing without a value', async () => {
    const wrapper = await renderMarkdown('::key-figure{label="par an"}\n::')

    expect(wrapper.find('figure').exists()).toBe(false)
  })
})

describe('OurPick', () => {
  it('frames the pick and always adds the affiliation disclosure', async () => {
    const wrapper = await renderMarkdown('::our-pick\nLe four **A**.\n::')

    const aside = wrapper.get('aside.content-callout--our-pick')
    expect(aside.get('.content-callout__title').text()).toBe('Notre choix')
    expect(aside.get('.content-callout__body strong').text()).toBe('A')
    expect(aside.get('.content-callout__footer').text()).toContain(
      "rémunérés à l'affiliation"
    )
  })
})
