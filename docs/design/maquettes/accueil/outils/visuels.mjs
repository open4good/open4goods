/**
 * Trois tailles de chaque visuel détouré, pour l'accueil « Vitrine » :
 *
 *     node docs/design/maquettes/accueil/outils/visuels.mjs
 *
 * Lit `../img/` (sortie de `detourage.py`), écrit `frontend/app/public/homepage/vitrine/<identifiant>-<taille>.webp`
 * et affiche les dimensions à reporter dans `frontend/app/utils/home-vitrine-visuals.ts`. Demande `pnpm install` dans
 * `frontend/` (`sharp`). Échoue si une tuile dépasse 15 Kio.
 */
import { createRequire } from 'node:module'
import { stat } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'

const path = relative => fileURLToPath(new URL(relative, import.meta.url))
const FRONTEND = path('../../../../../frontend/')
const sharp = createRequire(FRONTEND)('sharp')

/** Identifiant de verticale (ou produit d'exemple) -> fichier de la maquette. */
const VISUALS = {
  tv: 'tv',
  oven: 'four',
  smartphones: 'telephone',
  dishwasher: 'lave-vaisselle',
  'washing-machine': 'lave-linge',
  refrigerator: 'frigo',
  'wine-cooler': 'cave',
  'air-conditioner': 'clim',
  freezer: 'congelateur',
  'example-washing-machine': 'cecotec',
}

/** Boîte de chaque taille : deux fois la place occupée à l'écran. */
const SIZES = {
  tile: { width: 272, height: 196, quality: 78 },
  medium: { width: 480, height: 480, quality: 74 },
  large: { width: 840, height: 840, quality: 72 },
}
const MAX_TILE_BYTES = 15 * 1024

/**
 * Transparence nette : le détourage laisse un bruit invisible (0 à 16 dehors, 240 à 254 dans l'objet), que WebP garde
 * sans perte et qui pesait les trois quarts du fichier.
 */
const ALPHA = { from: 16, to: 240 }
const alphaGain = 255 / (ALPHA.to - ALPHA.from)

for (const [id, source] of Object.entries(VISUALS)) {
  const sizes = []
  for (const [size, { width, height, quality }] of Object.entries(SIZES)) {
    const file = `${FRONTEND}app/public/homepage/vitrine/${id}-${size}.webp`
    const output = await sharp(path(`../img/${source}.webp`))
      .resize({ width, height, fit: 'inside', withoutEnlargement: true })
      .ensureAlpha()
      .linear([1, 1, 1, alphaGain], [0, 0, 0, -ALPHA.from * alphaGain])
      .webp({ quality, effort: 6, smartSubsample: true })
      .toFile(file)
    const { size: bytes } = await stat(file)
    sizes.push(`${size}: [${output.width}, ${output.height}]`)
    console.log(id, size, `${(bytes / 1024).toFixed(1)} Kio`)
    if (size === 'tile' && bytes > MAX_TILE_BYTES) {
      throw new Error(`${file} : ${bytes} octets, 15 Kio au plus`)
    }
  }
  console.log(`  '${id}': { ${sizes.join(', ')} },`)
}
