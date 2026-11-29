import { useAnalytics } from '~/composables/useAnalytics'

export type QuestionEntryPoint = 'hub' | 'category' | 'product'

/**
 * Plausible events of the visitor questions funnel (GOU-2818): submission,
 * grill displayed, grill answered, published page viewed. Properties never
 * hold the tracking token nor the text of the question.
 */
export const useQuestionsAnalytics = () => {
  const { trackEvent } = useAnalytics()

  return {
    trackSubmit: (source: QuestionEntryPoint, verticalId: string) =>
      trackEvent('question-submit', {
        props: { source, vertical: verticalId },
      }),
    trackGrillShown: (questionCount: number) =>
      trackEvent('question-grill-shown', {
        props: { questions: questionCount },
      }),
    trackGrillAnswered: (questionCount: number) =>
      trackEvent('question-grill-answered', {
        props: { questions: questionCount },
      }),
    trackPublishedView: (verticalId: string) =>
      trackEvent('question-published-view', {
        props: { vertical: verticalId },
      }),
  }
}
