# Design de Nudger (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Fondations visuelles et éditoriales de la phase 3 de la refonte de la DA. Goulven a tranché les 14 choix des fondations le 07/12/2026 (document `decisions` de GOU-3618) ; GOU-3853 les a reportés ici. Chaque page donne la décision retenue et, en une ligne, les options écartées. Le lot Fondations (GOU-3854) code ces choix ; ils ne se rouvrent pas au lot.

## Pour qui

- Les développeurs et agents qui touchent à l'interface (`frontend/`).
- Les agents qui rédigent du texte (interface, pages, articles) : [`ton-editorial.md`](ton-editorial.md).

## Ce qui fait foi

Une fois le lot Fondations codé, **les variables de style dans le code** font foi pour les valeurs ; ces pages expliquent le pourquoi et les règles d'usage. Tant qu'il n'est pas codé, rien ici n'est appliqué au site.

## Décisions de Goulven (07/12/2026)

Numérotation du document `fondations-v0` de GOU-3618.

| N° | Choix | Décision | Page |
|---|---|---|---|
| 1 | Périmètre du dégradé cyan | A : accueil et bandeau de catégorie (sous-catégories comprises) | [`couleurs.md`](couleurs.md) § 4 |
| 2 | Teinte du mode sombre | A : gris-bleu pétrole | [`mode-sombre.md`](mode-sombre.md) § 2 |
| 3 | Logo en sombre | nouveau fichier au dégradé de marque | [`mode-sombre.md`](mode-sombre.md) § 2 |
| 4 | Sombre automatique | gardé, sombre livré complet | [`mode-sombre.md`](mode-sombre.md) § 2 |
| 5 | Fichier de police | A : police variable | [`typographie.md`](typographie.md) |
| 6 | Graisses | 3 (400, 600, 700) | [`typographie.md`](typographie.md) |
| 7 | Échelle typographique | A : fluide (`clamp()`) | [`typographie.md`](typographie.md) |
| 8 | Police de titre | Hanken Grotesk seule | [`typographie.md`](typographie.md) |
| 9 | Bandeau des pages | A : blanc et filet, partout hors accueil, catégories, sous-catégories et fiche | [`bandeau-en-tete.md`](bandeau-en-tete.md) |
| 10 | Arrondis | A : doux (contrôle 8 px, carte 16 px) | [`echelles.md`](echelles.md) |
| 11 | Ombres | A : cartes à plat avec filet | [`echelles.md`](echelles.md) |
| 12 | Icônes | garder MDI | [`echelles.md`](echelles.md) |
| 13 | Couleur de la note | B : rang dans la catégorie | [`note-et-score.md`](note-et-score.md) § 3 |
| 14 | Forme de la note | pastille ronde, y compris l'en-tête de la fiche v3 (exception au gel, avec le titre de fiche en 700 du choix 6) | [`note-et-score.md`](note-et-score.md) § 2 |

## Sommaire

| Page | Contenu | Choix | Lot d'origine |
|---|---|---|---|
| [`couleurs.md`](couleurs.md) | rôles de couleur, règles, matrice de contraste, périmètre du dégradé et contraste par arrêt, correspondance avec `palettes.ts` | 1 | A |
| [`mode-sombre.md`](mode-sombre.md) | thème sombre A (gris-bleu pétrole) et logo | 2, 3, 4 | A |
| [`typographie.md`](typographie.md) | police variable, graisses, échelle fluide, police de titre | 5 à 8 | B |
| [`note-et-score.md`](note-et-score.md) | composant de note (pastille ronde), règle de couleur par rang, méthodologie publique, classes énergie et badges | 13, 14 | C |
| [`echelles.md`](echelles.md) | espacements, arrondis, ombres, animations, icônes | 10, 11, 12 | D |
| [`bandeau-en-tete.md`](bandeau-en-tete.md) | modèle de bandeau d'en-tête, règle de périmètre | 9 (et 1) | D |
| [`lint.md`](lint.md) | règle de lint contre les valeurs en dur | - | D |
| [`ton-editorial.md`](ton-editorial.md) | charte " expert, indépendant, engagé " (Growth, GOU-3619) | - | - |

## Pièces

- [`maquettes/`](maquettes/) : maquettes HTML, captures et mesures (`couleurs`, `typographie`, `note-score`, `echelles`, `bandeau`). Les maquettes des lots A à D montrent les options proposées le 04/12 ; la maquette `couleurs/categorie-haut.html` montre le bandeau de catégorie retenu (v1).
- [`outils/`](outils/) : scripts de mesure et de génération, dont `contraste-degrade.mjs` (contraste à chaque arrêt du dégradé), `contraste-textes.mjs` (contraste de chaque texte d'une page rendue, clair et sombre, GOU-3957), et la documentation de la règle de lint ([`outils/lint/`](outils/lint/)), branchée dans `frontend/`.

`frontend/docs/UX Color Brief.md` est remplacé par [`couleurs.md`](couleurs.md).
