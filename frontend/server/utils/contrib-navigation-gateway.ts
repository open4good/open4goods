import { send, setResponseHeader, setResponseStatus } from 'h3'
import type { H3Event } from 'h3'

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

const PRODUCT_FALLBACK_LINK = '<a href="/">nudger.fr</a>'

/**
 * Constant page: nothing from the request (token, query, merchant URL) is
 * echoed. The script reads `location` itself.
 */
const CONTRIB_GATEWAY_HTML = `<!doctype html>
<html lang="fr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>Ouverture de l'offre - Nudger</title>
<style>body{font:16px/1.5 system-ui,sans-serif;max-width:36rem;margin:3rem auto;padding:0 1rem;color:#101828}</style>
<noscript><style>#contrib-gateway-waiting{display:none}</style></noscript>
</head>
<body>
<p id="contrib-gateway-waiting">Ouverture de l'offre du marchand… Si rien ne se passe, retrouvez le produit sur ${PRODUCT_FALLBACK_LINK}.</p>
<div id="contrib-gateway-fallback" hidden>
<p>Votre navigateur bloque les cookies de nudger.fr : l'offre ne peut pas s'ouvrir. Ce cookie technique, sans donnée personnelle, protège nos liens marchands contre la fraude.</p>
<p>Autorisez-les puis rechargez cette page, ou retrouvez le produit sur ${PRODUCT_FALLBACK_LINK}.</p>
</div>
<noscript><p>Pour ouvrir cette offre, activez JavaScript et les cookies pour nudger.fr puis rechargez cette page, ou retrouvez le produit sur ${PRODUCT_FALLBACK_LINK}.</p></noscript>
<script src="${CONTRIB_GATEWAY_SCRIPT_PATH}"></script>
</body>
</html>
`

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

  return send(event, CONTRIB_GATEWAY_HTML, 'text/html; charset=utf-8')
}
