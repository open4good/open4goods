/**
 * Keys of the menu HTML kept in server memory (GOU-5559, `components/shared/SsrHtmlCache.ts`): what the menu
 * shows besides what the page key holds (edition, locale, theme, device, ids). `null` renders the menu without
 * the cache: text typed in the search field, or a desktop menu without its navigation.
 */

export interface DesktopMenuHtmlState {
  /** The category navigation has entries to show. */
  hasNavigation: boolean
  navigationFailed: boolean
  searchQuery: string
  /** Menu entry ids with their active state. */
  entries: ReadonlyArray<readonly [string, boolean]>
  showMenuSearch: boolean
  isSearchOpen: boolean
}

export const desktopMenuHtmlCacheKey = (
  state: DesktopMenuHtmlState
): string | null =>
  !state.hasNavigation || state.navigationFailed || state.searchQuery
    ? null
    : JSON.stringify([
        'desktop-menu',
        state.entries,
        state.showMenuSearch,
        state.isSearchOpen,
      ])

export interface MobileMenuHtmlState {
  searchQuery: string
  /** Menu entry paths with their active state and whether the entry is the current page. */
  entries: ReadonlyArray<readonly [string, boolean, boolean]>
  isCommunityActive: boolean
  isCommunityExpanded: boolean
  showMenuSearch: boolean
  showInstallMenuItem: boolean
}

export const mobileMenuHtmlCacheKey = (
  state: MobileMenuHtmlState
): string | null =>
  state.searchQuery
    ? null
    : JSON.stringify([
        'mobile-menu',
        state.entries,
        state.isCommunityActive,
        state.isCommunityExpanded,
        state.showMenuSearch,
        state.showInstallMenuItem,
      ])
