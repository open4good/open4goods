import { beforeEach, describe, expect, it, vi } from 'vitest'

// The real generated TeamApi and runtime run; only the transport is mocked.
const fetchApiMock = vi.hoisted(() => vi.fn())

vi.mock('./createBackendApiConfig', async () => {
  const { Configuration } = await import('..')
  return {
    createBackendApiConfig: () =>
      new Configuration({
        basePath: 'https://api.test',
        fetchApi: fetchApiMock,
      }),
  }
})

const { useTeamService } = await import('./team.services')

const respondWith = (body: unknown) =>
  fetchApiMock.mockResolvedValue(
    new Response(JSON.stringify(body), {
      status: 200,
      headers: { 'content-type': 'application/json' },
    })
  )

describe('useTeamService', () => {
  beforeEach(() => {
    fetchApiMock.mockReset()
    vi.spyOn(console, 'error').mockImplementation(() => {})
  })

  it('maps the roster returned by front-api', async () => {
    respondWith({
      cores: [{ name: 'Ada', linkedInUrl: 'https://example.test/ada' }],
      contributors: [],
    })

    await expect(useTeamService('fr-FR').fetchTeam()).resolves.toEqual({
      cores: [
        {
          name: 'Ada',
          linkedInUrl: 'https://example.test/ada',
          imageUrl: undefined,
          blocId: undefined,
        },
      ],
      contributors: [],
    })
    expect(String(fetchApiMock.mock.calls[0]?.[0])).toContain(
      '/team?edition=fr-FR'
    )
  })

  it('rejects a payload without the roster lists', async () => {
    respondWith({ cores: [] })

    await expect(useTeamService('de-AT').fetchTeam()).rejects.toThrow(
      'Unexpected team roster payload from front-api.'
    )
  })
})
