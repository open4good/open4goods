import {
  MCP_SERVER_NAME,
  type McpClientSlug,
} from '~~/shared/utils/mcp-install'

/**
 * AI clients presented on the "Assistant IA" page (ADR 0022).
 *
 * Steps live in i18n under `aiAssistantPage.install.clients.<id>`; commands and
 * config files are built here because vue-i18n would read their braces as
 * interpolation. Each entry links the vendor page the steps were checked
 * against on 2026-11-28: re-check them when a vendor changes its menus.
 */
export type AiAssistantClientGroup = 'chat' | 'developer'

export type AiAssistantClientId =
  | 'claude'
  | 'chatgpt'
  | 'mistral'
  | 'claudeCode'
  | 'cursor'
  | 'vscode'
  | 'codex'
  | 'geminiCli'

export interface AiAssistantClientSnippet {
  /** Key of the label under `aiAssistantPage.install.snippetLabels` */
  label: 'command' | 'config'
  /** Builds the snippet around the install URL of the client */
  build: (installUrl: string) => string
}

export interface AiAssistantClient {
  id: AiAssistantClientId
  /** Value of the `client` query parameter of the install URL */
  slug: McpClientSlug
  group: AiAssistantClientGroup
  /** Ordered step keys under `aiAssistantPage.install.clients.<id>.steps` */
  stepKeys: readonly string[]
  /** Shows `aiAssistantPage.install.clients.<id>.plan` */
  hasPlanNote: boolean
  /** Official documentation of the procedure */
  docsUrl: string
  /**
   * Nudger listing in the vendor directory, shown first; the plan note and the
   * steps then follow as the second method. Labelled by `directory` and
   * `customMethod` under `aiAssistantPage.install.clients.<id>`.
   */
  directoryUrl?: string
  snippets?: readonly AiAssistantClientSnippet[]
  /** One-click install link, labelled by `aiAssistantPage.install.clients.<id>.deeplink` */
  deeplink?: (installUrl: string) => string
}

const json = (value: unknown): string => JSON.stringify(value, null, 2)

/** Base64 of an ASCII string, on the server (Node) and in the browser. */
const base64 = (value: string): string =>
  typeof btoa === 'function'
    ? btoa(value)
    : Buffer.from(value, 'utf-8').toString('base64')

export const AI_ASSISTANT_CLIENTS: readonly AiAssistantClient[] = [
  {
    id: 'claude',
    slug: 'claude',
    group: 'chat',
    stepKeys: ['s1', 's2', 's3', 's4', 's5'],
    hasPlanNote: true,
    docsUrl:
      'https://support.claude.com/fr/articles/11175166-commencer-avec-les-connecteurs-personnalises-utilisant-mcp-distant',
    // Answers 403 to automated clients (Cloudflare): not a dead link.
    directoryUrl: 'https://claude.ai/directory/nudger',
  },
  {
    id: 'chatgpt',
    slug: 'chatgpt',
    group: 'chat',
    stepKeys: ['s1', 's2', 's3', 's4'],
    hasPlanNote: true,
    docsUrl:
      'https://help.openai.com/fr-fr/articles/12584461-connecting-custom-mcp-servers-in-chatgpt',
  },
  {
    id: 'mistral',
    slug: 'mistral',
    group: 'chat',
    stepKeys: ['s1', 's2', 's3', 's4'],
    hasPlanNote: true,
    docsUrl: 'https://docs.mistral.ai/vibe/work/web/connectors/mcp-connectors',
  },
  {
    id: 'claudeCode',
    slug: 'claude',
    group: 'developer',
    stepKeys: ['s1', 's2'],
    hasPlanNote: false,
    docsUrl: 'https://code.claude.com/docs/fr/mcp',
    snippets: [
      {
        label: 'command',
        build: url =>
          `claude mcp add --transport http --scope user ${MCP_SERVER_NAME} "${url}"`,
      },
    ],
  },
  {
    id: 'cursor',
    slug: 'cursor',
    group: 'developer',
    stepKeys: ['s1', 's2'],
    hasPlanNote: false,
    docsUrl: 'https://cursor.com/docs/mcp',
    snippets: [
      {
        label: 'config',
        build: url => json({ mcpServers: { [MCP_SERVER_NAME]: { url } } }),
      },
    ],
    // https://cursor.com/docs/mcp/install-links: config is the base64 of the
    // server object, without the mcpServers wrapper.
    deeplink: url =>
      `cursor://anysphere.cursor-deeplink/mcp/install?name=${MCP_SERVER_NAME}&config=${base64(JSON.stringify({ url }))}`,
  },
  {
    id: 'vscode',
    slug: 'vscode',
    group: 'developer',
    stepKeys: ['s1', 's2', 's3', 's4'],
    hasPlanNote: true,
    docsUrl:
      'https://code.visualstudio.com/docs/agent-customization/mcp-servers',
    // https://code.visualstudio.com/api/extension-guides/ai/mcp: the
    // vscode:mcp/install link opens the server details in VS Code, which asks
    // before installing; web pages wrap it in the vscode.dev redirect.
    deeplink: url =>
      `https://vscode.dev/redirect?url=${encodeURIComponent(
        `vscode:mcp/install?${encodeURIComponent(
          JSON.stringify({ name: MCP_SERVER_NAME, type: 'http', url })
        )}`
      )}`,
  },
  {
    id: 'codex',
    slug: 'codex',
    group: 'developer',
    stepKeys: ['s1', 's2'],
    hasPlanNote: false,
    docsUrl: 'https://learn.chatgpt.com/docs/extend/mcp',
    snippets: [
      {
        label: 'command',
        build: url => `codex mcp add ${MCP_SERVER_NAME} --url "${url}"`,
      },
      {
        label: 'config',
        build: url => `[mcp_servers.${MCP_SERVER_NAME}]\nurl = "${url}"`,
      },
    ],
  },
  {
    id: 'geminiCli',
    slug: 'gemini',
    group: 'developer',
    stepKeys: ['s1'],
    hasPlanNote: true,
    docsUrl: 'https://geminicli.com/docs/tools/mcp-server/',
    snippets: [
      {
        label: 'command',
        build: url =>
          `gemini mcp add --transport http -s user ${MCP_SERVER_NAME} "${url}"`,
      },
      {
        label: 'config',
        build: url =>
          json({ mcpServers: { [MCP_SERVER_NAME]: { httpUrl: url } } }),
      },
    ],
  },
]
