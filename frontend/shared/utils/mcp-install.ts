/**
 * Install URLs of the public Nudger MCP server (ADR 0022).
 *
 * Each AI client gets its own URL carrying `?client=<slug>`: the stateless
 * transport has no client identity, so the slug is what attributes merchant
 * clicks to the assistant. The server accepts the slugs below, plus directory
 * slugs (`mcp.known-clients` in `mcp-server/src/main/resources/application.yml`),
 * and records any other value as `autre`.
 */
export const MCP_CLIENT_SLUGS = [
  'claude',
  'chatgpt',
  'mistral',
  'gemini',
  'copilot',
  'cursor',
  'vscode',
  'codex',
] as const

export type McpClientSlug = (typeof MCP_CLIENT_SLUGS)[number]

/** Production endpoint, overridden by `NUXT_PUBLIC_MCP_SERVER_URL`. */
export const DEFAULT_MCP_SERVER_URL = 'https://mcp.nudger.fr/mcp'

/** Name under which the server is registered in clients that ask for one. */
export const MCP_SERVER_NAME = 'nudger'

const parseBaseUrl = (baseUrl: string | undefined | null): URL => {
  const candidate = baseUrl?.trim()

  if (candidate) {
    try {
      const url = new URL(candidate)

      if (url.protocol === 'https:' || url.protocol === 'http:') {
        return url
      }
    } catch {
      // Invalid configuration: fall back to the production endpoint.
    }
  }

  return new URL(DEFAULT_MCP_SERVER_URL)
}

/**
 * Builds the install URL of one client.
 *
 * @param baseUrl MCP endpoint from the runtime config, may already carry a query
 * @param client  client slug known by the server
 * @returns the endpoint with `client=<slug>` set
 */
export const buildMcpInstallUrl = (
  baseUrl: string | undefined | null,
  client: McpClientSlug
): string => {
  const url = parseBaseUrl(baseUrl)
  url.searchParams.set('client', client)

  return url.toString()
}
