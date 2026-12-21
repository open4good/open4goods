import { test, expect } from '@playwright/test'
import { checkSubPage, mockMetriks } from './metriks-subpage-helpers'

// /metriks/rapports-hebdo (GOU-4577): the weekly report as text on a card, its tables scrolling at 390 px.
const WEEKLY = {
  name: 'latest',
  contentHtml: `<h1>Rapport hebdo Metriks, semaine 51</h1>
<p>Les commissions générées progressent ; le trafic organique recule sur le blog.</p>
<h2>Affiliation</h2>
<table><thead><tr><th>Réseau</th><th>Commissions validées 7 j</th><th>Commissions en attente 7 j</th><th>Ventes 7 j</th><th>Clics sortants 7 j</th></tr></thead>
<tbody><tr><td>Awin</td><td>12,40 €</td><td>48,10 €</td><td>4</td><td>466</td></tr>
<tr><td>Effiliation</td><td>40,86 €</td><td>67,43 €</td><td>2</td><td>14</td></tr></tbody></table>
<h2>À faire</h2><ul><li>Relire les pages du blog en recul.</li><li>Vérifier le quota PageSpeed Insights.</li></ul>`,
}

test.describe('metriks weekly reports', () => {
  checkSubPage({
    path: '/metriks/rapports-hebdo',
    tab: 'Rapports hebdo',
    ready: 'metriks-weekly',
    routes: { 'weekly/latest': WEEKLY },
  })

  test('names the weekly report when its route fails, never an empty page', async ({
    page,
  }) => {
    await mockMetriks(page, { 'weekly/latest': WEEKLY }, ['weekly/latest'])
    await page.goto('/metriks/rapports-hebdo')

    const unavailable = page.getByTestId('metriks-source-unavailable')
    await expect(unavailable).toBeVisible({ timeout: 30_000 })
    await expect(unavailable).toContainText('Rapport hebdo')
    await expect(page.getByTestId('metriks-load-error')).toHaveCount(0)
  })
})
