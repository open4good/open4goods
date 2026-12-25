import type { QuestionSummaryDto } from '~~/shared/api-client'
import { DEFAULT_EDITION } from '~~/shared/utils/editions'
import {
  buildQuestionHubPath,
  buildQuestionPagePath,
} from '~~/shared/utils/question-article'

export interface QuestionSitemapUrl {
  loc: string
  lastmod?: string
}

/**
 * Sitemap entries of the published Question pages (ADR 0023): the global hub, one hub per vertical that
 * has a page, and every page with its validation date.
 */
export const questionsToSitemapUrls = (
  items: QuestionSummaryDto[]
): QuestionSitemapUrl[] => {
  const urls: QuestionSitemapUrl[] = [
    { loc: buildQuestionHubPath(DEFAULT_EDITION) },
  ]
  const verticals = new Set<string>()

  for (const item of items) {
    if (!item.verticalId || !item.slug) {
      continue
    }
    verticals.add(item.verticalId)
    const published = new Date(item.publishedAt ?? 0)
    urls.push({
      loc: buildQuestionPagePath(DEFAULT_EDITION, item.verticalId, item.slug),
      ...(Number.isNaN(published.getTime()) || !item.publishedAt
        ? {}
        : { lastmod: published.toISOString() }),
    })
  }

  for (const vertical of verticals) {
    urls.push({ loc: buildQuestionHubPath(DEFAULT_EDITION, vertical) })
  }
  return urls
}
