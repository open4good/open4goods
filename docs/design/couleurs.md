# Couleurs par rôle (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Source : lot A de la phase 3 de la DA (GOU-3622) ; décisions de Goulven du 07/12/2026 (document `decisions` de GOU-3618), reportées par GOU-3853. Maquettes, mesures et captures : [`maquettes/couleurs/`](maquettes/couleurs/) ; outils : [`outils/`](outils/). Le mode sombre est dans [`mode-sombre.md`](mode-sombre.md). Ce document remplace `frontend/docs/UX Color Brief.md`.

## Résultat en bref

- **38 rôles de couleur** (plus 7 rôles `chart.*` réservés aux graphiques, règle 8, et 5 rôles `score.dot.*` de la pastille de note, [`note-et-score.md`](note-et-score.md) § 5) en deux thèmes, clair et sombre A (gris-bleu pétrole, choix 2 A), nommés par rôle et pas par teinte. **246 couples mesurés** par script (WCAG 2.x, sur trois thèmes dont le sombre B écarté) : **0 sous le seuil** en clair comme en sombre.
- **Effet sur l'existant** (top 10 de GOU-3579, remesuré le 04/12 en **v1.0.98**, 1440 px) : 357 textes sous le seuil sur 2 446. Avec les rôles de ce lot : **156** restent (−56 %). Avec en plus les teintes de note de la fiche v3 (lot C) : **17** restent (−95 %), tous rattachables à un rôle (voir § 3).
- **Décisions de Goulven (07/12/2026)** : dégradé cyan sur l'accueil **et** le bandeau de catégorie, sous-catégories comprises (choix 1 A, § 4) ; bandeau blanc à filet sur toutes les autres pages (choix 9 A, [`bandeau-en-tete.md`](bandeau-en-tete.md)) ; sombre A gris-bleu pétrole (choix 2 A) ; nouveau logo sombre = forme actuelle avec le dégradé de marque #00DE9F → #00A1C2 (choix 3) ; sombre automatique gardé, livré complet (choix 4). Choix 2 à 4 : [`mode-sombre.md`](mode-sombre.md) § 2.
- **Textes et puces sur le dégradé, mesurés à chaque arrêt** (§ 4.3) : 3 échecs dans la maquette du 04/12 (forme des puces en clair et en sombre, anneau de focus en clair), **0 avec la correction retenue** (contour 1 px de puce, exigé, et anneau de focus en `text.on-gradient`).

## 1. Rôles

Valeur de chaque rôle, et entre parenthèses le **contraste le plus faible** mesuré sur ses fonds réels (texte : 4,5:1 ; composant : 3:1). Source unique : `docs/design/outils/couleurs-roles.json`.

### Texte, liens, action, composants

| Rôle | Clair | Sombre A (gris-bleu pétrole) | Usage |
|---|---|---|---|
| `text.primary` | #004A63 (8,34) | #E9F0F2 (12,05) | titres, corps de texte, prix |
| `text.secondary` | #3B5A65 (6,35) | #B4C4CA (7,73) | sous-titres, caractéristiques, chapô |
| `text.tertiary` | #576B73 (4,79) | #93A7AE (5,54) | mentions, dates, " dès ", compteurs |
| `text.accent` | **#00785F** (4,68) | #00DE9F (7,90) | vert de la marque en texte (" Occasion ", " 4 offres comparées ") |
| `text.link` | #006A86 (5,29) | #67D2EC (7,94) | liens, **soulignés** dans le texte |
| `text.link-visited` | #5B4A8E (6,68) | #C7B8F5 (7,68) | lien visité (articles, guides) |
| `action.bg` / `text.on-action` | #00DE9F / #004A63 (5,53) | idem | bouton principal, comme l'encart d'achat de la fiche v3 |
| `action.bg-hover` | #00CC92 (4,65 avec le texte) | #3DE6B5 (6,10) | survol du bouton principal |
| `action.secondary` | #00785F (4,89) | #00DE9F (7,90) | bouton secondaire : contour et libellé |
| `text.on-gradient` | #002B38 (4,90) | #FFFFFF (7,36) | texte, contour de puce et anneau de focus posés sur le dégradé (§ 4) |
| `text.on-inverse` | #FFFFFF (6,63) | #E9F0F2 (16,15) | pied de page |
| `border.control` | #7D8F96 (3,06) | #6E848D (3,61) | contour de champ, case, interrupteur, puce de filtre |
| `border.subtle` | #DDE3E5 | #2A3B43 | séparateur décoratif (sans seuil) |
| `focus.ring` | #006A86 (5,52) | #67D2EC (7,94) | anneau 2 px, décalé de 2 px, sur tout élément focalisable (sur le dégradé : `text.on-gradient`, § 4.2) |

