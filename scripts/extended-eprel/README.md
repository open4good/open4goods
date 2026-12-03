# Extended EPREL : collecte par Claude Code headless (outil de POC)

Outil du POC GOU-3273 (verticales hors EPREL : portables, aspirateurs), livré par GOU-3274. Pour chaque produit
d'un échantillon, un run `claude -p` cherche sur le web les paramètres de la fiche de catégorie et rend un JSON
validé ; le script contrôle ensuite chaque extrait cité sur la page téléchargée. **L'agent extrait, le code
calcule** (conversions d'unités, Wh dérivés). Rien n'est écrit dans Elasticsearch ; le modèle et les verticales ne
changent pas.

| Fichier | Rôle |
|---|---|
| `collect-prompt.md` | Le prompt de collecte (le " skill "), rendu avec la fiche et le produit. |
| `categories/<id>.yml` | Fiche d'un pilote, reprise du § 2 du document `qualification-<id>` de GOU-3273. |
| `schema/collect-output.schema.json` | Schéma de sortie ; `sheet.build_schema` le spécialise par fiche. |
| `collect.py` | Lanceur : un run par GTIN, par lots, avec reprise ; relevé des coûts. |
| `isolation.py` | Espace réseau isolé des runs et proxy de sortie filtrant (GOU-3494). |
| `quote_check.py` | Contrôle d'extrait : téléchargement, instantané, vérification, motifs de rejet. |
| `summarize.py` | Agrégation des artefacts en CSV. |

## Installation

```bash
python3 -m venv ~/extended-eprel/venv
~/extended-eprel/venv/bin/pip install -r scripts/extended-eprel/requirements.txt
# Repli Playwright (pages rendues en JavaScript), recommandé :
~/extended-eprel/venv/bin/pip install -r scripts/extended-eprel/requirements-playwright.txt
~/extended-eprel/venv/bin/python -m playwright install chromium-headless-shell
```

Le CLI `claude` doit être dans le `PATH` (essais faits avec 2.1.302), ainsi que `rootlesskit` et `setpriv` pour
l'isolation réseau (paquets `rootlesskit` et `util-linux` ; déjà présents sur l'hôte de build pour Docker rootless).

## Lancer un lot

Échantillon : un fichier JSON Lines, un produit par ligne. Seuls `gtin`, `brand`, `model` et `offerNames` sont
lus ; tout autre champ (par exemple la note de l'indice FR) est ignoré et n'atteint jamais l'agent (test à
l'aveugle).

```json
{"gtin": "04711636364959", "brand": "ASUS", "model": "90NB14W2-M01KC0", "offerNames": ["ASUS Zenbook 14 OLED UX3405CA-DICQD1066X"]}
```

```bash
export EXTENDED_EPREL_CLAUDE_CODE_OAUTH_TOKEN=...   # ou CLAUDE_CODE_OAUTH_TOKEN, ou ANTHROPIC_API_KEY (choix : GOU-3292)
~/extended-eprel/venv/bin/python scripts/extended-eprel/collect.py \
  --sheet scripts/extended-eprel/categories/laptop.yml \
  --sample ~/extended-eprel/samples/laptop-trial.jsonl \
  --out ~/extended-eprel/artefacts --model claude-opus-5-5 --batch-size 2
~/extended-eprel/venv/bin/python scripts/extended-eprel/summarize.py \
  --artefacts ~/extended-eprel/artefacts --csv-dir ~/extended-eprel/summary
```

- **Lots et reprise.** Un appel traite au plus `--batch-size` produits pas encore contrôlés, avec `--pause`
  secondes entre deux runs, et ne lance plus de run si la durée écoulée plus `--run-timeout` dépasse `--max-wall`
  (570 s) : chaque appel tient sous 10 min au premier plan. On relance la même commande pour continuer ; un GTIN
  qui a un `controlled.json` est sauté, un run en échec (`failed.json`) est retenté.
- **Un seul essai à la fois** : les runs partagent l'abonnement de la flotte.
- **Arrêt** sur une erreur d'authentification (code 2).
- `--inherit-home` garde le `HOME` de l'appelant pour utiliser son propre login Claude Code (poste d'un humain).
- `--no-isolate` lance les runs sans l'isolation réseau (poste sans `rootlesskit`) ; à ne pas utiliser sur un hôte
  qui sert d'autres services.

