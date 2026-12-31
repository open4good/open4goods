# Batch bêta à la demande

GOU-5868. Le workflow `🧪 Batch bêta` (`.github/workflows/betaBatch.yml`) lance en bêta le batch d'une ou plusieurs
verticales, sans attendre celui de 13:00. **Bêta seulement** : l'environnement est écrit dans le workflow, aucune entrée
ne le choisit, et le script vérifie le nom de l'hôte dans la commande même de chaque appel. Logique et tests :
`scripts/deploy/beta_batch.py`, `scripts/tests/beta_batch_test.py`.

## Lancer

```bash
gh workflow run betaBatch.yml -R open4good/open4goods -f verticals=wine-cooler,freezer \
  -f expected_sha=<SHA mergé> -f issue=GOU-123
gh run list -R open4good/open4goods --workflow betaBatch.yml -L 3
gh run watch <run-id> -R open4good/open4goods --exit-status
```

| Entrée             | Effet                                                                                              |
| ------------------ | -------------------------------------------------------------------------------------------------- |
| `verticals`        | Requise. Identifiants séparés par des virgules, lancés dans cet ordre, l'un après l'autre.          |
| `reference_source` | Source de `GET /reference-datasets` à reprojeter avant les batchs, par exemple `tco-certified`.     |
| `eprel_replay`     | `true` : EPREL est rejoué sur toute la verticale avant son batch. À cocher si une règle d'appariement change : sinon, les fiches cherchées depuis peu sont sautées. |
| `expected_sha`     | 7 à 40 caractères. L'api en marche doit contenir ce commit.                                        |
| `issue`            | Carte affichée dans le nom du run et dans son résumé.                                              |

Le workflow ne tourne que depuis `main` ; sur une autre branche, le job est sauté.

## Refus

Un refus rend le run rouge, avec sa raison dans l'annotation et dans le résumé. Rien n'est lancé.

- **Code** : l'api en marche ne contient pas `expected_sha`. Le contrôle lit le `commit` de `GET /batch/status`, donc le
  code démarré, pas le JAR publié. Attendre la fin du déploiement bêta, qui peut être différé par un batch.
- **Place prise** : un batch tourne déjà, complet ou d'une verticale.
- **Heure de Paris** : aucun lancement
  - de 12:45 à 13:05 (batch complet de 13:00) ;
  - de 19:45 à 20:05, du dimanche au jeudi (batch complet de 20:00) ;
  - de 23:00 à 23:20 (import des flux de 23:13), puis jusqu'à 12:45 tant qu'un flux est en file (`GET /feed/queue`) ou
    en lecture (`GET /feeds/reads`). Une relecture de flux du matin compte aussi.

  Après 13:05 et 20:05, un batch complet qui dure encore donne le refus "place prise".
- **Fin prévue** après la prochaine de ces limites (12:45, 19:45 ou 23:00), ou après la durée maximale du run (285 min).
- **Projection en cours**, de n'importe quelle source, passage à blanc compris : elle réécrit des fiches entières, comme
  un batch, et l'un peut effacer l'autre. Le refus nomme la source et son état. Attendre `IDLE` dans `GET /reference-datasets`.
- **Source** inconnue ou désactivée en bêta.

La fin prévue additionne :

| Part                    | Durée comptée                                                                                      |
| ----------------------- | -------------------------------------------------------------------------------------------------- |
| Chaque verticale        | Sa dernière ligne `end in N s` de `batch-timings.log` ou de ses archives, plus 50 %. 45 min sans durée connue ; si le journal est illisible, un avertissement le dit. |
| Projection              | 10 min. Écriture et passage à blanc de `tco-certified` ont pris environ 4 min en tout.             |
| Rejeu EPREL             | 30 min par verticale. Pas mesuré seul : les 10 verticales ont pris 5 h 51 le jour bêta le plus chargé en recherches EPREL, 1 h 13 le plus léger, soit 28 min de plus chacune. À revoir après les premiers rejeux. |

