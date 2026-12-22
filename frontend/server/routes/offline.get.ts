import { defineEventHandler, setHeader } from 'h3'

/**
 * Page shown by the service worker when a navigation has no network. It is prerendered and precached in one
 * version for every visitor, so it speaks the language of the only edition online, `fr-FR`; a second edition
 * (ADR 0025) needs a version of its own. Nothing a visitor opened is kept: the text must not promise it.
 */
export default defineEventHandler(event => {
  setHeader(event, 'Content-Type', 'text/html; charset=UTF-8')

  return `<!doctype html>
  <html lang="fr">
    <head>
      <meta charset="utf-8" />
      <meta name="viewport" content="width=device-width, initial-scale=1" />
      <title>Hors ligne | Nudger</title>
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
        <h1>Vous êtes hors ligne</h1>
        <p>Nudger a besoin d'une connexion pour afficher les pages et les prix. Vérifiez votre réseau, puis rechargez la page.</p>
      </div>
    </body>
  </html>`
})
