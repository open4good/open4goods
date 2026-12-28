import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createI18n } from 'vue-i18n'

import frFR from '../../../i18n/locales/fr-FR.json'
import { AI_ASSISTANT_CLIENTS } from '~/utils/ai-assistant-clients'
import { MCP_CLIENT_SLUGS } from '~~/shared/utils/mcp-install'

type MessageTree = { [key: string]: string | MessageTree }

const flatten = (tree: MessageTree, prefix = ''): Record<string, string> =>
  Object.entries(tree).reduce<Record<string, string>>((acc, [key, value]) => {
    const path = prefix ? `${prefix}.${key}` : key
    if (typeof value === 'string') {
      acc[path] = value
    } else {
      Object.assign(acc, flatten(value, path))
    }
    return acc
  }, {})

const messages = flatten(
  (frFR as unknown as { aiAssistantPage: MessageTree }).aiAssistantPage,
  'aiAssistantPage'
)

// Literal interpolations such as {'@'} render their character.
const translate = (key: string, params?: Record<string, unknown>) => {
  const message = (messages[key] ?? key).replace(/\{'(.)'\}/g, '$1')
  return params
    ? Object.entries(params).reduce(
        (text, [name, value]) => text.replace(`{${name}}`, String(value)),
        message
      )
    : message
}

mockNuxtImport('useI18n', () => () => ({
  t: translate,
  locale: { value: 'fr-FR' },
}))
mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.test/'))
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => vi.fn())

const PageHeaderStub = defineComponent({
  name: 'PageHeader',
  props: { title: { type: String, default: '' } },
  setup(props) {
    return () => h('header', { class: 'page-header-stub' }, props.title)
  },
})

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: { to: { type: String, default: '' } },
  setup(props, { slots }) {
    return () => h('a', { href: props.to }, slots.default?.())
  },
})

const mountPage = async () => {
  const component = (await import('./index.vue')).default
  return mountSuspended(component, {
    global: {
      stubs: {
        PageHeader: PageHeaderStub,
        NuxtLink: NuxtLinkStub,
      },
    },
  })
}

const EXPECTED_CLIENT_SLUGS: Record<string, string> = {
  claude: 'claude',
  chatgpt: 'chatgpt',
  mistral: 'mistral',
  claudeCode: 'claude',
  cursor: 'cursor',
  vscode: 'vscode',
  codex: 'codex',
  geminiCli: 'gemini',
}

