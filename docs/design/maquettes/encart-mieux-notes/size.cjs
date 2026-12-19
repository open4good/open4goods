// GOU-4526 : poids de l'encart dans la build (lancer depuis frontend/.output/public/_nuxt). Pour chaque marque, les
// fichiers JS qui la contiennent et les règles CSS qui la citent, en brut et en brotli.
const fs = require('fs'), z = require('zlib')
const br = (s) => z.brotliCompressSync(Buffer.from(s)).length
const css = fs.readdirSync('.').filter((f) => f.endsWith('.css'))
function rules(src, re) { let out = '', depth = 0, start = 0; for (let i = 0; i < src.length; i++) { const c = src[i]; if (c === '{') depth++; else if (c === '}') { depth--; if (depth === 0) { const r = src.slice(start, i + 1); if (re.test(r)) out += r; start = i + 1 } } } return out }
for (const [label, re] of [['encart (.top-rated-inset)', /\.top-rated-inset/], ['carte de liste (list-product-card, list-product-grid)', /\.list-product-card|\.list-product-grid/]]) {
  let tot = ''; const where = []
  for (const f of css) { const r = rules(fs.readFileSync(f, 'utf8'), re); if (r.length) { tot += r; where.push(f + ':' + r.length) } }
  console.log(label, 'brut', tot.length, 'brotli', br(tot), where.join(' '))
}
const js = fs.readdirSync('.').filter((f) => f.endsWith('.js'))
for (const [label, needle] of [['TopRatedInset', 'top-rated-inset__lead'], ['insertion (shared/utils/top-rated-inset)', 'top-rated-inset'], ['cookie de variante', 'nudger-proto-encart'], ['GuideProductGrid', 'guide-product-grid__see-all'], ['ListProductCard', 'list-product-card__overlay-link']]) {
  const fsn = js.filter((f) => fs.readFileSync(f, 'utf8').includes(needle))
  console.log(label, fsn.map((f) => { const s = fs.readFileSync(f, 'utf8'); return f + ' ' + s.length + '/' + br(s) }).join(' | '))
}
