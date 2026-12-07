# Règle de lint (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Source : lot D de la phase 3 de la DA (GOU-3625). Configuration prête, **non branchée** : [`outils/lint/`](outils/lint/) (voir son README).

La configuration est prête sous `docs/design/outils/lint/` et n'est pas branchée.

**Outils et périmètre**
- stylelint 16 : `.vue`, `.scss`, `.sass` indenté et `.css`.
- Bloc ESLint : `style`, `:style`, props de couleur, chaînes de script.

**Lancée pour de vrai sur `frontend/app`** (commit `289040c0b3`)
- stylelint : 2 441 avertissements, ainsi répartis :
  - 1 441 espacements non tokenisés ;
  - 616 tailles de police en px ou rem ;
  - 251 espacements hors de la grille de 4 px ;
  - 133 couleurs.
- ESLint : 83 avertissements, dont 61 couleurs dans les options ECharts.
- Répertoires les plus touchés : `components/product` (682), `components/domains` (348), `components/shared` (302).

**Plan d'activation**
1. Lot Fondations : en avertissement, sans bloquer la CI, avec un compteur suivi à chaque lot.
2. Un répertoire passé à 0 passe en erreur.
3. À la fin, la règle bloque partout.

Les arrondis, ombres et durées entrent dans la règle quand leurs jetons existent.

