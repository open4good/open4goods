# Couleurs par rôle (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Source : lot A de la phase 3 de la DA (GOU-3622). Maquettes, mesures et captures : [`maquettes/couleurs/`](maquettes/couleurs/) ; outils : [`outils/`](outils/). Le mode sombre est dans [`mode-sombre.md`](mode-sombre.md). Ce document remplace `frontend/docs/UX Color Brief.md`.

## Résultat en bref

- **38 rôles de couleur** en trois thèmes (clair, sombre A, sombre B), nommés par rôle et pas par teinte. **201 couples mesurés** par script (WCAG 2.x) : **0 sous le seuil** en clair comme en sombre.
- **Effet sur l'existant** (top 10 de GOU-3579, remesuré le 04/12 en **v1.0.98**, 1440 px) : 357 textes sous le seuil sur 2 446. Avec les rôles de ce lot : **156** restent (−56 %). Avec en plus les teintes de note de la fiche v3 (lot C) : **17** restent (−95 %), tous rattachables à un rôle (voir § 3).
- **Recommandations** : dégradé cyan **B** (accueil seulement, catégories en aplat) ; mode sombre **A** (gris-bleu pétrole) ; **nouveau logo sombre** = forme actuelle avec le dégradé de marque #00DE9F → #00A1C2.
- **4 décisions pour Goulven** : le périmètre du dégradé (§ 6 ci-dessous), la teinte du sombre, le logo sombre et le sombre automatique ([`mode-sombre.md`](mode-sombre.md) § 2).

## 1. Rôles proposés

Valeur de chaque rôle, et entre parenthèses le **contraste le plus faible** mesuré sur ses fonds réels (texte : 4,5:1 ; composant : 3:1). Source unique : `docs/design/outils/couleurs-roles.json`.

### Texte, liens, action, composants

| Rôle | Clair | Sombre A (gris-bleu pétrole) | Sombre B (vert-cyan profond) | Usage |
|---|---|---|---|---|
| `text.primary` | #004A63 (8,34) | #E9F0F2 (12,05) | #E6F5F1 (11,44) | titres, corps de texte, prix |
| `text.secondary` | #3B5A65 (6,35) | #B4C4CA (7,73) | #A9CDC5 (7,48) | sous-titres, caractéristiques, chapô |
| `text.tertiary` | #576B73 (4,79) | #93A7AE (5,54) | #88AEA6 (5,30) | mentions, dates, " dès ", compteurs |
| `text.accent` | **#00785F** (4,68) | #00DE9F (7,31) | #00DE9F (7,31) | vert de la marque en texte (" Occasion ", " 4 offres comparées ") |
| `text.link` | #006A86 (5,29) | #67D2EC (7,94) | #72D7EE (7,75) | liens, **soulignés** dans le texte |
| `text.link-visited` | #5B4A8E (6,68) | #C7B8F5 (7,68) | #CBBDF6 (7,44) | lien visité (articles, guides) |
| `action.bg` / `text.on-action` | #00DE9F / #004A63 (5,53) | idem | idem | bouton principal, comme l'encart d'achat de la fiche v3 |
| `action.bg-hover` | #00CC92 (4,65 avec le texte) | #3DE6B5 (6,10) | #3DE6B5 (6,10) | survol du bouton principal |
| `action.secondary` | #00785F (4,89) | #00DE9F (7,31) | #00DE9F (7,31) | bouton secondaire : contour et libellé |
| `text.on-gradient` | #002B38 (4,90) | #FFFFFF (7,36) | #FFFFFF (7,36) | texte posé sur le dégradé |
| `text.on-inverse` | #FFFFFF (6,63) | #E9F0F2 (16,15) | #E6F5F1 (16,37) | pied de page |
| `border.control` | #7D8F96 (3,06) | #6E848D (3,61) | #628C84 (3,48) | contour de champ, case, interrupteur, puce de filtre |
| `border.subtle` | #DDE3E5 | #2A3B43 | #22433E | séparateur décoratif (sans seuil) |
| `focus.ring` | #006A86 (5,52) | #67D2EC (7,94) | #72D7EE (7,75) | anneau 2 px, décalé de 2 px, sur tout élément focalisable |

