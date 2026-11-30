<!-- Copie du document `ligne-editoriale` de GOU-3060, révision 108b6bea (approuvée par Goulven le 29/11/2026). Seuls les caractères interdits par frontend/config/lint-forbidden.json ont été adaptés. -->

# Ligne éditoriale Nudger (brouillon à valider par Goulven)

Révision du 29/11/2026. Les décisions de Goulven du 29/11 sont intégrées : signature "l'équipe Nudger", référence Back Market, images assouplies (sauf logos de marchands), règles du 15 et 16/11 inchangées (liens, produits, dates, prix, sources).

## 1. Constat (mesures du 29/11/2026, 74 articles de `frontend/content/blog/fr/`)
- Médiane de 750 mots ; 68 articles sans image dans le corps ; 66 sans tableau.
- Les plus récents s'alourdissent : "classe énergétique" = 1 731 mots au fichier du 29/11 (1 592 mesurés plus tôt), des paragraphes de plus de 50 mots, 4 tableaux de chiffres, aucun graphique.
- Tous signés `o4g`, tous clos par "Rédigé avec l'aide d'une IA", aucun ne prend position. Les anciens articles ouvrent par "Vous vous demandez... ? Nudger se penche sur la question", gras à chaque ligne, émojis en intertitres.
- `docs/business/mission-and-tonality.md` donne des valeurs, pas une voix.

## 2. Ce que je retiens de Back Market (et ce que j'écarte)
Lecture : le guide "iPhone neuf ou reconditionné" (backmarket.fr/fr-fr/c/iphone/iphone-new-or-refurbished) et "Choisir un iPhone reconditionné" (backmarket.fr/content/smartphones/comment-choisir-iphone-reconditionne/71). Les pages du blog et des guides ont répondu 403 ou 404 à mon outil de lecture ; je n'ai donc vu qu'une partie, et je n'ai aucune capture : QA ou Goulven doivent compléter la comparaison visuelle.

À retenir :
- une page = une question d'acheteur, répondue dès l'ouverture ;
- date de mise à jour, temps de lecture et auteur visibles en tête ;
- sommaire cliquable, intertitres en deux niveaux, paragraphes de 3 à 5 lignes ;
- listes numérotées de conseils concrets ("vérifiez la santé de la batterie : au moins 80 %") plutôt que des généralités ;
- une bannière et des visuels qui ponctuent le texte ; articles voisins en pied de page ;
- un vrai auteur, avec une bio : le lecteur sait qui parle.

