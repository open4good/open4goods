import { isPathInEdition } from './edition-indexing'
import type { Edition } from './editions'

/** `[text](/path)` or `[text](/path "title")`, but not an image. */
const INTERNAL_MARKDOWN_LINK =
  /(?<!!)\[([^\]]*)\]\((\/[^\s)]*)(?:\s+"[^"]*")?\)/gu

/**
 * Editorial Markdown for an edition: an internal link to a page that the edition does not have becomes plain text
 * (GOU-5368). The other links are unchanged.
 */
export const unlinkPagesOutsideEdition = (
  markdown: string,
  edition: Edition
): string =>
  markdown.replace(
    INTERNAL_MARKDOWN_LINK,
    (link, text: string, path: string) =>
      isPathInEdition(path, edition) ? link : text
  )
