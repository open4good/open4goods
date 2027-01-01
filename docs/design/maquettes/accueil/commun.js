// Parallaxe sans bibliothèque : une lecture de la mise en page au chargement et au redimensionnement, puis des translations seulement.
{
  const large = matchMedia('(min-width:960px)'), calme = matchMedia('(prefers-reduced-motion:reduce)')
  const els = [...document.querySelectorAll('[data-p],[data-h],[data-x]')].map(e => ({ e, p: +e.dataset.p || 0, h: +e.dataset.h || 0, x: +e.dataset.x || 0, c: 0 }))
  let prevu = false
  const actif = () => large.matches && !calme.matches
  const poser = () => {
    prevu = false
    const y = scrollY, m = y + innerHeight / 2
    for (const o of els) {
      const d = o.c - m
      if (Math.abs(d) > innerHeight * 1.6 && !o.h) continue
      o.e.style.translate = `${(d * o.x).toFixed(1)}px ${(o.h ? y * o.h : d * o.p).toFixed(1)}px`
    }
  }
  const mesurer = () => {
    for (const o of els) o.e.style.translate = ''
    if (!actif()) return
    for (const o of els) { const r = o.e.getBoundingClientRect(); o.c = r.top + scrollY + r.height / 2 }
    poser()
  }
  addEventListener('scroll', () => { if (!prevu && actif()) { prevu = true; requestAnimationFrame(poser) } }, { passive: true })
  addEventListener('resize', mesurer); addEventListener('load', mesurer)
  large.addEventListener('change', mesurer); calme.addEventListener('change', mesurer)
  document.fonts?.ready.then(mesurer)
  document.querySelectorAll('form').forEach(f => f.addEventListener('submit', e => e.preventDefault()))
}