## Confinement de l'agent

Commande lancée (voir `collect.build_command`) :

```text
rootlesskit --net=none --pidns python3 -I isolation.py shim --socket <proxy.sock> --port 3128 --
  setpriv --no-new-privs --inh-caps=-all --ambient-caps=-all --bounding-set=-all --
claude -p --model <modèle> --output-format stream-json --verbose --json-schema <schéma de la fiche>
  --tools WebSearch,WebFetch --allowedTools WebSearch WebFetch
  --disallowedTools mcp__* "WebFetch(domain:localhost)" "WebFetch(domain:127.*.*.*)" ... "WebFetch(domain:<cet hôte>)"
  --strict-mcp-config --setting-sources "" --safe-mode --permission-mode dontAsk
  --no-session-persistence --max-turns 40
```

- `--tools` fixe les outils **disponibles** (`--allowedTools` ne fait que les pré-approuver) ; `dontAsk` refuse
  tout ce qui n'est pas pré-approuvé ; `--strict-mcp-config` sans `--mcp-config` et `--disallowedTools mcp__*`
  : aucun MCP ; `--setting-sources ""` et `--safe-mode` : ni réglages, ni CLAUDE.md, ni hooks, ni plugins.
- **Lectures locales refusées** (défense en profondeur) : `WebFetch` lit les pages depuis l'hôte, qui sert la bêta.
  Des règles `WebFetch(domain:...)` refusent `localhost`, `*.localhost`, `*.local`, `*.internal`, `*.lan`,
  `*.home.arpa`, `0.0.0.0`, `127.*.*.*`, `10.*.*.*`, `172.16-31.*.*`, `192.168.*.*`, `169.254.*.*`, `::1` et les
  noms de l'hôte (`collect.WEBFETCH_DENIED_HOSTS`). Le CLI compare le nom d'hôte de l'URL tel qu'écrit (casse
  ignorée, `*.` pour tout sous-domaine, `*` ailleurs pour un seul label) et un refus l'emporte sur `--allowedTools`.
  Après le run, chaque URL passée à `WebFetch` est résolue et contrôlée comme au contrôle d'extrait : une destination
  non publique **annule** le run (`sandbox_violation`), même si le CLI l'a refusée, car l'agent a suivi une
  instruction de la page.
- Environnement `env -i` : `HOME` (un répertoire **vide et neuf** par run), `PATH`, `DISABLE_AUTOUPDATER=1`, les
  variables du proxy (`HTTPS_PROXY`, `HTTP_PROXY`) et le seul identifiant Anthropic (`CLAUDE_CODE_OAUTH_TOKEN` ou
  `ANTHROPIC_API_KEY`). Répertoire de travail vide. L'agent n'a ni shell ni lecture de fichier : il ne peut pas lire
  cet identifiant. L'identifiant passe par l'environnement du seul sous-processus : il n'est écrit ni sur disque ni
  dans les artefacts.
- **Preuve par run** : `stream-json --verbose` donne l'événement `init` (outils disponibles, serveurs MCP) et chaque
  appel d'outil. Un run dont l'`init` liste un autre outil que `WebSearch`, `WebFetch` et `StructuredOutput`
  (ajouté par le CLI pour `--json-schema`), qui a un serveur MCP ou qui appelle un autre outil est **annulé**
  (`sandbox_violation`) ; la liste figure dans `runs.csv` (`toolsAvailable`, `toolCalls`).
