import { describe, expect, it } from 'vitest'
import type { H3Event } from 'h3'

import { resolveClientIp } from './client-ip'

const eventWith = (
  headers: Record<string, string | string[]>,
  remoteAddress?: string
) =>
  ({
    context: {},
    node: { req: { headers, socket: { remoteAddress } } },
  }) as unknown as H3Event

describe('resolveClientIp', () => {
  it('prefers CF-Connecting-IP over a client-controlled X-Forwarded-For', () => {
    expect(
      resolveClientIp(
        eventWith({
          'x-forwarded-for': '1.2.3.4, 9.9.9.9',
          'cf-connecting-ip': '5.6.7.8',
        })
      )
    ).toBe('5.6.7.8')
  })

  it('takes the first CF-Connecting-IP value and trims it', () => {
    expect(
      resolveClientIp(
        eventWith({ 'cf-connecting-ip': [' 5.6.7.8 ', '1.1.1.1'] })
      )
    ).toBe('5.6.7.8')
  })

  it('falls back to X-Forwarded-For without Cloudflare', () => {
    expect(resolveClientIp(eventWith({ 'x-forwarded-for': '9.9.9.9' }))).toBe(
      '9.9.9.9'
    )
  })

  it('falls back to the socket address and unmaps IPv4-mapped IPv6', () => {
    expect(resolveClientIp(eventWith({}, '::ffff:10.0.0.1'))).toBe('10.0.0.1')
    expect(
      resolveClientIp(eventWith({ 'cf-connecting-ip': '::FFFF:5.6.7.8' }))
    ).toBe('5.6.7.8')
  })

  it('keeps an IPv6 address', () => {
    expect(
      resolveClientIp(eventWith({ 'cf-connecting-ip': '2001:db8::1' }))
    ).toBe('2001:db8::1')
  })

  it('returns nothing when no address is known', () => {
    expect(resolveClientIp(eventWith({ 'cf-connecting-ip': ' ' }))).toBe(
      undefined
    )
  })
})
