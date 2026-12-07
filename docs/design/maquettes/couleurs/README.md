# Couleurs par rôle et mode sombre (proposition GOU-3622, bandeau de catégorie v1 GOU-3853)

> **Goulven a choisi le 07/12/2026 : dégradé sur l'accueil et le bandeau de catégorie (choix 1 A), sombre A gris-bleu pétrole (choix 2 A), nouveau logo sombre (choix 3), sombre automatique gardé (choix 4). Références v1 : [`../../couleurs.md`](../../couleurs.md) et [`../../mode-sombre.md`](../../mode-sombre.md).**

Lot A de la phase 3 DA (GOU-3618). Rien n'est encore appliqué au site : `frontend/config/theme/palettes.ts`
n'est pas modifié. Les maquettes montrent les options proposées le 04/12 (dont le sombre B, écarté),
sauf `categorie-haut.html`, mise à jour le 07/12 avec le bandeau de catégorie retenu (GOU-3853).

## Contenu

| Fichier | Rôle |
|---|---|
| `../../outils/couleurs-roles.json` | Rôles proposés : clair, sombre A (gris-bleu pétrole), sombre B (vert-cyan profond), et couples à mesurer |
| `matrice-contrastes.md` | Matrice générée : chaque couple texte ou composant / fond, dans les trois thèmes |
| `roles.html` | Même matrice, avec les nuanciers |
| `categorie-haut.html` | Bandeau de catégorie retenu sur le dégradé (choix 1 A), clair et sombre A, avec la correction des puces et de l'anneau de focus (GOU-3853) |
| `matrice-degrade.md` | Matrice générée par `contraste-degrade.mjs` : chaque texte et puce du bandeau de catégorie contre chaque arrêt du dégradé, clair et sombre A |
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
- Maquettes rendues : 0 texte sous le seuil à 390 et 1440 px ; les 10 textes posés sur le dégradé de
  `categorie-haut` (5 par thème) ne sont pas mesurables au pixel et sont couverts par `matrice-degrade.md`.
- Dégradé (GOU-3853) : 24 couples, chacun aux 3 arrêts ; 3 échecs dans la maquette du 04/12 (forme des
  puces, anneau de focus en clair), 0 avec la correction retenue (`couleurs.md` § 4.3).
- Top 10 de GOU-3579 remesuré le 04/12/2026 en v1.0.98 : 357 textes sous le seuil sur 2 446. Avec les rôles
  de ce lot : 156 restent ; avec en plus les teintes de note de la fiche v3 (lot C) : 17 restent.

## Régénérer

Sans réseau ni dépendance : `node docs/design/outils/contraste-roles.mjs docs/design/maquettes/couleurs/matrice-contrastes.md`
(code 1 si un couple passe sous son seuil),
`node docs/design/outils/contraste-degrade.mjs docs/design/maquettes/couleurs/matrice-degrade.md` (code 1 si un
couple v1 passe sous son seuil), `node docs/design/outils/maquettes-couleurs.mjs`,
`node docs/design/outils/contraste-pages.mjs simule docs/design/maquettes/couleurs/mesures/top10-ordinateur-2026-12-04.json`.

Avec Chromium et `playwright-core` (1.57 ou plus), en lisant la prod à débit modéré :

```bash
export PLAYWRIGHT_CORE=/chemin/vers/playwright-core/index.mjs CHROME=/chemin/vers/chrome
node docs/design/outils/donnees-prod.mjs docs/design/maquettes/couleurs
node docs/design/outils/contraste-pages.mjs releve docs/design/maquettes/couleurs/mesures/top10-ordinateur-AAAA-MM-JJ.json
node docs/design/outils/captures-couleurs.mjs
```

Une seule maquette, sans lire la prod (captures et lignes de `mesures/maquettes-contraste.json` de cette maquette
seulement) : `node docs/design/outils/captures-couleurs.mjs categorie-haut`.