- Les pages lues sont des données : le prompt l'impose, et le contrôle d'extrait ne garde que des valeurs lues par
  le script lui-même sur la page citée.

### Isolation réseau (par défaut)

L'hôte de build sert aussi la bêta. Les règles du CLI et le contrôle d'après-run ne suffisent pas (voir le risque
résiduel plus bas) : chaque run tourne dans un **espace réseau qui n'a que son propre loopback**
(`rootlesskit --net=none --pidns` : espaces utilisateur, réseau et PID de l'utilisateur appelant, sans root, sans
Docker ni conteneur). Le loopback de l'hôte, ses autres interfaces et toutes les plages privées y sont injoignables
**par construction**, quelle que soit l'écriture de l'adresse (`2130706433`, `0x7f.1`, IPv6 mappée, nom qui résout
en privé). La seule sortie est un proxy HTTP :

```text
claude (sans capacité, setpriv) -> 127.0.0.1:3128 dans l'espace (shim) -> socket Unix 0600 -> EgressProxy (lanceur)
```

- `EgressProxy` accepte `CONNECT` (HTTPS) et les requêtes en forme absolue (HTTP simple, une requête par
  connexion), résout lui-même le nom, refuse un port autre que 80 et 443 et toute adresse refusée par
  `DestinationGuard` (non publique, ou **adresse d'une interface de cet hôte**, y compris son adresse publique),
  puis se connecte à l'adresse contrôlée : pas de seconde résolution, donc pas de rebinding DNS. La résolution DNS
  se fait côté lanceur ; l'espace isolé n'a pas de DNS.
- Sortent donc seulement HTTPS et HTTP vers des adresses publiques : API Anthropic, télémétrie du CLI, lecture web
  (`WebFetch`). `WebSearch` s'exécute côté API.
- Une requête du run refusée par le proxy **annule** le run (`sandbox_violation`, `egress refused`). Toutes les
  décisions (autorisée, refusée, échec) sont gardées dans `<gtin>/egress.jsonl` ; `controlled.json` porte
  `isolated: true`.
- Le lanceur vérifie avant le premier run que l'espace peut être créé et s'arrête sinon (`--no-isolate` pour s'en
  passer sciemment).
- **Nettoyage** : rien à retirer. Ni conteneur ni image ; l'espace (et tout processus qu'il contient, grâce à
  `--pidns`) disparaît avec le run, timeout compris ; le socket du proxy est dans un répertoire temporaire supprimé
  en fin de run.
- **Prérequis de l'hôte** : `rootlesskit` (profil AppArmor fourni par le paquet). Un `unshare -rn` direct est refusé
  par `kernel.apparmor_restrict_unprivileged_userns=1` sur l'hôte de build.

Preuve (GOU-3494) : `IsolatedNamespaceTest` ouvre un écouteur sur toutes les adresses de l'hôte et tente, depuis
l'espace, une connexion directe et une connexion par le proxy vers `127.0.0.1`, `localhost`, `2130706433`, `0x7f.1`,
`[::1]`, `[::ffff:127.0.0.1]` et chaque adresse des interfaces : toutes échouent, l'écouteur ne voit aucune
connexion. Le test est sauté là où `rootlesskit` manque (CI GitHub).

## Contrôle d'extrait

Le script télécharge chaque URL citée (HTTP simple, `User-Agent` identifié, une requête par hôte et par seconde ;
PDF lus par `pypdf`). Si la page n'a pas de texte, ou si l'extrait ou l'identité n'est pas dans le texte HTTP, il
lit la version rendue par Playwright, à travers le proxy de sortie (les tableaux de caractéristiques sont souvent
chargés en JavaScript). Une
réponse 401, 403 ou 429 n'est jamais contournée. Chaque page est gardée en instantané (`snapshots/<hash>.txt` et
`.json` : URL, statut, méthode, date, sha256 du texte).

