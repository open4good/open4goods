import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import type { ReleaseNote } from '~~/types/releases'

import ReleasesPage from './index.vue'

const pr = (pullRequest: number, title: string) => ({
  title,
  pullRequest,
  url: `https://github.com/open4good/open4goods/pull/${pullRequest}`,
})

const latest: ReleaseNote = {
  name: 'v1.0.96',
  slug: 'v1.0.96',
  contentHtml: '',
  publishedAt: '2026-12-02T00:13:16.000Z',
  summary: 'Cette version apporte 2 nouveautés et 1 correctif.',
  sections: [
    {
      key: 'features',
      title: 'Nouveautés',
      items: [pr(3969, 'Exclure les glacières'), pr(3971, 'matchGtin')],
    },
    { key: 'fixes', title: 'Correctifs', items: [pr(3964, 'Libellé corrigé')] },
    { key: 'maintenance', title: 'Maintenance', items: [pr(3968, 'Article')] },
  ],
}

const previous: ReleaseNote = {
  name: 'v1.0.95',
  slug: 'v1.0.95',
  contentHtml: '',
  publishedAt: '2026-11-30T23:30:00.000Z',
  summary: 'Version précédente.',
  sections: [{ key: 'fixes', title: 'Correctifs', items: [pr(3900, 'Fix')] }],
}

registerEndpoint('/api/releases', () => [latest, previous])

describe('releases page', () => {
  it('renders the latest release card with counters, tabs and PR links', async () => {
    const wrapper = await mountSuspended(ReleasesPage)

    expect(wrapper.find('h1').text()).toBe('Versions de Nudger')
    const card = wrapper.find('.release-latest')
    expect(card.find('#release-latest-title').text()).toBe('v1.0.96')
    // Paris time zone: the timestamp is 2 December in Paris whatever the server zone.
    expect(card.find('time').text()).toBe('2 décembre 2026')
    expect(card.find('.release-latest__summary').text()).toBe(latest.summary)
    expect(
      card
        .findAll('.release-latest__stat')
        .map(stat => stat.text().replace(/\s+/g, ' '))
    ).toEqual(['2 nouveautés', '1 correctif', '1 maintenance'])
    expect(card.findAll('[role="tab"]').map(tab => tab.text())).toEqual([
      'Nouveautés 2',
      'Correctifs 1',
    ])
    const link = card.find('a[href$="/pull/3969"]')
    expect(link.text()).toBe('#3969')
    expect(link.attributes('aria-label')).toBe('Pull request 3969 sur GitHub')
  })

  it('shows the delivery steps without internal details', async () => {
    const wrapper = await mountSuspended(ReleasesPage)

    expect(wrapper.find('.release-delivery h2').text()).toBe('Comment on livre')
    expect(wrapper.findAll('.release-delivery__step')).toHaveLength(4)
    expect(
      wrapper
        .findAll('.release-delivery a')
        .map(link => link.attributes('href'))
    ).toEqual([
      'https://github.com/open4good/open4goods',
      'https://github.com/open4good/open4goods/releases',
    ])
  })

  it('lists the previous releases in the timeline', async () => {
    const wrapper = await mountSuspended(ReleasesPage)

    const nodes = wrapper.findAll('.release-timeline__node')
    expect(nodes).toHaveLength(1)
    expect(nodes[0]!.find('.release-timeline__name').text()).toBe('v1.0.95')
    expect(nodes[0]!.find('time').text()).toBe('1 décembre 2026')
    expect(nodes[0]!.find('.release-timeline__legend').text()).toBe(
      '1 correctif'
    )
  })
})
