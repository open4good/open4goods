## 🥳 Welcome to **v1.0.96**

This release covers **0 day(s)** of work, from **2026-12-01T08:21:15.000Z** to **2026-12-02T00:13:16.000Z**.

### 📦 Stats
- Diff: [compare](https://github.com/open4good/open4goods/compare/v1.0.95...v1.0.96)
- Changed files: **300**
- Commits: **29**
- Additions: **9733** / Deletions: **5766**

---



<details>
<summary>🙈 Other changes (29)</summary>

| PR | Title | Author |
|---:|---|---|
| [PR 3964](https://github.com/open4good/open4goods/pull/3964) | fix(verticals): libellé de capacity_standard « 10 à 13 couverts » (GOU-3325) | @GoulvenF |
| [PR 3968](https://github.com/open4good/open4goods/pull/3968) | content(blog): publication de l'article taille de lave-vaisselle (GOU-3340) | @GoulvenF |
| [PR 3956](https://github.com/open4good/open4goods/pull/3956) | refactor(reference): sélection EPREL extraite dans ReferenceMatcher.selectUnique (GOU-3303, PR A) | @GoulvenF |
| [PR 3969](https://github.com/open4good/open4goods/pull/3969) | feat(verticals): exclure par le titre les unités de climatiseur seules, glacières et frigos 12 V (GOU-3313) | @GoulvenF |
| [PR 3970](https://github.com/open4good/open4goods/pull/3970) | ci(release): release notes par PR, plus de push sur main (GOU-3341) | @GoulvenF |
| [PR 3971](https://github.com/open4good/open4goods/pull/3971) | feat(reference): matchGtin avec CATEGORY_CONFLICT et recherche inverse marque + modèle (GOU-3342) | @GoulvenF |
| [PR 3972](https://github.com/open4good/open4goods/pull/3972) | fix(blog): widget guide-product-grid, résolution des subsets de verticale + contrôle CI (GOU-3343) | @GoulvenF |
| [PR 3973](https://github.com/open4good/open4goods/pull/3973) | feat(reference): projection ENRICH_EXISTING des sources de référence (GOU-3308) | @GoulvenF |
| [PR 3974](https://github.com/open4good/open4goods/pull/3974) | content(blog): brouillon bêta de la reprise four à vapeur ou à chaleur tournante (GOU-3347) | @GoulvenF |
| [PR 3975](https://github.com/open4good/open4goods/pull/3975) | feat(verticals): fours, cuisson vapeur OVEN_STEAM_COOKING dérivée (GOU-3349) | @GoulvenF |
| [PR 3976](https://github.com/open4good/open4goods/pull/3976) | feat(reference): activation en bêta des indices data.gouv et matrice V2 lave-vaisselle (GOU-3309) | @GoulvenF |
| [PR 3977](https://github.com/open4good/open4goods/pull/3977) | fix(frontend): ajoute mdi-pot-steam à la table d'icônes (GOU-3354) | @GoulvenF |
| [PR 3978](https://github.com/open4good/open4goods/pull/3978) | ci(reference): instantané dispatchable de GET /reference-datasets en bêta, JSON en artefact (GOU-3356) | @GoulvenF |
| [PR 3981](https://github.com/open4good/open4goods/pull/3981) | fix(frontend): parts de marché chargées en SSR, sans erreur d'hydratation (GOU-3370) | @GoulvenF |
| [PR 3980](https://github.com/open4good/open4goods/pull/3980) | docs(opendata): offers_count, last_updated, *_source et produits sans offre sur les pages impact (GOU-3369) | @GoulvenF |
| [PR 3982](https://github.com/open4good/open4goods/pull/3982) | feat(blog): route /api/blog/documents/{slug}, corps MDC de l'article (GOU-3260) | @GoulvenF |
| [PR 3983](https://github.com/open4good/open4goods/pull/3983) | fix(frontend): texte des liens du corps des guides et des docs (GOU-3372) | @GoulvenF |
| [PR 3984](https://github.com/open4good/open4goods/pull/3984) | feat(blog): ::nudger-assistant, images du corps rapatriées, garde CI contre le HTML brut (GOU-3262) | @GoulvenF |
| [PR 3986](https://github.com/open4good/open4goods/pull/3986) | feat(blog): bloc ::bar-chart, graphique en barres SVG rendu côté serveur (GOU-3264) | @GoulvenF |
| [PR 3985](https://github.com/open4good/open4goods/pull/3985) | fix(front-api): favicon marchand construit depuis le domaine, jamais depuis le nom (GOU-3377) | @GoulvenF |
| [PR 3990](https://github.com/open4good/open4goods/pull/3990) | feat(blog): ::figure et ContentProseImg, dimensions des images lues au build (GOU-3379) | @GoulvenF |
| [PR 3991](https://github.com/open4good/open4goods/pull/3991) | feat(blog): contrôles CI des images du corps et des ::bar-chart (GOU-3383) | @GoulvenF |
| [PR 3989](https://github.com/open4good/open4goods/pull/3989) | feat(blog): corps des articles par ContentRenderer derrière NUXT_PUBLIC_BLOG_MDC_RENDERER (GOU-3373) | @GoulvenF |
| [PR 3992](https://github.com/open4good/open4goods/pull/3992) | test(blog): aucune directive MDC imprimée en texte par la chaîne off (GOU-3387) | @GoulvenF |
| [PR 3988](https://github.com/open4good/open4goods/pull/3988) | feat(frontend): comparaison du blog drapeau MDC off/on, règles et rapport (GOU-3261) | @GoulvenF |
| [PR 3994](https://github.com/open4good/open4goods/pull/3994) | fix(blog): ancres des titres de la chaîne MDC identiques à slugifyHeading (GOU-3388) | @GoulvenF |
| [PR 3993](https://github.com/open4good/open4goods/pull/3993) | feat(frontend): CLI pnpm blog:mdc-compare et workflow CI (GOU-3386) | @GoulvenF |
| [PR 3995](https://github.com/open4good/open4goods/pull/3995) | fix(blog): images du corps en WebP seul, variantes mobiles et cache IPX de 7 jours (GOU-3395) | @GoulvenF |
| [PR 3918](https://github.com/open4good/open4goods/pull/3918) | fix(frontend): client OpenAPI régénéré en 7.28.0, appelants adaptés au contrat front-api (GOU-3171) | @GoulvenF |


</details>
