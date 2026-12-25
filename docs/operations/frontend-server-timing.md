# `Server-Timing` des pages rendues par le serveur

Depuis GOU-5143, chaque page HTML du frontend SSR porte un en-tête `Server-Timing`. Il dit où passe le temps d'un
rendu, sans accès au serveur : `curl -sI`, ou l'onglet Réseau du navigateur.

```
server-timing: render;dur=367.4, wait;dur=86.7, api;dur=38.9;desc="4 calls"
```

| Mesure | Contenu |
| --- | --- |
| `render` | Temps écoulé entre l'arrivée de la requête dans Nitro et l'envoi de la page. |
| `wait` | Temps où au moins un appel HTTP du rendu est en cours. Des appels parallèles comptent une fois. |
| `api` | Somme des durées des appels à front-api, corps compris, et leur nombre. Des appels parallèles s'additionnent : `api` peut dépasser `wait`. |

`render − wait` est le temps de calcul du rendu : Vue, sérialisation, attente du processeur. L'en-tête est public :
il ne contient que des durées et ces trois noms, jamais une URL ni un hôte.

## Fonctionnement

`frontend/server/plugins/server-timing.ts` (logique dans `frontend/server/utils/server-timing.ts`) observe le
`fetch` du processus et relie chaque appel à la requête en cours.

Pendant un rendu, un appel à `/api/...` est une vraie requête HTTP vers le serveur lui-même
(`frontend/app/plugins/api-token.server.ts`), que n'importe quel worker peut recevoir. La route `/api` donne donc ses
propres chiffres dans l'en-tête `Server-Timing` de sa réponse, et la page les additionne. Cet en-tête est aussi
visible sur les appels `/api` du navigateur.

## Lire les chiffres

- **Page servie par le cache Cloudflare** (`cf-cache-status: HIT`, `STALE` ou `UPDATING`) : l'en-tête est stocké
  avec la page. Il donne les durées du rendu d'origine, pas celles de la visite. Pour mesurer un rendu, prendre une
  page hors cache (`MISS`, `DYNAMIC`).
- **Route servie par le cache de Nitro** : elle n'appelle pas front-api et compte 0 appel. Le nombre d'appels varie
  donc d'un rendu à l'autre, et d'un worker à l'autre. Un appel compté à chaque rendu sur une route censée être en
  cache montre que Nitro ne la stocke pas.
- **Serveur chargé** : un worker occupé par un autre rendu lit les réponses en retard. `wait` et `api` contiennent
  alors cette attente : comparer avec une requête seule avant d'accuser front-api.
- **`wait` moins `api`**, sans appels parallèles : coût du passage par HTTP, dont la sérialisation des réponses.
- Une route `/api` en erreur ne donne pas ses chiffres : ses appels manquent dans `api`, leur durée reste dans `wait`.

Contrôle sur le build : `frontend/tests/ci/server-timing.spec.ts`.
