import { describe, expect, it } from 'vitest'

import {
  buildQuestionTrackingPath,
  isQuestionTrackingUrl,
  redactPlausibleBody,
  redactQuestionToken,
} from './question-tracking-url'

describe('question tracking url', () => {
  it('redacts the token of a tracking URL, query and hash kept', () => {
    expect(
      redactQuestionToken('https://nudger.fr/questions/suivi/abc123XYZ?a=1#x')
    ).toBe('https://nudger.fr/questions/suivi/:token?a=1#x')
    expect(redactQuestionToken('https://nudger.at/fragen/verfolgen/abc')).toBe(
      'https://nudger.at/fragen/verfolgen/:token'
    )
  })

  it('leaves other URLs untouched', () => {
    expect(redactQuestionToken('https://nudger.fr/questions')).toBe(
      'https://nudger.fr/questions'
    )
  })

  it('redacts url and referrer of a Plausible body, never the other fields', () => {
    const body = JSON.stringify({
      n: 'pageview',
      u: 'https://nudger.fr/questions/suivi/secret',
      r: 'https://nudger.fr/questions/suivi/secret2',
      d: 'nudger.fr',
    })
    const redacted = redactPlausibleBody(body)
    expect(redacted).not.toContain('secret')
    expect(JSON.parse(redacted)).toMatchObject({
      n: 'pageview',
      d: 'nudger.fr',
    })
  })

  it('keeps a body that is not JSON', () => {
    expect(redactPlausibleBody('nope')).toBe('nope')
  })

  it('recognises a tracking page only when it carries a token', () => {
    expect(isQuestionTrackingUrl('/questions/suivi/abc')).toBe(true)
    expect(
      isQuestionTrackingUrl('https://nudger.fr/questions/suivi/abc?x=1')
    ).toBe(true)
    expect(isQuestionTrackingUrl('/fragen/verfolgen/abc')).toBe(true)
    expect(isQuestionTrackingUrl('/questions/suivi/')).toBe(false)
    expect(isQuestionTrackingUrl('/questions')).toBe(false)
  })

  it('builds the tracking path', () => {
    expect(buildQuestionTrackingPath('a/b', 'fr-FR')).toBe(
      '/questions/suivi/a%2Fb'
    )
    expect(buildQuestionTrackingPath('a/b', 'de-AT')).toBe(
      '/fragen/verfolgen/a%2Fb'
    )
  })
})
