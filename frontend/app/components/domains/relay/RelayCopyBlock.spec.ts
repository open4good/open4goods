import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'

import RelayCopyBlock from './RelayCopyBlock.vue'

const LINES = ['Ligne 1', 'Ligne 2', 'Ligne 3', 'Ligne 4', 'Ligne 5']

const mountBlock = () =>
  mountSuspended(RelayCopyBlock, {
    props: {
      title: 'Texte à copier',
      lines: LINES,
      buttonLabel: 'Copier',
      copiedLabel: 'Texte copié.',
      failedLabel: 'La copie a échoué.',
    },
  })

const stubClipboard = (writeText?: (text: string) => Promise<void>) =>
  vi.stubGlobal('navigator', {
    ...navigator,
    clipboard: writeText ? { writeText } : undefined,
  })

const flush = () => new Promise(resolve => setTimeout(resolve, 0))

describe('RelayCopyBlock', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('copies the five lines, one per line, and says so', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    stubClipboard(writeText)
    const wrapper = await mountBlock()

    await wrapper.find('[data-testid="relay-copy-button"]').trigger('click')
    await flush()

    expect(writeText).toHaveBeenCalledWith(LINES.join('\n'))
    expect(wrapper.find('[data-testid="relay-copy-status"]').text()).toBe(
      'Texte copié.'
    )
  })

  it('keeps the lines on the page and reports the failure when the copy is refused', async () => {
    stubClipboard(vi.fn().mockRejectedValue(new Error('denied')))
    const wrapper = await mountBlock()

    await wrapper.find('[data-testid="relay-copy-button"]').trigger('click')
    await flush()

    expect(wrapper.find('[data-testid="relay-copy-status"]').text()).toBe(
      'La copie a échoué.'
    )
    expect(wrapper.findAll('li').map(line => line.text())).toEqual(LINES)
  })

  it('reports the failure without the Clipboard API', async () => {
    stubClipboard()
    const wrapper = await mountBlock()

    await wrapper.find('[data-testid="relay-copy-button"]').trigger('click')
    await flush()

    expect(wrapper.find('[data-testid="relay-copy-status"]').text()).toBe(
      'La copie a échoué.'
    )
  })
})