À écarter :
- le ton commercial ("découvrez tous nos...", appel à l'achat répété à chaque section) : nous orientons vers le meilleur Impact Score, pas vers un stock ;
- les recommandations qui servent le vendeur : Back Market est juge et partie ; nous montrons les données et l'incertitude ;
- l'absence de tableaux et de chiffres sourcés ; leurs textes, leurs visuels et leur structure à l'identique.

## 3. Qui parle, à qui
- **Qui** : l'équipe Nudger. "Nous" assumé : nous avons mesuré, nous avons trouvé, nous recommandons. Signature `author: "l'équipe Nudger"`. Pas de `o4g`.
- **À qui** : une personne qui va acheter un appareil (téléviseur, frigo, lave-linge, four, smartphone) dans les semaines qui viennent, qui n'est pas experte, qui a un budget, et qui n'aime pas qu'on lui fasse la morale. Vouvoiement.
- **Ce que nous offrons que personne d'autre n'a** : des données publiques mesurées sur tout le catalogue (offres actives, Impact Score, EPREL), ouvertes et reproductibles.

## 4. La position de Nudger
Trois convictions, qu'on peut défendre par des chiffres :
1. **Le meilleur achat est souvent celui qu'on ne fait pas** (réparer, garder, reconditionner), puis l'appareil le mieux noté de sa catégorie, à prix comparable.
2. **L'étiquette ne dit pas tout** : classe énergétique, indice de réparabilité et argument commercial sont des repères, pas des verdicts.
3. **Le prix et l'impact ne s'opposent pas aussi souvent qu'on le dit** : nous le montrons modèle par modèle.

Nous ne faisons pas la morale, nous ne promettons pas de sauver la planète avec un achat, et nous ne vendons pas : nous sommes rémunérés à l'affiliation, et nous le disons.

## 5. Le ton
**On fait**
- Répondre dans les deux premières phrases, avec un chiffre daté.
- Dire "nous" et "vous". Une phrase courte après une longue.
- Un exemple concret par conseil (un modèle de la catégorie, un écart de prix, un nombre de kWh).
- Dire ce que nous ne savons pas (donnée manquante, échantillon petit).
- Une anecdote ou une image par article quand elle éclaire (la voiture diesel peinte en vert pour le greenwashing).
- Prendre position quand les données la soutiennent : "Notre choix" sur le produit en tête du widget, "À éviter" sur un type d'achat ou un critère, jamais sur une marque sans fait sourcé (décision du 29/11/2026).

**On ne fait pas**
- Les ouvertures "Vous vous demandez... ? Nudger se penche sur la question", "Plongeons", "Dans un monde où", "Il est essentiel de", "En conclusion", "N'hésitez pas".
- Le gras à chaque ligne, les émojis dans les intertitres (proposition : retirés), les points d'exclamation.
- La culpabilisation ("vous devriez...") ; l'écologie présentée comme un sacrifice.
- Les définitions de dictionnaire en ouverture ; les listes de généralités sans exemple.
- Citer une marque dans un constat défavorable sans fait sourcé et reproductible (règle inchangée).

## 6. Rubriques récurrentes
| Rubrique | Format | Fréquence |
|---|---|---|
| **Le chiffre du mois** | Un chiffre Nudger, sa lecture, un graphique | mensuelle |
| **Avant d'acheter** | Fiche pratique d'une question précise (taille, capacité, critère) | hebdo, routine fiche |
| **Mythe ou réalité** | Une idée reçue testée sur nos données | 2 par mois |
| **L'actu de l'achat** | Black Friday, soldes, nouvelle règle, prix de l'énergie | selon l'actualité, routine article |
| **Réparer, garder, revendre** | Quoi faire avant de racheter | mensuelle |
| **Dans les coulisses** | Comment nous calculons (Impact Score, EPREL) | rare |

## 7. Étalon avant / après (paragraphes réels du blog)
Les "après" respectent le lint (pas de guillemets français, pas de tiret long) et les seuils du skill. Les chiffres des "après" sont ceux du texte d'origine ; ceux qui n'y figurent pas sont signalés `[à sourcer]`.

### 1. Ouverture d'article (`l-empreinte-carbone-des-refrigerateurs`)
**Avant** : "Si le **réfrigérateur** est un outil incontournable de nos cuisines, évidemment grâce au confort qu'il offre au quotidien pour tout individu, il reste néanmoins un appareil électrique ayant un impact sur la planète. Entre les matières premières nécessaires à sa fabrication et son usage sur la durée, **l'empreinte carbone des réfrigérateurs** mérite donc d'être évaluée. Mais alors, vous vous demandez peut-être comment la calculer et quelle est sa valeur ? Nudger se penche sur la question dans cet article."

**Après** : "Un réfrigérateur émet en moyenne 325 kg de CO₂e sur dix ans, selon Impact CO2. Nous avons regardé d'où vient ce chiffre, et ce qui le fait varier d'un modèle à l'autre."

Ce qui change : le chiffre d'abord, la source, la promesse de l'article en une phrase.

### 2. Ouverture d'un sujet de société (`l-impact-environnemental-d-un-four`)
**Avant** : "Le four est l'un des appareils les plus courants dans nos cuisines. Qu'il soit électrique ou à gaz, il accompagne notre quotidien. Pourtant, derrière ce confort se cache un **impact environnemental bien réel**. Et dans cette optique, on pense spontanément à la consommation d'électricité lors de la cuisson. Mais l'empreinte d'un four va bien au-delà."

**Après** : "Quand on pense à l'impact d'un four, on pense à l'électricité de la cuisson. C'est la mauvaise piste : sur 273 kg de CO₂e estimés pour un four électrique, l'essentiel part avant le premier gâteau."

### 3. Paragraphe de données (`classe-energetique-a-a-g-etiquette-ou-impact-score`)
**Avant** : "À volume proche, un modèle médian de classe C consomme 78 kWh de moins par an qu'un modèle médian de classe E (147 contre 225 kWh). Au tarif réglementé d'environ 0,20 € le kWh TTC (option Base, tarif en vigueur depuis le 01/08/2026, délibération n° 2026-147 de la CRE du 15/07/2026), cela représente environ 15,61 € par an, soit un peu plus de 150 € sur dix ans si le tarif restait identique. L'écart avec la classe A atteint 117 kWh par an (environ 23,41 €), mais seuls 5 modèles de cette tranche de volume sont en classe A : prenez ce chiffre comme un ordre de grandeur."

**Après** (deux blocs), avec un chiffre mis en avant :
> **78 kWh par an** : l'écart entre un frigo de classe C et un frigo de classe E, à volume proche (250 à 350 L).
>
> Au tarif réglementé du 01/08/2026 (0,20 € le kWh TTC, délibération CRE n° 2026-147), cela fait environ 15 € par an, 150 € sur dix ans. La classe A ferait mieux, mais nous n'en comptons que 5 dans cette tranche de volume : un ordre de grandeur, pas une promesse.

Le tableau de la classe C à E reste, mais en 4 colonnes au plus et sous cette phrase.

### 4. Définition (`la-difference-entre-occasion-et-reconditionne`)
**Avant** : "Un produit d'occasion est un bien qui a déjà servi et qui est revendu **en l'état**. Il peut s'agir d'un objet vendu par un particulier, d'un produit issu d'un déstockage ou d'un appareil ayant déjà eu un ou plusieurs propriétaires. Dans ce cas, le produit n'a pas nécessairement été testé, réparé ou nettoyé de manière professionnelle. Vous achetez ce que vous voyez, avec parfois peu d'informations sur l'historique réel du produit."

**Après** : "L'occasion, c'est un appareil revendu tel quel. Personne ne l'a testé pour vous : vous achetez ce que vous voyez, souvent sans connaître son historique. Le reconditionné, lui, passe par un atelier."

### 5. Appel à l'action en fin d'article (`qu-est-ce-que-l-effet-rebond...`)
**Avant** : "Vous pouvez notamment **envisager d'acquérir le réfrigérateur le moins impactant de sa catégorie**. Et pour ce faire, vous pouvez alors utiliser l'outil dédié de Nudger qui analyse les modèles présents sur le marché pour déterminer un Impact Score de chaque produit. Envie d'essayer ? Découvrez notre outil de recherche →"

**Après** (avec widget) : "Pour éviter l'effet rebond, visez le réfrigérateur le mieux noté de sa catégorie, pas le plus grand. Voici les trois meilleurs Impact Scores avec offre active :" puis le widget `guide-product-grid` avec `subcategory`.

### 6. Humour et image (`comprendre-le-greenwashing-en-quelques-mots`, déjà bon)
**Avant** : "Autrement dit, c'est un peu comme repeindre un vieux moteur diesel en vert pour faire croire qu'il est électrique."
**Après** : inchangé. À garder comme étalon d'image : une comparaison courte, concrète, sans leçon. Le défaut de cet article est ailleurs (l'ouverture "Vous avez déjà vu une marque...", "Nudger vous propose de se pencher..." : à réécrire comme le 1).

