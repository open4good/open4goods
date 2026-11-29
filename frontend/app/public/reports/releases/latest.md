## 🥳 Welcome to **v1.0.94**

This release covers **0 day(s)** of work, from **2026-11-28T23:47:34.000Z** to **2026-11-29T16:29:38.000Z**.

### 📦 Stats
- Diff: [compare](https://github.com/open4good/open4goods/compare/v1.0.93...v1.0.94)
- Changed files: **240**
- Commits: **49**
- Additions: **15825** / Deletions: **535**

---



<details>
<summary>🙈 Other changes (46)</summary>

| PR | Title | Author |
|---:|---|---|
| [PR 3827](https://github.com/open4good/open4goods/pull/3827) | feat(opendata): miroir data.gouv.fr aligné sur le manifest de data.nudger.fr (GOU-2241) | @GoulvenF |
| [PR 3826](https://github.com/open4good/open4goods/pull/3826) | feat(mcp-server): alternatives mieux notées, prompts MCP et textes neutres | @GoulvenF |
| [PR 3828](https://github.com/open4good/open4goods/pull/3828) | feat(opendata): miroirs Zenodo et Hugging Face alignés sur le manifest de data.nudger.fr (GOU-2241) | @GoulvenF |
| [PR 3829](https://github.com/open4good/open4goods/pull/3829) | feat(feedservice): lire les flux produits XML, dont Kwanko xml_only (GOU-2901) | @GoulvenF |
| [PR 3830](https://github.com/open4good/open4goods/pull/3830) | fix(opendata): rôle Data manager Zenodo, squash HF relancé, commit HF atomique (GOU-2927) | @GoulvenF |
| [PR 3832](https://github.com/open4good/open4goods/pull/3832) | ci(release): redémarrage de l'api prod différé pendant un batch ou un passage open data (GOU-2928) | @GoulvenF |
| [PR 3834](https://github.com/open4good/open4goods/pull/3834) | feat(api): rattrapage au démarrage d'un passage open data perdu (GOU-2929) | @GoulvenF |
| [PR 3835](https://github.com/open4good/open4goods/pull/3835) | fix(front): unités affichées dans le tableau principal des fiches (GOU-2936) | @GoulvenF |
| [PR 3833](https://github.com/open4good/open4goods/pull/3833) | perf(frontend): alléger les feuilles CSS bloquantes fiche/listing (GOU-2915) | @GoulvenF |
| [PR 3836](https://github.com/open4good/open4goods/pull/3836) | feat(verticals): texte factuel activé sur les TV (GOU-2946) | @GoulvenF |
| [PR 3837](https://github.com/open4good/open4goods/pull/3837) | feat(verticals): catégories Electro Dépôt de nos verticales, clés de flux morts documentées (GOU-2916) | @GoulvenF |
| [PR 3840](https://github.com/open4good/open4goods/pull/3840) | fix(mcp): search_products respecte maxPrice, condition et offres actives sur l'offre affichée | @GoulvenF |
| [PR 3838](https://github.com/open4good/open4goods/pull/3838) | fix(attributes): couleurs, booléens TV, indices et départ différé des lave-vaisselle normalisés | @GoulvenF |
| [PR 3839](https://github.com/open4good/open4goods/pull/3839) | fix(front-api): la recherche écarte les fiches dont l'unique offre indexée est périmée | @GoulvenF |
| [PR 3841](https://github.com/open4good/open4goods/pull/3841) | feat(mcp)!: impactScore.level devient positionLevel | @GoulvenF |
| [PR 3842](https://github.com/open4good/open4goods/pull/3842) | fix(api): une hausse de prix d'un passage de flux plus récent remplace l'ancien prix bas | @GoulvenF |
| [PR 3843](https://github.com/open4good/open4goods/pull/3843) | fix(mcp): find_better_alternatives écarte les alternatives sans offre active affichée | @GoulvenF |
| [PR 3844](https://github.com/open4good/open4goods/pull/3844) | fix(opendata): lecture adaptative par PIT et search_after, projection réellement appliquée (GOU-2956) | @GoulvenF |
| [PR 3845](https://github.com/open4good/open4goods/pull/3845) | fix(api): offerNames borné aux 50 noms les plus récents (GOU-2961) | @GoulvenF |
| [PR 3846](https://github.com/open4good/open4goods/pull/3846) | fix(product-repository): les projections _source atteignent Elasticsearch (GOU-2960) | @GoulvenF |
| [PR 3847](https://github.com/open4good/open4goods/pull/3847) | fix(model): garder embedding dans _source à la création de l'index produit (GOU-2965) | @GoulvenF |
| [PR 3848](https://github.com/open4good/open4goods/pull/3848) | perf(frontend): CSS Vuetify inutilisé retiré, feuille bloquante fiche/listing sous 70 Ko gzip (GOU-2934) | @GoulvenF |
| [PR 3808](https://github.com/open4good/open4goods/pull/3808) | feat(frontend): parcours visiteur des questions (GOU-2818) | @GoulvenF |
| [PR 3850](https://github.com/open4good/open4goods/pull/3850) | feat(verticals): chaînes Carrefour / ManoMano FR / Back Market FR (GOU-2990) | @GoulvenF |
| [PR 3852](https://github.com/open4good/open4goods/pull/3852) | fix(feedservice): merchant_name n'est plus une colonne de repli de la marque (GOU-2991) | @GoulvenF |
| [PR 3856](https://github.com/open4good/open4goods/pull/3856) | feat(mcp-server): stockage des smartphones comme capacité, note alignée sur positionLevel (GOU-3004) | @GoulvenF |
| [PR 3851](https://github.com/open4good/open4goods/pull/3851) | fix(questions): marge haute de /questions sans pt-md-10, retiré par la purge Vuetify (GOU-2818) | @GoulvenF |
| [PR 3860](https://github.com/open4good/open4goods/pull/3860) | fix(aggregation): retirer les noms d'annonceurs Awin des marques déjà indexées (GOU-3006) | @GoulvenF |
| [PR 3861](https://github.com/open4good/open4goods/pull/3861) | fix(front-api): nom commercial des iPhone à modèle réglementaire dans h1, cartes et MCP (GOU-3003) | @GoulvenF |
| [PR 3858](https://github.com/open4good/open4goods/pull/3858) | feat(mcp-server): une ligne par modèle dans search_products et find_better_alternatives (GOU-3005) | @GoulvenF |
| [PR 3857](https://github.com/open4good/open4goods/pull/3857) | fix(frontend): questions, IP client fiable, texte hors URL, jeton hors Hotjar, 400 sur grill (GOU-2996) | @GoulvenF |
| [PR 3863](https://github.com/open4good/open4goods/pull/3863) | feat(front-api): nom commercial déduit des offres pour les modèles techniques, désactivé par défaut (GOU-3016) | @GoulvenF |
| [PR 3864](https://github.com/open4good/open4goods/pull/3864) | feat(front-api): nom commercial avec 4G/5G quand les offres s'accordent, drapeau toujours désactivé (GOU-3024) | @GoulvenF |
| [PR 3865](https://github.com/open4good/open4goods/pull/3865) | fix(front-api,mcp-server): filtres BOOLEAN publiés sur leur valeur keyword (GOU-3030) | @GoulvenF |
| [PR 3853](https://github.com/open4good/open4goods/pull/3853) | fix(seo): AggregateOffer toujours émis avec lowPrice, microdata orphelin retiré (suite GOU-2697) | @GoulvenF |
| [PR 3866](https://github.com/open4good/open4goods/pull/3866) | feat(api): STORAGE_CAPACITY lue dans les titres d'offres, To en Go, bornes (GOU-3033) | @GoulvenF |
| [PR 3859](https://github.com/open4good/open4goods/pull/3859) | fix(attributes): fluides frigorigènes des climatiseurs sans tiret (R-32 → R32) (GOU-2999) | @GoulvenF |
| [PR 3867](https://github.com/open4good/open4goods/pull/3867) | feat(frontend): libellé « Oui » pour TRUE des facettes booléennes (GOU-3036) | @GoulvenF |
| [PR 3854](https://github.com/open4good/open4goods/pull/3854) | fix(frontend): suivi des questions robuste (GOU-2995) | @GoulvenF |
| [PR 3855](https://github.com/open4good/open4goods/pull/3855) | fix(frontend): structure de /questions, sitemap et noindex cohérents avec le flag (GOU-2997) | @GoulvenF |
| [PR 3862](https://github.com/open4good/open4goods/pull/3862) | fix(aggregation): tokenMatch par mot entier, ordre de la liste sauf jeton contenu dans un plus long (GOU-2998) | @GoulvenF |
| [PR 3868](https://github.com/open4good/open4goods/pull/3868) | fix(prix): historique de prix par marchand, variation et prix habituel sans mélange de marchands (GOU-3000) | @GoulvenF |
| [PR 3869](https://github.com/open4good/open4goods/pull/3869) | fix(aggregation): drapeaux EPREL de classe climatique lus comme une plage (GOU-3031) | @GoulvenF |
| [PR 3870](https://github.com/open4good/open4goods/pull/3870) | feat(verticals): four, COOL_DOOR et CHILD_LOCK en OUI/NON, DISPOSITIF_DE_SECURITE regroupé (GOU-3046) | @GoulvenF |
| [PR 3849](https://github.com/open4good/open4goods/pull/3849) | fix(api): le batch ne perd plus une offre temps réel quand une complétion avance lastChange | @GoulvenF |
| [PR 3871](https://github.com/open4good/open4goods/pull/3871) | fix(frontend): le test des utilitaires Vuetify ignore app/public, la release v1.0.94 échouait | @GoulvenF |


</details>
