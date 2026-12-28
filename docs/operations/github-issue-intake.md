# Issues GitHub ouvertes par un humain : réveil de Growth (GOU-5399)

Quand une personne ouvre une issue sur `open4good/open4goods`, ou envoie un feedback depuis le site, le workflow
`📥 Issue ouverte → Growth` (`.github/workflows/issueIntake.yml`) appelle le webhook signé d'une routine Paperclip, qui
crée une carte pour Growth.

## Fonctionnement

- Déclencheurs : ouverture d'une issue (`issues`, type `opened`) et lancement à la main avec un numéro. Une
  modification, un libellé ou un commentaire ne déclenche rien.
- `scripts/github/issue_intake.py resolve` lit sur l'API GitHub le type de l'auteur et les libellés. Une issue ouverte
  par un bot (`user.type` = `Bot`) n'envoie rien. `GoulvenF` n'est pas filtré : les feedbacks du site sont créés à son
  nom.
- `issue_intake.py send` envoie `{"number": 4714, "kind": "feedback"}`. `kind` vaut `feedback` si l'issue porte ce
  libellé, sinon `issue`. Le titre, le texte et l'auteur ne sont ni utilisés, ni affichés, ni envoyés : Growth lit
  l'issue publique.
- Signature du mode HMAC de Paperclip : en-têtes `X-Paperclip-Timestamp` (secondes Unix) et
  `X-Paperclip-Signature: sha256=<HMAC-SHA256 de "<timestamp>.<corps>">`.
- Erreur réseau, `429` ou `5xx` : trois nouveaux essais, après 5, 15 puis 45 secondes, avec la même signature.
  Paperclip refuse une signature déjà acceptée, donc un essai dont la réponse s'est perdue ne crée pas deux cartes. Tout
  autre refus, ou un quatrième échec, met le job au rouge.
- Le workflow n'écrit rien sur GitHub (`contents: read`, `issues: read`).

## Mise en place

Dans l'environnement GitHub `issue-intake`, **limité à la branche `main`** :

| Secret | Contenu |
| --- | --- |
| `ISSUE_INTAKE_WEBHOOK_URL` | URL du déclencheur webhook de la routine Growth |
| `ISSUE_INTAKE_WEBHOOK_SECRET` | secret de signature HMAC de ce déclencheur |

Seule l'étape d'envoi les reçoit. S'il en manque un, le job reste vert avec un avertissement et n'envoie rien.

GitHub crée lui-même l'environnement, **sans restriction de branche**, au premier passage du workflow. Vérifier la
limite à `main` avant d'y poser les secrets.

## Essai et rejeu

```bash
gh workflow run issueIntake.yml -R open4good/open4goods -f number=4714
gh run list -R open4good/open4goods --workflow issueIntake.yml -L 1
```

- L'essai suit le même chemin qu'une vraie ouverture et crée une vraie carte chez Growth.
- Un numéro qui n'est pas un entier positif, une pull request ou une issue inconnue met le job au rouge, sans envoi.
- L'avertissement `received as a setup test of the trigger` veut dire que le déclencheur Paperclip était encore en
  cours de réglage : aucune carte n'est créée, relancer l'essai.
- Job rouge : lire l'étape `📨 Send to Growth`, corriger, puis relancer le job (`gh run rerun <run-id>`) ou le lancer à
  la main avec le numéro. Un `401` vient du secret de signature, un `409` d'un déclencheur ou d'une routine désactivés.
- Relancer un envoi déjà réussi crée une deuxième carte.

## Arrêt

Désactiver le workflow : `gh workflow disable issueIntake.yml -R open4good/open4goods`. Désactiver seulement le
déclencheur dans Paperclip met chaque job au rouge (`409`). Supprimer les secrets ensuite si l'arrêt est définitif.