Tous les contrôles sont refaits avant chaque verticale, pour elle seule. S'il manque du temps, le run s'arrête, passe au
rouge et liste les verticales non lancées.

## Déroulé

1. **Projection**, si demandée : `POST /reference-datasets/<source>/project?dryRun=false`, puis attente d'un rapport
   postérieur à l'appel, sans erreur ni abandon. Un passage à blanc suit : s'il annonce encore des fiches à modifier, le run
   affiche un avertissement (un flux a pu écrire entre-temps). Il contrôle l'état de la source, **pas ce que le batch
   relira**. La projection ne pose pas `api-batch.marker` : un déploiement peut la couper, passage à blanc compris. Sans
   rapport, le run échoue et aucun batch ne part.
2. **Batchs**, l'un après l'autre : `POST /batch/<verticale>` répond 202 avec un `runId`, puis `GET /batch/status` est lu
   toutes les 10 s jusqu'à l'état final. C'est l'api qui garantit que le batch lit les fiches projetées : elle attend
   l'écriture des fiches en file et rafraîchit l'index avant chaque batch à la demande, qui finit sinon en `FAILED`.

Le run échoue, et ne lance pas la suite, dès qu'une verticale ne finit pas en `COMPLETED` avec sa ligne
`Batch of vertical <id> : end in ... rejected=N`. Un `rejected` supérieur à 0, dans cette ligne ou dans
l'état, est un avertissement.

**Résumé**, écrit même en échec : SHA en marche, rapports de projection, ligne de fin de chaque verticale, alertes
ImpactScore, verticales non lancées. Copier les alertes utiles sur la carte : le batch suivant ne les redit pas.

## Limites

- **Un seul run à la fois.** GitHub ne garde qu'un run en attente : un troisième lancement annule le deuxième. Regarder
  `gh run list` avant de lancer.
- **Annuler le run n'arrête pas le batch**, qui tourne dans l'api. Le lancement suivant est refusé jusqu'à sa fin.
- **Coupures** : une lecture est réessayée pendant 10 min. Un lancement coupé n'est refait que si l'api montre qu'elle
  n'a rien reçu.
- **`runId` inconnu** : l'état du batch est en mémoire, un redémarrage de l'api l'efface et le run échoue,
  même si le batch a réussi. Le message d'échec dit ce que contient le journal des durées :
  - ligne de fin présente : le batch a mis ses fiches en file, et l'api attend leur écriture avant un redémarrage, sauf
    redémarrage forcé. Ses alertes et son compte final de rejets sont perdus ;
  - aucune ligne de fin : le batch a été coupé, n'a rien indexé (`NOT_INDEXED`) ou a échoué. Le relancer donne la cause ;
  - journal illisible : issue inconnue. Lire le journal sur l'hôte (Ops) avant de relancer.
- **Redémarrage différé** : un déploiement arrivé pendant un batch redémarre l'api dans la minute qui suit sa fin. Le
  script attend 70 s entre deux verticales pour le laisser passer. Un run lancé juste après la fin d'un autre batch peut
  encore être coupé par lui.
- **Projection lancée après le contrôle**, donc pendant un batch, à la main ou par son horaire : le workflow ne la voit
  pas, et l'api ne la refuse pas. Ne pas en lancer tant qu'un batch tourne.
- Le batch d'une verticale ne nettoie pas les fiches sorties des verticales : seul le batch complet le fait.

## Clé admin

Le `curl` lancé sur l'hôte lit la clé dans `/etc/open4goods/secrets/api/admin-key` et la reçoit par son entrée standard.
Elle n'est ni un secret de ce workflow, ni un argument, ni dans un log. Les logs et résumés de ce dépôt sont publics : le
script ne recopie aucun message de SSH et retire des textes de l'api les URL, les adresses IP, les noms suivis d'un port
et le nom de l'hôte bêta. Un autre nom d'hôte cité seul, sans port, n'est pas reconnu.
