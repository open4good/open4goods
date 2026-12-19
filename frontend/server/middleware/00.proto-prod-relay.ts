// PROTOTYPE GOU-4308, reused by GOU-4526, NOT FOR MERGE. Serves the `/api` routes from the public relays of a
// deployed site (PROTO_PROD_RELAY=https://nudger.fr) for the routes backed by front-api, so a local build renders real data
// without the front-api machine token. Read-only: the only unsafe call relayed is the product
// search POST, which needs a CSRF token pair; any other unsafe method is refused.
import { randomUUID } from 'node:crypto'
import {
  getRequestHeader,
  readRawBody,
  setResponseHeader,
  setResponseStatus,
} from 'h3'

const RELAY = process.env.PROTO_PROD_RELAY
// Routes backed by front-api; content routes (blog, guides, blocs, hubs) stay local.
const RELAYED =
  /^\/api\/(products|categories|brands|commercial-events|partners|stats|opendata|assistant-configs|share|team|icon|logo|favicon)(\/|\?|$)/
const UNSAFE_ALLOWED = /^\/api\/products\/(search|cards)(\?|$)/

export default defineEventHandler(async event => {
  const url = event.path ?? '/'
  if (!RELAY || !RELAYED.test(url)) return

  const method = event.method.toUpperCase()
  const safe = method === 'GET' || method === 'HEAD'
  if (!safe && !UNSAFE_ALLOWED.test(url)) {
    setResponseStatus(event, 403)
    return { status: 403, message: 'proto relay: read only' }
  }

  const token = randomUUID()
  const headers: Record<string, string> = {
    accept: getRequestHeader(event, 'accept') || 'application/json',
    'user-agent': 'nudger-proto-gou4526 (lecture seule)',
  }
  let body: string | undefined
  if (!safe) {
    headers['content-type'] =
      getRequestHeader(event, 'content-type') || 'application/json'
    headers.cookie = `csrf_token=${token}`
    headers['x-csrf-token'] = token
    body = (await readRawBody(event)) || undefined
  }

  const response = await fetch(RELAY + url, { method, headers, body })
  setResponseStatus(event, response.status)
  setResponseHeader(
    event,
    'content-type',
    response.headers.get('content-type') || 'application/json'
  )
  return Buffer.from(await response.arrayBuffer())
})
