import { useNuxtApp, useRuntimeConfig } from '#imports'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useListProductClick } from './useListProductClick'

// GOU-4305: click of a list card towards the product page.
describe('useListProductClick', () => {
  const plausibleTrack = vi.fn()
  const nuxtApp = useNuxtApp() as unknown as { $plausible: unknown }
  const config = useRuntimeConfig().public as { plausible?: unknown }
  const original = { plausible: nuxtApp.$plausible, config: config.plausible }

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
