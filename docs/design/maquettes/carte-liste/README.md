# Carte produit de liste, prototype GOU-4308 (branche non mergée)

Variantes choisies par le cookie `nudger-proto-carte` (`a` ou `b`) ; sans cookie, cartes actuelles.
Données réelles : build local servi avec `PROTO_PROD_RELAY=https://nudger.fr`, qui relaie en lecture les
routes `/api` adossées à front-api vers les relais publics de nudger.fr (`server/middleware/00.proto-prod-relay.ts`).

    cd frontend && pnpm build
    PORT=4101 HOST=127.0.0.1 PROTO_PROD_RELAY=https://nudger.fr node .output/server/index.mjs
    node m.mjs                     # positions, prix rognés, captures (VARIANTS=0,a,b, OUT=/tmp/gou4308)
    VARIANT=a node ct.mjs http://127.0.0.1:4101 ct-a.json <chemins>   # contraste AA (outil GOU-3957 + cookie)
    node dens.mjs                  # hauteur de carte et produits par écran depuis le 1er produit
    (cd frontend/.output/public/_nuxt && node ../../../../docs/design/maquettes/carte-liste/size.cjs)

`m.mjs` est le script du point de départ GOU-4306 (cible locale, cookie de variante) ; `ct.mjs`, l'outil
`docs/design/outils/contraste-textes.mjs` avec le cookie de variante et le décompte des textes des cartes.
