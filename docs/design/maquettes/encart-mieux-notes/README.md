# Maquettes DA lot 3 : encart du haut du classement après le chapô (GOU-4526)

Prototype **non mergé** sur la branche `GOU-4526-maquettes-encart-mieux-notes`. Le document `maquettes` de la carte
porte les résultats. Ce dossier sert à les reproduire.

## Le prototype

- Le cookie `nudger-proto-encart` choisit la variante (`a` ou `b`). Sans cookie, la même build rend les articles et
  les guides sans encart : c'est le témoin.
- `frontend/shared/utils/top-rated-inset.ts` insère un nœud `top-rated-inset` dans le corps minimark, après le premier
  paragraphe de premier niveau (le chapô). `BlogArticleBody.vue` et `BuyingGuideRenderer.vue` le rendent avec
  `TopRatedInset.vue`.
- Catégorie d'un article : le `vertical` de son premier widget `::guide-product-grid`. Catégorie d'un guide : la
  verticale de sa page catégorie (`GuideContext.verticalId`). Sans catégorie, ou sans produit noté avec une offre :
  pas d'encart.
- `TopRatedInset.vue` reprend `GuideProductGrid` (tri ImpactScore, au moins une offre, un produit par modèle,
  produits non notés en V2 écartés) et donc la carte de liste B du lot 2 et la pastille de note du lot Fondations.
- `frontend/server/middleware/00.proto-prod-relay.ts` (repris de GOU-4308) relaie en lecture les routes `/api`
  adossées à front-api vers les relais publics de nudger.fr : données réelles de prod sans jeton machine.

## Reproduire

Depuis `frontend/`, après `pnpm install --frozen-lockfile` :

```sh
pnpm build
PORT=4101 HOST=127.0.0.1 PROTO_PROD_RELAY=https://nudger.fr node .output/server/index.mjs &
PW=$PWD/node_modules/.pnpm/playwright-core@1.65.0/node_modules/playwright-core/index.mjs
CHROME=~/.cache/ms-playwright/chromium_headless_shell-1254/chrome-headless-shell-linux64/chrome-headless-shell

# Positions, CLS et captures (témoin, a, b ; clair et sombre ; 390 et 1440)
PW=$PW OUT=/tmp/gou4526 node ../docs/design/maquettes/encart-mieux-notes/m.mjs

# Contraste AA (outil de GOU-3957), une passe par variante
for v in a b; do VARIANT=$v PW=$PW CHROME=$CHROME node ../docs/design/maquettes/encart-mieux-notes/ct.mjs \
  http://127.0.0.1:4101 /tmp/gou4526/contraste-$v.json /blog/quelle-taille-de-tv-choisir-pour-son-salon \
  /blog/quel-volume-de-four-choisir /televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir \
  /televiseurs/tv-60-hz-ou-120-hz-quelle-difference; done

# LCP labo (Lighthouse 12.8.2, mobile simulé, 3 passes)
LH=<chemin de lighthouse 12.8.2> CHROME_PATH=$CHROME ../docs/design/maquettes/encart-mieux-notes/lh.sh /tmp/gou4526/lh

# Poids JS et CSS de l'encart dans la build
(cd .output/public/_nuxt && node ../../../../docs/design/maquettes/encart-mieux-notes/size.cjs)
node scripts/check-entry-chunk-size.mjs && pnpm check:css
```
