import { useAnalytics } from '~/composables/useAnalytics'

export type AssistantPlacement = 'home' | 'menu' | 'category' | 'article'

type AssistantEventContext = {
  /** Step on screen: `category`, `group-<id>`, `scores`, `condition`... */
  step: string
  /** Vertical id, once a category is chosen. */
  vertical?: string | null
}

/**
 * Use of the shopping assistant (GOU-5268), for one display of the wizard. Kept out of `useAnalytics`, which the entry
 * chunk loads. Call it only from an action of the visitor: a section on screen or a dialog that opens is not a use.
 */
export const useAssistantTracking = (placement: () => AssistantPlacement) => {
  const { trackEvent } = useAnalytics()
  let hasStarted = false
  const completedSteps = new Set<string>()

  const send = (
    eventName: string,
    { step, vertical }: AssistantEventContext
  ) => {
    trackEvent(eventName, {
      props: {
        placement: placement(),
        step,
        ...(vertical ? { vertical } : {}),
      },
    })
  }

  /** `assistant-start`: first interaction, once. */
  const trackAssistantStart = (context: AssistantEventContext) => {
    if (hasStarted) {
      return
    }
    hasStarted = true
    send('assistant-start', context)
  }

  /** `assistant-step`: step completed, once per category even when the visitor comes back to it. */
  const trackAssistantStep = (context: AssistantEventContext) => {
    trackAssistantStart(context)
    const key = `${context.vertical ?? ''}:${context.step}`
    if (completedSteps.has(key)) {
      return
    }
    completedSteps.add(key)
    send('assistant-step', context)
  }

  /** `assistant-result-click`: click towards the page of a recommended product. */
  const trackAssistantResultClick = (context: AssistantEventContext) => {
    trackAssistantStart(context)
    send('assistant-result-click', context)
  }

  return { trackAssistantStart, trackAssistantStep, trackAssistantResultClick }
}
