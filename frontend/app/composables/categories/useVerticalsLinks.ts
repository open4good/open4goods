import { useCategories, type VerticalNavigationEntry } from './useCategories'

export interface VerticalLink {
  id: string
  title: string
  href: string
  subCategories: Array<{ id: string; title: string; href: string }>
  guides: Array<{ slug: string; href: string }>
}

const joinPath = (base: string, slug: string) =>
  `${base.replace(/\/+$/, '')}/${slug.replace(/^\/+/, '')}`

/**
 * Plain, enabled verticals with their sub-category and guide links, ordered like the menus.
 * Pure so it stays testable and renders identically on server and client.
 */
export const buildVerticalLinks = (
  verticals: readonly VerticalNavigationEntry[] | null | undefined
): VerticalLink[] =>
  [...(verticals ?? [])]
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

      return [
        {
          id: vertical.id,
          title: vertical.verticalHomeTitle?.trim() || vertical.id,
          href: base,
          subCategories: (vertical.subCategories ?? [])
            .filter(sub => sub.slug?.trim())
            .map(sub => ({
              id: sub.slug!.trim(),
              title: sub.h1Title?.trim() || sub.slug!.trim(),
              href: joinPath(base, sub.slug!.trim()),
            })),
          guides: (vertical.guides ?? [])
            .filter(guide => guide?.trim())
            .map(guide => ({
              slug: guide.trim(),
              href: joinPath(base, guide.trim()),
            })),
        },
      ]
    })

/**
 * Verticals links fetched during SSR (shared payload key), so menus and the footer carry
 * crawlable `<a href>` on every page, mobile included. The payload holds only the slugs and
 * titles the links need, not the vertical configs (GOU-4454).
 */
export const useVerticalsLinks = async () => {
  const { fetchVerticalsNavigation } = useCategories()
  const { data } = await useAsyncData<VerticalNavigationEntry[]>(
    'verticals-links',
    () => fetchVerticalsNavigation(),
    { default: () => [] }
  )

  return computed(() => buildVerticalLinks(data.value))
}
