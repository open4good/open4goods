import { mockNuxtImport, mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

import OpensourcePage from './index.vue'
import type { ReleaseNote } from '~~/types/releases'

const latestRelease = vi.hoisted(() => ({
  value: null as Partial<ReleaseNote> | null,
}))

// Same composable as the footer badge (LatestReleaseBadge)
mockNuxtImport('useLatestRelease', () => async () => ({
  data: ref(latestRelease.value),
}))

const mountPage = () =>
  mountSuspended(OpensourcePage, {
    global: {
      stubs: {
        PageHeader: true,
        OpensourcePillarsSection: true,
        OpensourceContributionSection: true,
        OpensourceResourcesSection: true,
        TextContent: true,
      },
    },
  })

describe('opensource page', () => {
  beforeEach(() => {
    latestRelease.value = null
  })

  // GOU-3580: the page showed a hardcoded "v0.9.8" while the footer showed the real release
  it('shows the latest release, as the footer does', async () => {
    latestRelease.value = { name: 'v1.0.97' }

    const wrapper = await mountPage()

    expect(
      wrapper.find('[data-testid="opensource-current-version"]').text()
    ).toBe('v1.0.97')
    expect(wrapper.text()).not.toContain('v0.9.8')
  })

  it('shows no version when the latest release is unknown', async () => {
    const wrapper = await mountPage()

    expect(
      wrapper.find('[data-testid="opensource-current-version"]').exists()
    ).toBe(false)
  })
})
