# Miroirs open data (lot 4, GOU-2241)

Le passage hebdomadaire de `api` publie les zips et `manifest.json` sur `data.nudger.fr` (voir
[opendata-generation.md](opendata-generation.md) et [architecture/opendata.md](../architecture/opendata.md)). Le
workflow `🪞 Open data → miroirs` (`.github/workflows/opendataMirrors.yml`) aligne ensuite les miroirs publics sur ce
manifest. Il ne tourne pas dans `api` et n'ajoute donc aucune charge au passage hebdomadaire.

## Fonctionnement

- Le script `scripts/opendata/mirrors.py` lit le manifest public, compare chaque miroir et n'écrit que ce qui diffère.
  Un manifest inchangé n'écrit rien : le workflow peut donc tourner chaque jour (06:17 UTC).
- Sans `--apply`, il affiche seulement le plan, sans aucun identifiant.
- Garde-fou Decitre : un manifest qui annonce une colonne `classification_decitre_*` arrête le script avant toute
  écriture (décision du 15/11/2026, export nettoyé depuis le commit `3596c0632`).
- Un miroir n'écrit rien tant que sa variable de dépôt ne vaut pas `enabled`. Le planning l'ignore, et `mode: apply`
  échoue.

## data.gouv.fr

Jeu `base-de-codes-barres-noms-et-categories-produits` (id `61a770901d3bb2a227b5a6d3`, organisation open4good).

- Chaque jeu du manifest devient une ressource distante (`filetype: remote`). Elle pointe vers son URL
  `data.nudger.fr`, avec sa taille (`filesize`) et son sha256 (`checksum`). Les ressources GTIN et ISBN de 2025 sont
  reprises (même nom de fichier), et les jeux impact du lot 2 sont créés.
- Une ressource qui n'est pas au manifest est laissée telle quelle, et le plan la signale. Une ressource en double d'un
  fichier du manifest garde son ancienne URL : le job la signale par un avertissement GitHub, à supprimer à la main.
- La mise à jour du jeu renvoie ses mots-clés et sa couverture temporelle tels que lus : udata efface ces deux champs
  quand un PUT les omet.
- La description du jeu est remplacée par un texte qui donne les liens vers `/opendata`, `/opendata/gtin`,
  `/opendata/isbn` et `/opendata/impact`. La fréquence reste `weekly`.
- data.europa.eu moissonne ce jeu : ses distributions et ses descriptions suivent au moissonnage suivant.

## Activation

1. Créer l'environnement GitHub `opendata-mirrors` sur `open4good/open4goods`, limité à la branche `main`.
2. Y déposer le secret `DATAGOUV_API_KEY` : la clé API d'un compte membre de l'organisation open4good sur
   data.gouv.fr. Elle ne va dans aucun dépôt.
3. Lancer le workflow avec `mirror: datagouv` et `mode: test`. Relire le plan dans le journal.
4. Poser la variable de dépôt `OPENDATA_MIRROR_DATAGOUV` = `enabled`.
5. Lancer le workflow avec `mode: apply`, puis relancer `mode: test` : le plan doit afficher `nothing to write`.
6. Attendre le passage du robot de data.gouv.fr (hydra), qui relit chaque URL. La date affichée d'une ressource
   distante vient de son analyse (`extras.analysis:last-modified-at`, lue dans le `Last-Modified` de R2), et l'alerte
   de fichier inaccessible vient de `extras.check:*`. Les deux ne changent qu'après ce passage. Contrôler ensuite la
   date des ressources, l'absence d'alerte de fréquence et de fichier inaccessible, les mots-clés et la couverture
   temporelle du jeu (renvoyés tels quels par le script), et l'en-tête du fichier ISBN, sans colonne
   `classification_decitre_*`.

Pour couper le miroir, retirer la variable : le planning l'ignore dès le jour suivant.

## Hors du workflow

- Kaggle se met à jour seul depuis l'URL `data.nudger.fr` (lot 0, GOU-2238).
- Figshare se met à jour à la main.
- La suppression d'anciennes versions Zenodo passe par le support Zenodo, après une approbation board.
