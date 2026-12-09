import { beforeEach, describe, expect, it, vi } from 'vitest'

const onVisible = vi.fn()
vi.mock('vue', async importOriginal => ({
  ...(await importOriginal<typeof import('vue')>()),
  hydrateOnVisible: vi.fn(() => onVisible),
}))

const load = () => import('./_theme-aware-hydration')

describe('hydrateOnVisibleUnlessThemeSwitch (GOU-4088)', () => {
  beforeEach(() => {
    vi.resetModules()
    onVisible.mockReset()
  })

  it('hydrates when visible while no theme switch is pending', async () => {
    const { hydrateOnVisibleUnlessThemeSwitch } = await load()
    const hydrate = vi.fn()
    const forEachElement = vi.fn()

    hydrateOnVisibleUnlessThemeSwitch({ rootMargin: '200px' })(
      hydrate,
      forEachElement
    )

    expect(onVisible).toHaveBeenCalledWith(hydrate, forEachElement)
    expect(hydrate).not.toHaveBeenCalled()
  })

  it('hydrates at once, before the switch, when a theme switch is pending', async () => {
    const { hydrateOnVisibleUnlessThemeSwitch, markThemeSwitchPending } =
      await load()
    const hydrate = vi.fn()

    markThemeSwitchPending()
    hydrateOnVisibleUnlessThemeSwitch()(hydrate, vi.fn())

    expect(hydrate).toHaveBeenCalledOnce()
    expect(onVisible).not.toHaveBeenCalled()
  })
})
