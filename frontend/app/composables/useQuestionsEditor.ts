import type {
  PageDtoQuestionEditorSummaryDto,
  QuestionEditorDetailDto,
} from '~~/shared/api-client'

/**
 * Editor workflow for visitor questions (ADR 0023, section 8): list the
 * pages to validate, open one, then approve, reject with a reason or
 * regenerate with a note. Calls go through the Nuxt server routes, which
 * check the editor role before reaching front-api.
 */
export const useQuestionsEditor = () => {
  // Captured at setup: keeps the CSRF-aware client after an `await` (GOU-1226).
  const { $fetch: csrfFetch } = useNuxtApp()

  // Editor details: the list shows the private original question, which the summaries lack.
  const items = ref<QuestionEditorDetailDto[]>([])
  const selected = ref<QuestionEditorDetailDto | null>(null)
  // The first load runs in the browser: the server HTML must not say that the list is empty.
  const loading = ref(true)
  const busy = ref(false)
  const error = ref<string | null>(null)

  const describe = (cause: unknown): string => {
    const data = cause as { statusMessage?: string; message?: string }
    return data?.statusMessage ?? data?.message ?? 'Request failed'
  }

  // 'awaiting_review' (default) or 'failed': the status the list is filtered on.
  const statusFilter = ref<'awaiting_review' | 'failed'>('awaiting_review')

  const loadPending = async (): Promise<void> => {
    loading.value = true
    error.value = null
    try {
      const page = await csrfFetch<PageDtoQuestionEditorSummaryDto>(
        statusFilter.value === 'failed'
          ? '/api/questions/editor?status=failed'
          : '/api/questions/editor'
      )
      const summaries = page.data ?? []
      const details = await Promise.all(
        summaries.map(summary =>
          csrfFetch<QuestionEditorDetailDto>(
            `/api/questions/editor/${encodeURIComponent(summary.id ?? '')}`
          )
        )
      )
      items.value = details
    } catch (cause) {
      error.value = describe(cause)
    } finally {
      loading.value = false
    }
  }

  const open = async (id: string): Promise<void> => {
    loading.value = true
    error.value = null
    try {
      selected.value = await csrfFetch<QuestionEditorDetailDto>(
        `/api/questions/editor/${encodeURIComponent(id)}`
      )
    } catch (cause) {
      error.value = describe(cause)
    } finally {
      loading.value = false
    }
  }

  const act = async (
    id: string,
    action: 'approve' | 'reject' | 'regenerate' | 'retry',
    body?: Record<string, string>
  ): Promise<boolean> => {
    busy.value = true
    error.value = null
    try {
      await csrfFetch(
        `/api/questions/editor/${encodeURIComponent(id)}/${action}`,
        {
          method: 'POST',
          body,
        }
      )
      selected.value = null
      await loadPending()
      return true
    } catch (cause) {
      error.value = describe(cause)
      return false
    } finally {
      busy.value = false
    }
  }

  const approve = (id: string) => act(id, 'approve')
  const reject = (id: string, motif: string) => act(id, 'reject', { motif })
  const regenerate = (id: string, note: string) =>
    act(id, 'regenerate', { note })
  const retry = (id: string) => act(id, 'retry')

  return {
    items,
    selected,
    loading,
    busy,
    error,
    statusFilter,
    loadPending,
    open,
    approve,
    reject,
    regenerate,
    retry,
  }
}
