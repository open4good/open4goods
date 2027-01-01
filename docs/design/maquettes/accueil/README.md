# Accueil " Vitrine " : maquette de référence (GOU-5943)

Maquette choisie pour la refonte de l'accueil. Elle montre l'ordre des sections, les couleurs et le mouvement. Ce n'est pas du code à copier : le site utilise Vue, les rôles du thème et les textes des catalogues.

Code du site : `frontend/app/components/home/vitrine/`, accueil par défaut depuis GOU-5949. `NUXT_PUBLIC_HOME_VITRINE_ENABLED=false` rend l'ancien accueil.

## Ouvrir la maquette

```bash
python3 -m http.server 4105 --bind 127.0.0.1 --directory docs/design/maquettes/accueil
```

Puis ouvrir `http://127.0.0.1:4105/`, à 390 et à 1440 px, en clair et en sombre.

## Défauts connus de la maquette, corrigés dans le site

- Le texte du champ de recherche est coupé à 390 px.
- Les prix et les comptes sont des exemples écrits dans la page.

## Visuels détourés

Les images de `frontend/app/public/homepage/vitrine/` sortent des deux scripts de `outils/`. Les images d'origine ne sont pas dans le dépôt.

1. `detourage.py` retire le fond des images d'origine.
2. `visuels.mjs` recadre chaque produit et écrit trois tailles (`tile`, `medium`, `large`). Une tuile fait 15 Kio au plus. Il ramène à 0 ou à 255 les transparences presque nulles ou presque pleines : invisibles, elles multipliaient le poids par quatre.

L'en-tête de chaque script donne ses dépendances et sa commande. Une nouvelle catégorie a ensuite besoin d'une ligne dans `frontend/app/utils/home-vitrine-visuals.ts`. Sans cette ligne, sa tuile montre `imageSmall`, sinon son icône.

Les trois `produit-*` (section "produit décortiqué") ne passent pas par `visuels.mjs`. Ils partent de la photo du fabricant affichée sur la fiche : fond rempli depuis les coins (seuil 20 pour CECOTEC, 9 pour HISENSE et BOSCH), flou 7, limite 176, puis une seule taille de 1 100 px de haut.
