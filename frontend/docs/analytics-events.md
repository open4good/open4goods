# Analytics events (Plausible)

This document tracks the analytics event catalog for the Nuxt frontend and how
to instrument new UI interactions. Use the `useAnalytics` composable, which
wraps the Plausible plugin and respects Do Not Track settings.

## Where analytics live

- **Composable**: `app/composables/useAnalytics.ts`
- **Plugin guard**: `app/plugins/plausible-guard.client.ts`
- **Nuxt config**: `nuxt.config.ts` (plausible module configuration)

## Navigateurs automatisés (GOU-1979)

`plausible-guard.client.ts` désactive Plausible (`enabled = false`, comme pour
le DNT et le référent local) quand `isLikelyAutomatedBrowser`
(`app/utils/automated-browser.ts`) répond vrai :

1. `navigator.webdriver === true` ;
2. UA contenant `HeadlessChrome` ou `Lightpanda` ;
3. **Chrome de bureau seulement** (UA `Chrome/<majeure>` + Windows, Macintosh ou
   X11/Linux hors Android, contexte sécurisé) : `navigator.userAgentData` absent,
   ou aucune marque `Chromium`/`Google Chrome` dont la version égale la majeure
   de l'UA. Edge, Opera, Brave, Vivaldi exposent `Chromium` et restent comptés ;
   les marques GREASE sont ignorées.

4. **Langue (GOU-2573)** : Chrome de bureau **Windows ou Linux** (hors Mac,
   Android, ChromeOS, Edge, Opera et dérivés), `navigator.languages` valant
   exactement `['en-US', 'en']` ou dont la première valeur commence par `zh-CN`
   (insensible à la casse), et aucune langue commençant par celle de l'édition (`fr` pour
   `fr-FR` et `fr-BE`, `de` pour `de-AT`). `languages`
   absent, vide ou non tableau : règle ignorée. Pas de condition de version ni de
   contexte sécurisé.

Tout le reste (Android/WebView, iOS `CriOS`, Firefox, Safari, contexte non
sécurisé) est compté : pas d'extension de la règle 3, risque de faux positifs.

Raison de la règle 4 : du 16 au 22/11, une ferme de vrais Chrome (Windows 154 /
Linux 152, `userAgentData` cohérent, `webdriver` faux, proxys résidentiels,
≈ 2 250 visiteurs Plausible) passait les règles 1 à 3 ; seule sa langue la
distingue. Faux positifs acceptés : ≈ 1 visiteur FR par jour en Chrome de bureau
`en-US` sans langue française (simulation GOU-2573). Pas de condition de fuseau
horaire (non vérifiable sur la vague).

Raison (GOU-1973) : un robot Tencent (AS132203) et une vague de proxys
résidentiels exécutent le JS avec un UA " Chrome Windows " ancien sans
`Sec-CH-UA`, et gonflent les visiteurs Plausible. Limite : le robot charge
toujours les pages ; ce filtre ne nettoie que Plausible. `/contrib/` et le
cookie `nudger_nav` ne changent pas.

## Trafic hors robot (GOU-5230)

`/metriks` compte par défaut les visites de `nudger.fr`, sans le robot. La
définition est codée à un seul endroit, dans api :
`org.open4goods.api.services.metriks.plausible.PlausibleTrafficFilter`. Elle
s'applique à toutes les lectures de `PlausibleStatsClient` (périodes, périodes
précédentes, jours, sources, pages).

- Compté : `event:hostname` = `nudger.fr`, sauf le robot.
- Robot : les quatre critères à la fois : `visit:source` = `Direct / None`,
  `visit:browser` = `Chrome`, `visit:os` = `Windows`, `GNU/Linux` ou `Ubuntu`
  (noms de Plausible pour Linux), `visit:country` hors `FR`, `BE`, `CH`, `LU`,
  `CA`, `MC`.

