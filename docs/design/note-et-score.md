# Note et ImpactScore comme signature (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Source : lot C de la phase 3 de la DA (GOU-3624). Maquettes : [`maquettes/note-score/`](maquettes/note-score/).

Lot C de la phase 3 de la DA (GOU-3618, point 3). Proposition seulement :
rien n'est modifié sur le site, ni dans `frontend/app/`, ni dans
`palettes.ts`. Goulven choisit avant le code du lot Fondations.

Données : prod nudger.fr, index `products-moustik`, lu le 04/12/2026 par le
connecteur Elasticsearch en lecture. Population : 11 264 produits notés avec
au moins une offre, 9 verticales.

## En bref

- **Six règles de couleur** de note coexistent aujourd'hui, pas trois (section 1).
  Les couleurs de liste (#5BDB3B, #FFCD90, #FF8479) font 1,3:1 à 2,4:1.
- **Un seul composant de note** : chiffre en encre, couleur portée par une
  pastille, mot du niveau ; 4 niveaux et "non noté" ; 3 tailles. Contrastes
  mesurés : pastilles 4,5:1 à 10,7:1, encre 14:1 à 17,8:1, clair et sombre.
- **Décision 1 (Goulven), règle de couleur** : A seuils fixes sur /20 ou B rang
  dans la catégorie. Recommandation : **B**.
- **Décision 2, forme** : A pastille ronde ou B jauge segmentée.
  Recommandation : **A**.
- Classes énergie (couleurs UE inchangées) et badges (neutres) suivent une
  grammaire commune ; #00DE9F reste réservé aux actions.

## 1. Inventaire : qui affiche une note, une classe ou un badge

Chemins sous `frontend/`. Six règles : tiers de 20 (6,67 / 13,33) ; 8, 11, 14,
17 (verdict V1) ; 10 et 15 (tableau des critères) ; 9 et 14 (ancienne barre
de prix collante, supprimée par 73e5881f9) ; niveau V2 (rang) ; dégradé
continu du graphique de distribution.

| Fichier | Ce qu'il montre | Règle de couleur | Où |
|---|---|---|---|
| `app/components/shared/ui/ImpactScore.vue:452` (variantes par défaut et `flat`) | note /20, mot, barre | tiers de 20 : `error`, `warning`, `success` ; ignore le niveau V2, alors que le mot vient du V2 | cartes, listes, tableau, recherche, comparateur, partage, /impact-score |
| `ImpactScore.vue:486` (variante `badge`) | pilule x/20 | niveau V2 (excellent, bon : vert ; moyen : orange ; faible : rouge), sinon tiers | en-tête de fiche, alternative, cartes de marque |
| `app/utils/_product-verdict.ts:30` | verdict V1 | 17, 14, 11, 8 : `success`, `warning`, `error` | en-tête de fiche |
| `app/composables/useProductVerdict.ts:21` | verdict V2 | excellent, bon : `success` ; moyen, faible : `warning` (faible n'est jamais rouge ici) | en-tête de fiche |
| `app/components/product/ProductCard.vue:22` | note de carte | tiers | catégories, guides, articles, alternatives |
| `app/components/category/products/CategoryProductListView.vue:106` | note en liste | tiers | catégorie, recherche |
| `app/components/category/products/CategoryProductTable.vue:43` | note en tableau, sans V2 | tiers | catégorie, recherche |
| `app/components/search/SearchSuggestField.vue:168` | note dans les suggestions, sans V2 | tiers | menus, accueil |
| `app/pages/compare/index.vue:185` | note, sans V2 | tiers ; mot V1 (17 à 8) | comparateur |
| `app/pages/compare/index.vue:359` | meilleure valeur | `accent-supporting` (#00DE9F) | comparateur |
| `app/components/product/impact/ProductImpactDetailsTable.vue:142` | note de critère /20 | 10 et 15 | fiche, section impact |
| `app/components/product/impact/ProductImpactSubscoreChart.vue:219` | repère sur la distribution | dégradé rouge, bleu, vert | fiche, explication des critères |
| `app/components/product/impact/ProductImpactEcoScoreCard.vue:28` | panneau principal | tiers, texte V2 | fiche |
| `app/components/shared/ui/ImpactScoreNotRated.vue:56` | non noté | neutre | fiche, comparateur |
| `app/components/product/ProductEnergyClassArrow.vue:33` | flèche énergie A à G | `energy-class-a` à `g` (couleurs UE), lettre #101828 | en-tête de fiche |
| `app/components/product/impact/ProductImpactSubscoreGenericCard.vue:64` | classe énergie | dégradé fixe #22c55e vers #f97316, texte blanc, quelle que soit la lettre | fiche, critères |
| `.../subscores/ProductImpactSubscoreRepairabilityIndexCard.vue:59` | indice de réparabilité | logo officiel (`/images/reparability/x.x.svg`) | fiche, critères |
| `app/components/product/ProductPriceRows.vue:439` | neuf / occasion | neuf `primary`, occasion `accent-supporting` (#00DE9F en texte) | cartes, listes |
| `app/components/share/ShareResolutionResultCard.vue:17`, `ShareCandidateList.vue:37` | note, sans V2 | tiers | partage |

Jetons de `config/theme/palettes.ts` (thème clair `nudger`) : `success`
#5BDB3B, `warning` #FFCD90, `error` #FF8479 ; `impact-tone-*` (fond et texte
appariés) ; `energy-class-a` à `g` ; `impact-score-active` et `-inactive`,
inutilisés. Aucun badge "durabilité" ni "reconditionné" n'existe aujourd'hui.

## 2. Un seul composant de note

Structure, dans cet ordre : pastille de couleur, chiffre en encre, "/20" en
encre secondaire, mot du niveau en encre. La couleur ne porte que le niveau ;
le chiffre et le mot restent lisibles sans elle.

| Taille | Usage | Pastille | Chiffre | Mot |
|---|---|---|---|---|
| liste | rangée de recherche, tableau, suggestions | 10 px | 16 px gras | dans `aria-label` et `title` |
| carte | carte de liste, comparateur | 12 px | 20 px gras | 14 px, ligne suivante (hauteur fixe) |
| en-tête | en-tête de fiche | 20 px | 40 px extra-gras | 18 px gras, puis la phrase de cadre |

- Place dans la carte : sous le titre, avant le prix ; l'image reste libre.
  Place dans l'en-tête : seul le bloc de note de la fiche v3 change.
- Non noté : pastille en pointillé, tiret, "Non noté" (et la raison sur la fiche).
- Le score se montre même mauvais, sans culpabiliser : sur la fiche, "Parmi
  les 10 % les moins bien classés des lave-linge notés" suivi d'un lien "Voir
  des lave-linge mieux notés à prix proche", au lieu d'un avertissement.
- Libellé accessible : "ImpactScore 16,3 sur 20, top 10 % : mieux que 97 % des
  lave-linge notés".
- Rendu serveur, CSS seul, largeur fixe par taille : pas de décalage (CLS).

Deux formes (maquette `01-composant.html`) :

- **A, pastille ronde** (recommandée) : compacte ; le chiffre domine (posture
  d'expert) ; tient dans une carte de 160 px.
- **B, jauge de 4 segments** : le nombre de segments pleins dit aussi le
  niveau sans la couleur ; 50 à 100 px de plus ; passe à la ligne dans une
  carte de 160 px ; évoque une batterie (registre "gadget" à éviter).

## 3. Une seule règle de couleur : décision pour Goulven

La note /20 est relative à sa catégorie : chaque critère est normalisé entre
le minimum et le maximum observés dans la catégorie
([v2-design](https://github.com/open4good/open4goods/blob/main/docs/impactscore/v2-design.md)). Un 12/20 de téléviseur et un
12/20 de lave-linge ne se comparent donc pas.

**Option A, seuils fixes sur /20** : excellent à partir de 15, bon de 12 à 15,
moyen de 8 à 12, faible sous 8. Pourquoi ces seuils : des nombres ronds
faciles à dire ; 8 reprend la limite "insuffisant" du verdict V1 ; 12 est
proche de la note médiane des produits avec offre (11,6) ; 15 est les trois quarts de
l'échelle. Variantes mesurées : 7 / 11 / 14 donne 13 % excellent et 7 %
faible ; 10 / 13 / 16, 3 % et 31 %.

**Option B, rang dans la catégorie** (recommandée) : les niveaux déjà
calculés par la méthode V2 (`positionLabels` des YAML de verticale) : top 10 %
(excellent), moitié haute (bon), moitié basse (moyen), 10 % du bas (faible).

Distribution mesurée (produits notés avec offre, par
`docs/design/outils/distribution_note.py`) :

| Verticale | Produits | A : excellent / bon / moyen / faible | B : excellent / bon / moyen / faible |
|---|---|---|---|
| Réfrigérateurs | 2 475 | 2 / 15 / 46 / 37 % | 10 / 40 / 40 / 10 % |
| Téléviseurs | 2 121 | 0 / 63 / 37 / 0 % | 10 / 40 / 40 / 10 % |
| Lave-linge | 1 645 | 13 / 58 / 25 / 4 % | 10 / 40 / 40 / 10 % |
| Fours | 1 636 | 18 / 45 / 31 / 6 % | 10 / 40 / 40 / 10 % |
| Smartphones | 1 404 | 6 / 40 / 54 / 0 % | 10 / 39 / 39 / 11 % |
| Lave-vaisselle | 1 123 | 16 / 18 / 38 / 28 % | 10 / 40 / 40 / 10 % |
| Congélateurs | 436 | 1 / 19 / 70 / 9 % | 10 / 40 / 40 / 10 % |
| Caves à vin | 373 | 0 / 0 / 28 / 72 % | 9 / 42 / 39 / 10 % |
| Climatiseurs | 51 | 59 / 22 / 20 / 0 % | aucun niveau sous 100 produits notés : pastille neutre |
| **Total** | 11 264 | 8 / 38 / 39 / 15 % | 10 / 40 / 40 / 10 % |

Aujourd'hui, sur les mêmes produits : tiers de 20, 20 % vert, 74 % pêche, 6 %
rouge ; ancienne barre collante (9 et 14), 13 %, 64 %, 23 %.

Ce que voit l'acheteur (maquette `02-regle-couleur.html`) :

| Produit | Note | Rang dans la catégorie | A | B |
|---|---|---|---|---|
| PHILIPS 32PFS6908/12 (téléviseur) | 14,2/20 | mieux que 99 % | bon | excellent |
| SAMSUNG TU55U7005HU (téléviseur) | 12,3/20 | mieux que 51 % | bon | bon |
| SAMSUNG TQ98Q7FAAU (téléviseur) | 10/20 | mieux que 1 % | moyen | faible |
| LG F14X71WHST (lave-linge) | 16,3/20 | mieux que 97 % | excellent | excellent |
| BOSCH WUU28T69FR (lave-linge) | 13,2/20 | mieux que 49 % | bon | moyen |
| LG F51P12WH (lave-linge) | 5,8/20 | mieux que 0 % | faible | faible |
| ELECTROLUX E62LB200S (lave-vaisselle) | 12,9/20 | mieux que 70 % | bon | bon |

Avec A, le meilleur téléviseur du catalogue n'est que "bon" et le pire est
"moyen" : la couleur ne départage pas les téléviseurs. Avec B, la couleur dit
la même chose que la phrase du verdict V2 ("mieux que 70 % des
lave-vaisselle"), et chaque catégorie a autant de pastilles excellentes et
faibles.

**Recommandation : B.** Conditions pour le lot de code :

1. Exposer le niveau aussi pour les verticales encore en méthode V1
   (téléviseurs) : aujourd'hui `positionLevel` n'est calculé qu'en V2
   (`ImpactScoreConfig.positionLevel`). Changement de contrat de l'API
   front : accord du CTO.
2. Sous 100 produits notés (`minRatedForPositionLabel`), pastille neutre et
   chiffre seul.
3. Toujours écrire le cadre : "dans les lave-linge notés".
4. Accepter qu'une pastille change de couleur d'un batch à l'autre sans que le
   produit change (le rang bouge avec le catalogue).

## 4. Classes énergie, badges et action : une grammaire

Une forme, un sens (maquette `06-energie-badges.html`) :

- **Rond** : la note de Nudger, seul porteur des couleurs de niveau.
- **Flèche** : la classe énergie officielle UE. Couleurs UE inchangées
  (`energy-class-a` à `g`), lettre en encre #101828 (4,1:1 à 15,2:1), contour
  foncé de 1 px : sans lui, C, D et E font 1,1:1 à 1,7:1 sur fond clair. À
  remplacer : le dégradé fixe vert-orange de
  `ProductImpactSubscoreGenericCard.vue`, qui ne dépend pas de la lettre.
- **Pilule à contour** : les faits (réparabilité, durabilité, occasion,
  reconditionné, données partielles) : encre, contour, pictogramme ; aucune
  couleur de niveau. Sur la fiche, le logo officiel de l'indice reste tel quel.
  Une valeur absente n'affiche rien ; une valeur de catégorie (les 7,32 de
  réparabilité des téléviseurs Samsung, identiques sur des centaines de
  références) n'est pas une valeur du produit.
- **Rectangle plein #00DE9F, texte foncé** : l'action, et elle seule.

Règles : les couleurs de niveau ne sont jamais du texte, ni un bouton, ni un
lien, ni un badge ; le vert "excellent" n'est jamais cliquable ; la meilleure
valeur du comparateur est signalée par un cadre en encre et un texte, plus par
#00DE9F.

## 5. Couleurs proposées et contrastes

Mesure : `python3 docs/design/outils/contraste_note.py` (formule WCAG 2.x,
code de sortie 1 si une paire proposée échoue). Seuil 3:1 pour la pastille
(objet graphique), 4,5:1 pour le texte.

| Niveau | Clair | sur #FFFFFF | sur #F4F4F4 | Sombre | sur #0F172A | sur #1E293B | sur #111827 |
|---|---|---|---|---|---|---|---|
| excellent | #067A50 | 5,37 | 4,89 | #3CCB8C | 8,60 | 7,04 | 8,54 |
| bon | #4D7C0F | 4,99 | 4,54 | #A3D95B | 10,74 | 8,80 | 10,67 |
| moyen | #B45309 | 5,02 | 4,57 | #F5B544 | 9,84 | 8,06 | 9,78 |
| faible | #B93815 | 5,77 | 5,25 | #F7895E | 7,39 | 6,06 | 7,34 |
| non noté | #667085 | 4,97 | 4,52 | #98A2B3 | 6,93 | 5,68 | 6,89 |
| encre (chiffre, mot) | #101828 | 17,75 | 16,14 | #F8FAFC | 17,06 | 13,98 | 16,96 |

Les fonds sombres sont ceux de la palette `dark` actuelle ; si le lot A
(GOU-3622) change les surfaces sombres, relancer le script avec les nouvelles
valeurs. Faible est un rouge brique, pas un rouge d'alerte : il dit "moins bien
classé", pas "danger".

## 6. Décisions pour Goulven

| Question | Options | Conséquence |
|---|---|---|
| 1. Que dit la couleur de la note ? | A : un seuil fixe sur /20 (15, 12, 8) | Même chiffre, même couleur partout ; mais la couleur dit surtout la catégorie (téléviseurs jamais excellents, 72 % des caves à vin faibles) et laisse croire que les notes se comparent entre catégories. |
| | **B : le rang dans la catégorie (recommandé)** | 10 % excellents et 10 % faibles dans chaque catégorie ; la couleur aide à choisir et suit le verdict V2. Il faut exposer le niveau en V1 (contrat d'API) ; la couleur peut changer d'un batch à l'autre. |
| 2. Quelle forme ? | **A : pastille ronde (recommandée)** | Compacte, le chiffre domine, une ligne dans la carte ; le niveau est aussi dit par le mot. |
| | B : jauge de 4 segments | Le niveau se lit sans la couleur ; plus large, passe à la ligne dans les cartes, registre "gadget". |

La grammaire de la section 4 (rond, flèche, pilule, bouton) ne dépend pas de
ces choix.

## 7. Maquettes et captures

HTML autonomes (CSS en ligne, images en ligne, police Hanken Grotesk locale
du frontend), clair et sombre, variantes A et B côte à côte :

| Maquette | Sujet | Captures |
|---|---|---|
| `01-composant.html` | composant, 3 tailles, 5 états | `captures/01-composant-390.png`, `-1440.png` |
| `02-regle-couleur.html` | option A ou B, distribution, produits | `captures/02-regle-couleur-*.png` |
| `03-carte-liste.html` | cartes et rangées (lave-linge, téléviseurs, lave-vaisselle) | `captures/03-carte-liste-*.png` |
| `04-en-tete-fiche.html` | en-tête de fiche (bon, moyen, mauvais) | `captures/04-en-tete-fiche-*.png` |
| `05-comparateur.html` | comparateur de 3 lave-linge | `captures/05-comparateur-*.png` |
| `06-energie-badges.html` | classes énergie, badges, action | `captures/06-energie-badges-*.png` |

Régénérer (les HTML sont générés, ne pas les éditer) :

```bash
python3 docs/design/outils/contraste_note.py
python3 docs/design/outils/distribution_note.py --markdown
cd docs/design/outils && python3 maquettes_note.py && cd -
PLAYWRIGHT_CORE=/chemin/vers/node_modules/playwright-core node docs/design/outils/captures_note.mjs
for f in docs/design/maquettes/note-score/captures/*.png; do convert "$f" -strip -colors 256 "PNG8:$f"; done
```

Données : `donnees/prod-2026-12-04.json` (agrégations et produits),
`donnees/img/` (visuels des 9 produits, depuis static.nudger.fr).

## 8. Limites

- Mesure du rang sur les produits avec offre ; la cohorte de classement des
  caves à vin compte 464 produits notés au dernier batch pour 373 avec offre :
  le rang est mesuré avec 464, comme l'API.
- Les maquettes utilisent la police Hanken Grotesk 400 seule, servie
  aujourd'hui : les graisses sont simulées comme sur le site (lot B,
  GOU-3623).
- L'en-tête de fiche est schématisé autour du bloc de note : seul ce bloc est
  proposé.
- Rien n'a été mesuré sur le site : aucun code n'est changé.


PR : https://github.com/open4good/open4goods/pull/4072 (fichiers sous `docs/design/maquettes/note-score/` et `docs/design/outils/`).