**Destinations publiques seulement.** Les URL citées viennent d'un agent qui lit des pages non fiables : une page
piégée peut lui faire citer `http://127.0.0.1:9200/...` ou `http://169.254.169.254/...`. Avant toute requête,
`DestinationGuard` exige `http` ou `https`, le port 80 ou 443, et un hôte dont **toutes** les adresses sont globales
(ni privée, ni loopback, ni link-local, ni partagée `100.64/10`, ni réservée, multicast ou non spécifiée, y compris
l'IPv4 contenue dans une IPv6 : mappée, 6to4, Teredo, NAT64) et ne sont pas celles des interfaces de cet hôte (lues
dans `/proc/net/fib_trie` et `/proc/net/if_inet6` à chaque contrôle). Le contrôle porte sur l'URL, sur **chaque
redirection** (`HTTPRedirectHandler`), sur l'adresse réellement connectée (parade au rebinding DNS côté HTTP) et,
côté Playwright, sur chaque requête de la page (document, sous-ressources, cadres, chaque saut de redirection, par
`context.route`), puis sur l'adresse connectée par le proxy de sortie, que Chromium et `route.fetch` traversent
(loopback compris : Playwright ajoute `<-loopback>`) ; service workers et WebSockets sont coupés. Une destination refusée
n'est jamais demandée, rien n'est gardé dans `snapshots/` et ses valeurs sont rejetées (`fetch_refused`). La CLI n'a
aucune option pour relâcher ce contrôle ; seuls les tests passent une garde qui admet leur serveur `127.0.0.1`.

Normalisation de la comparaison : casse, accents, espaces (dont insécables), guillemets et tirets typographiques,
balisage Markdown ou de tableau (`| * _ # > ~`) et deux-points ne comptent pas. Une valeur est **gardée** si tous
les contrôles passent, sinon **rejetée** avec l'un de ces motifs :

| Motif | Cause |
|---|---|
| `fetch_refused` | destination non publique (adresse privée, loopback, link-local...) ou port autre que 80 et 443 |
| `fetch_blocked` | HTTP 401, 403 ou 429 |
| `fetch_failed` | autre erreur HTTP ou réseau, contenu non lisible |
| `page_empty` | page sans texte, même rendue |
| `quote_too_short` | extrait de moins de 8 caractères ou réduit à la valeur |
| `quote_not_on_page` | extrait absent de la page |
| `value_not_in_quote` | la valeur n'est pas dans l'extrait (nombre comparé aussi en décimal : `1.8` = `1,8`) |
| `identity_not_on_page` | preuve d'identité absente de la même page |
| `identity_gtin_mismatch` | preuve de type GTIN qui n'est pas le GTIN demandé |
| `unit_not_admitted` | unité absente de la table `units` de la fiche |
| `value_unparseable` | nombre ambigu (`1,800`) ou booléen autre que `true`/`false` |
| `scope_not_admitted` | portée `FAMILY` pour un paramètre `SKU` seulement |

Les valeurs gardées sont converties par le code dans l'unité de la fiche (`normalized`) ; plusieurs valeurs gardées
différentes pour un paramètre sont marquées `conflict`.

## Artefacts (`--out`, hors du dépôt)

```text
<out>/runs.csv                         un relevé par run (tentatives en échec comprises)
<out>/<fiche>/schema.json              schéma passé au CLI
<out>/<fiche>/<gtin>/prompt.md         prompt envoyé (preuve de l'aveugle)
<out>/<fiche>/<gtin>/transcript.jsonl  événements stream-json du run
<out>/<fiche>/<gtin>/raw.json          sortie structurée de l'agent
<out>/<fiche>/<gtin>/controlled.json   valeurs gardées ou rejetées, motifs, instantanés, valeurs dérivées
<out>/<fiche>/<gtin>/failed.json       statut d'un run sans sortie exploitable
<out>/<fiche>/<gtin>/egress.jsonl      décisions du proxy de sortie (run isolé : `agent`, contrôle d'extrait : `check`)
<out>/<fiche>/<gtin>/snapshots/        pages téléchargées
```

