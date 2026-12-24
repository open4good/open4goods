import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, ref, type EffectScope } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import { useCloseOnBack } from './useCloseOnBack'

// A real router whose memory history goes back for real: happy-dom does not.
const testRouter = vi.hoisted(() => ({ current: undefined as unknown }))
mockNuxtImport('useRouter', original => () => testRouter.current ?? original())

class FakeCloseWatcher extends EventTarget {
  static instances: FakeCloseWatcher[] = []
  destroy = vi.fn()

  constructor() {
    super()
    FakeCloseWatcher.instances.push(this)
  }
}

describe('useCloseOnBack (GOU-5083)', () => {
  let router: Router
  let scope: EffectScope
  const open = ref(false)

  const settle = () => new Promise(resolve => setTimeout(resolve))
  const back = async () => {
    router.back()
    await settle()
  }
  const setOpen = async (value: boolean) => {
    open.value = value
    await nextTick()
  }

  beforeEach(async () => {
    open.value = false
    router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/:page*', component: { template: '<div />' } }],
    })
    // The history listener of the router is set by its first navigation in a browser.
    await router.push('/')
    await router.push('/televiseurs')
    testRouter.current = router
    scope = effectScope()
    scope.run(() => useCloseOnBack(open))
  })

  afterEach(() => {
    scope.stop()
    testRouter.current = undefined
    FakeCloseWatcher.instances = []
    vi.unstubAllGlobals()
  })

  it('ferme au retour sans changer de page, puis laisse passer le retour suivant', async () => {
    await setOpen(true)
    await back()
    expect(open.value).toBe(false)
    expect(router.currentRoute.value.path).toBe('/televiseurs')

    await back()
    expect(router.currentRoute.value.path).toBe('/')
  })

  it('laisse passer un lien, même après un retour annulé par une autre garde', async () => {
    await setOpen(true)
    await router.push('/lave-linges')
    expect(router.currentRoute.value.path).toBe('/lave-linges')
    expect(open.value).toBe(true)

    // An overlay above the drawer (menu of a field) closes first and cancels the same back.
    await setOpen(false)
    const stopOverlay = router.beforeEach(() => false)
    await setOpen(true)
    await back()
    stopOverlay()
    expect(open.value).toBe(true)

    await router.push('/frigos')
    expect(router.currentRoute.value.path).toBe('/frigos')
  })

  it.each([
    ['à la fermeture', () => setOpen(false)],
    ['au démontage', async () => scope.stop()],
  ])('ne retient plus le retour %s', async (_, release) => {
    vi.stubGlobal('CloseWatcher', FakeCloseWatcher)
    await setOpen(true)
    const [watcher] = FakeCloseWatcher.instances
    expect(watcher!.destroy).not.toHaveBeenCalled()

    await release()
    expect(watcher!.destroy).toHaveBeenCalledOnce()
    await back()
    expect(router.currentRoute.value.path).toBe('/')
  })

  it('ferme par CloseWatcher, un par ouverture', async () => {
    vi.stubGlobal('CloseWatcher', FakeCloseWatcher)
    await nextTick()
    expect(FakeCloseWatcher.instances).toHaveLength(0)

    await setOpen(true)
    FakeCloseWatcher.instances[0]!.dispatchEvent(new Event('close'))
    expect(open.value).toBe(false)
    await nextTick()

    await setOpen(true)
    expect(FakeCloseWatcher.instances).toHaveLength(2)
  })
})