### Surfaces, états, dégradé

| Rôle | Clair | Sombre A |
|---|---|---|
| `surface.page` (fond de page) | #F4F4F4 | #0F1A1F |
| `surface.card` (carte) | #FFFFFF | #16232A |
| `surface.raised` (carte surélevée, barre du bas) | #FFFFFF + ombre | #1E2D35 |
| `surface.band` (bandeau en aplat) | #E6F6F1 | #143039 |
| `surface.sunken` (champ, recherche) | #EBEEEF | #0B1418 |
| `surface.header` (en-tête) | #FFFFFF | #16232A |
| `surface.inverse` (pied de page) | #00657F | #0B1418 |
| `gradient.start` → `gradient.end` | #00DE9F → #00A1C2 | #00624C → #005670 |
| succès : fond / texte | #E3F5EA / #0B6A3F (5,88) | #113829 / #71E2A8 (8,11) |
| alerte : fond / texte | #FFF1DB / #8A4A00 (6,16) | #3B2A0E / #F6C46C (8,55) |
| erreur : fond / texte | #FDE8E5 / #A3271C (6,23) | #46201C / #FFA195 (7,27) |
| info : fond / texte | #E3F0F8 / #005B8A (6,32) | #0F3045 / #82CBF4 (7,72) |
| note (pastille, teintes de la fiche v3) haute / moyenne / basse | #DCFAE6/#085D3A (7,15) · #FFEAD5/#93370D (6,44) · #FEE4E2/#912018 (7,18) | #053321/#75E0A7 (8,64) · #4E1D09/#FDB022 (7,59) · #55160C/#FDA29B (7,18) |

