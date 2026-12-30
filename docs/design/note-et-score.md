# Note et ImpactScore comme signature (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Source : lot C de la phase 3 de la DA (GOU-3624) ; choix 13 B et 14 de Goulven du 07/12/2026
(document `decisions` de GOU-3618), reportés par GOU-3853. Maquettes :
[`maquettes/note-score/`](maquettes/note-score/).

Le lot Fondations code ces choix. Fait : rôles `score.dot.*` (§ 5) et composant
`frontend/app/components/shared/ui/ImpactScoreNote.vue` (§ 2 et 3, GOU-3884),
branché dans les rangées de catégorie et de
recherche, le tableau, les cartes, les suggestions, le comparateur et
l'en-tête de fiche (GOU-3885). Le panneau ImpactScore de la
fiche prend aussi le niveau de position, V1 compris, ou aucun mot de niveau
(GOU-4068). Le nom pluriel de la catégorie et son accord
("notés", "notées") viennent d'une table i18n du front indexée par l'id de
verticale ; une verticale absente de la table a la pastille neutre.

Données : prod nudger.fr, index `products-moustik`, lu le 04/12/2026 par le
connecteur Elasticsearch en lecture. Population : 11 264 produits notés avec
au moins une offre, 9 verticales.

## En bref

- **Six règles de couleur** de note coexistent aujourd'hui, pas trois (section 1).
  Les couleurs de liste (#5BDB3B, #FFCD90, #FF8479) font 1,3:1 à 2,4:1.
- **Un seul composant de note** : chiffre en encre, couleur portée par une
  pastille, mot du niveau ; 4 niveaux et "non noté" ; 3 tailles. Contrastes
  mesurés : pastilles 4,5:1 à 10,6:1, encre 13,5:1 à 17,8:1, en clair et en
  sombre A (§ 5).
- **Choix 13 B de Goulven, règle de couleur : rang dans la catégorie** (§ 3) :
  pastille neutre sous 100 produits notés, cadre toujours écrit, couleur qui
  peut changer d'un batch à l'autre (écrit dans la méthodologie publique).
  Écarté, pour mémoire : A, seuils fixes sur /20.
- **Choix 14, forme : pastille ronde**, qui remplace aussi le bloc de note de
  l'en-tête de la fiche v3 (§ 2) : l'une des deux exceptions au gel de la fiche,
  avec le titre en 700 (choix 6). Écarté,
  pour mémoire : B, jauge segmentée.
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
| `app/components/product/impact/ProductImpactEcoScoreCard.vue:28` | panneau principal | tiers, texte V2 ; niveau de position (mot et teinte), V1 compris | fiche |
| `app/components/shared/ui/ImpactScoreNotRated.vue:56` | non noté | neutre | fiche, comparateur |
| `app/components/product/impact/ProductImpactSubscoreGenericCard.vue:64` | classe énergie | dégradé fixe #22c55e vers #f97316, texte blanc, quelle que soit la lettre | fiche, critères |
| `.../subscores/ProductImpactSubscoreRepairabilityIndexCard.vue:59` | indice de réparabilité | logo officiel (`/images/reparability/x.x.svg`) | fiche, critères |
| `app/components/product/ProductPriceRows.vue:439` | neuf / occasion | neuf `primary`, occasion `accent-supporting` (#00DE9F en texte) | cartes, listes |
| `app/components/share/ShareResolutionResultCard.vue:17`, `ShareCandidateList.vue:37` | note, sans V2 | tiers | partage |

Jetons de `config/theme/palettes.ts` (ancien thème clair `nudger`, retiré par GOU-4552) : `success`
#5BDB3B, `warning` #FFCD90, `error` #FF8479 ; `impact-tone-*` (fond et texte
appariés) ; `energy-class-a` à `g` ; `impact-score-active` et `-inactive`,
inutilisés. Aucun badge "durabilité" ni "reconditionné" n'existe aujourd'hui.

## 2. Un seul composant de note

Structure, dans cet ordre : pastille de couleur, chiffre en encre, "/20" en
encre secondaire, mot du niveau en encre. La couleur ne porte que le niveau ;
le chiffre et le mot restent lisibles sans elle.

| Taille | Usage | Pastille | Chiffre | Mot |
|---|---|---|---|---|
| liste | rangée de recherche, tableau, suggestions, en-tête du comparateur | 10 px | 16 px gras | dans `aria-label` et `title` |
| carte | carte de liste | 12 px | 20 px gras | 14 px, ligne suivante (hauteur fixe) |
| en-tête | en-tête de fiche | 20 px | 40 px gras (700 : trois graisses, choix 6) | 18 px gras, puis la phrase de cadre |

- Place dans la carte : sous le titre, avant le prix ; l'image reste libre.
  Place dans l'en-tête : seul le bloc de note de la fiche v3 change.
- Non noté : pastille en pointillé, tiret, "Non noté" (et la raison sur la fiche).
- Le score se montre même mauvais, sans culpabiliser : sur la fiche, "Parmi
  les 10 % les moins bien classés des lave-linge notés" suivi d'un lien "Voir
  des lave-linge mieux notés à prix proche", au lieu d'un avertissement.
- Rang dans l'en-tête (GOU-5103), jamais "100 %" : seul premier, "Le mieux classé des
  2 112 téléviseurs notés par Nudger." ; premier à égalité, "Premier ex æquo sur 4 359
  smartphones notés par Nudger." ; sinon, "Mieux classé que 87 % des téléviseurs notés
  par Nudger." Le pourcentage est arrondi vers le bas : 100 veut dire "seul premier".
  Les mots s'accordent avec la catégorie ("La mieux classée des ... caves à vin notées").
- Libellé accessible de l'en-tête : la note, le mot, puis la phrase visible.
- Libellé accessible des autres tailles : "ImpactScore 16,3 sur 20, top 10 % : mieux classé que 97 % des
  lave-linge notés". "Classé", pas "mieux que" seul : les premières places réservées (GOU-5744) font passer
  le rang avant la note (GOU-5768).
- Rendu serveur, CSS seul, largeur fixe par taille : pas de décalage (CLS).

Forme (maquette `01-composant.html`) : **pastille ronde, choix 14 A de Goulven
(07/12/2026)** : compacte ; le chiffre domine (posture d'expert) ; tient dans
une carte de 160 px.

Écartée, pour mémoire : B, jauge de 4 segments (niveau lisible sans la
couleur, mais 50 à 100 px de plus, passe à la ligne dans une carte de 160 px,
registre "gadget").

### En-tête de la fiche v3 : les deux exceptions au gel

La pastille ronde, en taille "en-tête" (tableau ci-dessus), **remplace le bloc
de note de l'en-tête de la fiche v3** (choix 14). Maquette : `04-en-tete-fiche.html`.
Le titre de la fiche passe de 800 à 700 (choix 6, trois graisses,
[`typographie.md`](typographie.md) § 2). Ce sont les deux seules exceptions au
gel de la fiche v3, acceptées par Goulven le 07/12/2026 ; rien d'autre ne change
sur la fiche. Drapeau allumé, la phrase du verdict de l'en-tête ne porte plus le
niveau V1 tiré des seuils fixes : la phrase de cadre de la pastille le remplace
(GOU-3885). Le mot de niveau V1 du panneau ImpactScore, plus bas sur la fiche,
s'aligne sur le rang dans GOU-4068.

## 3. Une seule règle de couleur : rang dans la catégorie (choix 13 B)

La note /20 est relative à sa catégorie : chaque critère est normalisé entre
le minimum et le maximum observés dans la catégorie
([v2-design](https://github.com/open4good/open4goods/blob/main/docs/impactscore/v2-design.md)). Un 12/20 de téléviseur et un
12/20 de lave-linge ne se comparent donc pas.

**Règle retenue, choix 13 B de Goulven (07/12/2026) : rang dans la catégorie** :
les niveaux déjà calculés par la méthode V2 (`positionLabels` des YAML de
verticale) : top 10 % (excellent), moitié haute (bon), moitié basse (moyen),
10 % du bas (faible).

Écartée, pour mémoire : A, seuils fixes sur /20 (excellent à partir de 15, bon
de 12 à 15, moyen de 8 à 12, faible sous 8), où la couleur dit surtout la
catégorie et laisse croire que les notes se comparent entre catégories.

Distribution mesurée (produits notés avec offre, par
`docs/design/outils/distribution_note.py` ; colonne A pour mémoire) :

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

### Règle à coder (lot Fondations)

1. **Rang dans la catégorie** : la pastille prend le niveau de position du
   produit parmi les produits notés de sa catégorie (`positionLevel`), selon
   les seuils V2 ci-dessus ; le mot du niveau l'accompagne.
2. **Pastille neutre sous `minRatedForPositionLabel`** (100 produits notés par
   défaut, `ImpactScoreV2Config`) : pastille neutre et chiffre seul, sans mot de
   niveau.
3. **Cadre toujours écrit** : le niveau ne se montre jamais sans sa catégorie,
   "dans les lave-linge notés" (en-tête de fiche, libellé accessible, infobulle).
4. **Contrat d'API** : `positionLevel` exposé aussi pour les verticales encore
   en méthode V1 (téléviseurs) ; aujourd'hui il n'est calculé qu'en V2
   (`ImpactScoreConfig.positionLevel`). Changement de contrat de l'API front,
   niveau N3, gate CTO puis QA ; accord du CTO donné.
5. **La couleur peut changer d'un batch à l'autre sans que le produit change** :
   le rang bouge avec le catalogue. C'est écrit dans la méthodologie publique
   (page ImpactScore), au même lot que l'activation de la règle.

### Texte proposé pour la méthodologie publique (page ImpactScore)

Publié sur `/impact-score`, section `#colour` (`frontend/app/pages/impact-score/index.vue`,
clés `impactScorePage.colour.*` en `fr-FR` et `en-US`), illustré par `ImpactScoreNote`
(quatre niveaux dans les lave-linge, puis la pastille neutre), en ligne depuis GOU-4203
(étape 3 de GOU-4199).
Le texte français reste celui-ci mot pour mot : ce document fait foi, toute retouche se fait ici
d'abord, puis se recopie à la main dans `fr-FR.json` (`impactScorePage.colour`), car aucun test ne
compare les deux (ton : [`ton-editorial.md`](ton-editorial.md)) :

> **Que dit la couleur de la note ?**
>
> La couleur de la pastille situe le produit parmi les produits notés de sa
> catégorie, et le mot qui l'accompagne le dit en clair : "Top 10 %" pour les
> 10 % les mieux classés, "Moitié haute" et "Moitié basse" pour les autres
> produits de chaque moitié, "Bas du classement" pour les 10 % les moins bien
> classés.
> Un lave-linge est comparé aux autres lave-linge notés, jamais à un
> téléviseur : une note sur 20 ne se compare pas d'une catégorie à l'autre.
>
> La couleur d'un produit peut changer d'une mise à jour à l'autre sans que le
> produit lui-même change : quand des produits entrent dans le catalogue ou en
> sortent, le classement de chacun bouge.
>
> Dans une catégorie de moins de 100 produits notés, le classement n'est pas
> assez solide pour dire un niveau : la pastille reste neutre et seule la note
> s'affiche.

## 4. Classes énergie, badges et action : une grammaire

Une forme, un sens (maquette `06-energie-badges.html`) :

- **Rond** : la note de Nudger, seul porteur des couleurs de niveau.
- **Flèche** : la classe énergie officielle UE, absente du Verdict de la fiche depuis
  GOU-5103 (elle reste dans la section Impact et les caractéristiques). Couleurs UE inchangées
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

## 5. Couleurs de la pastille et contrastes

Mesure : `python3 docs/design/outils/contraste_note.py` (formule WCAG 2.x,
code de sortie 1 si une paire proposée échoue). Seuil 3:1 pour la pastille
(objet graphique), 4,5:1 pour le texte.
Rôles de `couleurs-roles.json` : `score.dot.excellent`, `.good`, `.fair`,
`.poor` et `.unrated` (non noté et neutre), mesurés aussi par `contraste-roles.mjs`.

| Niveau | Clair | sur #FFFFFF | sur #F4F4F4 | Sombre A | sur #0F1A1F (page) | sur #16232A (carte) | sur #1E2D35 (surélevée) |
|---|---|---|---|---|---|---|---|
| excellent | #067A50 | 5,37 | 4,89 | #3CCB8C | 8,51 | 7,73 | 6,82 |
| bon | #4D7C0F | 4,99 | 4,54 | #A3D95B | 10,64 | 9,66 | 8,52 |
| moyen | #B45309 | 5,02 | 4,57 | #F5B544 | 9,74 | 8,85 | 7,81 |
| faible | #B93815 | 5,77 | 5,25 | #F7895E | 7,32 | 6,65 | 5,87 |
| non noté | #667085 | 4,97 | 4,52 | #98A2B3 | 6,86 | 6,23 | 5,50 |
| encre (chiffre, mot) | #101828 | 17,75 | 16,14 | #F8FAFC | 16,90 | 15,35 | 13,54 |

Fonds sombres : surfaces page, carte et surélevée du sombre A retenu (choix 2 A,
[`couleurs.md`](couleurs.md)), mesurées le 07/12 par le même script (GOU-3853) ;
les fonds de l'ancienne palette `dark` ne servent plus. Faible est un rouge brique, pas un rouge d'alerte : il dit "moins bien
classé", pas "danger".

## 6. Décisions de Goulven (07/12/2026)

Numérotation du document `fondations-v0` de GOU-3618 (entre parenthèses, celle du lot C).

| N° | Choix | Décision | Écarté, pour mémoire |
|---|---|---|---|
| 13 (1) | Que dit la couleur de la note ? | **B : le rang dans la catégorie** (sens de l'ImpactScore). 10 % excellents et 10 % faibles dans chaque catégorie, la couleur suit le verdict V2 ; pastille neutre sous 100 produits notés ; cadre toujours écrit ; `positionLevel` exposé aussi en V1 ; couleur qui peut changer d'un batch à l'autre, écrit dans la méthodologie publique (§ 3). | A : seuil fixe sur /20 (15, 12, 8). |
| 14 (2) | Quelle forme, et quelle place sur la fiche v3 ? | **A : pastille ronde**, qui remplace aussi le bloc de note de l'en-tête de la fiche v3, exception au gel, avec le titre en 700 du choix 6 (§ 2). | B : jauge de 4 segments. |

La grammaire de la section 4 (rond, flèche, pilule, bouton) ne dépend pas de
ces choix.

## 7. Maquettes et captures

HTML autonomes (CSS en ligne, images en ligne, police Hanken Grotesk locale
du frontend), clair et sombre, variantes A et B côte à côte (archive des deux
options ; retenues : 13 B et 14 A ; le sombre des maquettes est l'ancienne
palette `dark`) :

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
- L'en-tête de fiche est schématisé autour du bloc de note : seul ce bloc
  change (choix 14).
- Rien n'a été mesuré sur le site : aucun code n'est changé.


PR : https://github.com/open4good/open4goods/pull/4072 (fichiers sous `docs/design/maquettes/note-score/` et `docs/design/outils/`).