C'est une approximation : un vrai visiteur qui remplit les quatre critères est
écarté aussi. Rien n'est supprimé dans Plausible : `GET /api/metriks/live` donne
le total sans filtre dans `raw` (`visitors`, `visits`, `pageviews`), par jour et
par période, et `/metriks` affiche l'écart (`raw.visits - visits`).

Le tableau de bord de Plausible n'applique pas ce filtre : pour comparer un
chiffre avec `/metriks`, ou pour lire `web-vitals`, poser les mêmes critères.

## Event catalog

> **Filtrage robots sur `/contrib/` (GOU-1175)** : `/contrib/<jeton>` et `/api/contrib/<jeton>` refusent (403 `text/plain`, sans appel à front-api) les UA vides ou reconnus comme robots par `isbot`, plus les motifs de `NUXT_AFFILIATION_BLOCKED_USER_AGENTS` (sous-chaînes séparées par des virgules, insensibles à la casse, vide par défaut). Les IP clientes listées dans `NUXT_AFFILIATION_BLOCKED_IPS` (IP exactes ou préfixes CIDR IPv4/IPv6, séparés par des virgules, vide par défaut ; IP cliente = `CF-Connecting-IP`, sinon IP de la requête, via `server/utils/client-ip.ts`, partagé avec les routes des questions) sont refusées de la même façon, sans appel à front-api donc sans `AffiliationClick` (GOU-2577). Exception (GOU-4563) : un robot listé dans `NUXT_AFFILIATION_VERIFIED_CRAWLERS` (`Storebot-Google` par défaut) dont l'IP est vérifiée comme celle de Google (DNS inverse puis direct, `server/utils/google-crawler.ts`) est redirigé sans contrôle de cookie, sans origine ni article et avec `X-Affiliation-Crawler` ; tout 403 servi à une IP vérifiée de Google est journalisé. Voir `docs/architecture/affiliation-clicks.md`. Aucune page HTML n'est jamais rendue sous `/contrib/**` (erreurs en `text/plain`) et Plausible est désactivé côté client sur ce chemin.

