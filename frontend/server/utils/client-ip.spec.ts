import { describe, expect, it, vi } from 'vitest'
import type { H3Event } from 'h3'

import { resolveClientIp, resolveTrustedClientIp } from './client-ip'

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

describe('resolveTrustedClientIp', () => {
  const CLOUDFLARE = ['173.245.48.0/20', '2400:cb00::/32']

  it('starts from the socket peer and ignores every forwarding header', () => {
    expect(
      resolveTrustedClientIp(
        eventWith(
          { 'cf-connecting-ip': '5.6.7.8', 'x-forwarded-for': '9.9.9.9' },
          '203.0.113.7'
        ),
        CLOUDFLARE
      )
    ).toBe('203.0.113.7')
  })

  it('takes CF-Connecting-IP from a Cloudflare IPv4 or IPv6 peer', () => {
    expect(
      resolveTrustedClientIp(
        eventWith({ 'cf-connecting-ip': '5.6.7.8' }, '::ffff:173.245.48.5'),
        CLOUDFLARE
      )
    ).toBe('5.6.7.8')
    expect(
      resolveTrustedClientIp(
        eventWith({ 'cf-connecting-ip': '5.6.7.8' }, '2400:cb00::1'),
        CLOUDFLARE
      )
    ).toBe('5.6.7.8')
  })

  it('replaces a loopback peer by X-Real-Ip, then applies the Cloudflare rule', () => {
    expect(
      resolveTrustedClientIp(
        eventWith({ 'x-real-ip': '203.0.113.7' }, '127.0.0.1'),
        CLOUDFLARE
      )
    ).toBe('203.0.113.7')
    expect(
      resolveTrustedClientIp(
        eventWith(
          { 'x-real-ip': '173.245.48.5', 'cf-connecting-ip': '5.6.7.8' },
          '::1'
        ),
        CLOUDFLARE
      )
    ).toBe('5.6.7.8')
  })

  it('keeps the peer when the header is not an IP literal', () => {
    expect(
      resolveTrustedClientIp(
        eventWith({ 'cf-connecting-ip': 'crawl.googlebot.com' }, '173.245.48.5'),
        CLOUDFLARE
      )
    ).toBe('173.245.48.5')
    expect(
      resolveTrustedClientIp(
        eventWith({ 'x-real-ip': 'not-an-ip' }, '127.0.0.1'),
        CLOUDFLARE
      )
    ).toBe('127.0.0.1')
  })

  it('has no client without a socket peer, and ignores invalid ranges', () => {
    expect(
      resolveTrustedClientIp(
        eventWith({ 'cf-connecting-ip': '5.6.7.8' }),
        CLOUDFLARE
      )
    ).toBeUndefined()
    expect(
      resolveTrustedClientIp(
        eventWith({ 'cf-connecting-ip': '5.6.7.8' }, '173.245.48.5'),
        ['bogus', '173.245.48.0/xx']
      )
    ).toBe('173.245.48.5')
  })

  it.each([
    ['1.2.3.0/33', '1.2.3.4', '172.64.0.9'],
    ['2400:cb00::/129', '2400:cb00::1', '2606:4700::1'],
  ])(
    'ignores %s (prefix beyond its family bounds) with a warning, keeping the valid ranges',
    (invalid, peerInInvalid, peerInValid) => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
      const ranges = [invalid, '172.64.0.0/13', '2606:4700::/32']
      const resolveFrom = (peer: string) =>
        resolveTrustedClientIp(
          eventWith({ 'cf-connecting-ip': '5.6.7.8' }, peer),
          ranges
        )

      try {
        expect(resolveFrom(peerInValid)).toBe('5.6.7.8')
        expect(resolveFrom(peerInInvalid)).toBe(peerInInvalid)
        expect(warn.mock.calls).toEqual([
          [`Ignored invalid Cloudflare range "${invalid}"`],
        ])
      } finally {
        warn.mockRestore()
      }
    }
  )
})
