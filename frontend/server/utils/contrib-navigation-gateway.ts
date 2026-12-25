import { send, setResponseHeader, setResponseStatus } from 'h3'
import type { H3Event } from 'h3'

import { resolveEdition, type Edition } from '~~/shared/utils/editions'

/**
 * Static script of the gateway page (`app/public/contrib-gateway.js`): writes
 * the navigation-signal cookie and reloads the same URL once. The page has no
 * inline script, so it works under a `script-src 'self'` policy.
 */
export const CONTRIB_GATEWAY_SCRIPT_PATH = '/contrib-gateway.js'

const CONTRIB_GATEWAY_CSP = [
  "default-src 'none'",
  "script-src 'self'",
  "style-src 'unsafe-inline'",
  "img-src 'self'",
  "base-uri 'none'",
  "form-action 'none'",
  "frame-ancestors 'none'",
].join('; ')

interface GatewayTexts {
  title: string
  waiting: string
  blocked: string
  allow: string
  noscript: string
}

/** The French texts name the site, whose domain depends on the edition. */
const buildFrenchTexts = (site: string): GatewayTexts => ({
  title: "Ouverture de l'offre - Nudger",
  waiting: `Ouverture de l'offre du marchand… Si rien ne se passe, retrouvez le produit sur <a href="/">${site}</a>.`,
  blocked: `Votre navigateur bloque les cookies de ${site} : l'offre ne peut pas s'ouvrir. Ce cookie technique, sans donnée personnelle, protège nos liens marchands contre la fraude.`,
  allow: `Autorisez-les puis rechargez cette page, ou retrouvez le produit sur <a href="/">${site}</a>.`,
  noscript: `Pour ouvrir cette offre, activez JavaScript et les cookies pour ${site} puis rechargez cette page, ou retrouvez le produit sur <a href="/">${site}</a>.`,
})

const GATEWAY_TEXTS: Record<Edition, GatewayTexts> = {
  'fr-FR': buildFrenchTexts('nudger.fr'),
  'fr-BE': buildFrenchTexts('nudger.be'),
  'de-AT': {
    title: 'Angebot wird geöffnet - Nudger',
    waiting:
      'Das Angebot des Händlers wird geöffnet. Falls nichts geschieht, finden Sie das Produkt auf <a href="/">Nudger</a>.',
    blocked:
      'Ihr Browser blockiert die Cookies von Nudger: Das Angebot kann nicht geöffnet werden. Dieses technische Cookie enthält keine personenbezogenen Daten und schützt unsere Händlerlinks vor Betrug.',
    allow:
      'Erlauben Sie die Cookies und laden Sie diese Seite neu, oder suchen Sie das Produkt auf <a href="/">Nudger</a>.',
    noscript:
      'Aktivieren Sie JavaScript und die Cookies von Nudger und laden Sie diese Seite neu, um das Angebot zu öffnen, oder suchen Sie das Produkt auf <a href="/">Nudger</a>.',
  },
}

/**
 * Constant page per edition: nothing from the request (token, query, merchant URL) is
 * echoed. The script reads `location` itself.
 */
const buildGatewayHtml = (edition: Edition): string => {
  const texts = GATEWAY_TEXTS[edition]

  return `<!doctype html>
<html lang="${edition}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>${texts.title}</title>
<style>body{font:16px/1.5 system-ui,sans-serif;max-width:36rem;margin:3rem auto;padding:0 1rem;color:#101828}</style>
<noscript><style>#contrib-gateway-waiting{display:none}</style></noscript>
</head>
<body>
<p id="contrib-gateway-waiting">${texts.waiting}</p>
<div id="contrib-gateway-fallback" hidden>
<p>${texts.blocked}</p>
<p>${texts.allow}</p>
</div>
<noscript><p>${texts.noscript}</p></noscript>
<script src="${CONTRIB_GATEWAY_SCRIPT_PATH}"></script>
</body>
</html>
`
}

/**
 * Gateway of an MCP link (`from=/mcp/<client>`, ADR 0022) opened without the
 * navigation cookie: a 200 HTML page, never cached nor indexed, instead of
 * the 403. The click is only recorded on the reload that carries the cookie.
 */
export const sendContribNavigationGateway = (event: H3Event): Promise<void> => {
  setResponseStatus(event, 200)
  setResponseHeader(event, 'Content-Type', 'text/html; charset=utf-8')
  setResponseHeader(event, 'Cache-Control', 'no-store')
  setResponseHeader(event, 'X-Robots-Tag', 'noindex, nofollow')
  setResponseHeader(event, 'Referrer-Policy', 'no-referrer')
  setResponseHeader(event, 'Content-Security-Policy', CONTRIB_GATEWAY_CSP)

  const { headers } = event.node.req
  const { edition } = resolveEdition(
    headers['x-forwarded-host'] ?? headers.host
  )

  return send(event, buildGatewayHtml(edition), 'text/html; charset=utf-8')
}
