# Couleurs par rôle et mode sombre (proposition GOU-3622)

Lot A de la phase 3 DA (GOU-3618). **Proposition seulement** : rien n'est appliqué au site,
`frontend/config/theme/palettes.ts` et `frontend/docs/UX Color Brief.md` ne sont pas modifiés.
La proposition complète (règles, correspondance ancien → nouveau rôle, décisions pour Goulven) est le
document `proposition` de l'issue GOU-3622.

## Contenu

| Fichier | Rôle |
|---|---|
| `../../outils/couleurs-roles.json` | Rôles proposés : clair, sombre A (gris-bleu pétrole), sombre B (vert-cyan profond), et couples à mesurer |
| `matrice-contrastes.md` | Matrice générée : chaque couple texte ou composant / fond, dans les trois thèmes |
| `roles.html` | Même matrice, avec les nuanciers |
| `categorie-haut.html` | Dégradé cyan : variante A (accueil et catégories) contre B (accueil seul, aplat en catégorie), clair et sombre A |
| `carte-produit.html` | Carte produit de liste, six produits réels, clair, sombre A, sombre B |
| `entete-barre-mobile.html` | En-tête (logo, recherche, menu) et barre du bas mobile, trois thèmes |
| `etats.html` | Succès, alerte, erreur, info, liens, boutons et focus, trois thèmes |
| `logo-sombre.html` | Les logos du dépôt et le logo sombre proposé sur les surfaces proposées, contraste mesuré |
| `captures/` | PNG 390 et 1440 px de chaque maquette, plus le mode sombre actuel de la prod (`existant-sombre-*`) |
| `mesures/top10-ordinateur-2026-12-04.json` | Relevé des couples texte / fond des 10 pages les plus vues (prod v1.0.98, 1440 px) |
| `mesures/simulation-top10.md` | Échecs actuels et échecs restants si les rôles étaient appliqués |
| `mesures/maquettes-contraste.json` | Contraste mesuré sur chaque texte rendu des maquettes (390 et 1440 px) |
| `donnees-prod.json`, `img/` | Produits réels lus sur nudger.fr et vignettes 240 px (maquettes sans réseau) |

Les maquettes sont des pages HTML autonomes (CSS inline, logos embarqués, police Hanken Grotesk lue dans
`frontend/app/assets/fonts/`). Ouvrir le fichier dans un navigateur depuis le dépôt.

## Résultats

- Matrice : 201 couples mesurés (67 par thème, dont 59 soumis à un seuil), aucun sous son seuil (texte 4,5:1, composant 3:1).
- Maquettes rendues : 0 texte sous le seuil à 390 et 1440 px ; les 8 textes posés sur le dégradé ne sont
  pas mesurables au pixel et sont couverts par la matrice (contraste à chaque arrêt du dégradé).
- Top 10 de GOU-3579 remesuré le 04/12/2026 en v1.0.98 : 357 textes sous le seuil sur 2 446. Avec les rôles
  de ce lot : 156 restent ; avec en plus les teintes de note de la fiche v3 (lot C) : 17 restent.

## Régénérer

Sans réseau ni dépendance : `node docs/design/outils/contraste-roles.mjs docs/design/maquettes/couleurs/matrice-contrastes.md`
(code 1 si un couple passe sous son seuil), `node docs/design/outils/maquettes-couleurs.mjs`,
`node docs/design/outils/contraste-pages.mjs simule docs/design/maquettes/couleurs/mesures/top10-ordinateur-2026-12-04.json`.

Avec Chromium et `playwright-core` (1.57 ou plus), en lisant la prod à débit modéré :

```bash
export PLAYWRIGHT_CORE=/chemin/vers/playwright-core/index.mjs CHROME=/chemin/vers/chrome
node docs/design/outils/donnees-prod.mjs docs/design/maquettes/couleurs
node docs/design/outils/contraste-pages.mjs releve docs/design/maquettes/couleurs/mesures/top10-ordinateur-AAAA-MM-JJ.json
node docs/design/outils/captures-couleurs.mjs
```
