import type { Edition } from './editions'

interface OfflineTexts {
  title: string
  heading: string
  message: string
}

const FRENCH_TEXTS: OfflineTexts = {
  title: 'Hors ligne',
  heading: 'Vous êtes hors ligne',
  message:
    "Nudger a besoin d'une connexion pour afficher les pages et les prix. Vérifiez votre réseau, puis rechargez la page.",
}

const OFFLINE_TEXTS: Record<Edition, OfflineTexts> = {
  'fr-FR': FRENCH_TEXTS,
  'fr-BE': FRENCH_TEXTS,
  'de-AT': {
    title: 'Offline',
    heading: 'Sie sind offline',
    message:
      'Nudger benötigt eine Internetverbindung, um Seiten und Preise anzuzeigen. Prüfen Sie Ihr Netzwerk und laden Sie die Seite neu.',
  },
}

/**
 * Page shown by the service worker when a navigation has no network. Nothing a visitor opened is kept: the text must
 * not promise it.
 */
export const buildOfflinePage = (edition: Edition): string => {
  const texts = OFFLINE_TEXTS[edition]

  return `<!doctype html>
  <html lang="${edition}">
    <head>
      <meta charset="utf-8" />
      <meta name="viewport" content="width=device-width, initial-scale=1" />
      <title>${texts.title} | Nudger</title>
      <style>
        body {
          font-family: 'Inter', system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
          margin: 0;
          min-height: 100vh;
          background: #f3fffb;
          color: #0f172a;
          display: flex;
          align-items: center;
          justify-content: center;
          padding: 24px;
          text-align: center;
        }
        .card {
          max-width: 540px;
          border-radius: 24px;
          padding: 32px;
          background: white;
          box-shadow: 0 20px 60px rgba(0, 0, 0, 0.08);
          border: 1px solid rgba(0, 222, 159, 0.2);
        }
        h1 {
          font-size: 1.8rem;
          margin-bottom: 0.5rem;
        }
        p {
          margin: 0.65rem 0;
          line-height: 1.5;
        }
      </style>
    </head>
    <body>
      <div class="card">
        <h1>${texts.heading}</h1>
        <p>${texts.message}</p>
      </div>
    </body>
  </html>`
}
