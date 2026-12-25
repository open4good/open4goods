/**
 * Article of a published visitor question (ADR 0023). The article is JSON produced by an agent and
 * validated by the api; the page renders it as text only, never as HTML. This reader is tolerant:
 * a malformed entry is dropped instead of breaking the page, and nothing it returns is HTML.
 */

import { resolveLocalizedRoutePath } from './localized-routes'

export interface QuestionArticleSection {
  heading: string
  paragraphs: string[]
}

export interface QuestionArticleFigure {
  label: string
  value: string
  /** ISO date the figure was read on. */
  date: string | null
}

export interface QuestionArticleLink {
  label: string
  /** Site path of a category or subcategory, always starting with a single `/`. */
  path: string
}

export interface QuestionArticleSource {
  title: string
  url: string
}

export interface QuestionArticle {
  title: string
  situation: string | null
  leadAnswer: string
  sections: QuestionArticleSection[]
  figures: QuestionArticleFigure[]
  /** Recommended products, in the order of the article. Widgets are built from these GTINs only. */
  gtins: string[]
  links: QuestionArticleLink[]
  sources: QuestionArticleSource[]
}

/** Question path used as `from=` of the affiliate links of a question page (not the `/{vertical}/` URL). */
export const QUESTION_CONTENT_PATH_PREFIX = '/questions/'

export const buildQuestionContentPath = (slug: string): string =>
  `${QUESTION_CONTENT_PATH_PREFIX}${slug}`

/** Public path of a question page, in the edition of `locale`. */
export const buildQuestionPagePath = (
  locale: string,
  vertical: string,
  slug: string
): string =>
  resolveLocalizedRoutePath('question-page', locale, {
    categorySlug: vertical,
    slug,
  })

/** Public path of a vertical hub, or of the global hub without a vertical, in the edition of `locale`. */
export const buildQuestionHubPath = (
  locale: string,
  vertical?: string | null
): string =>
  vertical
    ? resolveLocalizedRoutePath('questions-vertical-hub', locale, {
        categorySlug: vertical,
      })
    : resolveLocalizedRoutePath('questions-hub', locale)

const GTIN_PATTERN = /^\d{8,14}$/

const asText = (value: unknown): string | null => {
  if (typeof value === 'string') {
    const trimmed = value.trim()
    return trimmed.length > 0 ? trimmed : null
  }
  if (typeof value === 'number' && Number.isFinite(value)) {
    return String(value)
  }
  return null
}

const asArray = (value: unknown): unknown[] =>
  Array.isArray(value) ? value : []

const asRecord = (value: unknown): Record<string, unknown> | null =>
  value && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null

/** Only absolute http(s) URLs: `javascript:` and `data:` links are dropped. */
export const sanitizeSourceUrl = (value: unknown): string | null => {
  const text = asText(value)
  if (!text) {
    return null
  }
  try {
    const url = new URL(text)
    return url.protocol === 'https:' || url.protocol === 'http:'
      ? url.toString()
      : null
  } catch {
    return null
  }
}

/** Internal site path only: a single leading `/`, no scheme, no whitespace. */
export const sanitizeInternalPath = (value: unknown): string | null => {
  const text = asText(value)
  return text && /^\/(?!\/)[^\s]*$/.test(text) ? text : null
}

const readSection = (value: unknown): QuestionArticleSection | null => {
  const record = asRecord(value)
  if (!record) {
    return null
  }
  const heading = asText(record.heading ?? record.title)
  const paragraphs = [
    ...asArray(record.paragraphs).map(asText),
    asText(record.body ?? record.text),
  ].filter((paragraph): paragraph is string => paragraph !== null)
  return heading && paragraphs.length > 0 ? { heading, paragraphs } : null
}

const readFigure = (value: unknown): QuestionArticleFigure | null => {
  const record = asRecord(value)
  if (!record) {
    return null
  }
  const label = asText(record.label ?? record.name)
  const raw = asText(record.value)
  const unit = asText(record.unit)
  return label && raw
    ? {
        label,
        value: unit ? `${raw} ${unit}` : raw,
        date: asText(record.date ?? record.asOf),
      }
    : null
}

const readGtin = (value: unknown): string | null => {
  const text = asText(asRecord(value)?.gtin ?? value)
  return text && GTIN_PATTERN.test(text) ? text : null
}

const readLink = (value: unknown): QuestionArticleLink | null => {
  const record = asRecord(value)
  const path = sanitizeInternalPath(record?.path ?? record?.url)
  const label = asText(record?.label ?? record?.title ?? record?.name)
  return path && label ? { label, path } : null
}

const readSource = (value: unknown): QuestionArticleSource | null => {
  const record = asRecord(value)
  const url = sanitizeSourceUrl(record?.url)
  return url
    ? { title: asText(record?.title ?? record?.name) ?? url, url }
    : null
}

const compact = <T>(items: (T | null)[]): T[] =>
  items.filter((item): item is T => item !== null)

/**
 * Reads the article JSON of a published page. Returns `null` when it has no usable lead answer,
 * so the page answers 404 instead of showing an empty article.
 */
export const parseQuestionArticle = (raw: unknown): QuestionArticle | null => {
  const record = asRecord(raw)
  if (!record) {
    return null
  }
  const leadAnswer = asText(record.leadAnswer ?? record.lead ?? record.answer)
  if (!leadAnswer) {
    return null
  }
  const gtins = [
    ...new Set(
      compact(
        asArray(record.gtins ?? record.recommendedGtins ?? record.products).map(
          readGtin
        )
      )
    ),
  ]
  return {
    title: asText(record.title) ?? '',
    situation: asText(record.situation),
    leadAnswer,
    sections: compact(asArray(record.sections).map(readSection)),
    figures: compact(asArray(record.figures).map(readFigure)),
    gtins,
    links: compact(asArray(record.links ?? record.categoryLinks).map(readLink)),
    sources: compact(asArray(record.sources).map(readSource)),
  }
}

export interface QuestionJsonLdInput {
  url: string
  headline: string
  description: string
  /** Validation instant, epoch milliseconds. */
  publishedAt: number
  origin: string
  locale: string
}

/** schema.org `Article`, with Nudger as author and publisher. */
export const buildQuestionArticleJsonLd = (input: QuestionJsonLdInput) => {
  const published = new Date(input.publishedAt)
  const iso = Number.isNaN(published.getTime())
    ? undefined
    : published.toISOString()
  const organization = {
    '@type': 'Organization',
    name: 'Nudger',
    url: input.origin,
  }
  return {
    '@context': 'https://schema.org',
    '@type': 'Article',
    mainEntityOfPage: { '@type': 'WebPage', '@id': input.url },
    url: input.url,
    headline: input.headline.slice(0, 110),
    description: input.description,
    inLanguage: input.locale,
    ...(iso ? { datePublished: iso, dateModified: iso } : {}),
    author: organization,
    publisher: organization,
  }
}
