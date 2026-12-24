import type { CompareProductEntry } from '~/services/compare/CompareService'

/** Model shown for a compared product: its reference, else its title. */
export const productModelLabel = (entry: CompareProductEntry): string =>
  entry.model ?? entry.title ?? '—'

/** Initials that stand for a product without image. */
export const productInitials = (title: string): string =>
  title
    .split(/\s+/)
    .filter(Boolean)
    .map(part => part[0]?.toUpperCase())
    .slice(0, 2)
    .join('')