Les trois niveaux de texte sont **distincts** (aujourd'hui tous à #004A63). Aucun noir pur en sombre. La ligne " note " reprend les teintes de la fiche v3, qui ont servi à mesurer l'existant (§ 3) ; la règle de couleur de la note (rang dans la catégorie, choix 13 B) et les couleurs de la pastille ronde (choix 14), rôles `score.dot.*`, sont dans [`note-et-score.md`](note-et-score.md) § 5.

Écarté, pour mémoire : sombre B, vert-cyan profond (choix 2) ; ses valeurs restent dans `couleurs-roles.json` et dans la matrice (§ 3).

## 2. Règles

1. **#00DE9F et #00A1C2 jamais en texte sur fond clair** (1,76:1 et 3,05:1 sur blanc ; 1,60:1 et 2,78:1 sur #F4F4F4). Le vert en texte passe par `text.accent` (#00785F) ; le cyan en texte par `text.link` (#006A86). En sombre, #00DE9F est permis en texte (7,9 à 10,6:1).
2. **Une seule couleur d'action** : fond #00DE9F, texte #004A63, dans les deux thèmes (le bouton ne change pas de couleur en sombre : repère de marque).
3. Le texte sur la couleur d'action est **foncé** (blanc sur #00DE9F : 1,76:1).
4. **Liens soulignés** dans le texte courant : #006A86 et #004A63 sont proches, la couleur seule ne suffit pas (WCAG 1.4.1). Hors texte (menus, cartes), le contexte suffit.
5. **États toujours avec un libellé et une icône**, jamais la couleur seule ; texte et icône de la même couleur, sur fond teinté.
6. **Focus visible** partout : anneau `focus.ring` 2 px, décalé de 2 px (mesuré contre la surface, pas contre le bouton) ; sur le dégradé, l'anneau prend `text.on-gradient` (§ 4.2).
7. **Dégradé à deux arrêts** #00DE9F → #00A1C2 seulement (sombre A : #00624C → #005670), **sur l'accueil et le bandeau de catégorie (sous-catégories comprises) seulement** (§ 4.1) : le 3ᵉ arrêt actuel #0088D6 fait tomber le texte foncé à 3,92:1 et le blanc à 3,82:1. Tout ce qui est posé sur le dégradé (texte, lien, contour de puce, anneau de focus) prend `text.on-gradient` : #002B38 en clair (4,90:1 au point le plus sombre), #FFFFFF en sombre (7,36:1). Ni opacité, ni deuxième couleur de texte sur le dégradé.
8. Couleurs vives (#5BDB3B, #FFCD90, #FF8479, #A6E242, #00D1CE) réservées aux **graphiques et décors**, jamais au texte.
   Mise en œuvre (GOU-3970) : rôles `chart.*` de `outils/couleurs-roles.json` (`chart.series` #00A1C2 en clair, #00D1CE en sombre ; `chart.good` #5BDB3B ; `chart.bad` #FF8479 ; `chart.event-1` à `-4`) ; les traits neutres (grille, contours) prennent `border.control`. Les graphiques ECharts de la fiche lisent des clés `chart-*` du thème actif par `useChartColors()` ; une étiquette posée sur un graphique prend `text.secondary`. Drapeau éteint, ces clés gardent les anciennes valeurs en dur.

## 3. Matrice de contraste et comparaison avec l'existant

**Matrice des rôles** : `docs/design/maquettes/couleurs/matrice-contrastes.md` (et `roles.html` avec nuanciers), générée par `contraste-roles.mjs` depuis le JSON : 246 couples (82 par thème, dont 74 soumis à un seuil ; le sombre B, écarté, y reste pour mémoire), **0 échec**. Le script sort en code 1 si un couple passe sous son seuil : il peut servir de garde-fou au lot de code.

**Matrice du dégradé** : `docs/design/maquettes/couleurs/matrice-degrade.md`, générée par `contraste-degrade.mjs` : chaque texte et puce du bandeau de catégorie contre chaque arrêt du dégradé, en clair et en sombre A ; résumé et corrections au § 4.3. Code 1 si un couple retenu (v1) passe sous son seuil.

**Sur les maquettes rendues** (sonde de GOU-3579 sur chaque texte, `captures-couleurs.mjs`) : catégorie 60 textes (maquette v1 du 07/12), carte 153, en-tête 54, états 72, à 390 et à 1440 px : **0 sous le seuil**. Les 10 textes posés sur le dégradé (5 par thème) ne sont pas mesurables au pixel ; ils sont couverts par la matrice du dégradé, arrêt par arrêt.

**Sur l'existant** : top 10 de GOU-3579 relevé à nouveau le 04/12/2026 vers 22:04 (Paris) en **v1.0.98** (la v1.0.97 de GOU-3579 n'est plus en ligne), même sonde, 1440 px. Simulation : chaque ancienne couleur prend son rôle, sans nouveau rendu.

| Page | Textes | Échecs actuels | dont #00DE9F | Après rôles du lot (A) | Après rôles + teintes de note fiche v3 (B) |
|---|---|---|---|---|---|
| Fiche Electrolux | 344 | 49 | 13 | 33 | 2 |
| Fiche Philips | 302 | 55 | 9 | 45 | 4 |
| Catégorie TV | 318 | 50 | 25 | 25 | 1 |
| Sous-catégorie 55″ | 333 | 52 | 27 | 25 | 1 |
| Article | 304 | 34 | 24 | 10 | 1 |
| Blog | 69 | 29 | 27 | 1 | 1 |
| Open data | 180 | 13 | 10 | 2 | 1 |
| Open data GTIN | 174 | 13 | 11 | 2 | 1 |
| Accueil | 109 | 17 | 0 | 4 | 4 |
| Recherche | 313 | 45 | 35 | 9 | 1 |
| **Total** | **2 446** | **357** | **181** | **156** | **17** |

Lecture : les chiffres de GOU-3579 (353 sur 2 359, 180 en #00DE9F) se retrouvent à ±4 près en v1.0.98. Les rôles du lot A font disparaître **201 échecs** sur 357 ; les 156 restants sont presque tous des couleurs de note (lot C). Les **17** qui restent après (B) : copyright du pied de page en blanc à 72 % d'opacité (10, un par page → `text.on-inverse` opaque), " Télécharger le PDF " blanc sur #00A1C2 (3 → bouton d'action), deux gris de la fiche Philips (#9E9E9E et #757575 sur #FAFAFA → `text.tertiary`), et les 2 faux échecs connus de l'accueil (titre sur la photo). Tous ont un rôle : appliqués, ils tomberaient à 2 faux échecs.

Méthode simulée : #00DE9F sur fond clair → `text.accent` ; tout texte sur fond #00DE9F → `text.on-action` ; #00A1C2 et #0088D6 sur fond clair → `text.link` ; #004A63 en transparence → `text.tertiary` opaque ; #EEEEEE sur fond clair → `text.secondary` ; (B) #5BDB3B, #FFCD90, #FF8479 en texte → teintes de note de la fiche v3. Fichiers : `mesures/top10-ordinateur-2026-12-04.json`, `mesures/simulation-top10.md`.

## 4. Dégradé cyan : périmètre et contraste par arrêt

**Décision de Goulven (07/12/2026), choix 1 A : dégradé sur l'accueil et sur le bandeau de catégorie.** Avec le choix 9 A, toutes les autres pages prennent le bandeau blanc à filet ([`bandeau-en-tete.md`](bandeau-en-tete.md)).

Écartée, pour mémoire : B, dégradé sur l'accueil seulement et catégories en aplat menthe `surface.band` (recommandation du CTO : catégories sobres comme la fiche v3, tous les textes mesurables au pixel).

### 4.1 Règle de périmètre

| Page | Haut de page |
|---|---|
| Accueil | dégradé |
| Catégorie et sous-catégorie | bandeau de catégorie sur le dégradé (§ 4.2) ; les sous-catégories prennent le même bandeau (réponse de Goulven du 07/12/2026) |
| Comparateur, recherche, pages ImpactScore (y compris la page ImpactScore d'une catégorie, `/{catégorie}/ecoscore`), contenus (articles, guides, pages éditoriales) | bandeau blanc à filet (choix 9 A) |
| Toute autre page, hors fiche produit | bandeau blanc à filet (choix 9 A) |
| Fiche produit v3 | inchangée (gel), sauf deux exceptions acceptées par Goulven : le bloc de note de l'en-tête, remplacé par la pastille ronde (choix 14), et le titre de la fiche en 700 au lieu de 800 (choix 6) ; voir [`note-et-score.md`](note-et-score.md) § 2 |

Le bandeau de catégorie est aujourd'hui un seul composant, `CategoryHero`. `frontend/app/components/pages/CategoryPage.vue` l'affiche pour une catégorie et pour ses sous-catégories : les deux prennent le dégradé (réponse de Goulven du 07/12/2026). `frontend/app/pages/[categorySlug]/ecoscore.vue` l'affiche aussi, pour la page ImpactScore d'une catégorie, qui garde le bandeau blanc à filet (pages ImpactScore, choix 9 A). Le dégradé se choisit donc par page (prop ou variante de `CategoryHero`), jamais dans le composant pour tous ses usages.

Sur une sous-catégorie, le bandeau n'a pas de puces, comme aujourd'hui (`CategoryPage.vue` ne les passe pas) ; le fil d'Ariane ramène à la catégorie. La carte d'information d'une sous-catégorie (`heroBlock`, passée à `CategoryHero` en `right-info-card`) tombe en revanche sur le dégradé : elle n'est ni maquettée ni mesurée ici. Le lot Fondations (GOU-3854) la mesure avant de la livrer, avec la même règle que la puce (fond `surface.card` opaque, contour 1 px `text.on-gradient`). **Mesurée par GOU-3886** (`contraste-degrade.mjs`, [`matrice-degrade.md`](maquettes/couleurs/matrice-degrade.md)) : contour 1 px `text.on-gradient` au plus faible 4,90:1 en clair et 7,36:1 en sombre A ; titre `text.primary` 9,72:1 et 13,92:1, corps `text.secondary` 7,40:1 et 8,94:1, icône `text.accent` 5,45:1 et 9,14:1 sur `surface.card` ; 0 échec.

### 4.2 Bandeau de catégorie sur le dégradé

Modèle commun de [`bandeau-en-tete.md`](bandeau-en-tete.md) (fil d'Ariane, titre, ligne de méta, intro de 2 lignes au plus, puces de sous-catégories), posé sur le dégradé. Maquette : [`maquettes/couleurs/categorie-haut.html`](maquettes/couleurs/categorie-haut.html), captures `captures/categorie-haut-390.png` et `-1440.png` (clair et sombre A sur la même page).

| Élément | Clair | Sombre A |
|---|---|---|
| Fond | `linear-gradient(120deg, #00DE9F, #00A1C2)` | `linear-gradient(120deg, #00624C, #005670)` |
| Fil d'Ariane (liens soulignés, page courante), titre, ligne de méta, intro | `text.on-gradient` #002B38 | `text.on-gradient` #FFFFFF |
| Puce de sous-catégorie | fond `surface.card` #FFFFFF, texte `text.primary` #004A63, contour 1 px `text.on-gradient` #002B38 (exigé) | fond `surface.card` #16232A, texte `text.primary` #E9F0F2, contour 1 px `text.on-gradient` #FFFFFF (exigé) |
| Puce active (" Tous " sur une catégorie) | fond `text.on-gradient` #002B38, texte `surface.card` #FFFFFF | fond `text.on-gradient` #FFFFFF, texte `surface.card` #16232A |
| Anneau de focus | 2 px `text.on-gradient`, décalé de 2 px | idem |

L'accueil n'est pas maquetté ici : ses textes en `text.on-gradient` relèvent des mêmes mesures ; tout autre élément posé sur son dégradé (champ, bouton, image) se mesure de la même façon, arrêt par arrêt, dans le lot qui le dessine.

### 4.3 Contraste à chaque arrêt

Un texte posé sur un dégradé ne se mesure pas au pixel : chaque couleur de premier plan est calculée contre **chaque arrêt**, le début, le milieu et la fin, par `contraste-degrade.mjs` (formule WCAG 2.x, la même que `contraste-roles.mjs`). Seuils : 4,5:1 pour le texte courant, 3:1 pour le grand texte (titre de 28 à 40 px en 700) et pour les éléments graphiques (forme de puce, anneau de focus).

- **Milieu** : moyenne sRGB des deux arrêts, arrondie à l'entier par canal, car un dégradé CSS écrit en hexadécimal s'interpole en sRGB : #00C0B1 en clair (191,5 et 176,5 arrondis à 192 et 177), #005C5E en sombre (exact). Contrôle sur la capture à 1440 px : le centre du dégradé est rendu #00BFB0 en clair (Chromium arrondit vers le bas ; #002B38 y fait 6,47:1 au lieu de 6,54) et #005C5E en sombre.
- **Balayage** : le script mesure aussi 101 points du dégradé ; le pire cas tombe sur un arrêt d'extrémité (#00A1C2 en clair pour le texte foncé, #00624C en sombre pour le blanc) : la luminance varie dans un seul sens le long de chaque dégradé.
- `v0` : la maquette du 04/12 telle quelle (puces blanches à 92 % sans contour en clair, `surface.card` sans contour en sombre ; anneau `focus.ring`). `v1` : le bandeau retenu (§ 4.2).

| Élément (couleur clair / sombre) | Seuil | Clair #00DE9F | Clair #00C0B1 | Clair #00A1C2 | Sombre #00624C | Sombre #005C5E | Sombre #005670 | Résultat |
|---|---|---|---|---|---|---|---|---|
| Titre h1, `text.on-gradient` (#002B38 / #FFFFFF) | 3 | 8,52 | 6,54 | 4,90 | 7,36 | 7,80 | 8,19 | ok |
| Fil d'Ariane (liens et page courante), ligne de méta, intro, `text.on-gradient` | 4,5 | 8,52 | 6,54 | 4,90 | 7,36 | 7,80 | 8,19 | ok |
| v0 : forme de la puce contre le dégradé (blanc à 92 % / #16232A, sans contour) | 3 | **1,66** | **2,13** | **2,79** | **2,18** | **2,06** | **1,96** | **échec** |
| v0 : texte de la puce (#004A63 sur blanc à 92 % / #E9F0F2 sur #16232A) | 4,5 | 9,17 | 9,06 | 8,90 | 13,92 | 13,92 | 13,92 | ok |
| v0 : anneau de focus `focus.ring` (#006A86 / #67D2EC) | 3 | 3,51 | **2,69** | **2,02** | 4,21 | 4,46 | 4,68 | **échec** en clair |
| v1 : contour 1 px de la puce, `text.on-gradient` | 3 | 8,52 | 6,54 | 4,90 | 7,36 | 7,80 | 8,19 | ok |
| v1 : texte de la puce, `text.primary` sur `surface.card` | 4,5 | 9,72 | 9,72 | 9,72 | 13,92 | 13,92 | 13,92 | ok |
| v1 : puce active, fond `text.on-gradient` contre le dégradé | 3 | 8,52 | 6,54 | 4,90 | 7,36 | 7,80 | 8,19 | ok |
| v1 : puce active, texte `surface.card` sur `text.on-gradient` | 4,5 | 14,97 | 14,97 | 14,97 | 16,06 | 16,06 | 16,06 | ok |
| v1 : anneau de focus, `text.on-gradient` | 3 | 8,52 | 6,54 | 4,90 | 7,36 | 7,80 | 8,19 | ok |

Bilan : 24 couples (élément × thème), 72 mesures aux arrêts. **3 échecs en v0, 0 en v1.** Avec la carte de sous-catégorie ajoutée par GOU-3886 : 32 couples, 96 mesures, toujours 0 échec en v1. Détail par élément et par thème : [`maquettes/couleurs/matrice-degrade.md`](maquettes/couleurs/matrice-degrade.md).

**Corrections retenues** (mesurées dans le tableau) :

1. **Puce** : contour 1 px `text.on-gradient` ; au plus faible 4,90:1 en clair (contre #00A1C2) et 7,36:1 en sombre (contre #00624C), au lieu de 1,66:1 et 1,96:1 sans contour. Fond opaque `surface.card` au lieu du blanc à 92 %, pour que le texte de la puce se mesure sur un fond fixe (9,72:1 en clair, 13,92:1 en sombre). Le contour est **exigé** (Goulven, 07/12/2026), même si WCAG 1.4.11 exempte un bouton identifié par son libellé : la forme de chaque puce posée sur le dégradé tient 3:1 contre chaque arrêt, et le contour distingue la puce de la puce active.
2. **Anneau de focus** : `text.on-gradient` au lieu de `focus.ring` sur le dégradé ; au plus faible 4,90:1 en clair au lieu de 2,02:1. En sombre, `focus.ring` (#67D2EC) passait déjà (4,21:1) ; `text.on-gradient` (7,36:1) garde une seule règle pour les deux thèmes.

Écartée, mesure à l'appui : **déplacer l'arrêt** pour que la puce blanche sans contour passe 3:1. Le blanc pur n'atteint 3:1 que sur un fond de luminance relative 0,30 au plus ; #00DE9F est à 0,55 et #00A1C2 à 0,29 (3,05:1 avec le blanc pur, 2,79:1 avec le blanc à 92 %). Il faudrait assombrir l'arrêt de départ jusqu'à la luminance de #00A1C2, ce qui retire le vert de la marque du dégradé. Un voile sous les puces n'est pas proposé : le contour corrige sans toucher au dégradé.

## 5. Accord avec le brief couleur et `palettes.ts` (aucun des deux n'est modifié ici)

### Écarts relevés

| Source | Ce qui est écrit | Constat mesuré | Règle retenue |
|---|---|---|---|
| Brief, " Typography & Contrast " | texte blanc sur les fonds primaires | blanc sur #00DE9F : 1,76:1 ; le code a déjà tranché `on-primary: #004A63` (5,53:1) | texte foncé sur l'action (règle 3) |
| Brief, greens | `#008879` pour texte et icônes sur fond clair | 4,38:1 sur blanc, 3,98:1 sur #F4F4F4 : sous 4,5 | `text.accent` #00785F |
| Brief, info | `#00D1CE` pour des liens | 1,91:1 | `text.link` #006A86 |
| Brief, états | focus `#0088D6` ; erreur `#FF8479` | 3,48:1 sur #F4F4F4 ; #FF8479 en texte 2,38:1 | `focus.ring` #006A86 ; erreur texte #A3271C sur #FDE8E5 |
| Brief, graphiques | positif #5BDB3B, alerte #FFCD90 | employés comme couleurs de note en texte (1,80:1 et 1,46:1, problème 2) | réservés aux graphiques (règle 8) ; note : [`note-et-score.md`](note-et-score.md) |
| Brief, dégradé | " gradients for large surfaces or hero sections " | sur le comparateur, il remplit le premier écran | accueil et bandeau de catégorie seulement (§ 4.1) |
| Brief, " adjust luminance, not hue " | sombre par la luminance | palette `dark` bleue générique (#90CAF9, #1E3A8A) | sombre A, gris-bleu pétrole dérivé de la marque |
| `palettes.ts` | palette `light` | inutilisée (le clair lit `nudger`) et en retard sur `nudger` (sans `on-*`) | une seule palette claire au lot de code (fait : `light`, `nudger` et `dark` retirées par GOU-4552) |
| `palettes.ts` | 14 fonds nommés | 11 à #F4F4F4, 3 à #FFFFFF : les noms ne disent rien de l'usage | 7 surfaces par rôle |
| `palettes.ts` | 3 niveaux de texte | tous #004A63 | 3 niveaux distincts |

### Correspondance ancien → nouveau rôle (palette `nudger`, clair)

La palette `nudger` a été retirée par GOU-4552, avec `light` et `dark` : `nudger-v1` et `dark-v1` sont les seuls thèmes. Le tableau garde les valeurs de l'ancienne palette pour retrouver le rôle d'une ancienne clé.

| Variable actuelle | Valeur | Nouveau rôle |
|---|---|---|
| `primary` | #00DE9F | `action.bg` (fond seulement) ; en texte → `text.accent` |
| `secondary` | #00A1C2 | `gradient.end`, décor ; en texte → `text.link` |
| `accent`, `error`, `red` | #FF8479 | `state.error.*` (#A3271C sur #FDE8E5) ; #FF8479 → graphiques |
| `info` | #0088D6 | `state.info.*` (#005B8A sur #E3F0F8) ; focus → `focus.ring` |
| `success`, `green` | #5BDB3B | `state.success.*` (#0B6A3F sur #E3F5EA) ; #5BDB3B → graphiques |
| `warning` | #FFCD90 | `state.warning.*` (#8A4A00 sur #FFF1DB) |
| `hero-gradient-start` / `-mid` / `-end` | #00DE9F / #00A1C2 / #0088D6 | `gradient.start` / `gradient.end` (arrêt #0088D6 retiré) |
| `hero-overlay-strong`, `hero-overlay-soft`, `hero-pill-on-dark` | #FFFFFF | `text.on-gradient` (#002B38) ; puces `surface.card` à contour `text.on-gradient` (§ 4.2) |
| `surface-default` | #F4F4F4 | `surface.page` |
| `surface-muted`, `surface-muted-contrast`, `surface-ice-050`, `surface-ice-100` | #F4F4F4 | `surface.page` ou `surface.sunken` selon l'usage |
| `surface-primary-050` à `-120`, `surface-callout-start` / `-end` | #F4F4F4 | `surface.band` |
| `surface-alt`, `surface-glass` | #FFFFFF | `surface.card` |
| `surface-glass-strong` | #FFFFFF | `surface.raised` |
| `border-primary-strong` | #00A1C2 | `border.control` (champs) ou `border.subtle` (décor) |
| `shadow-primary-600` | #00A1C2 | ombre neutre (échelle de [`echelles.md`](echelles.md)) |
| `text-neutral-strong` / `-secondary` / `-soft` | #004A63 ×3 | `text.primary` / `text.secondary` / `text.tertiary` |
| `text-on-accent` | #FFFFFF | `text.on-action` (#004A63) |
| `accent-primary-highlight`, `accent-callout` | #00A1C2 | `text.link` en texte ; filet de `surface.band` → `action.bg` |
| `accent-supporting` | #00DE9F | `action.bg` ou `text.accent` |
| `on-primary` | #004A63 | `text.on-action` (inchangé) |
| `on-accent` | #004A63 | `surface.card` : texte sur `accent` (= `state.error.text`), 7,33:1 en clair, 8,24:1 en sombre ; #004A63 sur #A3271C ferait 1,33:1 |
| `on-secondary` | #FFFFFF | `text.on-gradient` : texte sur `secondary` (= `gradient.end`), 4,90:1 en clair, 8,19:1 en sombre ; le blanc ferait 3,05:1 |
| `impact-score-active` / `-inactive`, `impact-tone-*` | | `score.*` : composant de note de [`note-et-score.md`](note-et-score.md) |
| `energy-class-a` à `-g` | couleurs réglementaires UE | inchangées : [`note-et-score.md`](note-et-score.md) § 4 |
| `chart-range-bar` | #00A1C2 | graphiques, inchangé (3,05:1 sur blanc) |
| (absent) pied de page #00657F | | `surface.inverse` + `text.on-inverse` |

La palette `dark` est remplacée en entier par le sombre A, gris-bleu pétrole (choix 2 A).

## 6. Décisions de Goulven (07/12/2026)

Numérotation du document `fondations-v0` de GOU-3618.

| N° | Choix | Décision | Écarté, pour mémoire |
|---|---|---|---|
| 1 | Périmètre du dégradé cyan | **A : accueil et bandeau de catégorie** ; bandeau blanc à filet ailleurs (§ 4) | B : accueil seulement, catégories en aplat menthe |
| 2 à 4 | Teinte du sombre, logo sombre, sombre automatique | voir [`mode-sombre.md`](mode-sombre.md) § 2 | |

Choix techniques du lot A, pris sans décision de Goulven : #004A63 gardé comme texte principal (8,34:1 au plus faible) ; lien visité violet (#5B4A8E) ; `surface.page` gardé à #F4F4F4.
