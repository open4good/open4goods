import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'

import { useQuestionsEditor } from './useQuestionsEditor'

const csrfFetch = vi.hoisted(() => vi.fn())

mockNuxtImport('useNuxtApp', () => () => ({ $fetch: csrfFetch }))

describe('useQuestionsEditor', () => {
  beforeEach(() => {
    csrfFetch.mockReset()
    // Every action reloads the (now empty) pending list afterwards.
    csrfFetch.mockImplementation(async (url: string) =>
      url.startsWith('/api/questions/editor') && !url.includes('/q')
        ? { data: [] }
        : {}
    )
  })

  it('approves a question with a POST and reloads the list', async () => {
    const editor = useQuestionsEditor()
    expect(await editor.approve('q1')).toBe(true)
    expect(csrfFetch).toHaveBeenCalledWith('/api/questions/editor/q1/approve', {
      method: 'POST',
      body: undefined,
    })
    expect(csrfFetch).toHaveBeenCalledWith('/api/questions/editor')
  })

  it('rejects a question with the reason sent as motif', async () => {
    const editor = useQuestionsEditor()
    expect(await editor.reject('q1', 'hors sujet')).toBe(true)
    expect(csrfFetch).toHaveBeenCalledWith('/api/questions/editor/q1/reject', {
      method: 'POST',
      body: { motif: 'hors sujet' },
    })
  })

  it('regenerates a question with the editor note', async () => {
    const editor = useQuestionsEditor()
    expect(await editor.regenerate('q1', 'plus de détails')).toBe(true)
    expect(csrfFetch).toHaveBeenCalledWith(
      '/api/questions/editor/q1/regenerate',
      { method: 'POST', body: { note: 'plus de détails' } }
    )
  })

  it('lists the failed requests and puts one back in the queue', async () => {
    const editor = useQuestionsEditor()
    editor.statusFilter.value = 'failed'
    await editor.loadPending()
    expect(csrfFetch).toHaveBeenCalledWith(
      '/api/questions/editor?status=failed'
    )
    expect(await editor.retry('q1')).toBe(true)
    expect(csrfFetch).toHaveBeenCalledWith('/api/questions/editor/q1/retry', {
      method: 'POST',
      body: undefined,
    })
  })

  it('keeps the selection and reports the error when an action fails', async () => {
    csrfFetch.mockRejectedValueOnce({ statusMessage: 'Conflict' })
    const editor = useQuestionsEditor()
    expect(await editor.approve('q1')).toBe(false)
    expect(editor.error.value).toBe('Conflict')
  })
})
