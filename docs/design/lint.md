# Règle de lint (v1)

> **v1 : choix de Goulven du 07/12/2026. Étape 1 branchée au lot Fondations (GOU-3880).**

Source : lot D de la phase 3 de la DA (GOU-3625). Aucun choix de Goulven ne porte sur cette page ; les jetons qu'elle protège suivent les choix 6, 7 et 10 à 12 ([`typographie.md`](typographie.md), [`echelles.md`](echelles.md)). **Branchée en avertissement** dans `frontend/` : `pnpm lint` montre les avertissements ESLint, `pnpm lint:style` ceux de stylelint, `pnpm lint:design` le compteur, publié dans le résumé du job CI de chaque PR frontend. Détails : [`outils/lint/`](outils/lint/) (voir son README).

**Outils et périmètre**
- stylelint 16 : `.vue`, `.scss`, `.sass` indenté et `.css`.
- Bloc ESLint : `style`, `:style`, props de couleur, chaînes de script.

**Compteur de départ** (commit `c0632bf18d`, 2026-12-08) : 2 580 avertissements, 2 497 stylelint et 83 ESLint. L'écart de +56 avec la mesure ci-dessous est dans `components/domains` : main a bougé.

**Lancée pour de vrai sur `frontend/app`** (commit `289040c0b3`)
- stylelint : 2 441 avertissements, ainsi répartis :
  - 1 441 espacements non tokenisés ;
  - 616 tailles de police en px ou rem ;
  - 251 espacements hors de la grille de 4 px ;
  - 133 couleurs.
- ESLint : 83 avertissements, dont 61 couleurs dans les options ECharts.
- Répertoires les plus touchés : `components/product` (682), `components/domains` (348), `components/shared` (302).

**Plan d'activation**
1. Lot Fondations : en avertissement, sans bloquer la CI, avec un compteur suivi à chaque lot. Fait (GOU-3880).
2. Un répertoire passé à 0 passe en erreur.
3. À la fin, la règle bloque partout.

Les arrondis, ombres et durées entrent dans la règle quand leurs jetons existent.