> **Signal de navigation sur `/contrib/` (GOU-1184, durci par GOU-1520)** : après les règles de GOU-1175, `/contrib/<jeton>` et `/api/contrib/<jeton>` ne redirigent que si la requête porte le **cookie de navigation** `nudger_nav=1` ; sinon 403 `text/plain` "Ouvrez ce lien depuis la fiche produit sur nudger.fr" (`Cache-Control: no-store`, `X-Robots-Tag`), sans appel à front-api, donc sans `ContributionVote` ni clic transmis au réseau. Le visiteur réel sans cookie (JS désactivé, cookies bloqués) reçoit ce même message ; aucune redirection n'est faite sans cookie.
>
> **Article d'origine du clic (GOU-1829)** : le clic est attribué au dernier article `/blog/<slug>` ou `/guides/...` affiché dans le même onglet pendant la même session SPA. `app/middleware/affiliation-content.global.ts` mémorise son chemin (sans query ni hash) dans `useState('affiliation-content-path')` (`useAffiliationContentPath`) : **mémoire seulement**, aucun cookie, `localStorage` ni `sessionStorage`, donc rien à déclarer en consentement ; perdu au rechargement ou dans un nouvel onglet (sous-estimation assumée, pas de fausse attribution inter-session). Le middleware tourne au rendu serveur et avant chaque navigation client : sur la page article elle-même, l'état est écrit au serveur et transmis par le payload, donc les liens d'offre de l'article (widget compris) portent `from` dès le HTML SSR et l'hydratation lit la même valeur, sans écart (GOU-3795) ; ailleurs, il garde le dernier article. Sur un article, un clic sur un lien interne du corps (`v-html`, `app/utils/article-body-links.ts`) passe par le routeur au lieu de recharger la page, et les liens `/contrib/` du corps reçoivent `from` une fois montés. Les liens d'offre deviennent `/contrib/<jeton>?from=<chemin encodé>` (`withAffiliationContent` dans `app/utils/_product-pricing.ts`) ; le SSR n'émet `from` que sur la page de l'article (ou de la question) elle-même, jamais sur une fiche (état vierge par requête). `/contrib/` est en `Disallow` dans `robots.txt`, sauf pour les robots vérifiés (groupe dédié, GOU-4563). `server/utils/affiliation-redirect.ts` valide `from` (`shared/utils/affiliation-content-path.ts` : chemin nu, `/blog/` ou `/guides/`, 200 caractères max, sinon ignoré) et le transmet en `X-Affiliation-Content` après les gardes robot et cookie, inchangées. La query de `/contrib/` n'est jamais transmise à la cible. Voir `docs/architecture/affiliation-clicks.md`.
>
> 1. **Cookie technique `nudger_nav=1`** (obligatoire) : first-party, `Path=/`, `SameSite=Lax`, `Secure` en HTTPS, `Max-Age` 24 h, valeur constante sans donnée personnelle. Posé côté client par `app/plugins/navigation-signal.client.ts` au chargement de l'application et à chaque navigation (`page:finish`), jamais par le SSR (le HTML reste sans `Set-Cookie`, donc cacheable). Cookie de sécurité / lutte contre la fraude au clic d'affiliation, strictement nécessaire à ce service : exempté de consentement. Il n'est lu que par `/contrib/**`.
> 2. **`Referer`** : il ne suffit plus (GOU-1520). De GOU-1184 à GOU-1520, un `Referer` d'un domaine du site suffisait ; un robot à proxys résidentiels l'a forgé (`Referer: https://nudger.fr/`, sans cookie, sans page chargée) et a produit 206 redirections d'affiliation en quatre jours, alors que tous les clics humains observés portaient le cookie. Le `Referer` same-site ne sert plus qu'au chemin d'origine du clic (`X-Affiliation-Origin`, voir `docs/architecture/affiliation-clicks.md`). Les liens d'offre gardent donc `rel="sponsored nofollow noopener"` (sans `noreferrer`) et `referrerpolicy="same-origin"` (`AFFILIATE_LINK_REL`, `AFFILIATE_LINK_REFERRER_POLICY` dans `app/utils/_product-pricing.ts`) ; le clic sur une ligne du tableau d'offres passe par `openAffiliateLinkInNewTab` (même `rel`, même politique, ce que `window.open` ne permet pas). La redirection de `/contrib/` envoie `Referrer-Policy: no-referrer` : le réseau et le marchand ne reçoivent pas de referer nudger. Seule exception, une cible `amazon.fr` reçoit `strict-origin-when-cross-origin`, donc l'origine `https://nudger.fr/` sans le chemin (accord Partenaires Amazon §6(v), GOU-1396 ; voir `docs/architecture/affiliation-clicks.md`).
>
> Interrupteur : `NUXT_AFFILIATION_REQUIRE_NAVIGATION_SIGNAL=false` (vrai par défaut, seule une valeur explicite `false`/`0`/`off`/`no` coupe le contrôle) rétablit le comportement de GOU-1175 (aucun contrôle de cookie) sans nouveau build. Journal : un `warn` agrégé au plus par minute (nombre de refus depuis le précédent, un UA tronqué et les 6 premiers caractères du jeton en exemple), jamais d'IP ni de jeton entier.

### `theme-change`

A visitor clicks the light / dark theme button, in the header or in the mobile drawer (GOU-5114). Nothing is sent on
load, nor when the page follows the system.

Props:

- `theme`: theme chosen, `light` or `dark`

### `affiliate-click`

Tracks clicks on affiliate redirect links (typically `/contrib/<token>`). Emit
the event from the source offer link before the browser opens the redirect;
`/contrib/<token>` is an HTTP-only redirect and does not load analytics.

Props:

- `token` (string)
- `affiliatePlatform` (string, defaults to `unknown` until exposed by backend)
- `merchantId` (string/number, optional)
- `merchantName` (string, optional)
- `merchantSlug` (string, optional)
- `placement` (string, optional)
- `pageType` (string): `product`, `category`, `guide`, `brand`, `article`
  (blog post, same value as `list-product-click`), `home`, `search`, `compare`
  or `other`, derived from the route name without its i18n locale suffix
  (`slug___fr-FR` → `slug`)
