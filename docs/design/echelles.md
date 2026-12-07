# Échelles : espacements, arrondis, ombres, animations, icônes (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Source : lot D de la phase 3 de la DA (GOU-3625). Planche et inventaires : [`maquettes/echelles/`](maquettes/echelles/). Le bandeau d'en-tête est dans [`bandeau-en-tete.md`](bandeau-en-tete.md), la règle de lint dans [`lint.md`](lint.md).

## Décisions ouvertes

| N° | Question | Options | Conséquence de chaque option | Recommandation |
|---|---|---|---|---|
| D2 | Quels arrondis ? | **A, doux** : contrôle 8 px, carte 16 px. **B, net** : contrôle 4 px, carte 8 px. Pilule 999 px dans les deux. | A : même rayon que la fiche v3, un seul rayon de carte sur tout le site. B : ton plus " outil ". Comme la fiche v3 n'est pas rouverte, B ne s'appliquerait pas à la fiche : le site aurait deux rayons de carte, sauf si tu accordes une exception pour la fiche. | **A**. |
| D3 | Quel usage des ombres ? | **A** : carte à plat avec un filet ; ombre au survol et pour ce qui passe au-dessus (barre collante, menu, dialogue). **B** : carte ombrée au repos. | A : suit la fiche v3, rend la même chose en clair et en sombre (les ombres y disparaissent), page plus calme. B : cartes plus détachées en clair, plus de profondeur, mais un rendu qui diffère entre clair et sombre. | **A**. |
| D4 | Garder la famille d'icônes MDI ? | **Garder MDI**, ramenée à 4 tailles. **Changer** pour Lucide ou Phosphor (trait plus fin). | Garder : poids ajouté nul, aucune migration. Changer : 180 icônes à reprendre, pour un gain de style discutable. | **Garder MDI**. Le changement n'est pas proposé, sauf demande de ta part. |

Hors décision (justifié par la mesure) :
- **Base 4 px** des espacements (la carte disait " 4 ou 8 ") : 87 % des valeurs sont déjà sur cette grille, et `$spacer` de Vuetify vaut 4 px.
- **3 durées et 3 courbes** d'animation, avec une règle globale `prefers-reduced-motion`.

## Valeurs proposées

Détail et inventaires : [`maquettes/echelles/README.md`](maquettes/echelles/README.md).

**Espacements : 8 crans**
- Valeurs : 4, 8, 12, 16, 24, 32, 48 et 64 px. Ce sont les classes Vuetify 1, 2, 3, 4, 6, 8, 12 et 16.
- Crans retirés : 20, 40 et 56 px (122 usages), ramenés au cran voisin au lot Fondations.
- Existant : 168 valeurs distinctes, 87 % sur la grille de 4 px.
- Hors grille : surtout `0.35rem` (5,6 px, 50 usages) et `0.6rem`.

**Arrondis : 4, 8, 16 et 999 px (A)**
- Existant : 41 valeurs ; `rounded="xl"` (24 px) sert 59 fois.

**Ombres : 3 niveaux**
- Niveau 1 : filet seul. Niveau 2 : `0 4px 12px` à 10 %. Niveau 3 : `0 12px 32px` à 18 %.
- Teinte : #002B38 en clair. En sombre : `surface.raised` et une ombre noire plus dense.
- Existant : 133 ombres distinctes ; 168 déclarations écrites en dur.

**Animations : 3 durées et 3 courbes**
- Durées : 120, 200 et 300 ms.
- Courbes : standard, entrée et sortie.
- Interdits : `transition: all`, parallaxe, animation d'entrée des bandeaux.
- Existant : 18 durées et 8 courbes. 10 fichiers sur 68 respectent `prefers-reduced-motion`.

**Icônes : MDI gardée, 4 tailles**
- Tailles : 16, 20, 24 et 32 px.
- Règles : `currentColor`, contour par défaut et plein pour l'état actif, `aria-hidden` si l'icône est décorative.
- Existant : 180 icônes, 22 tailles différentes, 115 imports directs de `@mdi/js` hors du registre.

## Notes pour le lot Fondations

- **Nommage des espacements.** `--space-5` vaut 24 px, alors que la classe Vuetify `pa-5` vaut 20 px. Deux options : nommer les jetons en px (`--space-24`), ou réduire `$spacers` aux 8 crans en les renumérotant. À trancher au lot Fondations.
- **Défauts trouvés pendant l'inventaire, hors de ce lot** : [GOU-3642](https://paperclip.yamaka.me/GOU/issues/GOU-3642) (CTO).
  - 4 icônes absentes du registre, donc affichées vides. L'une d'elles est l'" icône manquante sur la carte Consommer mieux " de l'audit.
  - 23 `elevation` au-dessus de 5, qui ne dessinent aucune ombre.
- **Lave-vaisselle.** Les maquettes de ce lot montrent des TV et des lave-linge, avec une bonne et une mauvaise note. Les lave-vaisselle sont dans les maquettes du lot A.
- **Pas de collision.** Les scripts `docs/design/outils/` des lots A et D n'ont aucun chemin en commun.

