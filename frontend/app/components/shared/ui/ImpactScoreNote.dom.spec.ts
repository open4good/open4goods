import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import ImpactScoreNote from './ImpactScoreNote.vue'
import { readdirSync } from 'node:fs'
import { resolve } from 'node:path'
import frFR from '~~/i18n/locales/fr-FR.json'
import enUS from '~~/i18n/locales/en-US.json'
import { vuetifyPalettes } from '~~/config/theme/palettes'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: { 'fr-FR': frFR },
})

const VERTICALS_DIR = resolve(
  __dirname,
  '../../../../../verticals/src/main/resources/verticals'
)

const mountNote = (props: Record<string, unknown>) =>
  mount(ImpactScoreNote, { props, global: { plugins: [i18n] } })

// Visible parts, in order, one space between them.
const visibleText = (wrapper: ReturnType<typeof mountNote>) =>
  Array.from((wrapper.element as HTMLElement).children)
    .map(child => child.textContent?.trim())
    .filter(Boolean)
    .join(' ')

describe('ImpactScoreNote', () => {
  it.each([
    ['excellent', 'Top 10 %'],
    ['good', 'Moitié haute'],
    ['fair', 'Moitié basse'],
    ['poor', 'Bas du classement'],
  ])('colours the %s level and writes its word', (level, word) => {
    const wrapper = mountNote({
      score: 16.3,
      level,
      verticalId: 'washing-machine',
    })

    expect(wrapper.classes()).toContain(`impact-score-note--${level}`)
    expect(wrapper.attributes('data-level')).toBe(level)
    expect(visibleText(wrapper)).toBe(`16,3 /20 ${word}`)
    expect(wrapper.attributes('aria-label')).toBe(
      `ImpactScore 16,3 sur 20. ${word} dans les lave-linge notés.`
    )
  })

  it('writes the rank and the category in the accessible label and tooltip', () => {
    const wrapper = mountNote({
      score: 16.3,
      level: 'excellent',
      verticalId: 'washing-machine',
      betterThanPercent: 97,
      size: 'list',
    })

    const label =
      'ImpactScore 16,3 sur 20. Top 10 % : mieux que 97 % des lave-linge notés.'
    expect(wrapper.attributes('role')).toBe('img')
    expect(wrapper.attributes('aria-label')).toBe(label)
    expect(wrapper.attributes('title')).toBe(label)
  })

  it('renders the neutral pastille, number alone, without a level', () => {
    const wrapper = mountNote({ score: 12, size: 'header' })

    expect(wrapper.classes()).toContain('impact-score-note--neutral')
    expect(visibleText(wrapper)).toBe('12 /20')
    expect(wrapper.attributes('aria-label')).toBe('ImpactScore 12 sur 20.')
  })

  it.each([null, '', '   ', 'unknown-vertical'])(
    'never shows a level without its category (vertical %j)',
    verticalId => {
      const wrapper = mountNote({
        score: 14.2,
        level: 'excellent',
        verticalId,
        betterThanPercent: 99,
        size: 'header',
      })

      expect(wrapper.classes()).toContain('impact-score-note--neutral')
      expect(visibleText(wrapper)).toBe('14,2 /20')
      expect(wrapper.attributes('aria-label')).toBe('ImpactScore 14,2 sur 20.')
    }
  )

  it('renders not rated with a dashed pastille and a dash, whatever the level', () => {
    const wrapper = mountNote({
      score: null,
      level: 'poor',
      verticalId: 'washing-machine',
    })

    expect(wrapper.classes()).toContain('impact-score-note--unrated')
    expect(wrapper.find('.impact-score-note__max').exists()).toBe(false)
    expect(visibleText(wrapper)).toBe('– Non noté')
    expect(wrapper.attributes('aria-label')).toBe('ImpactScore : non noté.')
  })

  it('keeps the list size to the pastille and the number', () => {
    const wrapper = mountNote({
      score: 5.8,
      level: 'poor',
      verticalId: 'washing-machine',
      size: 'list',
    })

    expect(wrapper.classes()).toContain('impact-score-note--list')
    expect(visibleText(wrapper)).toBe('5,8 /20')
    expect(wrapper.attributes('aria-label')).toContain('Bas du classement')
  })

  it('keeps the word line of the card size, empty when neutral', () => {
    const wrapper = mountNote({ score: 10, size: 'card' })

    expect(wrapper.classes()).toContain('impact-score-note--card')
    expect(wrapper.find('.impact-score-note__word').text()).toBe('')
    expect(wrapper.find('.impact-score-note__frame').exists()).toBe(false)
  })

  it('writes the category frame under the word in the header size', () => {
    const wrapper = mountNote({
      score: 13.2,
      level: 'fair',
      verticalId: 'washing-machine',
      size: 'header',
    })

    expect(wrapper.classes()).toContain('impact-score-note--header')
    expect(wrapper.find('.impact-score-note__word').text()).toBe('Moitié basse')
    expect(wrapper.find('.impact-score-note__frame').text()).toBe(
      'dans les lave-linge notés'
    )
  })

  it('agrees the frame and the accessible label with a feminine category', () => {
    const wrapper = mountNote({
      score: 15.1,
      level: 'good',
      verticalId: 'wine-cooler',
      betterThanPercent: 64,
      size: 'header',
    })

    expect(wrapper.find('.impact-score-note__frame').text()).toBe(
      'Mieux classé que 64 % des caves à vin notées par Nudger.'
    )
    expect(wrapper.attributes('aria-label')).toBe(
      'ImpactScore 15,1 sur 20. Moitié haute. Mieux classé que 64 % des caves à vin notées par Nudger.'
    )
  })

  it('writes a low score as it is, with its rank, in the header size', () => {
    const wrapper = mountNote({
      score: 10,
      level: 'poor',
      verticalId: 'tv',
      betterThanPercent: 1,
      size: 'header',
    })

    expect(wrapper.find('.impact-score-note__frame').text()).toBe(
      'Parmi les 10 % les moins bien classés des téléviseurs notés.'
    )
    expect(wrapper.attributes('aria-label')).toBe(
      'ImpactScore 10 sur 20. Bas du classement. Parmi les 10 % les moins bien classés des téléviseurs notés.'
    )
  })

  it.each([
    ['tv', 1, 100, 'Le mieux classé des 2 112 téléviseurs notés par Nudger.'],
    [
      'wine-cooler',
      1,
      100,
      'La mieux classée des 2 112 caves à vin notées par Nudger.',
    ],
    [
      'smartphones',
      1,
      99,
      'Premier ex æquo sur 2 112 smartphones notés par Nudger.',
    ],
    [
      'wine-cooler',
      1,
      99,
      'Première ex æquo sur 2 112 caves à vin notées par Nudger.',
    ],
    ['tv', 2, 99, 'Mieux classé que 99 % des téléviseurs notés par Nudger.'],
  ])(
    'says the rank of %s in position %i, better than %i %%, to everyone',
    (verticalId, position, betterThanPercent, sentence) => {
      const wrapper = mountNote({
        score: 17,
        level: 'excellent',
        verticalId,
        position,
        ratedCount: 2112,
        betterThanPercent,
        size: 'header',
      })
      const plain = (text?: string) => text?.replace(/\s/g, ' ')

      expect(plain(wrapper.find('.impact-score-note__frame').text())).toBe(
        sentence
      )
      expect(plain(wrapper.attributes('aria-label'))).toBe(
        `ImpactScore 17 sur 20. Top 10 %. ${sentence}`
      )
    }
  )

  it.each(['list', 'card'])('ignores the position in the %s size', size => {
    const wrapper = mountNote({
      score: 17,
      level: 'excellent',
      verticalId: 'tv',
      position: 1,
      ratedCount: 2112,
      betterThanPercent: 100,
      size,
    })

    expect(wrapper.find('.impact-score-note__frame').exists()).toBe(false)
    expect(wrapper.attributes('aria-label')).toBe(
      'ImpactScore 17 sur 20. Top 10 % : mieux que 100 % des téléviseurs notés.'
    )
  })

  it('names every vertical of the YAML in both locales', () => {
    const verticals = readdirSync(VERTICALS_DIR)
      .filter(file => file.endsWith('.yml') && !file.startsWith('_'))
      .map(file => file.replace(/\.yml$/, ''))

    expect(verticals.length).toBeGreaterThan(0)
    for (const messages of [frFR, enUS]) {
      const categories = messages.components.impactScoreNote
        .categories as Record<string, Record<string, string>>
      for (const vertical of verticals) {
        for (const key of ['name', 'rated', 'first', 'tiedFirst']) {
          expect(categories[vertical]?.[key], `${vertical}.${key}`).toBeTruthy()
        }
      }
    }
  })

  it('keeps every visible part out of the accessibility tree', () => {
    const wrapper = mountNote({
      score: 16.3,
      level: 'excellent',
      verticalId: 'washing-machine',
      size: 'header',
    })

    const children = (wrapper.element as HTMLElement).children
    expect(children.length).toBeGreaterThan(0)
    for (const child of Array.from(children)) {
      expect(child.getAttribute('aria-hidden')).toBe('true')
    }
  })
})

