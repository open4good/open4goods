import { useNuxtApp, useRuntimeConfig } from '#imports'
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest'
import { useListProductClick } from './useListProductClick'

// GOU-4305: click of a list card towards the product page.
describe('useListProductClick', () => {
  const plausibleTrack = vi.fn()
  // The app starts in a hook of the test environment: not available before it.
  let nuxtApp: { $plausible: unknown }
  let config: { plausible?: unknown }
  let original: { plausible: unknown; config: unknown }

  beforeAll(() => {
    nuxtApp = useNuxtApp() as unknown as typeof nuxtApp
    config = useRuntimeConfig().public as typeof config
    original = { plausible: nuxtApp.$plausible, config: config.plausible }
  })

  beforeEach(() => {
    nuxtApp.$plausible = { trackEvent: plausibleTrack }
    config.plausible = { ...(original.config as object), enabled: true }
  })

  afterEach(() => {
    nuxtApp.$plausible = original.plausible
    config.plausible = original.config
    plausibleTrack.mockReset()
  })

  const item = (position: number) =>
    `<div data-list-position="${position}">
      <a href="/p" data-list-product-link class="card-link"></a>
      <button class="compare"><span class="icon"></span></button>
      <a href="/contrib/abc" class="offer"></a>
    </div>`

  const clickOn = (selector: string, html = item(2) + item(3)) => {
    const root = document.createElement('div')
    root.innerHTML = html
    const event = new MouseEvent('click', { bubbles: true })
    Object.defineProperty(event, 'target', {
      value: root.querySelector(selector),
    })
    return event
  }

  it('sends pageType, position with the page offset and vertical', () => {
    useListProductClick().trackListProductClick(
      clickOn('[data-list-position="2"] .card-link'),
      { pageType: 'subcategory', vertical: 'tv', offset: 20 }
    )
    expect(plausibleTrack).toHaveBeenCalledWith('list-product-click', {
      props: { pageType: 'subcategory', position: 22, vertical: 'tv' },
    })
  })

  // GOU-4641: the "top rated" inset is a second list on an article or a guide.
  it('sends the placement of the list when it has one', () => {
    useListProductClick().trackListProductClick(
      clickOn('[data-list-position="3"] .card-link'),
      { pageType: 'guide', vertical: 'tv', placement: 'top-rated-inset' }
    )
    expect(plausibleTrack).toHaveBeenCalledWith('list-product-click', {
      props: {
        pageType: 'guide',
        position: 3,
        vertical: 'tv',
        placement: 'top-rated-inset',
      },
    })
  })

  it('omits an unknown vertical and ignores the other clicks', () => {
    const { trackListProductClick } = useListProductClick()
    const others = [
      clickOn('.compare .icon'),
      clickOn('.offer'),
      clickOn('#x', '<a href="/p" data-list-product-link id="x"></a>'),
      clickOn('[data-list-position="3"] .card-link'),
    ]
    others.forEach(event =>
      trackListProductClick(event, { pageType: 'search', vertical: null })
    )
    expect(plausibleTrack.mock.calls).toEqual([
      ['list-product-click', { props: { pageType: 'search', position: 3 } }],
    ])
  })
})