- `productId` (string/number, optional)
- `gtin` (string/number, optional)
- `vertical` (string, optional)
- `categorySlug` (string, optional)
- `offerRank` (number, optional)
- `priceBucket` (string, optional)
- `currency` (string, optional)
- `condition` (string, optional)
- `destinationHost` (string, optional)

Do not send the full destination URL in this event. Use `destinationHost` to
keep Plausible properties low-cardinality and avoid leaking query parameters.

### `product-redirect`

Legacy affiliate redirect event (kept for compatibility).

Props:

- `token`, `placement`, `source`, `url`

### Comparator placement (DA phase 4, lot 6a)

`placement` of `affiliate-click` and `product-redirect` on `/comparer`
(`pageType: compare`): `compare-header`, the merchant links of a product in the
header (GOU-4977): the "Voir l'offre" button, for its best new offer, and the
"Occasion dès" or "Reconditionné dès" line, for its best used offer. `condition`
of `affiliate-click` tells them apart. No other merchant link on the page.

### Product page placements (fiche produit v3, 2026-12)

`placement` of `affiliate-click` and `product-redirect` on the product page:

- `product-hero`: the buy box button and its offer rows (unchanged name, so the
  before/after comparison with November 2026 holds).
- `product-section-bar`: the "Voir l'offre" button of the sticky section bar
  (desktop, once the hero is scrolled past).
- `product-mobile-buy-bar`: the button of the buy bar fixed at the bottom of
  phone screens (once the buy box is scrolled past).
- `product-hero-amazon-search`, `offers-table`, `price-row`,
  `price-row-alternative`, `price-history-cta`: unchanged.

### `hero-alternative-click`

Click on the "Mieux noté, moins cher, même usage" card of the product hero. It
opens the Nudger page of the other product, so it is not an affiliate click.

Props:

- `from` (GTIN of the product of the page)
- `to` (GTIN of the alternative)

A Plausible goal named `hero-alternative-click` must exist for it to show in the
dashboard.

### `guide-click` (GOU-5109)

Click on a guide of the "Guides d'achat" block of the product page.

Props:

- `guide`: slug of the guide
- `vertical`: vertical id
- `pageType`: `product`

A Plausible goal named `guide-click` must exist for it to show in the dashboard.

### `list-product-click` (GOU-4305)

Click on the card of a product list towards the product page: category and
sub-category pages (cards and list views), search page (vertical groups, global
results, accessories), buying guide and blog article product widgets. The
compare button, offer links and "Voir tout" do not send it; the table view does
not either (rows, not cards).

Props:

- `pageType`: `category`, `subcategory`, `search`, `guide` or `article`
- `position`: 1-based rank of the card in the list, page offset included
- `vertical`: vertical id, when the list has one
- `placement`: block of the page, when it has several lists of the same type:
  `top-rated-inset` for the inset after the standfirst of an article or a guide
  (GOU-4641; `product-widget-click` carries the same value)

Sent by `useListProductClick` (`app/composables/useListProductClick.ts`), called
by `ListProductGrid` (list card B, every list above since GOU-4544) when the page
gives it `listTracking`; `CategoryProductCardGrid` and `CategoryProductListView`
call it the same way. Each card item carries `data-list-position`, its product
link `data-list-product-link`. The guide and article widgets keep sending
`product-widget-click` too. The module stays out of `useAnalytics`, which the
entry chunk loads. A Plausible goal named `list-product-click` must exist for it
to show in the dashboard.

### `assistant-start`, `assistant-step`, `assistant-result-click` (GOU-5268)

Use of the shopping assistant (`NudgeToolWizard.vue`), sent by
`useAssistantTracking` (`app/composables/useAssistantTracking.ts`). Nothing is
sent when the section scrolls into view or when the dialog opens.

