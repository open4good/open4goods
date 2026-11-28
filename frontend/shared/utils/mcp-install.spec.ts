import { describe, expect, it } from 'vitest'

import {
  DEFAULT_MCP_SERVER_URL,
  MCP_CLIENT_SLUGS,
  buildMcpInstallUrl,
} from './mcp-install'

describe('buildMcpInstallUrl', () => {
  it('adds the client slug to the production endpoint', () => {
    expect(buildMcpInstallUrl(DEFAULT_MCP_SERVER_URL, 'claude')).toBe(
      'https://mcp.nudger.fr/mcp?client=claude'
    )
  })

  it('keeps the configured beta endpoint', () => {
    expect(
      buildMcpInstallUrl('https://beta.mcp.nudger.fr/mcp', 'chatgpt')
    ).toBe('https://beta.mcp.nudger.fr/mcp?client=chatgpt')
  })

  it('replaces an existing client value and keeps other parameters', () => {
    expect(
      buildMcpInstallUrl(
        'https://mcp.nudger.fr/mcp?client=autre&debug=1',
        'cursor'
      )
    ).toBe('https://mcp.nudger.fr/mcp?client=cursor&debug=1')
  })

  it('falls back to the production endpoint on an invalid configuration', () => {
    expect(buildMcpInstallUrl('', 'codex')).toBe(
      'https://mcp.nudger.fr/mcp?client=codex'
    )
    expect(buildMcpInstallUrl('not a url', 'gemini')).toBe(
      'https://mcp.nudger.fr/mcp?client=gemini'
    )
    expect(buildMcpInstallUrl('javascript:alert(1)', 'vscode')).toBe(
      'https://mcp.nudger.fr/mcp?client=vscode'
    )
  })

  it('only knows the slugs accepted by the MCP server', () => {
    expect([...MCP_CLIENT_SLUGS]).toEqual([
      'claude',
      'chatgpt',
      'mistral',
      'gemini',
      'copilot',
      'cursor',
      'vscode',
      'codex',
    ])
  })
})
