import { existsSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import {
  mockNuxtImport,
  mountSuspended,
  registerEndpoint,
} from '@nuxt/test-utils/runtime'
import { createError } from 'h3'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { clearNuxtData } from '#app'

import frFR from '../../../i18n/locales/fr-FR.json'

type MessageTree = { [key: string]: string | MessageTree }

const readMessage = (path: string): string | undefined => {
  const value = path
    .split('.')
    .reduce<string | MessageTree | undefined>(
      (node, key) => (typeof node === 'object' ? node[key] : undefined),
      frFR as unknown as MessageTree
    )
  return typeof value === 'string' ? value : undefined
}

const { headSpy, api } = vi.hoisted(() => ({
  headSpy: vi.fn(),
  api: { stats: null as Record<string, unknown> | null },
}))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string, params: Record<string, string> = {}) =>
    (readMessage(key) ?? key).replace(
      /\{(\w+)\}/gu,
      (match, name: string) => params[name] ?? match
    ),
  locale: { value: 'fr-FR' },
}))
mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.fr/presse'))
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => headSpy)

registerEndpoint('/api/stats/categories', () => {
  if (!api.stats) {
    throw createError({ statusCode: 503 })
  }
  return api.stats
})

const PageHeaderStub = defineComponent({
  name: 'PageHeader',
  props: { title: { type: String, default: '' } },
  setup(props) {
    return () => h('header', h('h1', props.title))
  },
})

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: { to: { type: String, default: '' } },
  setup(props, { slots }) {
    return () => h('a', { href: props.to }, slots.default?.())
  },
})

const mountPage = async () => {
  const component = (await import('./index.vue')).default
  return mountSuspended(component, {
    global: { stubs: { PageHeader: PageHeaderStub, NuxtLink: NuxtLinkStub } },
  })
}

const FULL_STATS = {
  affiliationPartnersCount: 141,
  impactScoreProductsCount: 17_166,
  gtinOpenDataItemsCount: 84_600_000,
  isbnOpenDataItemsCount: 51_100_000,
  detailedStats: { tv: { ratedProducts: 10 }, fridge: { ratedProducts: 3 } },
}

/** Lines of the figures, any kind of space read as one plain space. */
const readLines = (wrapper: Awaited<ReturnType<typeof mountPage>>): string[] =>
  wrapper
    .findAll('[data-testid="press-figures"] li')
    .map(line => line.text().replace(/\s/gu, ' '))

describe('press page (GOU-5738)', () => {
  beforeEach(() => {
    clearNuxtData('press-figures')
    api.stats = FULL_STATS
  })

  it('shows the figures of the statistics with the day of the reading', async () => {
    const wrapper = await mountPage()

    expect(wrapper.find('h1').text()).toBe('Espace presse')
    expect(readLines(wrapper)).toEqual([
      '17 166 produits notés dans 2 catégories',
      '141 marchands comparés',
      '136 millions de produits en données ouvertes',
    ])
    const today = new Intl.DateTimeFormat('fr-FR', {
      dateStyle: 'long',
      timeZone: 'Europe/Paris',
    }).format(new Date())
    expect(wrapper.find('[data-testid="press-figures"]').text()).toContain(
      `Relevés le ${today}`
    )
    expect(wrapper.text()).not.toMatch(/\bpress\.\w/u)
    // A label and its text are two elements: Vue drops the line break between them.
    expect(wrapper.text()).toMatch(/Ce que c'est :\s+un comparateur de prix/u)
    expect(wrapper.find('[data-testid="press-contact"]').text()).toMatch(
      /^Contact presse :\s+\S/u
    )
  })

  it('leaves out a figure that is missing, never a zero', async () => {
    api.stats = { ...FULL_STATS, isbnOpenDataItemsCount: null }

    expect(readLines(await mountPage())).toEqual([
      '17 166 produits notés dans 2 catégories',
      '141 marchands comparés',
    ])
  })

  it('says that the figures are unavailable when the statistics fail', async () => {
    api.stats = null
    const wrapper = await mountPage()

    expect(readLines(wrapper)).toEqual([])
    expect(wrapper.find('[data-testid="press-figures"]').text()).toContain(
      'Les chiffres ne sont pas disponibles'
    )
  })

  it('offers files that exist to download', async () => {
    const wrapper = await mountPage()
    const links = wrapper.findAll('[data-testid="press-images"] a')

    expect(links).toHaveLength(5)
    for (const link of links) {
      expect(link.attributes()).toHaveProperty('download')
      expect(
        existsSync(
          resolve(__dirname, '../../public', `.${link.attributes('href')}`)
        )
      ).toBe(true)
    }
  })

  // `light/logo-inversed.svg` mirrors the leaf: docs/design/mode-sombre.md excludes it.
  it('draws the same leaf in the two logos', () => {
    const readPaths = (file: string): string[] =>
      [
        ...readFileSync(
          resolve(__dirname, '../../public/images/press', file),
          'utf8'
        ).matchAll(/\sd="([^"]+)"/gu),
      ].map(match => match[1]!.replace(/\s+/gu, ' '))
    const dark = readFileSync(
      resolve(
        __dirname,
        '../../public/images/press/nudger-logo-fond-sombre.svg'
      ),
      'utf8'
    )

    expect(readPaths('nudger-logo.svg').length).toBeGreaterThan(0)
    expect(readPaths('nudger-logo-fond-sombre.svg')).toEqual(
      readPaths('nudger-logo.svg')
    )
    expect(dark).not.toContain('scale(-')
  })

  it('declares its canonical', async () => {
    await mountPage()

    expect(headSpy.mock.calls.at(-1)?.[0]().link).toEqual([
      { rel: 'canonical', href: 'https://nudger.fr/presse' },
    ])
  })
})