### Surfaces, états, dégradé

| Rôle | Clair | Sombre A | Sombre B |
|---|---|---|---|
| `surface.page` (fond de page) | #F4F4F4 | #0F1A1F | #0A1F1D |
| `surface.card` (carte) | #FFFFFF | #16232A | #102A27 |
| `surface.raised` (carte surélevée, barre du bas) | #FFFFFF + ombre | #1E2D35 | #173632 |
| `surface.band` (bandeau en aplat) | #E6F6F1 | #143039 | #0E3834 |
| `surface.sunken` (champ, recherche) | #EBEEEF | #0B1418 | #071715 |
| `surface.header` (en-tête) | #FFFFFF | #16232A | #102A27 |
| `surface.inverse` (pied de page) | #00657F | #0B1418 | #071715 |
| `gradient.start` → `gradient.end` | #00DE9F → #00A1C2 | #00624C → #005670 | idem A |
| succès : fond / texte | #E3F5EA / #0B6A3F (5,88) | #113829 / #71E2A8 (8,11) | idem A |
| alerte : fond / texte | #FFF1DB / #8A4A00 (6,16) | #3B2A0E / #F6C46C (8,55) | idem A |
| erreur : fond / texte | #FDE8E5 / #A3271C (6,23) | #46201C / #FFA195 (7,27) | idem A |
| info : fond / texte | #E3F0F8 / #005B8A (6,32) | #0F3045 / #82CBF4 (7,72) | idem A |
| note (pastille, teintes de la fiche v3) haute / moyenne / basse | #DCFAE6/#085D3A (7,15) · #FFEAD5/#93370D (6,44) · #FEE4E2/#912018 (7,18) | #053321/#75E0A7 (8,64) · #4E1D09/#FDB022 (7,59) · #55160C/#FDA29B (7,18) | idem A |