`runs.csv` : tokens d'entrée, de cache et de sortie, requêtes de recherche et de lecture, coût estimé par le CLI
(`total_cost_usd`, estimation côté client), durées totale et API, nombre de tours, version du CLI, modèle demandé
et modèles utilisés, outils disponibles et appelés, valeurs proposées, gardées, rejetées.

`summarize.py` écrit `coverage.csv` (couverture par paramètre), `products.csv` (critères réels G et D par fiche),
`rejections.csv` (rejets par motif) et `costs.csv` (coût, durée, tours et tokens par fiche et par statut).

## Limites connues

- `WebFetch` passe la page à un petit modèle qui répond à la requête de l'agent : son extrait peut être reformulé.
  Parade intégrée au prompt : demander à `WebFetch` de recopier mot pour mot les lignes utiles. Le taux de
  `quote_not_on_page` mesure ce qu'il en reste ; s'il reste haut, l'étape suivante est de faire relire les pages
  par le script et de donner à l'agent les URL seulement (il ne fait plus que chercher et choisir).
- Une valeur booléenne n'est pas vérifiable dans l'extrait (" n'est pas remplaçable " donne `false`) : seule sa
  présence sur la page l'est. Le jeu de référence QA mesure la justesse.
- **Risque résiduel des lectures locales.** Sans isolation (`--no-isolate`), les règles du CLI portent sur le nom
  écrit dans l'URL : une IP non listée (`100.64.0.1`, `fd00::1`, IPv6 mappée), une autre écriture (`2130706433`,
  `0x7f.1`) ou un nom public qui résout vers une adresse privée passent, et la lecture a lieu avant le contrôle
  d'après-run. L'isolation réseau (par défaut) ferme ce chemin. Restent :
  - les **sockets Unix** : l'espace isolé partage le système de fichiers de l'utilisateur (le socket Docker rootless
    par exemple). L'agent n'a que `WebSearch` et `WebFetch`, qui ne parlent qu'HTTP(S) par le proxy : il ne peut pas
    les ouvrir ;
  - une adresse publique qui mène à l'hôte sans être sur ses interfaces (IP de bascule, NAT) passe par le chemin
    public, comme pour n'importe quel client d'Internet : le pare-feu externe s'applique ;
  - le proxy écoute aussi en TCP sur `127.0.0.1` pendant le contrôle d'extrait (port libre au hasard) : un autre
    processus local pourrait s'en servir, avec les mêmes refus.
- Le coût relevé est celui que calcule le CLI ; avec l'abonnement, il sert à projeter le coût sur une clé API.

## Passage à l'agent-runner (document `integration`)

L'`agent-runner` (`docs/architecture/agent-runner-api.md`) exécute déjà Claude Code avec `--bare`, `--tools
WebSearch,WebFetch`, `dontAsk`, `--strict-mcp-config`, `--json-schema` et un environnement vide. Pour y passer :

1. **Clé API dédiée** (`ANTHROPIC_API_KEY`, `--bare` n'accepte pas l'OAuth), liée à GOU-3064 ; l'identifiant
   du POC est choisi dans GOU-3292.
2. **Preuve de confinement** : il lit `--output-format json` (le résultat seul). Il faudrait lire `stream-json
   --verbose`, ou au moins renvoyer les outils de l'`init` et les appels d'outils, pour garder la règle
   `sandbox_violation`.
3. **Relevés** : renvoyer aussi `num_turns`, `duration_ms`, `modelUsage` et la version du CLI.
4. **Contrôle d'extrait côté Java** : un service qui reprend `quote_check.py` (normalisation, motifs) sur le
   comportement de l'ancien `UrlFetchingService` (HTTP puis Playwright), avec la provenance par valeur (URL,
   extrait, date, sha256, versions du prompt et du modèle) dans une source `DataFragment` distincte.
