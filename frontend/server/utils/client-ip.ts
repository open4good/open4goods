import { BlockList, isIP } from 'node:net'
import { getRequestIP } from 'h3'
import type { H3Event } from 'h3'

/**
 * Client IP: Cloudflare's header when present (prod is behind Cloudflare then
 * Caddy), else the request IP honouring X-Forwarded-For. The first
 * X-Forwarded-For entry is set by the client, so `CF-Connecting-IP` wins.
 * IPv4-mapped IPv6 addresses (`::ffff:1.2.3.4`) are returned as IPv4.
 */
export const resolveClientIp = (event: H3Event): string | undefined => {
  const header = event.node.req.headers['cf-connecting-ip']
  const cfIp = (Array.isArray(header) ? header[0] : header)?.trim()
  const ip = cfIp || getRequestIP(event, { xForwardedFor: true })

  return ip?.replace(/^::ffff:/i, '') || undefined
}

const LOOPBACK = new BlockList()
LOOPBACK.addSubnet('127.0.0.0', 8, 'ipv4')
LOOPBACK.addAddress('::1', 'ipv6')

const stripMapped = (ip: string): string => ip.trim().replace(/^::ffff:/i, '')

/** The value when it is an IP literal (never a host name), else undefined. */
const literal = (value: string | string[] | undefined): string | undefined => {
  const raw = Array.isArray(value) ? value[0] : value
  const ip = raw ? stripMapped(raw) : ''
  return ip.length <= 45 && isIP(ip) ? ip : undefined
}

const inRanges = (ip: string, ranges: BlockList): boolean =>
  ranges.check(ip, isIP(ip) === 6 ? 'ipv6' : 'ipv4')

let parsedRanges: { key: string; list: BlockList } | undefined

/**
 * BlockList of the CIDR ranges, built once per list. An entry that is not
 * `<ip>/<prefix>` with a prefix within its family's bounds (0-32 IPv4, 0-128
 * IPv6, as in isBlockedIp) is ignored with a warning: BlockList.addSubnet
 * throws ERR_OUT_OF_RANGE on `/33`, a 500 on every crawler request.
 */
const parseRanges = (ranges: readonly string[]): BlockList => {
  const key = ranges.join(',')
  if (parsedRanges?.key === key) {
    return parsedRanges.list
  }

  const list = new BlockList()
  for (const range of ranges) {
    const [network = '', prefix = ''] = range.trim().split('/')
    const family = isIP(network)
    const length = /^\d{1,3}$/.test(prefix) ? Number(prefix) : -1

    if (family && length >= 0 && length <= (family === 4 ? 32 : 128)) {
      list.addSubnet(network, length, family === 4 ? 'ipv4' : 'ipv6')
    } else {
      console.warn(`Ignored invalid Cloudflare range "${range.slice(0, 64)}"`)
    }
  }
  parsedRanges = { key, list }
  return list
}

/**
 * Client IP read from what a client cannot forge, for the one decision that
 * opens a door (the verified Google crawler, GOU-4563). Same rule as
 * mcp-server's ClientIpResolver (ADR 0022):
 * 1. start from the socket peer;
 * 2. a loopback peer is the reverse proxy, which overwrites X-Real-Ip with its
 *    own peer: that header replaces it;
 * 3. CF-Connecting-IP counts only when that peer lies in Cloudflare's ranges;
 * 4. X-Forwarded-For never counts.
 * With no usable peer (or no ranges) the result stays fail closed: a loopback
 * or unknown address is never a Google crawler.
 *
 * @param cloudflareRanges CIDR ranges of Cloudflare's edge (property)
 */
export const resolveTrustedClientIp = (
  event: H3Event,
  cloudflareRanges: readonly string[]
): string | undefined => {
  const headers = event.node.req.headers
  let peer = literal(getRequestIP(event) ?? undefined)

  if (peer && inRanges(peer, LOOPBACK)) {
    peer = literal(headers['x-real-ip']) ?? peer
  }
  if (!peer) {
    return undefined
  }

  if (inRanges(peer, parseRanges(cloudflareRanges))) {
    return literal(headers['cf-connecting-ip']) ?? peer
  }
  return peer
}
