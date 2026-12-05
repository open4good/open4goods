import type { ReleaseNote, ReleaseNoteSummary } from '~~/types/releases'

export const useReleaseNotes = async () => {
  const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

  const asyncData = await useAsyncData<
    ReleaseNote[],
    unknown,
    ReleaseNoteSummary[]
  >(
    'release-notes',
    () => $fetch('/api/releases', { headers: requestHeaders }),
    {
      default: () => [],
      // The rendered Markdown would double the SSR payload for nothing.
      transform: releases =>
        releases.map(({ contentHtml: _contentHtml, ...release }) => release),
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
