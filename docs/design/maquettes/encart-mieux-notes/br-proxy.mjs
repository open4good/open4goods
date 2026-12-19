// GOU-4526 : proxy local qui compresse en brotli (qualité 4, ordre de grandeur de Cloudflare) le HTML, le CSS, le JS
// et le JSON de la build locale, que Nitro sert sans compression. Sans lui, Lighthouse simule le transfert de 344 Ko
// de HTML et 348 Ko de CSS bruts et gonfle le FCP et le LCP. Usage : node br-proxy.mjs [port=4102] [cible=4101]
import http from 'node:http'
import zlib from 'node:zlib'
const PORT = +(process.argv[2] || 4102), TARGET = +(process.argv[3] || 4101)
const TEXT = /text\/|javascript|json|xml|svg/
http.createServer((req, res) => {
  const up = http.request({ host: '127.0.0.1', port: TARGET, path: req.url, method: req.method, headers: { ...req.headers, host: `127.0.0.1:${TARGET}`, 'accept-encoding': 'identity' } }, (r) => {
    const type = r.headers['content-type'] || ''
    const br = /\bbr\b/.test(req.headers['accept-encoding'] || '') && TEXT.test(type) && !r.headers['content-encoding']
    const headers = { ...r.headers }
    if (br) { delete headers['content-length']; headers['content-encoding'] = 'br'; headers.vary = 'Accept-Encoding' }
    res.writeHead(r.statusCode, headers)
    if (br) r.pipe(zlib.createBrotliCompress({ params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 4 } })).pipe(res)
    else r.pipe(res)
  })
  up.on('error', () => { res.writeHead(502); res.end() })
  req.pipe(up)
}).listen(PORT, '127.0.0.1')
