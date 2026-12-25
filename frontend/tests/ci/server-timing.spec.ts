import { expect, test } from '@playwright/test'

// `Server-Timing` of the server-rendered pages (GOU-5143), on the build: the page, its server routes and front-api
// meet only there. Exact format, so that no URL, host or path can slip into this public header.
const FORMAT =
  /^render;dur=(\d+\.\d), wait;dur=(\d+\.\d), api;dur=(\d+\.\d);desc="(\d+) calls"$/

for (const [name, path] of [
  ['product', '/televiseurs/8718863041000-television-philips-40pfs600912-2024'],
  ['sub-category', '/televiseurs/televiseur-55-pouces'],
]) {
  test(`the ${name} page gives its render and front-api durations, nothing else`, async ({
    request,
  }) => {
    const response = await request.get(path!)
    expect(response.status()).toBe(200)

    const header = response.headers()['server-timing'] ?? ''
    expect(header).toMatch(FORMAT)
    const [render, wait, api, calls] = FORMAT.exec(header)!
      .slice(1)
      .map(Number) as [number, number, number, number]
    expect(calls).toBeGreaterThan(0)
    expect(api).toBeGreaterThan(0)
    expect(wait).toBeGreaterThan(0)
    expect(wait).toBeLessThanOrEqual(render)
  })
}

// The page reads its front-api figures there: the call is a real HTTP request, maybe to another worker.
test('a server route gives its own front-api figures', async ({ request }) => {
  const response = await request.get('/api/products/8718863041000')
  expect(response.status()).toBe(200)
  const header = response.headers()['server-timing'] ?? ''
  expect(header).toMatch(FORMAT)
  expect(Number(FORMAT.exec(header)![4])).toBe(1)
})
