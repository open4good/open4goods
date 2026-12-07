# Design de Nudger (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Fondations visuelles et éditoriales de la phase 3 de la refonte de la DA, assemblées en brouillon. Chaque page garde ses décisions ouvertes (options, conséquences, recommandation) : Goulven choisit, puis le lot Fondations code le choix.

## Pour qui

- Les développeurs et agents qui touchent à l'interface (`frontend/`).
- Les agents qui rédigent du texte (interface, pages, articles) : [`ton-editorial.md`](ton-editorial.md).

## Ce qui fait foi

Une fois le lot Fondations codé, **les variables de style dans le code** font foi pour les valeurs ; ces pages expliquent le pourquoi et les règles d'usage. Tant qu'il n'est pas codé, rien ici n'est appliqué au site.

## Sommaire

| Page | Contenu | Lot |
|---|---|---|
| [`couleurs.md`](couleurs.md) | rôles de couleur, règles, matrice de contraste, correspondance avec `palettes.ts` | A |
| [`mode-sombre.md`](mode-sombre.md) | thème sombre (2 variantes) et logo | A |
| [`typographie.md`](typographie.md) | graisses, échelle, police de titre | B |
| [`note-et-score.md`](note-et-score.md) | composant de note, règle de couleur, classes énergie et badges | C |
| [`echelles.md`](echelles.md) | espacements, arrondis, ombres, animations, icônes | D |
| [`bandeau-en-tete.md`](bandeau-en-tete.md) | modèle de bandeau d'en-tête | D |
| [`lint.md`](lint.md) | règle de lint contre les valeurs en dur | D |
| [`ton-editorial.md`](ton-editorial.md) | charte " expert, indépendant, engagé " (Growth, GOU-3619) | - |

## Pièces

- [`maquettes/`](maquettes/) : maquettes HTML, captures et mesures (`couleurs`, `typographie`, `note-score`, `echelles`, `bandeau`).
- [`outils/`](outils/) : scripts de mesure et de génération, et la configuration de lint prête ([`outils/lint/`](outils/lint/)).

`frontend/docs/UX Color Brief.md` est remplacé par [`couleurs.md`](couleurs.md).
