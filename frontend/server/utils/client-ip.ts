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
