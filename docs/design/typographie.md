# Typographie : proposition de la phase 3 DA (lot B, GOU-3623)

Statut : **proposition**, rien n'est appliqué au site. Goulven choisit (liste des décisions en fin
de document), puis le lot Fondations code le choix. Rassemblé par le CTO dans `fondations-v0`
(GOU-3618). Mesures du 04/12/2026 sur `main` @ `289040c0b`.

## En bref

- Le site ne charge que Hanken Grotesk **Regular** (28,3 Kio, non sous-ensemblé) et l'italique
  (32,0 Kio) : les 475 graisses de 500 à 900 demandées par le code sont **simulées** par le navigateur.
- **Recommandé : Hanken Grotesk variable** (un fichier, axe 400 à 700, latin + latin-ext) :
  **27,2 Kio, moins que le Regular actuel**, pour toutes les graisses. LCP et CLS inchangés à la
  précision de la mesure sur l'accueil et la catégorie ; +0,15 s sur l'article, dans l'écart
  entre passages.
- **3 graisses** au lieu de 11 valeurs : 400 (texte), 600 (titres 3, libellés, boutons), 700
  (titres 1 et 2, prix, notes).
- **Échelle de 7 niveaux** (display, titres 1 à 3, corps, petit, légende), fluide entre 390 et
  1440 px, rattachée aux classes typographiques de Vuetify 4. Les 195 classes `text-h*`,
  `text-body-*`, `text-caption` du code **n'ont aujourd'hui aucun effet** (Vuetify 4 a renommé ces
  classes et la famille `typography` est désactivée).
- **Police de titre : non recommandée pour l'instant.** Source Serif 4 (la meilleure des deux
  candidates) ajoute 32 Kio et +0,25 s de LCP sur l'article ; Bricolage Grotesque 27 Kio et +0,39 s.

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

**Recommandation : A**, axe 400 à 700 (27,2 Kio). Moins d'octets qu'aujourd'hui, une requête,
aucun CLS, toutes les graisses ; B ne gagne que sur le chemin critique (−12 Kio) et le reperd en
CLS et en requêtes.

## 2. Inventaire des graisses demandées

[`outils/inventaire-typo.py`](outils/inventaire-typo.py) sur `frontend/app/` (une occurrence = une
ligne de source : `font-weight` en CSS/Sass/style, classes `font-weight-*`) :

| Graisse | Occurrences | Zones principales | Proposition |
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

Réduction proposée à **3 graisses** : 400, 600, 700. La fiche produit v3 (référence) y perd son
titre en 800, rendu en 700 : écart visible seulement côte à côte (spécimen). Une règle de lint
(lot D) refusera toute autre valeur.

## 3. Échelle typographique (7 niveaux)

| Niveau | Mobile 390 px | Bureau 1440 px | Interligne | Graisse | Approche A (fluide) | Vuetify 4 | Remplace (v3, sans effet aujourd'hui) |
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
- **A, fluide** : `clamp()` entre 390 et 1440 px pour display et titres 1 à 3 ; corps, petit et
  légende fixes. Pas de saut entre mobile et bureau (tablettes), aucune media query, forme déjà
  employée dans le code (72 `font-size: clamp(...)`). Le maximum ne dépasse pas 2,5 fois le minimum : le zoom à
  200 % (WCAG 1.4.4) reste possible, à vérifier dans le lot.
- **B, paliers** : valeur mobile sous 960 px (point `md` de Vuetify), valeur bureau au-dessus.
  Plus simple à relire, mais un saut de taille à 960 px.
- Mise en œuvre (lot Fondations) : surcharger `$typography` de Vuetify 4 dans
  `vuetify-settings.scss` avec ces 7 niveaux (plus `text-label-large`), réactiver la famille
  `typography` limitée à ces clés, puis migrer les 195 classes v3. **Attention** : ces classes
  n'ayant aucun effet aujourd'hui, les réactiver change le rendu de 195 endroits ; contrôle visuel
  page par page dans le lot.
- Article : corps à 16 px / 1,5, colonne de 68 caractères au plus.

## 4. Police de titre en variante

Deux candidates libres (OFL), auto-hébergées, appliquées aux `h1` et `h2` (display, titres 1 et 2) ;
titre 3 et texte restent en Hanken Grotesk.

| | Source Serif 4 (600, taille optique 32) | Bricolage Grotesque (700, taille optique 36) |
|---|---|---|
| Poids ajouté | 32,4 Kio (variable 600-700 : 52,5 Kio) | 27,1 Kio (variable 600-800 : 45,5 Kio) |
| LCP article / accueil / catégorie | +0,25 s / ±0 / ±0 | +0,39 s / +0,13 s / ±0 |
| CLS | 0 | 0 |
| Ton | presse, éditorial : "expert", "indépendant" | affiche, militant : "engagé", risque "gadget" (pièges à encre, formes irrégulières) |
| Avec la fiche produit v3 | rupture (la fiche reste en Hanken) | proche de Hanken, différence peu lisible |

**Recommandation : Hanken Grotesk seule (variante A)**. Les vraies graisses et l'échelle donnent
déjà la hiérarchie sans octet de plus, et la fiche produit v3 (référence) reste homogène avec le
reste du site. Si Goulven veut plus de personnalité éditoriale : **Source Serif 4, limitée aux
titres des pages éditoriales** (blog, guides, méthode), sans préchargement, testée en A/B et
mesurée sur le LCP de l'article. Bricolage Grotesque n'est pas recommandée (coût LCP le plus
élevé, risque "gadget").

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

## Décisions pour Goulven

| # | Question | Options | Conséquence |
|---|---|---|---|
| 1 | Comment charger les vraies graisses ? | **A, police variable** (recommandé) / B, trois fichiers statiques | A : 27 Kio, une requête, toutes les graisses, LCP et CLS inchangés. B : 48 Kio en trois requêtes, CLS 0,027 sur l'article. |
| 2 | Combien de graisses ? | **3 : 400, 600, 700** (recommandé) / 4 : garder 500 ou 800 | 3 : moins de nuances à maintenir, le titre de fiche passe de 800 à 700. 4 : axe jusqu'à 800 (+0,5 Kio), une valeur de plus dans la règle de lint. |
| 3 | Échelle : fluide ou à paliers ? | **A, fluide `clamp()`** (recommandé) / B, paliers à 960 px | A : tailles continues, pas de media query. B : deux valeurs par niveau, un saut à 960 px. Mêmes 7 niveaux dans les deux cas. |
| 4 | Police de titre ? | **Hanken seule** (recommandé) / Source Serif 4 sur les titres éditoriaux / Bricolage Grotesque | Hanken seule : aucun octet ni LCP en plus. Source Serif 4 : ton presse, +32 Kio, +0,25 s de LCP sur l'article, à tester en A/B. Bricolage : ton affiche, +27 Kio, +0,39 s, risque "gadget". |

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
```
