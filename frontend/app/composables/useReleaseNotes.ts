import type { ReleaseNote } from '~~/types/releases'

export const useReleaseNotes = async () => {
  const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

  const asyncData = await useAsyncData<ReleaseNote[]>(
    'release-notes',
    () => $fetch('/api/releases', { headers: requestHeaders }),
    {
      default: () => [],
      // Reuse the notes already loaded under this key instead of refetching,
      // except on an explicit refresh (the retry button).
      getCachedData: (key, nuxtApp, ctx) =>
        ctx.cause === 'refresh:manual' || ctx.cause === 'refresh:hook'
          ? undefined
          : (nuxtApp.payload.data[key] ?? nuxtApp.static.data[key]),
    }
  )

  const releases = computed(() => asyncData.data.value ?? [])
  const latestRelease = computed(() => releases.value[0] ?? null)

  return {
    ...asyncData,
    releases,
    latestRelease,
  }
}
