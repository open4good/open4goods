import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { ContentRenderer } from '#components'

import ContentBarChart from './ContentBarChart.vue'

/**
 * `::bar-chart` as stored by Nuxt Content: the YAML block becomes props, `data` a `:data` JSON
 * prop that <ContentRenderer> parses before handing it to the component.
 */
const document = {
  body: {
    type: 'minimark',
    value: [
      [
        'bar-chart',
        {
          ':data':
            '[{"label":"Moins de 60 L","value":13},{"label":"70 à 80 L","value":59}]',
          title: 'Part des fours par volume',
          unit: '%',
          source: 'Catalogue Nudger',
          date: '2026-11-30',
        },
      ],
    ],
  },
}

const renderDocument = () =>
  mountSuspended(
    defineComponent({
      setup: () => () =>
        h(ContentRenderer, {
          value: document,
          components: { 'bar-chart': ContentBarChart },
        }),
    })
  )

describe('ContentBarChart', () => {
  it('renders the MDC block as an SVG chart and a data table', async () => {
    const wrapper = await renderDocument()

    const chart = wrapper.get('[data-test="content-bar-chart"]')
    expect(chart.element.tagName).toBe('FIGURE')
    expect(chart.get('figcaption').text()).toBe('Part des fours par volume')
    const bars = chart.findAll('rect.content-bar-chart__bar')
    expect(bars.map(bar => bar.attributes('width'))).toEqual([
      '22.03%',
      '100.00%',
    ])
    expect(chart.get('svg').attributes('aria-hidden')).toBe('true')
    expect(chart.findAll('img')).toHaveLength(0)

    const cells = chart
      .findAll('tbody tr')
      .map(row => [row.get('th').text(), row.get('td').text()])
    expect(cells).toEqual([
      ['Moins de 60 L', '13 %'],
      ['70 à 80 L', '59 %'],
    ])
    expect(chart.get('thead').text()).toContain('Valeur (%)')
    expect(chart.get('.content-bar-chart__source').text()).toBe(
      'Source : Catalogue Nudger, relevé du 30/11/2026'
    )
  })

  it('renders nothing without valid data', async () => {
    const wrapper = await mountSuspended(ContentBarChart, {
      props: { data: [{ label: 'A' }], title: 'Vide' },
    })

    expect(wrapper.find('[data-test="content-bar-chart"]').exists()).toBe(false)
  })
})
