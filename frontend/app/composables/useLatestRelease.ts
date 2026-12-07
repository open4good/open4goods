import type { ReleaseNote } from '~~/types/releases'

/** What the footer badge and the open source page read of the latest release. */
export type LatestReleaseSummary = Pick<ReleaseNote, 'name'>

/**
 * Keep the name only: the footer renders this on every page, so the whole note
 * (HTML body, sections, about 11 kB) would land in each page payload.
 */
export const toLatestReleaseSummary = (
  release: ReleaseNote | null
): LatestReleaseSummary | null => (release ? { name: release.name } : null)

export const useLatestRelease = async () => {
  const existing = useNuxtData<LatestReleaseSummary | null>('latest-release')
  const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

  const hasExistingData = existing?.data.value !== undefined

  const asyncData =
    hasExistingData && existing
      ? existing
      : await useAsyncData<
          ReleaseNote | null,
          unknown,
          LatestReleaseSummary | null
        >(
          'latest-release',
          () => $fetch('/api/releases/latest', { headers: requestHeaders }),
          { default: () => null, transform: toLatestReleaseSummary }
        )

  return asyncData
}