## 8. Politique d'images (décision du 29/11 : assouplissement total, hors logos de marchands)
| Usage | Type de visuel | Remarque |
|---|---|---|
| Couverture | Couverture "chiffrée" (`pnpm blog:cover`), ou photo ou illustration générée | Sans chiffre solide, photo ou illustration |
| Un chiffre qui compte | Encadré "chiffre clé" (bloc à créer) ; à défaut une ligne en gras seule | Plutôt qu'un tableau |
| Comparer des valeurs (classes, tailles, années) | Graphique en barres ou en lignes, ou tableau de 4 colonnes au plus | Un graphique si plus de 6 lignes |
| Expliquer un mécanisme (cycle de vie, étiquette) | Schéma | Texte alternatif qui reprend la conclusion |
| Ambiance, anecdote | Photo (libre de droits) ou illustration générée | Jamais un produit réel de marque présenté comme le nôtre |
| Produits | Widget `guide-product-grid` seulement | Règle du 15/11 inchangée |

- **Logos** : jamais le logo d'un marchand, affilié ou non (règle du 16/11 conservée). Logo d'un organisme public, d'une association ou d'un label : permis, avec l'URL officielle dans `sources`.
- **Photos** : banque libre (Unsplash, Pexels, Wikimedia Commons), licence et auteur dans `sources` ; pas de photo trouvée au hasard sur le web ; pas de visage identifiable sans source.
- **Illustrations générées** : permises, avec la mention "Illustration générée par IA" en légende ; pas de produit ou de marque réalistes, pas de faux graphique ou de faux texte dans l'image.
- **Graphiques et schémas** : les données, la source et la date sont écrites sous l'image ; les valeurs sont dans le texte alternatif ou le texte voisin.
- **Texte alternatif** : une phrase qui dit ce que l'image montre ou conclut ("Part des frigos par classe : 53 % en E"), pas "graphique" ni le nom du fichier. Image décorative : alt vide.
- **Fichiers** : `/images/blog/{slug}/`, WebP ou PNG, 1 200 px de large au plus, moins de 200 Ko si possible.

## 9. Mise en œuvre
Les règles vérifiables sont dans `skill-redaction`. Les blocs que je voudrais en plus sont listés dans ce document, pour la carte du CTO :
- encadré "À retenir" (3 à 4 puces) en tête des contenus longs ;
- bloc "chiffre clé" (valeur, légende, source, date) ;
- graphique intégré (barres, lignes) à partir de données du frontmatter ou d'un fichier CSV, avec texte alternatif généré ;
- sommaire cliquable et temps de lecture en tête ;
- bloc auteur "l'équipe Nudger" avec date de mise à jour ;
- encadré "Notre choix" / "À éviter" si Goulven valide l'avis tranché ;
- tableau lisible à 375 px (défilement ou cartes), à vérifier avec le thème du blog (GOU-3058).
