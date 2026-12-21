import type { MetriksLiveResponse } from '~~/shared/types/metriks-live'
import {
  METRIKS_PERIOD_QUERY,
  parseMetriksPeriod,
  type MetriksPeriod,
} from '~/utils/_metriks-overview'
import { useAuth } from '~/composables/useAuth'
import { hasAdminAccess } from '~~/shared/utils/_roles'

/** Admin access of the /metriks pages: the server routes check it again (`metriks-auth`). */
export const useMetriksAccess = () => {
  const { isLoggedIn, roles } = useAuth()
  const { editRoles } = useRuntimeConfig().public
  return computed(
    () =>
      isLoggedIn.value &&
      hasAdminAccess(roles.value, { allowedRoles: editRoles })
  )
}

/** Period of the /metriks pages, kept in the URL (`?periode=1j|7j|28j`, 7 days by default). */
export const useMetriksPeriod = () => {
  const route = useRoute()
  const period = computed<MetriksPeriod>(() =>
    parseMetriksPeriod(route.query[METRIKS_PERIOD_QUERY])
  )
  const setPeriod = (value: MetriksPeriod) =>
    navigateTo(
      { query: { ...route.query, [METRIKS_PERIOD_QUERY]: value } },
      { replace: true }
    )
  return { period, setPeriod }
}

/**
 * Live figures of `/api/metriks/live`, fetched by the browser once per page: the first computation can wait
 * on slow networks (TimeOne), so it never holds the server render. All three periods come from the same
 * response (56 days): changing the period does not call the server again. The call starts once mounted and
 * admin access is known (the roles are read from the cookie by the client).
 */
export const useMetriksLive = (enabled: Ref<boolean>) => {
  const live = useFetch<MetriksLiveResponse>('/api/metriks/live', {
    key: 'metriks-live',
    server: false,
    lazy: true,
    immediate: false,
    watch: false,
  })
  onMounted(() => {
    watch(
      enabled,
      value => {
        if (value && live.status.value === 'idle') void live.execute()
      },
      { immediate: true }
    )
  })
  return live
}
