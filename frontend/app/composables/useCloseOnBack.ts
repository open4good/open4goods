import { onScopeDispose, watch, type Ref } from 'vue'

type CloseWatcherLike = EventTarget & { destroy: () => void }

// Not in the DOM types of TypeScript yet; Safari does not have it.
const createCloseWatcher = (): CloseWatcherLike | undefined => {
  const { CloseWatcher } = window as Window & {
    CloseWatcher?: new () => CloseWatcherLike
  }
  return CloseWatcher ? new CloseWatcher() : undefined
}

/**
 * Closes a drawer when the visitor goes back, and keeps the page (GOU-5083). `v-navigation-drawer` has no
 * `closeOnBack`, and Vuetify does not export the one of `VOverlay`.
 *
 * While `open` is true, a back or forward navigation is cancelled and closes the drawer; a link navigates as
 * usual. No history entry is added at the opening: it would mix with those of the filters. `CloseWatcher`, where it
 * exists, also catches the Android back button without a previous page, which the router never sees (and Escape).
 * Without it, that back leaves the site.
 */
export const useCloseOnBack = (open: Ref<boolean>) => {
  if (import.meta.server) {
    return
  }

  const router = useRouter()
  let release: (() => void) | undefined

  const listen = () => {
    // Called for the back and forward navigations only, before the guards run.
    let isHistoryNavigation = false
    const stopHistory = router.options.history.listen(() => {
      isHistoryNavigation = true
    })
    const stopGuard = router.beforeEach(() => {
      if (!isHistoryNavigation) {
        return
      }
      open.value = false
      return false
    })
    const stopAfterEach = router.afterEach(() => {
      isHistoryNavigation = false
    })

    const closeWatcher = createCloseWatcher()
    closeWatcher?.addEventListener('close', () => {
      open.value = false
    })

    return () => {
      stopHistory()
      stopGuard()
      stopAfterEach()
      closeWatcher?.destroy()
    }
  }

  const stop = () => {
    release?.()
    release = undefined
  }

  watch(
    open,
    isOpen => {
      stop()
      if (isOpen) {
        release = listen()
      }
    },
    { immediate: true }
  )
  onScopeDispose(stop)
}
