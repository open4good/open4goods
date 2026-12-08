# Typographie : graisses, échelle, police de titre (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Statut : **v1**. Source : lot B de la phase 3 de la DA (GOU-3623) ; Goulven a tranché les choix 5 à 8
le 07/12/2026 (document `decisions` de GOU-3618, reportés par GOU-3853 ; liste en fin de document).
Choix 5 et 6 appliqués au site par GOU-3881 (police variable 400 à 700 et son italique, repli
ajusté, graisses 400, 600 et 700, hors drapeau) ; le choix 7 (échelle) est codé par GOU-3882
(hors drapeau, classes v3 migrées en deux tranches) et étendu aux tailles par défaut des
composants Vuetify par GOU-3939 ; le choix 8 n'ajoute aucune police.

Mesures du 04/12/2026 sur `main` @ `289040c0b` (accueil, catégorie, article), complétées
le 07/12/2026 sur `main` @ `78a10070a` (sous-catégorie, fiche produit) : les cinq gabarits de GOU-3579.

## En bref

- Le site ne charge que Hanken Grotesk **Regular** (28,3 Kio, non sous-ensemblé) et l'italique
  (32,0 Kio) : les 475 graisses de 500 à 900 demandées par le code sont **simulées** par le navigateur.
- **Retenu (choix 5 A) : Hanken Grotesk variable** (un fichier, axe 400 à 700, latin + latin-ext) :
  **27,2 Kio, moins que le Regular actuel**, pour toutes les graisses. LCP et CLS inchangés à la
  précision de la mesure sur les cinq gabarits (+0,07 à +0,15 s sur l'article et la fiche, dans
  l'écart entre passages). Les statiques (B) déplacent la mise en page : CLS 0,21 sur la
  sous-catégorie.
- **3 graisses** (choix 6) au lieu de 11 valeurs : 400 (texte), 600 (titres 3, libellés, boutons),
  700 (titres 1 et 2, prix, notes).
- **Échelle de 7 niveaux** (display, titres 1 à 3, corps, petit, légende), fluide entre 390 et
  1440 px (choix 7 A), rattachée aux classes typographiques de Vuetify 4. Les 195 classes `text-h*`,
  `text-body-*`, `text-caption` du code **n'ont aujourd'hui aucun effet** (Vuetify 4 a renommé ces
  classes et la famille `typography` est désactivée).
- **Police de titre : aucune, Hanken Grotesk seule (choix 8).** Écartées, pour mémoire : Source
  Serif 4 (32 Kio, +0,25 s de LCP sur l'article et +0,48 s sur la fiche produit) et Bricolage
  Grotesque (27 Kio, +0,39 s sur l'article).

## 1. Graisses réelles : deux variantes chiffrées

Fichiers produits par [`outils/polices-typo.py`](outils/polices-typo.py) depuis les sources OFL de
google/fonts (Hanken Grotesk 3.013, la version servie aujourd'hui), sous-ensemble latin + latin-ext
(plages Unicode de Google Fonts), fonctions OpenType par défaut plus `tnum`, `lnum`, `case`, sans
hinting.

| Fichier (woff2) | Poids | Rôle |
|---|---|---|
| Actuel : `HankenGrotesk-Regular.woff2` (non sous-ensemblé) | 28,3 Kio | 400, préchargé |
| Actuel : `HankenGrotesk-Italic.woff2` | 32,0 Kio | italique 400 |
| **A** : `HankenGrotesk-var-400-700.woff2` | **27,2 Kio** | 400 à 700, préchargé |
| A (mesurée) : axe 400 à 800 | 27,7 Kio | idem, garde 800 |
| A, latin seul (sans latin-ext) | 22,0 Kio | si l'on renonce aux langues d'Europe centrale |
| A : italique variable 400 à 700 | 27,9 Kio | non préchargé |
| **B** : statiques 400 / 600 / 700 | 15,6 + 16,0 + 16,0 = 47,6 Kio | 400 préchargé |
| B : italique 400 statique | 16,1 Kio | non préchargé |

Bilan par page (transfert de polices mesuré par Lighthouse, page qui affiche de l'italique) :
actuel 60 Kio, **A 56 Kio**, B 64 Kio. Chemin critique (police préchargée) : actuel 28,3 Kio,
A 27,7 Kio, B 15,6 Kio.

Stratégie de chargement commune :
- `font-display: swap` ; préchargement de la seule police romaine (A : le fichier variable ;
  B : le 400). L'italique et les autres graisses ne sont pas préchargés.
- `src` en woff2 seul (les `.woff`, `.ttf`, `.eot` de `_fonts.sass` ne servent à aucun navigateur
  ciblé).
- **Repli ajusté** pour un CLS nul au remplacement : `@font-face` "Hanken Grotesk repli" sur
  `local("Arial")` avec `size-adjust: 100.94%; ascent-override: 99.07%; descent-override: 30.02%;
  line-gap-override: 0%`, et sur `local("Roboto")` avec `101.16% / 98.85% / 29.95% / 0%`
  (méthode capsize / fontaine, calcul dans le script). Pile : `"Hanken Grotesk", "Hanken Grotesk
  repli", sans-serif`.

### Effet sur le LCP (protocole de GOU-3579)

Lighthouse 12.8.2, profil mobile par défaut (4G lente simulée, processeur ×4), Chromium 1254,
Plausible et Hotjar bloqués, médiane de 3 passages (5 pour l'article), 04/12/2026 entre 22:35 et
23:00. **Build local** de `main` (`pnpm build`, serveur Nitro), front-api remplacée par le stub de
la CI (`tests/ci/stub-front-api.mjs`). Un seul build sert toutes les variantes : un mandataire
([`outils/mesure-polices.mjs`](outils/mesure-polices.mjs)) remplace dans la CSS les `@font-face`
de Hanken Grotesk et dans le HTML le préchargement. La base "actuel" est servie par le même
mandataire (mêmes fichiers que le site) pour comparer à chemin égal.

| LCP médian (passages) | Accueil `/` | Catégorie `/televiseurs` | Article `quelle-taille-de-tv...` |
|---|---|---|---|
| Actuel | 1,50 s (1,66 · 1,50 · 1,49) | 1,63 s (1,52 · 1,63 · 1,64) | 3,54 s (3,50 · 3,54 · 3,49 · 3,85 · 3,67) |
| A variable | 1,49 s (±0) | 1,64 s (±0) | 3,69 s (**+0,15**) |
| B statiques | 1,49 s (±0) | 1,63 s (±0) | 3,63 s (+0,09) |
| A + titre Source Serif 4 | 1,48 s (±0) | 1,64 s (±0) | 3,79 s (**+0,25**) |
| A + titre Bricolage | 1,63 s (+0,13) | 1,63 s (±0) | 3,93 s (**+0,39**) |

| CLS max des passages | Accueil | Catégorie | Article |
|---|---|---|---|
| Actuel, A, titres | 0 | < 0,001 | 0 |
| B statiques | 0,001 | 0,001 | **0,027** |

Lecture :
- Élément LCP : le h1 de l'accueil, l'intro de la catégorie (textes, peints dans la police de
  repli grâce à `swap`), l'image de une de l'article.
- Sur l'accueil et la catégorie, la police ne change pas le LCP. Sur l'article, l'image de une se
  partage le débit simulé (1,6 Mbit/s) avec les polices : ≈ 5 ms par Kio chargé avant elle. A et B
  restent dans l'écart entre passages de la base (3,49 à 3,85 s) ; les polices de titre en sortent.
- B a un CLS de 0,027 sur l'article : le 600 et le 700, non préchargés, arrivent après la première
  peinture. A n'a pas ce défaut (un seul fichier pour toutes les graisses).
- Ce Chromium n'a ni Arial ni Roboto : le repli ajusté n'a pas joué, le CLS réel sera au plus
  celui mesuré.
- Valeurs absolues bien plus basses qu'en prod (7 à 10 s) : pas de latence serveur ni de rendu de
  produits avec le stub. Seuls les écarts entre variantes comptent. Fiche produit, recherche et
  comparateur non mesurés (404 ou vides avec le stub, comme pour GOU-3589).

#### Complément du 07/12 : sous-catégorie et fiche produit

Les deux gabarits de GOU-3579 manquants. Même outillage, build local de `main` @ `78a10070a`. La
fiche produit ne s'affiche pas avec le seul stub de la CI : le stub
[`outils/stub-front-api-etendu.mjs`](outils/stub-front-api-etendu.mjs) lui ajoute le produit et sa
catégorie, enregistrés le 07/12 par [`outils/enregistrer-fixture.py`](outils/enregistrer-fixture.py)
depuis les relais publics de nudger.fr (deux requêtes). Les grilles de produits liés restent vides,
comme sur la catégorie. Pages : `/televiseurs/televiseur-55-pouces` et la fiche du lave-vaisselle
Electrolux E62LB200S (`/lave-vaisselles/7333394145372-...`, la plus cliquée selon GOU-3579). Statiques
de B régénérées par `polices-typo.py` (±0,2 Kio par rapport au 04/12, même version 3.013) ; autres
fichiers identiques à ceux du 04/12.

L'hôte était chargé (charge moyenne de 7 à 16 pour 12 cœurs, job de CI en cours). Les variantes ont
donc été mesurées en **tours alternés** (chaque tour passe les cinq variantes à la suite) : 5 tours
sur la fiche, 3 sur la sous-catégorie, plus une première série de 3 passages par variante sur la
sous-catégorie, comptée dans la médiane (6 passages).

| LCP médian (passages) | Sous-catégorie (6 passages) | Fiche produit (5 passages) |
|---|---|---|
| Actuel | 1,63 s (1,62 à 3,71) | 6,93 s (6,72 · 6,25 · 7,20 · 7,34 · 6,93) |
| A variable | 1,71 s (+0,08) | 7,01 s (+0,07) |
| B statiques | 1,96 s (+0,33) | 6,85 s (−0,09) |
| A + titre Source Serif 4 | 1,84 s (+0,21) | 7,42 s (**+0,48**) |
| A + titre Bricolage | 1,77 s (+0,14) | 6,97 s (+0,04) |

| CLS max des passages | Sous-catégorie | Fiche produit |
|---|---|---|
| Actuel, A | < 0,001 | 0 |
| B statiques | **0,214** (0,077 et 0,214 sur 2 passages sur 6) | 0,002 |
| Titres | **0,24** sur 1 passage sur 6 (charge de 15), < 0,001 sinon | 0 |

Lecture :
- Élément LCP : l'intro de la sous-catégorie (texte peint dans la police de repli), l'**image
  principale** de la fiche (préchargée, ≈ 3,2 s de chargement en 4G lente simulée). En prod,
  GOU-3579 relevait l'affiche de la vidéo de la galerie.
- Sous-catégorie : la police ne peut pas retarder un texte peint en repli ; les écarts (+0,08 à
  +0,33 s) viennent des passages aberrants (2,2 à 12,7 s) dus à la charge, présents dans toutes les
  variantes, base comprise.
- Fiche : l'image partage le débit avec les polices, comme l'image de une de l'article. A, B et
  Bricolage restent dans l'écart entre passages de la base (6,25 à 7,34 s). Source Serif 4 fait
  +0,48 s, dans le même sens que sur l'article (+0,25 s), au bord du bruit.
- **B confirme son défaut de mise en page** : 0,21 sur la sous-catégorie (seuil "bon" de Google :
  0,1), après 0,027 sur l'article. Les polices de titre, sans repli ajusté, ont déplacé les titres
  une fois sous forte charge : il faudrait leur calculer un repli comme pour Hanken.
- Valeurs absolues sans rapport avec la prod (10,3 s sur la fiche selon GOU-3579) : pas de latence
  de front-api, grilles vides. Seuls les écarts comptent, à ±0,5 s près sur la fiche dans ces
  conditions de charge.

**Décision de Goulven (07/12/2026), choix 5 : A, police variable**, axe 400 à 700 (27,2 Kio).
Écartée, pour mémoire : B, trois statiques 400 / 600 / 700. Moins d'octets qu'aujourd'hui, une requête,
aucun CLS, toutes les graisses, LCP inchangé sur les cinq gabarits ; B ne gagne que sur le chemin
critique (−12 Kio) et le reperd en CLS (jusqu'à 0,21) et en requêtes.

## 2. Inventaire des graisses demandées

[`outils/inventaire-typo.py`](outils/inventaire-typo.py) sur `frontend/app/` (une occurrence = une
ligne de source : `font-weight` en CSS/Sass/style, classes `font-weight-*`) :

| Graisse | Occurrences | Zones principales | Retenu (choix 6) |
|---|---|---|---|
| 700 | 210 | product 50, shared 31, domains 22, category 19 | 700 |
| 600 | 191 | product 50, category 27, shared 24, domains 21 | 600 |
| 500 | 49 | shared 14, product 13, category 7 | 400 (texte, méta) ou 600 (libellé, onglet) |
| 800 | 18 | product 12 (titre de fiche), shared 2 | 700 |
| 900, 850, 650, `bolder` | 3 + 1 + 1 + 2 | home, nudge-tool, shared, category | 700, 700, 600, 700 |
| 400 | 2 | product | 400 |

Total 479 (l'audit en comptait ≈ 390 hors classes `font-weight-*`). Tailles : **104 valeurs
distinctes** de `font-size` sur 539 déclarations (`0.95rem` 68 fois, `0.85rem` 53, `0.9rem` 43,
`1.05rem` 30...), à ramener aux 7 niveaux ci-dessous.

Réduction retenue à **3 graisses** (choix 6) : 400, 600, 700. La fiche produit v3 (référence) y perd
son titre en 800, rendu en 700 : écart visible seulement côte à côte (spécimen). C'est la deuxième
exception au gel de la fiche v3, avec la pastille de note (choix 14), acceptée par Goulven le
07/12/2026. Une règle de lint ([`lint.md`](lint.md)) refusera toute autre valeur. Écarté, pour mémoire : 4 graisses
(garder 500 ou 800).

## 3. Échelle typographique (7 niveaux)

| Niveau | Mobile 390 px | Bureau 1440 px | Interligne | Graisse | Valeur fluide (choix 7 A) | Vuetify 4 | Remplace (v3, sans effet aujourd'hui) |
|---|---|---|---|---|---|---|---|
| Display | 32 px | 52 px | 1,1 | 700 | `clamp(2rem, 1.5357rem + 1.9048vw, 3.25rem)` | `text-display-medium` | - |
| Titre 1 | 28 px | 40 px | 1,2 | 700 | `clamp(1.75rem, 1.4714rem + 1.1429vw, 2.5rem)` | `text-headline-large` | `text-h3` (2) |
| Titre 2 | 22 px | 28 px | 1,25 | 700 | `clamp(1.375rem, 1.2357rem + 0.5714vw, 1.75rem)` | `text-headline-small` | `text-h4` (18) |
| Titre 3 | 18 px | 20 px | 1,35 | 600 | `clamp(1.125rem, 1.0786rem + 0.1905vw, 1.25rem)` | `text-title-large` | `text-h5` (13), `text-h6` (17), `text-subtitle-1` (19) |
| Corps | 16 px | 16 px | 1,5 | 400 | `1rem` | `text-body-large` | `text-body-1` (35) |
| Petit | 14 px | 14 px | 1,45 | 400 (600 pour libellés et boutons) | `0.875rem` | `text-body-medium`, `text-label-large` | `text-body-2` (43), `text-subtitle-2` (3), `text-button` (1) |
| Légende | 12 px | 12 px | 1,35 | 400 | `0.75rem` | `text-body-small` | `text-caption` (41), `text-overline` (3) |

- Rapport ≈ 1,2 sur mobile, ≈ 1,3 sur bureau ; rien sous 12 px ; pas de capitales forcées
  (`text-overline` disparaît). Titres 1 et 2 à −0,015 et −0,01 em d'approche.
- **Retenu (choix 7 A), fluide** : `clamp()` entre 390 et 1440 px pour display et titres 1 à 3 ; corps, petit et
  légende fixes. Pas de saut entre mobile et bureau (tablettes), aucune media query, forme déjà
  employée dans le code (72 `font-size: clamp(...)`). Le maximum ne dépasse pas 2,5 fois le minimum : le zoom à
  200 % (WCAG 1.4.4) reste possible, à vérifier dans le lot.
- Écarté, pour mémoire : B, paliers (valeur mobile sous 960 px, point `md` de Vuetify, valeur
  bureau au-dessus ; un saut de taille à 960 px).
- Mise en œuvre (GOU-3882) : dans `vuetify-settings.scss`, la famille `typography` est réactivée
  avec ces 7 niveaux (plus `text-label-large`), sans `font-family` (la police est héritée) ni
  variantes de point d'arrêt ; les 7 autres styles Material ne sont pas générés. Les paires v3
  `text-h4 text-md-h3` et `text-h5 text-md-h4` prennent la classe du grand écran, l'échelle étant
  fluide. Ces classes n'ayant aucun effet avant, leur migration change le rendu : captures
  avant/après en revue.
- Fiche v3 (`components/product`, GOU-3934) : ses classes v3 sont retirées sans remplacement
  (décision de Goulven du 08/12), sans changement de rendu.
- Tailles par défaut des composants Vuetify (GOU-3939) : `$typography`, d'où Vuetify tire les
  classes `text-*` et les tailles de ses composants, est construit depuis ces 7 niveaux dans
  `vuetify-settings.scss`. Titre de carte et d'état vide : titre 3 (au lieu de 22 px en 400) ; texte
  de carte, sous-titre de liste, snackbar, tableau : petit ; titre de liste, champ : corps ; bouton,
  onglet : petit en 600 ; puce : petit (graisse 400 de Vuetify). Les 7 styles Material hors échelle
  sont ramenés au niveau voisin (`label-small`, 11 px, passe à 12 px). Écarts au rôle Material,
  fixés à part : titre d'alerte en titre 3 (et non titre 2), titre de barre d'outils en titre 3,
  titre de panneau d'accordéon en corps (au lieu de 15 px), titre de liste `nav` en petit (au lieu
  de 13 px), puces et boutons `x-small` à 12 px (au lieu de 10 px, `main.sass`). Interlettrage
  `normal` partout sauf titres 1 et 2. Sur la fiche v3, deux titres de carte et deux puces changent
  (écart listé en revue). Tableau complet et captures : PR de GOU-3939.
- Garde-fous (GOU-3938) : dans `frontend/tests/vuetify-utilities.spec.ts`, `TYPE_LEVELS` (GOU-3939)
  fige taille (`clamp()` compris), graisse, interligne et interlettrage de chaque niveau, et un test
  échoue sur toute classe v3 (`text-h1` à `text-h6`, `text-body-1`, `text-body-2`, `text-caption`,
  `text-overline`, `text-subtitle-*`, `text-button`) dans `frontend/app`. Un changement d'échelle met
  à jour ce tableau et `TYPE_LEVELS` ensemble.
- Jetons CSS (GOU-3969) : `--font-size-display`, `--font-size-title-1` à `-3`, `--font-size-body`,
  `--font-size-small` et `--font-size-caption`, dans `base/_tokens.sass`, pour les feuilles de style des
  composants (`font-size: var(--font-size-small)`). Ils valent les tailles de ce tableau ; le même test
  de `vuetify-utilities.spec.ts` le vérifie. Une taille en dur passe au niveau le plus proche (écart
  cumulé à 390 et à 1440 px), à égalité le niveau inférieur.
- Article : corps à 16 px / 1,5, colonne de 68 caractères au plus.

## 4. Police de titre : Hanken Grotesk seule (choix 8)

Les deux candidates mesurées, pour mémoire : libres (OFL), auto-hébergées, appliquées aux `h1` et
`h2` (display, titres 1 et 2) ; titre 3 et texte restaient en Hanken Grotesk.

| | Source Serif 4 (600, taille optique 32) | Bricolage Grotesque (700, taille optique 36) |
|---|---|---|
| Poids ajouté | 32,4 Kio (variable 600-700 : 52,5 Kio) | 27,1 Kio (variable 600-800 : 45,5 Kio) |
| LCP article / fiche / accueil / catégorie | +0,25 s / +0,48 s / ±0 / ±0 | +0,39 s / +0,04 s / +0,13 s / ±0 |
| CLS | 0 ; 0,24 une fois sous forte charge (sans repli ajusté) | idem |
| Ton | presse, éditorial : "expert", "indépendant" | affiche, militant : "engagé", risque "gadget" (pièges à encre, formes irrégulières) |
| Avec la fiche produit v3 | rupture (la fiche reste en Hanken) | proche de Hanken, différence peu lisible |

**Décision de Goulven (07/12/2026), choix 8 : Hanken Grotesk seule**, aucune deuxième famille. Les
vraies graisses et l'échelle donnent déjà la hiérarchie sans octet de plus, et la fiche produit v3
(référence) reste homogène avec le reste du site.

Écartées, pour mémoire : Source Serif 4 sur les titres des pages éditoriales (ton presse, +32 Kio,
+0,25 s de LCP sur l'article, +0,48 s sur la fiche) ; Bricolage Grotesque (ton affiche, +0,39 s sur
l'article, risque " gadget ").

## 5. Maquettes

Dossier [`maquettes/typographie/`](maquettes/typographie/), généré par
[`outils/maquettes-typo.py`](outils/maquettes-typo.py) (HTML autonomes, CSS inline, polices
locales sous `polices/` avec leur licence OFL) ; captures 390 et 1440 px dans `captures/` par
[`outils/captures-maquettes.mjs`](outils/captures-maquettes.mjs).

- `specimen-echelle.html` : les 7 niveaux, les graisses simulées et réelles côte à côte, les trois
  polices de titre, les contrastes.
- `categorie-<variante>.html` et `article-<variante>.html` : la page `/televiseurs` et l'article
  "Quelle taille de TV", variantes `0-actuel` (gras simulés), `a-hanken`, `b-source-serif`,
  `c-bricolage` ; `comparatif-categorie.html` et `comparatif-article.html` les montrent côte à côte
  à 390 px.
- Données : produits de nudger.fr lus dans `products-moustik` le 04/12/2026 (TV : Nevir
  NVR-8430-32WBT 14,9/20, Philips 32PFS6908/12 14,2/20, LG OLED88Z29LA 8,6/20... ; lave-linge et
  lave-vaisselle dans le spécimen) ; textes de la catégorie et de l'article tels qu'en prod.
- Contrastes des couleurs de texte des maquettes, calculés par le générateur (WCAG 2.x) : de 4,96:1
  (texte du bandeau sur #00A1C2) à 17,75:1, tous au-dessus de 4,5:1. Couleurs provisoires : leur
  rôle relève du lot A (GOU-3622).

## Décisions de Goulven (07/12/2026)

Numérotation du document `fondations-v0` de GOU-3618 (entre parenthèses, celle du lot B).

| N° | Choix | Décision | Écarté, pour mémoire |
|---|---|---|---|
| 5 (1) | Comment charger les vraies graisses ? | **A, police variable** : 27 Kio, une requête, toutes les graisses, LCP et CLS inchangés. | B, trois fichiers statiques (48 Kio en trois requêtes, CLS 0,027 sur l'article et 0,21 sur la sous-catégorie). |
| 6 (2) | Combien de graisses ? | **3 : 400, 600, 700** ; le titre de fiche passe de 800 à 700 (exception au gel de la fiche v3, acceptée). | 4 : garder 500 ou 800 (+0,5 Kio, une valeur de plus au lint). |
| 7 (3) | Échelle : fluide ou à paliers ? | **A, fluide `clamp()`** : 7 niveaux, tailles continues, pas de media query. | B, paliers à 960 px. |
| 8 (4) | Police de titre ? | **Hanken Grotesk seule** : aucun octet ni LCP en plus. | Source Serif 4 sur les titres éditoriaux ; Bricolage Grotesque. |

## Reproduire

```sh
# Polices (sources OFL de google/fonts téléchargées hors dépôt) ; fonttools et brotli requis
python3 -I docs/design/outils/polices-typo.py <dossier des ttf> <dossier de sortie>
python3 -I docs/design/outils/inventaire-typo.py .
python3 -I docs/design/outils/maquettes-typo.py .
CHROME_PATH=<chromium> node docs/design/outils/captures-maquettes.mjs
# LCP : build local servi sur 127.0.0.1:4104 avec le stub de la CI sur 4102 (ports 4100 à 4109)
LIGHTHOUSE_BIN=<lighthouse 12.8.2> CHROME_PATH=<chromium> node docs/design/outils/mesure-polices.mjs \
  http://127.0.0.1:4104 <dossier de sortie des polices> <dossier des rapports> actuel-mandataire A-variable B-statiques T1-source-serif T2-bricolage
# Sous-catégorie et fiche (07/12) : fixtures enregistrées hors dépôt, stub étendu, build sur 4107
python3 -I docs/design/outils/enregistrer-fixture.py /products/7333394145372 \
  "https://nudger.fr/api/products/7333394145372?include=base,identity,names,resources,scores,offers,eprel,attributes,timeline,datasources" <fx>/produit.json
python3 -I docs/design/outils/enregistrer-fixture.py /category/dishwasher https://nudger.fr/api/categories/dishwasher <fx>/categorie.json
(cd frontend && node ../docs/design/outils/stub-front-api-etendu.mjs 4102 tests/ci/fixtures <fx>)
(cd frontend && NODE_ENV=production NUXT_API_URL=http://127.0.0.1:4102 PORT=4107 HOST=127.0.0.1 node .output/server/index.mjs)
PASSAGES=1 PAGES=/televiseurs/televiseur-55-pouces,/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s \
  node docs/design/outils/mesure-polices.mjs http://127.0.0.1:4107 ... <variante>   # une fois par variante et par tour
```

Le build lit l'adresse de front-api dans `NUXT_API_URL` à l'exécution (`API_URL` ne sert qu'au build).