Les trois niveaux de texte sont **distincts** (aujourd'hui tous à #004A63). Aucun noir pur en sombre. La note reprend les teintes déjà validées de la fiche v3 pour mesurer la lisibilité en sombre ; sa règle (seuils ou rang) reste au lot C (GOU-3624).

## 2. Règles proposées

1. **#00DE9F et #00A1C2 jamais en texte sur fond clair** (1,76:1 et 3,05:1 sur blanc ; 1,60:1 et 2,78:1 sur #F4F4F4). Le vert en texte passe par `text.accent` (#00785F) ; le cyan en texte par `text.link` (#006A86). En sombre, #00DE9F est permis en texte (7,3 à 10,6:1).
2. **Une seule couleur d'action** : fond #00DE9F, texte #004A63, dans les trois thèmes (le bouton ne change pas de couleur en sombre : repère de marque).
3. Le texte sur la couleur d'action est **foncé** (blanc sur #00DE9F : 1,76:1).
4. **Liens soulignés** dans le texte courant : #006A86 et #004A63 sont proches, la couleur seule ne suffit pas (WCAG 1.4.1). Hors texte (menus, cartes), le contexte suffit.
5. **États toujours avec un libellé et une icône**, jamais la couleur seule ; texte et icône de la même couleur, sur fond teinté.
6. **Focus visible** partout : anneau `focus.ring` 2 px, décalé de 2 px (mesuré contre la surface, pas contre le bouton).
7. **Dégradé à deux arrêts** #00DE9F → #00A1C2 seulement : le 3ᵉ arrêt actuel #0088D6 fait tomber le texte foncé à 3,92:1 et le blanc à 3,82:1. Texte foncé #002B38 sur le dégradé (4,90:1 au point le plus sombre).
8. Couleurs vives (#5BDB3B, #FFCD90, #FF8479, #A6E242, #00D1CE) réservées aux **graphiques et décors**, jamais au texte.

## 3. Matrice de contraste et comparaison avec l'existant

**Matrice** : `docs/design/maquettes/couleurs/matrice-contrastes.md` (et `roles.html` avec nuanciers), générée par `contraste-roles.mjs` depuis le JSON : 201 couples (67 par thème, dont 59 soumis à un seuil), **0 échec**. Le script sort en code 1 si un couple passe sous son seuil : il peut servir de garde-fou au lot de code.

**Sur les maquettes rendues** (sonde de GOU-3579 sur chaque texte, `captures-couleurs.mjs`) : catégorie 98 textes, carte 153, en-tête 54, états 72, à 390 et à 1440 px : **0 sous le seuil**. Les 8 textes posés sur le dégradé ne sont pas mesurables au pixel ; ils sont couverts par la matrice, arrêt par arrêt.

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

## 4. Dégradé cyan : périmètre (2 variantes)

Maquette `categorie-haut.html` (+ captures 390 / 1440), données de /televiseurs (2 121 produits, sous-catégories réelles), en clair et en sombre A.

| | Variante A : accueil **et** catégories | Variante B : accueil seulement, catégories en aplat |
|---|---|---|
| Catégorie | bandeau dégradé #00DE9F → #00A1C2, texte #002B38, puces blanches | bandeau `surface.band` (#E6F6F1) + filet vert d'action à gauche, texte des rôles ordinaires |
| Contraste | 4,90:1 au point le plus sombre ; textes non mesurables au pixel (calcul par arrêt) | tous les textes mesurables, 5,01:1 au plus faible (`text.tertiary`) |
| Sombre | dégradé profond #00624C → #005670, texte blanc (7,36:1) | aplat #143039 |
| Comparateur, recherche, ImpactScore | sans dégradé (bandeau en aplat) | sans dégradé |

**Recommandation : B.** Le dégradé devient le moment de marque de l'accueil ; les catégories, d'où partent les visites vers les fiches, prennent la sobriété de la fiche v3 (" expert ") ; tous leurs textes deviennent mesurables par outil ; le sombre est plus simple. A reste cohérent avec la proposition initiale du brief et garde plus de couleur en catégorie. Dans les deux cas, le comparateur et la recherche quittent le dégradé (problèmes 6 et 9 de l'audit : le bandeau repousse les produits).

## 5. Accord avec le brief couleur et `palettes.ts` (aucun des deux n'est modifié ici)

### Écarts relevés

| Source | Ce qui est écrit | Constat mesuré | Proposition |
|---|---|---|---|
| Brief, " Typography & Contrast " | texte blanc sur les fonds primaires | blanc sur #00DE9F : 1,76:1 ; le code a déjà tranché `on-primary: #004A63` (5,53:1) | texte foncé sur l'action (règle 3) |
| Brief, greens | `#008879` pour texte et icônes sur fond clair | 4,38:1 sur blanc, 3,98:1 sur #F4F4F4 : sous 4,5 | `text.accent` #00785F |
| Brief, info | `#00D1CE` pour des liens | 1,91:1 | `text.link` #006A86 |
| Brief, états | focus `#0088D6` ; erreur `#FF8479` | 3,48:1 sur #F4F4F4 ; #FF8479 en texte 2,38:1 | `focus.ring` #006A86 ; erreur texte #A3271C sur #FDE8E5 |
| Brief, graphiques | positif #5BDB3B, alerte #FFCD90 | employés comme couleurs de note en texte (1,80:1 et 1,46:1, problème 2) | réservés aux graphiques (règle 8) ; note : lot C |
| Brief, dégradé | " gradients for large surfaces or hero sections " | sur le comparateur, il remplit le premier écran | périmètre A ou B (§ 4) |
| Brief, " adjust luminance, not hue " | sombre par la luminance | palette `dark` bleue générique (#90CAF9, #1E3A8A) | sombre A ou B dérivé de la marque |
| `palettes.ts` | palette `light` | inutilisée (le clair lit `nudger`) et en retard sur `nudger` (sans `on-*`) | une seule palette claire au lot de code |
| `palettes.ts` | 14 fonds nommés | 11 à #F4F4F4, 3 à #FFFFFF : les noms ne disent rien de l'usage | 7 surfaces par rôle |
| `palettes.ts` | 3 niveaux de texte | tous #004A63 | 3 niveaux distincts |

### Correspondance ancien → nouveau rôle (palette `nudger`, clair)

| Variable actuelle | Valeur | Nouveau rôle |
|---|---|---|
| `primary` | #00DE9F | `action.bg` (fond seulement) ; en texte → `text.accent` |
| `secondary` | #00A1C2 | `gradient.end`, décor ; en texte → `text.link` |
| `accent`, `error`, `red` | #FF8479 | `state.error.*` (#A3271C sur #FDE8E5) ; #FF8479 → graphiques |
| `info` | #0088D6 | `state.info.*` (#005B8A sur #E3F0F8) ; focus → `focus.ring` |
| `success`, `green` | #5BDB3B | `state.success.*` (#0B6A3F sur #E3F5EA) ; #5BDB3B → graphiques |
| `warning` | #FFCD90 | `state.warning.*` (#8A4A00 sur #FFF1DB) |
| `hero-gradient-start` / `-mid` / `-end` | #00DE9F / #00A1C2 / #0088D6 | `gradient.start` / `gradient.end` (arrêt #0088D6 retiré) |
| `hero-overlay-strong`, `hero-overlay-soft`, `hero-pill-on-dark` | #FFFFFF | `text.on-gradient` (#002B38) ; puces blanches à 92 % |
| `surface-default` | #F4F4F4 | `surface.page` |
| `surface-muted`, `surface-muted-contrast`, `surface-ice-050`, `surface-ice-100` | #F4F4F4 | `surface.page` ou `surface.sunken` selon l'usage |
| `surface-primary-050` à `-120`, `surface-callout-start` / `-end` | #F4F4F4 | `surface.band` |
| `surface-alt`, `surface-glass` | #FFFFFF | `surface.card` |
| `surface-glass-strong` | #FFFFFF | `surface.raised` |
| `border-primary-strong` | #00A1C2 | `border.control` (champs) ou `border.subtle` (décor) |
| `shadow-primary-600` | #00A1C2 | ombre neutre (échelle du lot D) |
| `text-neutral-strong` / `-secondary` / `-soft` | #004A63 ×3 | `text.primary` / `text.secondary` / `text.tertiary` |
| `text-on-accent` | #FFFFFF | `text.on-action` (#004A63) |
| `accent-primary-highlight`, `accent-callout` | #00A1C2 | `text.link` en texte ; filet de `surface.band` → `action.bg` |
| `accent-supporting` | #00DE9F | `action.bg` ou `text.accent` |
| `on-primary`, `on-accent` | #004A63 | `text.on-action` (inchangé) |
| `on-secondary` | #FFFFFF | à retirer (blanc sur #00A1C2 : 3,05:1) |
| `impact-score-active` / `-inactive`, `impact-tone-*` | | `score.*` (teintes fiche v3 reprises) : lot C |
| `energy-class-a` à `-g` | couleurs réglementaires UE | inchangées : lot C |
| `chart-range-bar` | #00A1C2 | graphiques, inchangé (3,05:1 sur blanc) |
| (absent) pied de page #00657F | | `surface.inverse` + `text.on-inverse` |

La palette `dark` est remplacée en entier par le thème sombre retenu (A ou B).

## 6. Décision restante

**Périmètre du dégradé cyan** : A accueil et catégories, ou B accueil seulement, catégories en aplat menthe (recommandation : B ; comparateur et recherche quittent le dégradé dans les deux cas). Voir § 4.

Choix techniques pris sans décision, à contester en revue : #004A63 gardé comme texte principal (8,34:1 au plus faible) ; lien visité violet (#5B4A8E) ; `surface.page` gardé à #F4F4F4.

