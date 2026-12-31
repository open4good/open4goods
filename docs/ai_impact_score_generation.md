# Proposer des poids d'ImpactScore avec l'IA

L'IA **propose** des poids, elle ne change jamais la méthode. Chaque réponse devient un fichier à part, avec ses
preuves, contrôlé par le code. Les fichiers en vigueur, `verticals/src/main/resources/impactscores/*.yml`, ne sont
jamais écrits par ce circuit : les modifier reste une PR relue (GOU-5819).

## Le circuit

1. `POST /verticals/{vertical}/impactscore/proposals` (`api`, rôle administrateur) lance un **vote** : M modèles, N
   passages chacun.
2. Le service lit la **matrice active** de la verticale (`activeCriteriasPonderation()`, donc le bloc `v2` en V2) et
   les critères **candidats** passés en paramètre, moins les critères retirés du vote (`excluded`). Il ne lit ni la liste de l'audit V1, ni la couverture des données.
3. Il résout une seule fois le prompt `impactscore-generation`, puis l'envoie à chaque modèle.
4. Chaque réponse est contrôlée (section Les contrôles), puis écrite dans
   `proposals/<verticale>/<date>-<modèle>-<n>.json`.
5. Le vote écrit ses statistiques dans `proposals/<verticale>/<date>-vote.json`.

Un seul vote à la fois par verticale : tant que le premier tourne, un second reçoit une réponse 409. Le verrou est le
fichier `proposals/.<verticale>.lock` ; il se libère même si le serveur s'arrête en cours de vote.

Code : `WeightsProposalService` (vote), `ProposalChecker` et `HttpEvidence` (contrôles), `VoteStatistics`,
paquet `org.open4goods.api.services.impactscore`.

| Paramètre | Rôle | Par défaut |
|---|---|---|
| `candidates` | critères à pondérer en plus de ceux de la matrice active | aucun |
| `excluded` | critères actifs à retirer du vote | aucun |
| `models` | modèles, écrits `FOURNISSEUR:modèle` | `voteModels` |
| `runs` | passages par modèle | `voteRuns` (5) |
| `date` | date du vote, dans le nom des fichiers ; la même date reprend un vote | aujourd'hui |

`GET /verticals/{vertical}/impactscore/proposal-prompt?candidates=&excluded=` rend le prompt résolu sans appeler de modèle.

Une clé mal écrite est refusée (réponse 400) avant tout appel, sinon le vote payé porterait sur la mauvaise liste :

- `excluded` n'accepte que les critères de produit de la matrice active ;
- un critère candidat existe dans la matrice d'attributs de la verticale, ou à défaut dans le catalogue
  (`attributes/*.yml`), qui donne alors sa description, son sens, ses bornes et le nombre de chacune de ses valeurs
  (`numericMapping`) : la dalle des TV, `DISPLAY_PANEL_FAMILY`, n'est dans aucune matrice tant qu'aucune version ne la
  pondère ;
- un même critère ne peut pas être candidat et retiré.

Retirer un critère du vote ne le retire pas de la méthode : cela reste une PR relue.

Les critères de marque gardent la part décidée hors du modèle : le vote ne pondère que les critères de produit, entre
eux, avec une somme de 1. Le poids actuel n'est pas montré au modèle, pour ne pas lui souffler la réponse ; il est
gardé dans le fichier (`activeWeights`) pour mesurer l'écart. Quand des critères sont retirés, les poids actifs
restants sont remis à une somme de 1 : le retrait ne compte pas comme un désaccord du vote.

## Le fichier de proposition

