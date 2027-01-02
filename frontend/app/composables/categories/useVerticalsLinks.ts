import type { DeepReadonly } from 'vue'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { humanizeSlug } from '~/utils/_product-title'
import { useCategories, type VerticalNavigationExtras } from './useCategories'

export interface VerticalLink {
  id: string
  title: string
  href: string
  icon?: string
  subCategories: Array<{ id: string; title: string; href: string }>
  /** `title`: front-matter title of the guide, absent when the API sends none. */
  guides: Array<{ slug: string; title?: string; href: string }>
}

/**
 * Text of the link to a guide: its title, else the words of its slug. Here, in the entry, rather than in each component:
 * shared by the home pages and the product page only, `humanizeSlug` took a file of its own (GOU-5949).
 */
export const guideLinkLabel = (
  { slug, title }: { slug: string; title?: string },
  locale: string
): string => title || humanizeSlug(slug, locale) || slug

const joinPath = (base: string, slug: string) =>
  `${base.replace(/\/+$/, '')}/${slug.replace(/^\/+/, '')}`

/**
 * Plain, enabled verticals with their sub-category and guide links, ordered like the menus.
 * Sub-categories and guides come from `extras` when given (the list state drops them,
 * GOU-2801), else from the vertical itself.
 * Pure so it stays testable and renders identically on server and client.
 */
export const buildVerticalLinks = (
  verticals: DeepReadonly<VerticalConfigDto[]> | null | undefined,
  extras?: readonly VerticalNavigationExtras[] | null
): VerticalLink[] => {
  const extrasById = new Map((extras ?? []).map(entry => [entry.id, entry]))

  return [...(verticals ?? [])]
    .filter(vertical => vertical.enabled !== false)
    .sort(
      (a, b) =>
        (a.order ?? Number.MAX_SAFE_INTEGER) -
        (b.order ?? Number.MAX_SAFE_INTEGER)
    )
    .flatMap(vertical => {
      // front-api sends the slug without its leading slash ("televiseurs", GOU-3463).
      const homeUrl = vertical.verticalHomeUrl?.trim()
      if (
        !vertical.id ||
        !homeUrl ||
        homeUrl.startsWith('//') ||
        homeUrl.includes('://')
      ) {
        return []
      }
      const base = homeUrl.startsWith('/') ? homeUrl : `/${homeUrl}`
      const extra = extrasById.get(vertical.id)
      const subCategories: Array<[slug?: string, h1Title?: string]> =
        extra?.subCategories ??
        (vertical.subCategories ?? []).map(sub => [sub.slug, sub.h1Title])
      const guides: Array<[slug: string, title?: string]> =
        extra?.guides ??
        (vertical.guides ?? []).map(slug => [
          slug,
          vertical.guideTitles?.[slug],
        ])

      return [
        {
          id: vertical.id,
          title: vertical.verticalHomeTitle?.trim() || vertical.id,
          href: base,
          icon: vertical.mdiIcon,
          subCategories: subCategories.flatMap(([slug, h1Title]) => {
            const trimmed = slug?.trim()
            return trimmed
              ? [
                  {
                    id: trimmed,
                    title: h1Title?.trim() || trimmed,
                    href: joinPath(base, trimmed),
                  },
                ]
              : []
          }),
          guides: guides.flatMap(([slug, title]) => {
            const trimmed = slug?.trim()
            return trimmed
              ? [
                  {
                    slug: trimmed,
                    title: title?.trim() || undefined,
                    href: joinPath(base, trimmed),
                  },
                ]
              : []
          }),
        },
      ]
    })
}

/**
 * Verticals links fetched during SSR (shared payload key), so menus and the footer carry
 * crawlable `<a href>` on every page, mobile included. Titles, URLs and order come from the
 * list state, already in the payload; this key adds only the sub-category and guide slugs
 * and titles (GOU-4454).
 */
export const useVerticalsLinks = async () => {
  const { categories, fetchVerticalsNavigation } = useCategories()
  const { data } = await useAsyncData<VerticalNavigationExtras[]>(
    'verticals-links',
    () => fetchVerticalsNavigation(),
    { default: () => [] }
  )

  return computed(() => buildVerticalLinks(categories.value, data.value))
}