- `assistant-start`: first interaction (category, answer, button or link of the
  wizard), once per display of the wizard.
  On the "Vitrine" home page (GOU-5947), the category is chosen on a button of
  the page before the wizard is on screen: the wizard sends that start and that
  step when it opens (`initial-category-chosen`), nothing if its code fails.
- `assistant-step`: step completed (category chosen, or "Suivant"), once per
  category and step: coming back to a step sends nothing more, another category
  starts a new path.
- `assistant-result-click`: click on a recommended product, towards its page.
  The compare button and the "N résultats" link to the category do not send it.

Props, all strings:

- `placement`: `home`, `menu`, `category` (dialog of the category page) or
  `article` (assistant inside a blog article)
- `step`: step of the interaction, or step completed: `category`,
  `group-<subset group id>`, `scores`, `condition`, `recommendations`;
  `loading` while the category loads or fails
- `vertical`: vertical id, left out while no category is known

A Plausible goal must exist for each of the three names for it to show in the
dashboard, with the custom property `step`.

### `tab-click`

Tracks UI tab selection.

Props:

- `tab` (string)
- `context` (string)
- `label` (string, optional)
- `productId` (string/number, optional)

### `category-filter-change`

Tracks filter changes on category pages.

Props:

- `categoryId`, `categorySlug`
- `action` (e.g., `manual-updated`, `subset-enabled`, `cleared`; from the "Affiner votre choix" column,
  `subcategory-opened` and `parent-opened` when a link opens a sub-category or goes back to its category)
- `source` (e.g., `sidebar`, `drawer`, `active-filters`, `refine` for the choices of the
  "Affiner votre choix" column, GOU-5128; its folded filters keep `sidebar` or `drawer`)
- `subCategoryId` (sub-category opened, with `subcategory-opened` only)
- `filtersCount`
- `filterFields` (mapping names of the active manual filters; for `manual-removed`, the removed field)
- `subsetIds` (ids of the subsets active after the change)

Lists are sent as one string: sorted, deduplicated, comma-separated
(`price_lower_500,screen_large`), and left out when empty. Plausible silently
drops array and object properties (GOU-5125).

### `category-sort-usage`

Tracks category sort controls.

Props:

- `categoryId`, `categorySlug`
- `action` (`exposed`, `selected`, `order-updated`)
- `selectedField`, `selectedGroup`, `sortOrder`
- `defaultField`, `primaryOptions`, `advancedOptions`, `totalOptions`
  (`primaryOptions` and `advancedOptions` are lists, sent as above)

### `calculateur_tv`

Tracks the viewing distance → TV size calculator of the blog article
(`TvSizeCalculator.vue`, GOU-2713). Not sent at render: `calcul` is sent 800 ms
after the user changes the distance or the resolution.

Props:

- `action` (`calcul`, `clic_sous_categorie`: click on the link, also when it leads to the TV category
  page because the size has no sub-category)
- `taille` (recommended size, in inches)
- `resolution` (`4k`, `full-hd`)

### `search`

Tracks search submissions.

Props:

- `query`, `source`, `results`

### `search-focus`

Tracks focus on search inputs to measure intent.

Props:

- `location` (page or component identifier)
- `queryLength`

### `open-data-download`

Tracks open data download actions.

Props:

- `dataset`, `method`, `href`

### `open-data-link`

Tracks clicks on the `/opendata`, `/opendata/gtin` and `/opendata/isbn` pages blocks "Explore products" and "Also available on" (emitted by `trackOpenDataOutboundClick`). Respects Do Not Track like every other event.

Props (low cardinality, no GTIN):

- `block`: `explore-products` | `mirrors`
- `target`: `category` | `product` | `datagouv` | `huggingface` | `kaggle` | `figshare`
- `page`: `opendata` | `gtin` | `isbn`
- `category`: category slug (`verticalId`, e.g. `tv`), only for `category` and `product` targets

