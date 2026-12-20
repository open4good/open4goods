// @vitest-environment node
import { describe, expect, it } from 'vitest'
import { BETA_ACCESS_HEADER, betaAccess, isBetaUrl } from './beta-access'

describe('betaAccess', () => {
  it('sends the access token header alone when only BETA_ACCESS_TOKEN is set', () => {
    expect(betaAccess({ BETA_ACCESS_TOKEN: 'tok-123' })).toEqual({
      headers: { [BETA_ACCESS_HEADER]: 'tok-123' },
    })
  })

  it('ignores BETA_BASIC_AUTH: the beta no longer accepts Basic auth', () => {
    expect(
      betaAccess({ BETA_ACCESS_TOKEN: 'tok-123', BETA_BASIC_AUTH: 'qa:secret' })
    ).toEqual({ headers: { [BETA_ACCESS_HEADER]: 'tok-123' } })
    expect(betaAccess({ BETA_BASIC_AUTH: 'qa:secret' })).toEqual({
      headers: {},
    })
  })

  it('returns nothing without any secret', () => {
    expect(betaAccess({})).toEqual({ headers: {} })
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
