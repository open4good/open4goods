import { describe, expect, it } from 'vitest'

import { getStaticFullPage } from './static-full-pages'

describe('getStaticFullPage', () => {
  it('returns the real legal-notice page with its metadata', () => {
    const result = getStaticFullPage(
      'webpages:default:legal-notice:WebHome',
      'fr-FR'
    )
    expect(result).not.toBeNull()
    expect(result?.pageTitle).toBe('Les mentions légales et les CGU de Nudger')
    expect(result?.metaTitle).toBe('Mentions légales | Nudger')
    expect(result?.width).toBe('container-semi-fluid')
    expect(result?.htmlContent).toContain(
      '<h2>1. Présentation du site et de l’éditeur</h2>'
    )
  })

  it('carries the Amazon Associates disclosure verbatim in the legal notice (GOU-1396)', () => {
    const result = getStaticFullPage(
      'webpages:default:legal-notice:WebHome',
      'fr-FR'
    )
    expect(result?.htmlContent).toContain(
      'En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises.'
    )
  })

  it('links the affiliate-links paragraph to the ranking and listing page (GOU-1995)', () => {
    const result = getStaticFullPage(
      'webpages:default:legal-notice:WebHome',
      'fr-FR'
    )
    expect(result?.htmlContent).toContain(
      '<a href="https://nudger.fr/classement-et-referencement">Classement et référencement</a>'
    )
  })

  it('identifies the registered publisher for the Google CSS review (GOU-2021)', () => {
    const result = getStaticFullPage(
      'webpages:default:legal-notice:WebHome',
      'fr-FR'
    )
    const html = result?.htmlContent ?? ''
    expect(html).toContain('SIRET : 945 307 593 00018')
    expect(html).toContain('8 Venelle de Keralloche, 29200 Brest, France')
    expect(html).not.toContain('immatriculation')
    expect(html).not.toContain('gmail')
  })

  it('names the same registered publisher in the data-privacy page (GOU-2021)', () => {
    const html =
      getStaticFullPage('webpages:default:data-privacy:WebHome', 'fr-FR')
        ?.htmlContent ?? ''
    expect(html).toContain('SIRET : 945 307 593 00018')
    expect(html).not.toContain('immatriculation')
  })

  // The publisher is reached through the contact form, never a published address (GOU-4611).
  it.each([
    'webpages:default:legal-notice:WebHome',
    'webpages:default:data-privacy:WebHome',
  ])('points %s to the contact page, with no email address', blocId => {
    const html = getStaticFullPage(blocId, 'fr-FR')?.htmlContent ?? ''
    expect(html).toContain(
      'Contact : <a href="https://nudger.fr/contact">formulaire de contact</a>'
    )
    expect(html).not.toContain('mailto:')
    expect(html).not.toMatch(/[\w.+-]+@[\w-]+\.\w+/)
  })

  it('describes the return-visit marker in the data-privacy page (GOU-3245)', () => {
    const html =
      getStaticFullPage('webpages:default:data-privacy:WebHome', 'fr-FR')
        ?.htmlContent ?? ''
    expect(html).toContain('3.5 Mesure des visites récurrentes')
    expect(html).toContain('nudger_derniere_visite')
    expect(html).not.toContain('Réinitialiser le stockage local')
    expect(html).toContain('Do Not Track')
  })

  it('publishes the approved cookies (3.3) and erasure (3.5) texts (GOU-5131)', () => {
    const html =
      getStaticFullPage('webpages:default:data-privacy:WebHome', 'fr-FR')
        ?.htmlContent ?? ''
    expect(html).toContain('<h3>3.3 Cookies : aucun suivi</h3>')
    expect(html).toContain(
      '<p>Nudger n’utilise <strong>aucun</strong> cookie pour vous suivre ou tracer vos comportements. Nous utilisons l’outil de mesure d’audience <strong>Plausible</strong>, qui est sans cookie et conforme au RGPD. Le Site utilise des cookies nécessaires à son fonctionnement ou qui retiennent vos réglages d’affichage. Par exemple, le cookie <code>open4goods-preferred-theme</code> retient le thème clair ou sombre pendant un an ; il contient seulement « light » ou « dark », aucun identifiant. Vous pouvez effacer ces cookies à tout moment dans votre navigateur.</p>'
    )
    expect(html).toContain(
      'ou jusqu’à ce que vous l’effaciez en supprimant les données du site dans votre navigateur. Pour vous opposer à cette mesure, activez « Do Not Track »'
    )
    expect(html).not.toContain('Absence de cookies')
    expect(html).toContain('Dernière mise à jour : 29 décembre 2026')
    const legal =
      getStaticFullPage('webpages:default:legal-notice:WebHome', 'fr-FR')
        ?.htmlContent ?? ''
    expect(legal).toContain('Dernière mise à jour : 29 décembre 2026')
  })

  it('returns the real data-privacy page with its metadata', () => {
    const result = getStaticFullPage(
      'webpages:default:data-privacy:WebHome',
      'fr-FR'
    )
    expect(result).not.toBeNull()
    expect(result?.pageTitle).toBe('Politique de confidentialité')
    expect(result?.width).toBe('container-fluid')
    expect(result?.htmlContent).toContain(
      'Règlement Général sur la Protection des Données'
    )
  })

  it('describes what the MCP server receives and logs in the data-privacy page', () => {
    const html =
      getStaticFullPage('webpages:default:data-privacy:WebHome', 'fr-FR')
        ?.htmlContent ?? ''
    expect(html).toContain('3.4 Assistant IA (serveur MCP)')
    expect(html).toContain('jamais votre conversation')
    expect(html).toContain('deux minutes après la dernière requête')
  })

  // A legal text belongs to a market: the Austrian edition does not read the one of France.
  it.each([
    'webpages:default:legal-notice:WebHome',
    'webpages:default:data-privacy:WebHome',
  ])('returns null, not the page of fr-FR, for %s in de-AT', blocId => {
    expect(getStaticFullPage(blocId, 'de-AT')).toBeNull()
  })

  describe('fr-BE (GOU-5278)', () => {
    const html = (page: string) =>
      getStaticFullPage(`webpages:default:${page}:WebHome`, 'fr-BE')
        ?.htmlContent ?? ''

    it.each(['legal-notice', 'data-privacy'])(
      'links %s to nudger.be, never to nudger.fr',
      page => {
        expect(html(page)).toContain('https://nudger.be/contact')
        expect(html(page)).not.toContain('https://nudger.fr')
        expect(html(page)).not.toMatch(/À TRANCHER|\[date/)
      }
    )

    it('states the merchants of another country and the Belgian consumer', () => {
      expect(html('legal-notice')).toContain(
        'Marchand situé dans un autre pays'
      )
      expect(html('legal-notice')).toContain(
        'consommateur résidant en Belgique'
      )
      expect(html('legal-notice')).not.toContain('L.335-2')
    })

    it('names the Belgian data protection authority', () => {
      expect(html('data-privacy')).toContain(
        'https://www.autoriteprotectiondonnees.be/citoyen'
      )
      expect(html('data-privacy')).not.toContain('Informatique et Libertés')
    })
  })

  it.each(['fr-FR', 'fr-BE'] as const)(
    'names the providers of the site in the data-privacy page of %s (GOU-5278)',
    edition => {
      const html =
        getStaticFullPage('webpages:default:data-privacy:WebHome', edition)
          ?.htmlContent ?? ''
      for (const provider of ['Hetzner', 'Cloudflare', 'hCaptcha']) {
        expect(html).toContain(provider)
      }
      expect(html).not.toContain('Aucun transfert de données')
    }
  )

  it('returns null for a page id with no static entry, so callers fall through to the live fetch', () => {
    expect(
      getStaticFullPage('webpages:default:some-unmapped-page:WebHome', 'fr-FR')
    ).toBeNull()
  })
})
