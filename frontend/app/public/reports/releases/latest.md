## 🥳 Welcome to **v1.0.90**

This release covers **4 day(s)** of work, from **2026-11-24T07:33:25.000Z** to **2026-11-28T15:14:24.000Z**.

### 📦 Stats
- Diff: [compare](https://github.com/open4good/open4goods/compare/v1.0.89...v1.0.90)
- Changed files: **300**
- Commits: **42**
- Additions: **17566** / Deletions: **2045**

---



<details>
<summary>🙈 Other changes (41)</summary>

| PR | Title | Author |
|---:|---|---|
| [PR 3744](https://github.com/open4good/open4goods/pull/3744) | feat(verticals): verticale wine-cooler en lancement masqué, enabled: false (GOU-2632) | @GoulvenF |
| [PR 3745](https://github.com/open4good/open4goods/pull/3745) | feat(content): fiche stockage smartphone 128/256/512 Go + 3 sous-catégories (GOU-2680) | @GoulvenF |
| [PR 3746](https://github.com/open4good/open4goods/pull/3746) | fix(impact-score): page versions, V2 en vigueur par catégorie depuis le 16/11 (GOU-2682) | @GoulvenF |
| [PR 3743](https://github.com/open4good/open4goods/pull/3743) | feat(verticals): lancement masqué de la verticale freezer (GOU-2631) | @GoulvenF |
| [PR 3747](https://github.com/open4good/open4goods/pull/3747) | fix(search): libellés Neuf/Occasion dans le filtre État des offres (GOU-2690) | @GoulvenF |
| [PR 3750](https://github.com/open4good/open4goods/pull/3750) | feat(seo): retrait du Review ImpactScore et JSON-LD fidèle aux offres (GOU-2697) | @GoulvenF |
| [PR 3751](https://github.com/open4good/open4goods/pull/3751) | feat(seo): lot A, metas de catégorie, canonicals, liens ecoscore, guides, titles iPhone (GOU-2695) | @GoulvenF |
| [PR 3755](https://github.com/open4good/open4goods/pull/3755) | feat(metriks): alertes SEO par gabarit, RUM web-vitals, relevé PSI (GOU-2703) | @GoulvenF |
| [PR 3756](https://github.com/open4good/open4goods/pull/3756) | feat(seo): maillage vers le billet « taille de TV » (GOU-2718) | @GoulvenF |
| [PR 3757](https://github.com/open4good/open4goods/pull/3757) | feat(seo): sous-catégories TV 50/75/32 pouces et four catalyse (GOU-2717) | @GoulvenF |
| [PR 3754](https://github.com/open4good/open4goods/pull/3754) | feat(seo): maillage crawlable vers les fiches (GOU-2699) | @GoulvenF |
| [PR 3752](https://github.com/open4good/open4goods/pull/3752) | perf(frontend): alléger chaque page, payload Nuxt, icônes MDI, hero blog, LCP catégorie (GOU-2698) | @GoulvenF |
| [PR 3758](https://github.com/open4good/open4goods/pull/3758) | feat(blog): calculateur recul → taille de TV (GOU-2713) | @GoulvenF |
| [PR 3762](https://github.com/open4good/open4goods/pull/3762) | fix(seo): « recul d’environ 1 m » TV 32 pouces (GOU-2719) | @GoulvenF |
| [PR 3759](https://github.com/open4good/open4goods/pull/3759) | feat(category): bloc éditorial des hubs catégorie lu depuis Nuxt Content (GOU-2716) | @GoulvenF |
| [PR 3761](https://github.com/open4good/open4goods/pull/3761) | fix(attributes): unités et bornes de plausibilité des attributs numériques (GOU-2707) | @GoulvenF |
| [PR 3763](https://github.com/open4good/open4goods/pull/3763) | feat(seo): HTML public en cache pour les anonymes, jeton CSRF à la demande (GOU-2700) | @GoulvenF |
| [PR 3765](https://github.com/open4good/open4goods/pull/3765) | perf(frontend): hydratation différée, ECharts/pdf hors preload, prefetch à l'interaction (GOU-2711) | @GoulvenF |
| [PR 3766](https://github.com/open4good/open4goods/pull/3766) | feat(front-api,front): DTO de carte léger pour les listings (GOU-2710) | @GoulvenF |
| [PR 3760](https://github.com/open4good/open4goods/pull/3760) | fix(seo): libellés, accords et title des fiches (GOU-2708) | @GoulvenF |
| [PR 3769](https://github.com/open4good/open4goods/pull/3769) | perf(category): hydratation différée des filtres secondaires (GOU-2724) | @GoulvenF |
| [PR 3767](https://github.com/open4good/open4goods/pull/3767) | fix(frontend): import explicite de useVerticalsLinks (SSR 500, GOU-2727) | @GoulvenF |
| [PR 3696](https://github.com/open4good/open4goods/pull/3696) | feat(opendata): lire le manifest publié dans front-api et retirer le flux bridé de ui (GOU-2290) | @GoulvenF |
| [PR 3768](https://github.com/open4good/open4goods/pull/3768) | ci(frontend): smoke SSR de / et d'une page catégorie sur le bundle buildé (GOU-2728) | @GoulvenF |
| [PR 3772](https://github.com/open4good/open4goods/pull/3772) | feat(front-api,frontend): chiffre open data de l'accueil lu dans le manifest (GOU-2741) | @GoulvenF |
| [PR 3774](https://github.com/open4good/open4goods/pull/3774) | feat(opendata): CSV GTIN v2, colonne vertical et datasetVersion (GOU-2745) | @GoulvenF |
| [PR 3775](https://github.com/open4good/open4goods/pull/3775) | fix(front-api): StatsServiceTest adapté à datasetVersion de DatasetManifest (GOU-2750) | @GoulvenF |
| [PR 3773](https://github.com/open4good/open4goods/pull/3773) | feat(opendata): pages réutilisateurs, JSON-LD Dataset complet, pages impact (GOU-2251) | @GoulvenF |
| [PR 3771](https://github.com/open4good/open4goods/pull/3771) | ci(frontend): smoke SSR de / et /blog dans la CI de PR (GOU-2732) | @GoulvenF |
| [PR 3778](https://github.com/open4good/open4goods/pull/3778) | content(blog): brouillon bêta article four pyrolyse ou catalyse (GOU-2691) | @GoulvenF |
| [PR 3764](https://github.com/open4good/open4goods/pull/3764) | feat(seo): images produit en <img> SSR avec srcset IPX et alt descriptif (GOU-2709) | @GoulvenF |
| [PR 3753](https://github.com/open4good/open4goods/pull/3753) | feat(seo): lot B, noindex, 503 sur erreur backend, retrait de la locale anglaise (GOU-2696) | @GoulvenF |
| [PR 3777](https://github.com/open4good/open4goods/pull/3777) | feat(category): blocs éditoriaux des 7 hubs en published: false (GOU-2800) | @GoulvenF |
| [PR 3780](https://github.com/open4good/open4goods/pull/3780) | perf(frontend): payload de la home allégé, liste de catégories et partenaires (GOU-2801) | @GoulvenF |
| [PR 3782](https://github.com/open4good/open4goods/pull/3782) | fix(frontend): la page catégorie ne pose plus de cookie au SSR (GOU-2805) | @GoulvenF |
| [PR 3781](https://github.com/open4good/open4goods/pull/3781) | feat(mcp-server): serveur MCP public Nudger, outils éco en lecture seule (ADR 0022) | @GoulvenF |
| [PR 3783](https://github.com/open4good/open4goods/pull/3783) | fix(frontend): les pages d'erreur renvoient Cache-Control no-store (GOU-2806) | @GoulvenF |
| [PR 3784](https://github.com/open4good/open4goods/pull/3784) | feat(mcp-server): déploiement beta et prod, jeton partagé et limite de débit robuste (ADR 0022) | @GoulvenF |
| [PR 3785](https://github.com/open4good/open4goods/pull/3785) | feat(seo): lot C (D2), fiches sans offre ni ImpactScore courant en noindex,follow et hors du sitemap (GOU-2705) | @GoulvenF |
| [PR 3789](https://github.com/open4good/open4goods/pull/3789) | fix(mcp-server): liens marchands depuis le chemin /contrib/ de front-api | @GoulvenF |
| [PR 3788](https://github.com/open4good/open4goods/pull/3788) | fix(frontend): passerelle /contrib/ pour les liens des assistants IA (from=/mcp/), sans cookie de navigation | @GoulvenF |


</details>
