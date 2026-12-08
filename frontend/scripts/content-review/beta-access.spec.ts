// @vitest-environment node
import { describe, expect, it } from 'vitest'
import {
  BETA_ACCESS_HEADER,
  BETA_ORIGIN,
  betaAccess,
  isBetaUrl,
} from './beta-access'

describe('betaAccess', () => {
  it('sends the access token header alone when only BETA_ACCESS_TOKEN is set', () => {
    expect(betaAccess({ BETA_ACCESS_TOKEN: 'tok-123' })).toEqual({
      headers: { [BETA_ACCESS_HEADER]: 'tok-123' },
    })
  })

  it('falls back to Basic auth when only BETA_BASIC_AUTH is set', () => {
    expect(betaAccess({ BETA_BASIC_AUTH: 'qa:se:cret' })).toEqual({
      headers: {},
      httpCredentials: {
        username: 'qa',
        password: 'se:cret',
        origin: BETA_ORIGIN,
      },
    })
  })

  it('uses both during the transition', () => {
    const access = betaAccess({
      BETA_ACCESS_TOKEN: 'tok-123',
      BETA_BASIC_AUTH: 'qa:secret',
    })
    expect(access.headers).toEqual({ [BETA_ACCESS_HEADER]: 'tok-123' })
    expect(access.httpCredentials?.username).toBe('qa')
  })

  it('returns nothing without any secret', () => {
    expect(betaAccess({})).toEqual({ headers: {} })
  })

  it('rejects a Basic value without separator and does not echo it', () => {
    expect(() => betaAccess({ BETA_BASIC_AUTH: 'nocolon' })).toThrow(
      'BETA_BASIC_AUTH must be user:password'
    )
    expect(() => betaAccess({ BETA_BASIC_AUTH: 'nocolon' })).not.toThrow(
      /nocolon/
    )
  })
})

describe('isBetaUrl', () => {
  it('matches the beta origin only', () => {
    expect(isBetaUrl('https://beta.nudger.fr/televiseurs')).toBe(true)
    expect(isBetaUrl('https://nudger.fr/televiseurs')).toBe(false)
    expect(isBetaUrl('https://beta.nudger.fr.evil.example/')).toBe(false)
    expect(isBetaUrl('not a url')).toBe(false)
  })
})
