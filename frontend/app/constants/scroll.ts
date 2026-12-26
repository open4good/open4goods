/** Height of the fixed application bar: what is higher on screen is hidden under it. */
export const APP_BAR_HEIGHT_PX = 64

/**
 * Space kept above a section title when the page scrolls to it: the fixed
 * application bar (64 px) plus a margin. Shared by the router hash scroll
 * (`app/router.options.ts`) and the guide table of contents, so that a
 * `#anchor` link and a table of contents button place the title at the same
 * height (GOU-3111).
 */
export const SECTION_SCROLL_OFFSET_PX = 96

/**
 * Key of the history state of a navigation that must leave the page where it is: a filter or a sort changes the
 * address of a category under the visitor's finger, whatever its hash becomes (GOU-5082).
 */
export const KEEP_SCROLL_STATE = 'keepScroll'
