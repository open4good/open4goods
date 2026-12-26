import { globSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import { resolveImpactScoreSource } from './_impact-score-sources'

const AUDITS = resolve(
  __dirname,
  '../../../verticals/src/main/resources/verticals/impactscores'
)

/** `url:` entries of the parsed audits, the ones front-api sends. */
const auditUrls = globSync(`${AUDITS}/*.yml`).flatMap(file =>
  [
    ...readFileSync(file, 'utf8').matchAll(
      /^ +url: (?:'([^']+)'|"([^"]+)"|(\S+))$/gm
    ),
  ].map(match => (match[1] ?? match[2] ?? match[3])!)
)
const eurLexUrls = [
  ...new Set(auditUrls.filter(url => url.includes('eur-lex.europa.eu'))),
]

const inEnglish = (title: string) => `${title} (en anglais)`
const DISHWASHERS = 'https://eur-lex.europa.eu/eli/reg/2019/2017/oj'
const PEFCR =
  'https://eplca.jrc.ec.europa.eu/permalink/PEFCR_guidance_v6.3-2.pdf'

describe('resolveImpactScoreSource', () => {
  it.each([
    ['fr-FR', 'Règlement délégué (UE) 2019/2017 de la Commission', 'FR'],
    ['fr-BE', 'Règlement délégué (UE) 2019/2017 de la Commission', 'FR'],
    ['de-AT', 'Delegierte Verordnung (EU) 2019/2017 der Kommission', 'DE'],
    ['en-US', 'Commission Delegated Regulation (EU) 2019/2017', 'EN'],
  ])('gives the official title and link in %s', (locale, title, language) => {
    const link = resolveImpactScoreSource(
      { title: 'Stored title', authorsOrOrg: 'EC', url: DISHWASHERS },
      locale,
      inEnglish
    )
    expect(link.label.startsWith(title)).toBe(true)
    expect(link.href).toBe(
      `https://eur-lex.europa.eu/legal-content/${language}/TXT/?uri=CELEX:32019R2017`
    )
  })

  it('reads the URL inside a Markdown link', () => {
    const link = resolveImpactScoreSource(
      { title: 'Stored title', url: `[${DISHWASHERS}](${DISHWASHERS})` },
      'fr-FR',
      inEnglish
    )
    expect(link.label).toContain('lave-vaisselle ménagers')
  })

  it('tells that a document exists in English only, except on an English page', () => {
    const source = { title: 'PEFCR Guidance', year: 2018, url: PEFCR }
    expect(resolveImpactScoreSource(source, 'fr-FR', inEnglish)).toEqual({
      label: 'PEFCR Guidance (en anglais) · 2018',
      href: PEFCR,
    })
    expect(resolveImpactScoreSource(source, 'en-US', inEnglish).label).toBe(
      'PEFCR Guidance · 2018'
    )
  })

  it('keeps the stored title and link of any other source', () => {
    expect(
      resolveImpactScoreSource(
        { title: 'Étude', authorsOrOrg: 'ADEME', url: 'https://example.com/a' },
        'de-AT',
        inEnglish
      )
    ).toEqual({ label: 'Étude · ADEME', href: 'https://example.com/a' })
    expect(
      resolveImpactScoreSource(
        { title: 'No link', url: 'javascript:alert(1)' },
        'fr-FR',
        inEnglish
      )
    ).toEqual({ label: 'No link', href: undefined })
  })

  it('covers every EUR-Lex document quoted by the stored audits', () => {
    expect(eurLexUrls.length).toBeGreaterThan(10)
    const missing = eurLexUrls.filter(
      url =>
        resolveImpactScoreSource(
          { title: 'Stored title', url },
          'fr-FR',
          inEnglish
        ).label === 'Stored title'
    )
    expect(missing).toEqual([])
  })
})
