import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

import AiAssistantCopyField from './AiAssistantCopyField.vue'

const clipboard = vi.hoisted(() => ({
  copy: vi.fn(),
}))

vi.mock('@vueuse/core', async importOriginal => ({
  ...(await importOriginal<typeof import('@vueuse/core')>()),
  useClipboard: () => ({ copy: clipboard.copy, copied: ref(false) }),
}))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string, params?: Record<string, unknown>) =>
    params ? `${key}:${JSON.stringify(params)}` : key,
}))

describe('AiAssistantCopyField', () => {
  it('renders the value as text and copies it unchanged', async () => {
    const value =
      'claude mcp add --transport http nudger "https://mcp.nudger.fr/mcp?client=claude"'
    const wrapper = await mountSuspended(AiAssistantCopyField, {
      props: { value, label: 'Commande' },
    })

    expect(wrapper.find('[data-testid="ai-copy-field-value"]').text()).toBe(
      value
    )

    const button = wrapper.find('button')
    expect(button.attributes('aria-label')).toContain('Commande')
    await button.trigger('click')

    expect(clipboard.copy).toHaveBeenCalledWith(value)
  })
})