| Champ | Contenu |
|---|---|
| `status` | `ACCEPTED`, `REJECTED` (avec `rejections`) ou `INCOMPLETE` (modèle ou page sans réponse) |
| `modelSpec`, `responseModel` | modèle demandé ; modèle qui a vraiment répondu, selon le fournisseur (`null` s'il ne le dit pas) |
| `promptFingerprint` | 16 premiers caractères du SHA-256 du prompt résolu et du schéma de réponse |
| `activeWeights`, `candidates`, `methodologyVersion` | la méthode en vigueur au moment du vote ; `activeWeights` sans les critères retirés, somme de 1 |
| `excluded` | critères actifs retirés du vote ; absent des fichiers d'avant GOU-5862, qui se relisent toujours |
| `weights` | les poids proposés, tels quels : une somme fausse n'est pas corrigée |
| `rejections` | contrôle en échec, critère concerné, raison |
| `evidence` | requêtes et pages rendues par le fournisseur, requêtes déclarées par le modèle, statut HTTP des pages contrôlées, métadonnées brutes |
| `usage` | consommation : `inputTokens`, `outputTokens` (raisonnement compris), `reasoningTokens`, `searches` ; `null` pour ce que le fournisseur ne dit pas |
| `costUsd`, `durationMs` | coût quand le fournisseur le donne (Claude), durée |
| `answer`, `rawContent` | réponse lue ; réponse brute |

Par critère, la réponse (`WeightsAnswer`) porte : poids, impact, écart réel entre produits, un chiffre, ses sources
(adresse, titre, citation, CELEX), une phrase publiable en français et les critères qui font doublon.

## Les contrôles

Une réponse en échec est gardée avec ses motifs. Rien n'est réparé.

| Contrôle | Refusé quand |
|---|---|
| `TRUNCATED` | la réponse est coupée (limite de tokens) |
| `INVALID_JSON` | le JSON est invalide |
| `MISSING_CRITERION`, `UNKNOWN_CRITERION` | un critère manque, ou n'est pas dans la liste |
| `INVALID_WEIGHT`, `WEIGHT_SUM` | un poids est hors de 0 à 1 ; la somme n'est pas 1 |
| `NO_SOURCE` | un poids non nul n'a aucune source |
| `HEAVY_WEIGHT_SOURCES` | un poids dépasse 0,45 sans deux sources à deux adresses différentes |
| `REPEALED_EU_TEXT` | le texte de l'Union européenne est abrogé, ou son numéro CELEX inconnu |
| `DEAD_LINK` | la page ne répond pas ou n'existe pas |
| `QUOTE_NOT_FOUND` | la citation n'est pas dans la page, ou est trop courte pour prouver quelque chose |
| `CHECK_UNAVAILABLE` | la page ou le registre ne répond pas pour l'instant, même dans une seule langue pour un texte européen : passage `INCOMPLETE`, pas rejeté |

- **Textes européens** : EUR-Lex renvoie une page anti-robot aux programmes. Le texte et sa validité sont donc lus à
  l'Office des publications (CELLAR et SPARQL), par le numéro CELEX. Pour une version consolidée, c'est l'acte de base
  qui est contrôlé.
- **Citations** : comparées sans tenir compte des espaces, des majuscules ni des coupures de ligne, dans le texte
  d'une page HTML ou d'un PDF. Un site qui refuse les programmes (réponse 403) ne peut pas servir de preuve.
- **Adresses** : seules les adresses publiques sont lues. Chaque redirection est vérifiée avant d'être suivie.

Ces contrôles prouvent qu'une source existe et dit ce qui est cité. Ils ne prouvent pas que le poids est juste.

## Le vote

- **Reprise** : relancer avec la même date garde les passages acceptés et rejetés, et refait les incomplets. Si seule
  une page n'avait pas répondu, la réponse gardée est contrôlée à nouveau, sans payer un nouvel appel.
- **Un vote, un prompt** : si le prompt ou les critères ont changé depuis, la reprise est refusée. Prends une autre
  date.
- **Statistiques**, sur les réponses acceptées : médiane, quartiles et écart interquartile par critère ; part de poids
  déplacée entre deux passages d'un même modèle (`withinModel`) et entre modèles (`betweenModels`) ; médianes ramenées
  à une somme de 1 (`medianWeights`) ; part déplacée par rapport à `activeWeights` (`movedVsActive`) ; passages
  acceptés, rejetés et incomplets par modèle.
- **Consommation**, sur tous les passages, acceptés ou non : total par modèle dans `usage` de `<date>-vote.json`
  (tokens, recherches, `costUsd`). Gemini et OpenAI ne donnent pas de coût : calcule-le avec leurs prix du jour.
  `runsWithoutUsage` compte les passages dont la consommation est inconnue ; le total est alors un minimum.

## Réglages

`api`, `verticals-generation-config` :

- `proposalsFolder` : `/opt/open4goods/proposals` par défaut ;
- `voteModels` : `GEMINI:gemini-3.1-pro-preview`, `OPEN_AI:gpt-5.2`, `CLAUDE_CLI:claude-opus-5-6` ;
- `voteRuns` : 5.

Accès des fournisseurs :

- **Gemini** : projet et identifiants Vertex ;
- **OpenAI** : `spring.ai.openai.api-key` ;
- **Claude** : la commande `claude` de l'hôte, déjà connectée à un compte. Éteint par défaut, s'allume par
  `gen-ai-config.claude-cli.enabled: true` (`command`, `timeout-minutes`, `max-budget-usd`). La commande part dans un
  dossier temporaire vide, avec `--safe-mode` : elle ne charge ni les consignes ni les réglages de l'hôte.

**N'allume pas Claude sur l'API de la bêta** : elle tourne en root, et une page web lue par le modèle ne doit pas
pouvoir agir avec ces droits. Lance ses passages depuis un autre hôte (section suivante).

Un fournisseur absent donne des passages `INCOMPLETE` ; le vote continue avec les autres. Un appel à Gemini ou à OpenAI
est arrêté au bout de `timeoutMs`, réglé dans le prompt. Un refus d'OpenAI garde son code HTTP et le début de sa réponse
dans `error`.

## Voter avec Claude hors du serveur

`WeightsVoteManualTest` fait le même vote que le serveur, avec les mêmes contrôles et les mêmes fichiers. Il est éteint
par défaut et **appelle le vrai modèle**. Depuis la racine du dépôt, sur un hôte où `claude auth status` répond
`loggedIn: true` :

```bash
mvn test -pl api -am -Dtest=WeightsVoteManualTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dimpactscore.vote.vertical=refrigerator \
  -Dimpactscore.vote.prompts=/chemin/open4goods-config/prompts \
  -Dimpactscore.vote.output=/chemin/proposals \
  -Dimpactscore.vote.runs=5
```

| Propriété `impactscore.vote.*` | Rôle | Par défaut |
|---|---|---|
| `vertical` | verticale ; sans elle, le test est ignoré | obligatoire |
| `prompts` | dossier des prompts d'`open4goods-config` | obligatoire |
| `output` | dossier des propositions, hors de `target` qu'un build efface | obligatoire |
| `candidates`, `excluded`, `models` | listes séparées par des virgules ; seuls les modèles `CLAUDE_CLI` répondent ici | aucun, aucun, `CLAUDE_CLI:claude-opus-5-6` |
| `runs`, `date` | passages par modèle ; date du vote | 1, aujourd'hui |
| `command`, `timeout-minutes`, `max-budget-usd` | commande, délai et plafond **par passage** | `claude`, 20, 3 |

Le test échoue si un passage reste `INCOMPLETE` : relance la même commande avec la même `date`, seuls ces passages sont
refaits. Pour réunir ce vote et celui de la bêta, prends la même date, les mêmes `candidates` et les mêmes
`excluded`, copie les fichiers de propositions dans le même dossier, puis relance le vote avec tous les modèles et le
même `runs` : les passages déjà faits sont relus, sans nouvel appel.

## Le prompt

`prompts/impactscore-generation.yml`, dans le dépôt privé `open4goods-config`. Variables, toutes données par le
service : `VERTICAL_NAME`, `CURRENT_DATE`, `CRITERIA` (une ligne par critère : clé, actif ou candidat, description,
sens, bornes, et valeurs pour un critère hors matrice), `CRITERIA_JSON`, `METHODOLOGY_VERSION`, et `LANGUAGE`, `LANGUAGE_CODE`, `MARKET` (non utilisées : les
poids sont les mêmes sur tous les marchés, ADR 0025, section 9). Une variable absente arrête la génération.

- Les textes s'injectent sans échappement, `[(${CRITERIA})]` : `[[${...}]]` remplace les apostrophes par des codes HTML.
- Le format de réponse vient du schéma de `WeightsAnswer`, ajouté par `PromptService` ; le prompt explique chaque
  champ. Changer l'un demande de relire l'autre.
- Le prompt et le code se déploient ensemble quand une variable change.

Règles de fond à garder : comparaison relative dans une catégorie, pas une ACV ; mix électrique européen ; critère
inconnu = valeur basse publiée ; aucun poids justifié par la disponibilité de la donnée ; aucun ordre de grandeur
soufflé au modèle.

## L'ancien audit V1

Les fichiers `impactscores/*.yml` gardent la réponse de la V1 (`aiResult`, classe `ImpactScoreAiResult`), affichée par
la page de méthode sous une étiquette V1. Ce circuit ne l'écrit plus. Son ancien générateur (`GET
/verticals/{v}/ecoscore`, `GET .../suggestions/impact-prompt`, `POST .../suggestions/impact-config`) est retiré.