// note-et-score.md § 5: pastille 3:1 (graphic object), ink 4.5:1 (text), on the surfaces of the light theme
// and dark theme A.
const luminance = (hex: string) => {
  const [r, g, b] = [1, 3, 5].map(i => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!
}
const contrast = (a: string, b: string) => {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi! + 0.05) / (lo! + 0.05)
}

describe('ImpactScoreNote in version 3 (GOU-5826)', () => {
  const v3 = {
    score: 12.8,
    level: 'poor',
    verticalId: 'tv',
    betterThanPercent: 7,
    rankOnly: true,
  }
  const LEVEL_WORDS = new RegExp(
    Object.values(frFR.components.impactScoreNote.levels).join('|')
  )

  it.each([
    ['list', ''],
    ['card', ' Mieux classé que 7 %'],
    ['header', ' Mieux classé que 7 % des téléviseurs notés'],
  ])('has one scale of words in the %s size', (size, rank) => {
    const wrapper = mountNote({ ...v3, size })
    expect(visibleText(wrapper)).toBe(`12,8 /20${rank}`)
    expect(wrapper.attributes('data-level')).toBe('poor')
    expect(wrapper.attributes('aria-label')).toBe(
      'ImpactScore 12,8 sur 20. Mieux classé que 7 % des téléviseurs notés'
    )
    expect(wrapper.html()).not.toMatch(LEVEL_WORDS)
  })

  it('says nothing of the rank without a position', () => {
    for (const size of ['card', 'header']) {
      const wrapper = mountNote({
        ...v3,
        level: null,
        betterThanPercent: null,
        size,
      })
      expect(visibleText(wrapper).trim()).toBe('12,8 /20')
      expect(wrapper.attributes('aria-label')).toBe('ImpactScore 12,8 sur 20.')
    }
  })
})

describe('ImpactScoreNote contrasts', () => {
  const surfaces = ['surface-page', 'surface-card', 'surface-raised']
  const dots = ['excellent', 'good', 'fair', 'poor', 'unrated']

  it.each(['nudger-v1', 'dark-v1'] as const)(
    '%s: pastilles at 3:1 and ink at 4.5:1 on every surface',
    theme => {
      const colors = vuetifyPalettes[theme] as Record<string, string>
      for (const surface of surfaces) {
        const bg = colors[surface]!
        for (const dot of dots) {
          expect(
            contrast(colors[`score-dot-${dot}`]!, bg),
            `${dot} on ${surface}`
          ).toBeGreaterThanOrEqual(3)
        }
        for (const ink of ['text-primary', 'text-secondary']) {
          expect(
            contrast(colors[ink]!, bg),
            `${ink} on ${surface}`
          ).toBeGreaterThanOrEqual(4.5)
        }
      }
    }
  )
})