Plausible setup: create a custom event goal named `open-data-link` (Settings > Goals > Add goal > Custom event), then register the custom properties `block`, `target`, `page` and `category` (Settings > Custom properties) to break the goal down.

### `file-download`

Tracks generic file downloads (e.g., PDF documentation).

Props:

- `fileType`, `url`, `label`, `context`

### `section-view`

Tracks section visibility (intersection observed).

Props:

- `sectionId`, `page`, `label`

### `web-vitals` (GOU-2703)

Real-user Core Web Vitals, sent by `app/plugins/web-vitals.client.ts` with the
`web-vitals` library (loaded after mount). One event per metric (LCP, INP, CLS,
TTFB), reported once per page load by about 10 % of the loads: the decision is
taken once per load with `runtimeConfig.public.webVitalsSampleRate`
(`WEB_VITALS_SAMPLE_RATE`, 0 to 1, default 0.1; invalid values fall back to
0.1). The events go through `trackEvent`, so the Plausible guard applies
unchanged (Do Not Track, `/contrib/`, local referrer, automated browsers,
`enabled`). Hard navigations only: the template is the landing page's.

Props:

- `metric`: `LCP`, `INP`, `CLS` or `TTFB`
- `template`: `fiche`, `categorie`, `sous-categorie`, `blog`, `guide`,
  `opendata`, `recherche`, `comparateur` or `autre` (same rules as the Metriks
  Search Console templates, `resolvePageTemplate` in `app/utils/web-vitals.ts`;
  `recherche` (`/rechercher`) and `comparateur` (`/comparer`) are RUM-only,
  both pages being `noindex`. Before GOU-3590 they were counted in
  `categorie`: compare `categorie` across that release with care)
- `rating`: `good`, `needs-improvement` or `poor` (web-vitals thresholds)
- `value`: integer, milliseconds, or CLS x 1000

Plausible setup: add the goal `web-vitals` and the custom properties `metric`,
`template`, `rating`, `value`. Read the share of `poor` per `metric` and
`template`; the median needs the `value` breakdown. Read it with the filter of
"Trafic hors robot" above, to cover the same visits as `/metriks`.

### `share-resolution-*`

Tracks the web-share product resolution flow.

Events:

- `share-resolution-start`
- `share-resolution-select`
- `share-resolution-resolved`
- `share-resolution-timeout`
- `share-resolution-error`

Props vary by event and include `originUrl`, `mode`,
`productId`, `source`, and `candidates`.

### `ai-review-methodology-click`

Tracks clicks from AI review request UI to the methodology page.

Props:

- `location`
- `labelVariant` (dialog only)

### `ai-review-request-variant-view`

Tracks the displayed AI review request CTA variant.

Props:

- `location`
- `labelVariant`

## Plausible dashboard setup

Configure these custom properties on the Plausible site to make the affiliation
goal useful in the self-hosted UI:

- `affiliatePlatform`
- `merchantSlug`
- `merchantName`
- `placement`
- `gtin`
- `vertical`
- `categorySlug`
- `offerRank`
- `priceBucket`
- `currency`
- `condition`
- `destinationHost`
- `metric`, `template`, `rating`, `value` (`web-vitals` goal)
- `pageType`, `position` (`list-product-click` goal; `placement` above)
- `guide` (`guide-click` goal; `pageType` and `vertical` above)
- `theme` (`theme-change` goal)
- `step` (`assistant-*` goals; `placement` and `vertical` above)

Use `affiliate-click` as the canonical affiliation conversion goal. Keep
`product-redirect` only for historical comparisons while dashboards migrate.

## Implementation tips

1. **Use the composable**: `const { trackEvent, trackSearch, ... } = useAnalytics()`.
2. **Prefer semantic events**: If an interaction already maps to a helper
   (`trackAffiliateClick`, `trackFilterChange`, etc.), use it instead of
   `trackEvent` directly.
3. **Avoid personal data**: keep props to identifiers and UI context.
4. **Keep props stable**: analytics dashboards rely on consistent event names.