describe('/assistant-ia page (ADR 0022)', () => {
  it('gives every client its own install URL with its client slug', async () => {
    const wrapper = await mountPage()

    expect(AI_ASSISTANT_CLIENTS.map(client => client.id).sort()).toEqual(
      Object.keys(EXPECTED_CLIENT_SLUGS).sort()
    )

    for (const [id, slug] of Object.entries(EXPECTED_CLIENT_SLUGS)) {
      const card = wrapper.find(`[data-testid="ai-install-card-${id}"]`)
      expect(card.exists()).toBe(true)
      expect(card.find('[data-testid="ai-copy-field-value"]').text()).toBe(
        `https://mcp.nudger.fr/mcp?client=${slug}`
      )
      expect(card.text()).toContain(
        messages[`aiAssistantPage.install.clients.${id}.name`]
      )
    }
  })

  it('only uses client slugs known by the MCP server', async () => {
    const wrapper = await mountPage()
    const slugs = [...wrapper.html().matchAll(/[?&]client=([a-z]+)/g)].map(
      match => match[1]
    )

    expect(slugs.length).toBeGreaterThanOrEqual(8)
    for (const slug of slugs) {
      expect(MCP_CLIENT_SLUGS).toContain(slug)
    }
  })

  it('puts the client URL inside every command or config snippet', async () => {
    const wrapper = await mountPage()

    for (const client of AI_ASSISTANT_CLIENTS) {
      const fields = wrapper
        .find(`[data-testid="ai-install-card-${client.id}"]`)
        .findAll('[data-testid="ai-copy-field-value"]')
      expect(fields).toHaveLength(1 + (client.snippets?.length ?? 0))
      for (const field of fields) {
        expect(field.text()).toContain(
          `https://mcp.nudger.fr/mcp?client=${client.slug}`
        )
      }
    }
  })

  it('quotes the URL in shell commands', () => {
    for (const client of AI_ASSISTANT_CLIENTS) {
      for (const snippet of client.snippets ?? []) {
        if (snippet.label === 'command') {
          expect(snippet.build('https://x.test/mcp?client=a')).toContain(
            '"https://x.test/mcp?client=a"'
          )
        }
      }
    }
  })

  it('builds the Cursor and VS Code install links around the client URL', async () => {
    const wrapper = await mountPage()
    const cursorLink = wrapper
      .find('[data-testid="ai-install-card-cursor"]')
      .find('[data-testid="ai-install-deeplink"]')
      .attributes('href')
    const vscodeLink = wrapper
      .find('[data-testid="ai-install-card-vscode"]')
      .find('[data-testid="ai-install-deeplink"]')
      .attributes('href')

    const cursorUrl = new URL(String(cursorLink))
    expect(cursorUrl.protocol).toBe('cursor:')
    expect(cursorUrl.searchParams.get('name')).toBe('nudger')
    expect(
      JSON.parse(atob(String(cursorUrl.searchParams.get('config'))))
    ).toEqual({ url: 'https://mcp.nudger.fr/mcp?client=cursor' })

    const redirect = new URL(String(vscodeLink))
    expect(redirect.origin + redirect.pathname).toBe(
      'https://vscode.dev/redirect'
    )
    const vscodeUrl = String(redirect.searchParams.get('url'))
    expect(vscodeUrl.startsWith('vscode:mcp/install?')).toBe(true)
    expect(
      JSON.parse(
        decodeURIComponent(vscodeUrl.slice('vscode:mcp/install?'.length))
      )
    ).toEqual({
      name: 'nudger',
      type: 'http',
      url: 'https://mcp.nudger.fr/mcp?client=vscode',
    })
  })

  it('links the Claude card, and no other, to its directory listing before the custom connector steps', async () => {
    const wrapper = await mountPage()
    const card = wrapper.find('[data-testid="ai-install-card-claude"]')
    const link = card.find('a[data-testid="ai-install-directory"]')

    expect(link.text()).toBe("Ajouter depuis l'annuaire Claude")
    expect(link.attributes()).toMatchObject({
      href: 'https://claude.ai/directory/nudger',
      target: '_blank',
      rel: 'noopener',
    })
    expect(
      wrapper.findAll('[data-testid="ai-install-directory"]')
    ).toHaveLength(1)

    // The free plan limit applies to custom connectors only: the note follows
    // the title of the second method.
    const positions = ['directory', 'customMethod', 'plan', 'steps.s1'].map(
      key =>
        card
          .text()
          .indexOf(
            String(messages[`aiAssistantPage.install.clients.claude.${key}`])
          )
    )
    expect(positions).not.toContain(-1)
    expect(positions).toEqual([...positions].sort((a, b) => a - b))
  })

  it('offers the bare endpoint for assistants not listed', async () => {
    const wrapper = await mountPage()
    const other = wrapper.find('[data-testid="ai-assistant-other-client"]')

    expect(other.find('[data-testid="ai-copy-field-value"]').text()).toBe(
      'https://mcp.nudger.fr/mcp'
    )
  })

  it('labels the conversation as a fictitious example with the affiliate mention', async () => {
    const wrapper = await mountPage()
    const example = wrapper.find('[data-testid="ai-example-chat"]')

    expect(example.text()).toContain(messages['aiAssistantPage.example.badge'])
    expect(example.text()).toContain(
      messages['aiAssistantPage.example.caption']
    )
    expect(
      example.find('[data-testid="ai-example-chat-disclosure"]').text()
    ).toBe(messages['aiAssistantPage.example.answer.disclosure'])
  })

  it('lists the seven tools', async () => {
    const wrapper = await mountPage()
    const tools = wrapper.find('[data-testid="ai-assistant-tools"]')

    for (const key of [
      'listCategories',
      'searchProducts',
      'getProduct',
      'compareProducts',
      'findUsedAlternatives',
      'priceAdvice',
      'explainImpactScore',
    ]) {
      expect(tools.text()).toContain(
        messages[`aiAssistantPage.tools.items.${key}.title`]
      )
    }
  })

  it('discloses affiliation, unrated products and privacy with links to the ranking and Impact Score pages', async () => {
    const wrapper = await mountPage()
    const transparency = wrapper.find(
      '[data-testid="ai-assistant-transparency"]'
    )

    for (const key of [
      'affiliation.p1',
      'affiliation.p2',
      'notRated.p1',
      'privacy.p1',
      'privacy.p2',
    ]) {
      expect(transparency.text()).toContain(
        messages[`aiAssistantPage.transparency.items.${key}`]
      )
    }

    const hrefs = transparency.findAll('a').map(link => link.attributes('href'))
    expect(hrefs).toContain('/classement-et-referencement')
    expect(hrefs).toContain('/impact-score')
  })

  it('resolves every text', async () => {
    const wrapper = await mountPage()

    expect(wrapper.text()).not.toContain('aiAssistantPage.')
  })

  it('compiles every message with vue-i18n', () => {
    const { t } = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: { 'fr-FR': frFR },
      missingWarn: false,
      fallbackWarn: false,
    }).global

    for (const key of Object.keys(messages)) {
      const rendered = String(t(key, { label: 'X' }))
      expect(rendered).not.toBe(key)
      expect(rendered).not.toMatch(/\{'|'\}/)
    }
    expect(
      String(t('aiAssistantPage.install.clients.chatgpt.steps.s4'))
    ).toContain('tapez @ et')
  })

  it('keeps the page text free of generic environmental claims (GOU-1983)', () => {
    const text = Object.values(messages).join(' ')

    expect(text).not.toMatch(
      /[ée]cologique|responsable|plan[èe]te|eco-friendly|green/i
    )
  })
})
