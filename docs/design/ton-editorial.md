# Charte éditoriale Nudger : expert, indépendant, engagé

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Source : GOU-3619 (Growth), intégrée telle quelle.

Version du 04/12/2026 ; points ouverts tranchés par Goulven le 07/12/2026 (§ 6). Les 14 choix des fondations visuelles ne portent pas sur cette page. Destinée à un agent qui rédige (texte de l'interface, pages, articles) et à intégrer dans `docs/design/`.

**Sources des exemples** : chaînes de `frontend/i18n/locales/fr-FR.json` (clé indiquée entre crochets), `frontend/server/utils/static-content-blocs.ts` (page équipe), audit `audit-phases-1-2` et `notes-detaillees` de GOU-3455 (prod du 02/12/2026, constats confirmés le 04/12 par Goulven). Les textes du blog viennent de GOU-3060 (`ligne-editoriale`, approuvée le 29/11).

**Décisions de Goulven reprises sans réouverture** : image " expert, indépendant, engagé " ; à éviter " gadget, bas de gamme, moralisateur " ; " engagé " = prendre position avec des preuves (score montré même mauvais, verdict clair, occasion et reconditionné à côté du neuf, sources citées), sans faire la leçon ni culpabiliser.

## 0. La charte en dix lignes
1. Une phrase = un fait, une source ou un verdict. Pas d'ambiance.
2. Le verdict d'abord, la preuve juste après, la limite ensuite.
3. Le score est montré même quand il est mauvais.
4. L'occasion et le reconditionné sont présentés à côté du neuf, avec la même place.
5. Les liens d'affiliation sont annoncés, et ils ne changent pas le classement.
6. On dit " nous " (l'équipe Nudger) et " vous ". Jamais " on " pour parler de Nudger, jamais " tu ".
7. Pas d'émoji dans le texte, pas de point d'exclamation, pas d'argot, pas de références de jeu ou de film.
8. Pas de " il faut ", " vous devez ", " pensez à la planète ". On montre l'écart, l'acheteur décide.
9. On reconnaît les limites et les erreurs, avec la date.
10. Un texte qu'on ne peut pas sourcer est supprimé ou reformulé en fait vérifiable.

## 1. Règles par adjectif

### Expert (précis, mesuré, sourcé)
| # | Règle | Oui | Non |
|---|---|---|---|
| E1 | Un chiffre avec son unité, sa source et sa date plutôt qu'un qualificatif | " Une note sur 20 pour comparer des produits d'une même catégorie, à partir de données publiques... La méthode est publiée, versionnée et datée. " [`impactScorePage.hero.intro`] | " Un des meilleurs comparateurs " [`home.hero.highlights.price.subtitle`] : affirmation sans mesure |
| E2 | Le mot technique est utilisé s'il est le bon ; sinon on dit la chose | " Nous sommes experts en données et en IA, pas en ACV. " [`impactScorePage.not.items.lca`] : on nomme ce qu'on sait et ce qu'on ne sait pas | " parcourir sa taxonomie et trouver plus vite le bon rayon " [`categories.navigation.grid.subtitle`] : jargon (taxonomie) puis métaphore de magasin |
| E3 | Une seule langue par page : le français | Titres et libellés de l'interface en français | Notes de version " 🥳 Welcome to v1.0.96 ", puces " Anchor weights on lifecycle materiality... " sur une page de méthode (audit 02/12) |
| E4 | Dire ce qu'on ne publie pas et pourquoi | " Le score agrégé... ne sont pas publiés : la méthode de calcul est en cours d'audit... pour que chacun puisse les vérifier. " [`opendata.impact.noScore`] | Un bouton " Crédits restants : indisponible " [`home.hero.aiSummary.creditsFallback`] : un état interne exposé sans explication |
| E5 | Accorder correctement, vérifier les noms | " Explorez les sous-catégories et les sélections associées aux {category}. " est à reformuler pour accorder avec " maison et jardin " (audit : " les sélections associées aux maison et jardin ") | Coquille " Nuger ", rôle remplacé par un nom (audit, page équipe) |

### Indépendant (aucune influence, aucune complaisance)
| # | Règle | Oui | Non |
|---|---|---|---|
| I1 | Annoncer l'affiliation à chaque endroit où il y a un lien marchand, et dire qu'elle ne change pas le classement | " Liens affiliés : Nudger peut percevoir une commission, sans effet sur le classement. " [`product.hero.buyBox.disclosure`] ; " Nous pouvons être rémunérés à l'affiliation si vous achetez via ces liens ; cela ne change pas notre choix. " [`docs.blocks.ourPick.affiliation`] | Un lien marchand sans mention |
| I2 | Ne qualifier un marchand que par un critère affiché | " Aucun classement du site n'utilise cette rémunération... Il n'existe pas d'emplacement payant ou sponsorisé " (page Classement et référencement, note ton 5/5) | " Un réseau de commerçants et un écosystème engagés pour des achats plus responsables " [`partners.hero.subtitle`] : aucun critère, et des marchands généralistes y figurent (audit) |
| I3 | Pas de flatterie ni de remerciement de façade envers les partenaires | " Marchands partenaires " suivi de la liste et de ce qu'ils nous versent | " Ils nous font confiance " [`partners.affiliation.title`], " Rejoignez l'aventure " [`partners.cta.eyebrow`] |
| I4 | Une marque n'est citée dans un constat défavorable qu'avec un fait sourcé et reproductible (règle du blog, inchangée) | " À volume proche, un modèle médian de classe C consomme 78 kWh de moins par an qu'un modèle médian de classe E " (blog) | " Cette marque est à fuir " sans donnée |
| I5 | Les données ouvertes sont un moyen de contrôle, pas un slogan | " Les jeux de données Nudger sont publiés pour que vous puissiez auditer nos scores " [`opensource.resources.opendata.description`] | " Open bar " [`opendata.hero.subtitle`] |

### Engagé (position prise avec des preuves, sans leçon)
| # | Règle | Oui | Non |
|---|---|---|---|
| G1 | Le verdict est clair, même défavorable | " Prix au-dessus de l'habituel " [`product.hero.verdict.price.poor`] | Verdict tiède sans proposition (" Impact correct. " sans alternative : note ton 3/5, audit) |
| G2 | Le mauvais score est affiché | " {score}/20 : seul produit noté de sa catégorie, aucune comparaison de position n'est possible. " [`components.impactScore.why.onlyRated`] : on dit ce que la note vaut | Masquer ou arrondir un score faible ; afficher " Score indisponible " sans la raison quand elle existe |
| G3 | L'occasion et le reconditionné ont leur place à côté du neuf | " Nudger vous laisse choisir, et met en avant les offres d'occasion dès qu'il y en a. " [`home.objections.items.reuse.answer`] | Une fiche où seul le neuf est montré (audit : article sans offre d'occasion) |
| G4 | La position vient d'un chiffre, la conclusion est écrite à côté | " Notre choix " sur le produit en tête du widget, " À éviter " sur un type d'achat ou un critère, jamais sur une marque sans fait sourcé (décision du 29/11, GOU-3060) | Une conviction sans chiffre : " Acheter responsable, c'est l'affaire de tous " |
| G5 | Reconnaître une erreur, avec la date | " Deux définitions contradictoires coexistaient sur le site... Elles faussaient la position relative des produits " (historique des versions de l'ImpactScore, ton 5/5) | Cacher la correction ; " Merci de nous signaler une erreur ! " sans suite visible |

## 2. Règles par mot à éviter

### " Gadget " (ludique, décoratif, pour l'effet)
| # | Règle | Oui | Non |
|---|---|---|---|
| X1 | Pas d'émoji dans un titre, un libellé, un bouton ni un corps de texte | " Une note sur 20, méthode publiée. " | " 🌿 ImpactScore ", " 💰 Comparateur de prix ", " 🇫🇷 Ouvert & éthique " [`home.hero.highlights`] ; " Fiches produits sur-puissantes 💪 " [`home.hero.aiSummary.title`] ; " 🥳 Welcome to v1.0.96 " (versions) |
| X2 | Pas de références de jeu vidéo ou de culture geek pour parler de l'équipe | " Louis développe Nudger... " | " notre Padawan ", " prendre de l'XP ", " La core-team " [`team.sections.core.title`], " commencer à jouer avec la bête ! " |
| X3 | Un seul slogan, une seule fois par page | " Acheter mieux. Sans dépenser plus. " [`home.hero.title`] seul | Le même sur-titre repris sous deux formes : " Sans dépenser plus " et " sans payer plus cher " [`home.solution.title`] |
| X4 | Pas de point d'exclamation, hors citation | " Un produit bien noté n'est utile que si vous en avez besoin. " (page Impact Score) | " Concurrence faible ! ", " Pas d'offres actuellement ! " [`product.price.competition.low`, `product.price.noOffersBanner`], " Libérez les données ! " [`opendata.hero.eyebrow`] |
| X5 | Humour : une comparaison courte et concrète, jamais un jeu de mots d'interface | " Repeindre un vieux moteur diesel en vert pour faire croire qu'il est électrique " (blog, étalon de GOU-3060) | " commencer à jouer avec la bête ! " |

### " Bas de gamme " (amateur, familier, promotionnel, flou)
| # | Règle | Oui | Non |
|---|---|---|---|
| B1 | Pas d'argot ni de registre oral | " Prix " comme titre du groupe de filtres de prix | " Les sous " [`category.filters.globalTitle`] |
| B2 | Pas de " on " pour parler de Nudger ; " nous " | " Nous revenons vers vous très vite. " [`contact.form.feedback.success`], à garder (la promesse est vérifiable : mettre un délai si l'équipe en tient un) | " On est pas des petits joueurs. " [`opendata.stats.totalSize.description`] (de plus fautif) ; " On analyse pour vous. " [`home.solution.benefits.time.description`] |
| B3 | Pas de vocabulaire de vendeur : " découvrez ", " rejoignez l'aventure ", " on vous dit tout " | " Voir l'offre et l'historique des prix " [`product.hero.buyBox.compareOffers`] | " Découvrez un produit au hasard pour explorer notre catalogue. " [`home.hero.example.description`] ; " On vous dit tout ! " (blog, chapô) |
| B4 | Pas de promesse sans mesure | " Les trois exports sont mis à jour chaque semaine et publiés sous licence {license}. " [`opendata.datasets.subtitle`] | " Un écosystème ouvert et fiable " [`opensource.pillars.title`] |
| B5 | Pas de texte générique qui pourrait servir à n'importe quel site | " Un produit bien noté n'est utile que si vous en avez besoin. " | " Bienvenue dans notre rubrique... " (intro de catégorie, audit) |

### " Moralisateur " (leçon, culpabilisation, sacrifice)
| # | Règle | Oui | Non |
|---|---|---|---|
| M1 | Montrer l'écart, laisser l'acheteur conclure | " 78 kWh par an : l'écart entre un frigo de classe C et un frigo de classe E, à volume proche. " (blog) | " Vous devriez choisir un appareil plus sobre. " |
| M2 | Pas de " il faut ", " vous devez ", " pensez à... " | " Pour éviter l'effet rebond, visez le réfrigérateur le mieux noté de sa catégorie, pas le plus grand. " : un conseil avec son critère | " Il est essentiel de consommer plus responsable. " |
| M3 | Le prix et le budget sont légitimes ; l'écologie n'est pas un sacrifice | " Acheter mieux. Sans dépenser plus. " | " Faites un geste pour la planète. " |
| M4 | " Réparer, garder, reconditionner " est une option chiffrée, pas une injonction. À cadrer : la conviction " le meilleur achat est souvent celui qu'on ne fait pas " (GOU-3060 §4) ne s'écrit pas telle quelle sur un bouton ou un verdict | " Le réemploi reste souvent l'option la plus frugale. " + les offres d'occasion affichées | " Et si vous n'achetiez rien ? " en titre de fiche |
| M5 | Pas d'adjectifs de valeur sur l'acheteur ni sur le produit sans mesure | " Impact correct. " + son score | " Un achat irresponsable " |

## 3. Cas d'usage

**Tutoiement ou vouvoiement.** Vouvoiement partout (aligné sur GOU-3060 §3). Exception à trancher : aucune. Contradiction relevée : la page Feedback tutoie (" Propose des améliorations... ", " Explique comment Nudger pourrait mieux faire " [`feedback.tabs.idea.description`, `feedback.form.sections.idea.subtitle`]) et vouvoie ailleurs (" Signalez les bugs ") ; à passer au vouvoiement.

**Émojis.** Aucun dans le texte : ni titres, ni boutons, ni libellés, ni notes de version, ni articles. Un pictogramme passe par un composant d'icône (`aria-hidden`, jamais porteur de sens). Cela étend à tout le site la proposition de GOU-3060 (émojis retirés des intertitres du blog). Point à faire valider (voir §6).

| Cas | Règles propres | Oui | Non |
|---|---|---|---|
| **Verdict d'une fiche** | Une phrase, le verdict d'abord (impact puis prix), une alternative si le produit n'est pas dans le haut du classement, l'occasion à côté du neuf. Pas de superlatif. Jamais de " économie " calculée sur un prix que la page n'affiche pas | " Prix au-dessus de l'habituel " ; " Impact correct. " complété : " Impact correct : 12/20, 8e sur 31 en lave-linge. Le 2e modèle, à 14,2/20, coûte 40 € de moins, et une offre d'occasion existe dès 280 € [chiffres d'exemple, à remplacer par la donnée de la fiche]. " | " 150 € de moins " calculé sur le prix neuf quand l'encart affiche l'occasion (audit, fiche produit) |
| **Titres de page** (h1, `<title>`) | Un nom de chose ou une réponse, pas un slogan. Pas de ponctuation expressive. Un `<title>` toujours renseigné | " Classement et référencement " ; " Les femmes et les hommes derrière Nudger " (à garder) | `<title>` vide et page sans h1 (connexion, audit) ; " Libérez les données ! " |
| **Boutons et libellés de filtre** | Verbe à l'infinitif ou nom, 1 à 4 mots, pas d'argot. Le libellé dit la destination | " Voir les sous-catégories ", " Explorer les catégories ", " Appliquer les filtres ", " Effacer les filtres " | " Les sous " ; " Compris ! " [`home.hero.aiSummary.dialog.confirm`] à passer en " Compris " ; libellé tronqué " Score d'i... " (audit : à corriger par la mise en page) |
| **Microcopie : état vide** | Dire ce qui manque, pourquoi si on le sait, et la suite | " Aucun produit ne correspond aux filtres sélectionnés. " [`category.products.noResults`] + " Effacer les filtres " | " Aucune donnée disponible " sans suite ; " Utilisez les liens ci-dessous " quand aucun lien ne suit (page 404) |
| **Microcopie : erreur** | Dire ce qui s'est passé, qui est en cause, quoi faire. Pas d'humour ni de métaphore | " Une erreur est survenue. Merci de réessayer ou de recharger la page. " [`common.errors.clientToast`] | " Changement de cap inattendu " [`error.page.eyebrow`] ; " Erreur 500 - quelque chose s'est mal passé de notre côté. " à raccourcir : " Erreur 500 : nous n'avons pas pu charger cette page. " |
| **Microcopie : chargement** | Un nom, sans " ... " décoratif ni phrase | " Chargement du contenu " [`components.pageLoadingOverlay.label`] | " Chargement des informations opendata... " (trois points) : uniformiser sans les points de suspension |
| **Texte d'affiliation** | Toujours présent près d'un lien marchand, une phrase, trois éléments : l'affiliation existe, elle ne change pas le classement, elle ne coûte rien de plus. Lien vers Classement et référencement | " Liens affiliés : Nudger peut percevoir une commission, sans effet sur le classement. " [`product.hero.buyBox.disclosure`] | " Faites vos achats via Nudger ! Ça marche aussi en allant directement chez... " [`product.start_impact_subtext`] : ton de vendeur et d'appel |
| **Pages institutionnelles** (équipe, partenaires, open data, contact, open source) | Dire ce que l'équipe fait, ce qui est vérifiable (code, licence, fréquence), qui finance. Pas de récit d'aventure | " Nudger ne collecte aucune donnée personnelle. " [`siteIdentity.menu.account.privacy.hero.subtitle`] | " Nudger est une aventure collective " [`siteIdentity.menu.community.tagline`], " Rejoignez l'aventure " |
| **Blog et guides** | Appliquer GOU-3060 (`ligne-editoriale`, `skill-redaction`) sans les doubler | " Un réfrigérateur émet en moyenne 325 kg de CO₂e sur dix ans, selon Impact CO2. " (réécriture validée en GOU-3060) | " Vous vous demandez... ? Nudger se penche sur la question. " |

## 4. Proposition de réécriture (à appliquer dans les lots de la phase 4, pas maintenant)

Les chiffres entre accolades viennent de la donnée au moment de la mise en ligne. Les propositions ne contiennent aucun fait nouveau ; ce qui doit être confirmé par l'équipe est marqué `[à confirmer]`.

### Accueil
| Clé | Aujourd'hui | Proposition |
|---|---|---|
| `home.hero.title` | " Acheter mieux. Sans dépenser plus. " | Inchangé : le slogan unique de la page. À valider (point 1, §6) |
| `home.solution.title` | " Acheter mieux, sans payer plus cher " | " Prix, impact et fiabilité sur une seule page " |
| `home.hero.aiSummary.title` et `aiSummaryCompact.title` | " Fiches produits sur-puissantes 💪 " | " Une synthèse par fiche produit " (sans émoji) ; sous-titre : " Un résumé des caractéristiques, de l'impact et du prix, rédigé par une IA à partir des données de la fiche. " `[à confirmer : le fonctionnement réel de la synthèse]` |
| `home.hero.aiSummary.creditsFallback` | " Crédits restants : indisponible " | Ne pas afficher le bouton quand le nombre de crédits est inconnu |
| `home.hero.aiSummary.dialog.description` | " Rendez-vous sur les pages produits pas encore synthétisées pour lancer vos générations ! " | " Ouvrez une fiche produit qui n'a pas encore de synthèse pour la générer. " |
| `home.hero.highlights.*.title` | " 🌿 ImpactScore : guider vos achats " / " 💰 Comparateur de prix " / " 🇫🇷 Ouvert & éthique " | " ImpactScore : une note sur 20 " / " Prix : l'historique de chaque offre " / " Ouvert : code et données publics " |
| `home.hero.highlights.price.subtitle` | " Un des meilleurs comparateurs " | " {n} offres suivies chez {m} marchands, au {date} " (donnée de l'index, à calculer) |
| `home.solution.benefits.time.description` | " On analyse pour vous. " | " Nous comparons les données pour vous. " |
| `home.solution.benefits.trust.title` | " Ethique " | " Indépendant " ; description " Code et données ouverts, classement sans lien avec l'affiliation. " |
| `home.problems.title` | " Comparer l'impact et le prix. Pas simple ! " | " Comparer l'impact et le prix prend du temps. " |
| `home.hero.example.description` | " Découvrez un produit au hasard pour explorer notre catalogue. " | " Ouvrir une fiche au hasard. " |
| Cartes inclinées et photo d'un homme qui crie | Constat de l'audit | Cartes droites, sans émoji, une icône d'interface ; photo remplacée par une capture de fiche produit avec verdict et score. Décision visuelle à porter par le lot DA du CTO |

### Open data
| Clé | Aujourd'hui | Proposition |
|---|---|---|
| `opendata.hero.eyebrow` | " Libérez les données ! " | " Données ouvertes " |
| `opendata.hero.subtitle` | " Nous sommes des geeks généreux et partageurs. Pas de secrets chez nous. Nos données produits ? Open bar. Nos bases ? Téléchargeables. " | " Les données produits de Nudger sont publiques et téléchargeables. Vous pouvez les réutiliser, et vérifier nos scores à partir des critères bruts. " |
| `opendata.stats.totalSize.description` | " On est pas des petits joueurs. " | " Taille cumulée des fichiers, mise à jour chaque semaine. " |
| `opendata.reuse.subtitle` | Conserver : " Le fichier est servi par data.nudger.fr... " | Modèle de ton pour la page |

### Équipe
| Clé ou source | Aujourd'hui | Proposition |
|---|---|---|
| `static-content-blocs.ts` (Louis) | " Louis est notre Padawan, qui profite de son envie de bien commun pour prendre de l'XP en développant sur Nudger... quand vous nudgez vos articles ! " | " Louis développe Nudger, sur les intégrations d'IA générative et sur l'open data. Son travail se retrouve dans les outils que vous utilisez pour chercher un produit. " `[à confirmer : intitulé du rôle et statut]` |
| `team.sections.core.title` | " La core-team " | " L'équipe " ; sur-titre " Pilotage " conservé |
| `team.hero.subtitle` | " Une équipe engagée qui mêle tech, environnement et impact social. " | " Des personnes du produit, de la donnée et de l'environnement construisent Nudger. " |
| `team.callouts.contact.description` | " ...ou rejoindre l'aventure ? Parlons-en. " | " Une question sur le projet, ou l'envie de contribuer ? Écrivez-nous. " |
| Autres phrases de la page | " commencer à jouer avec la bête ", " célébrez les apprentissages ", " ce beau projet ", " jouer le jeu de Nudger " | À réécrire une à une dans le lot équipe, sur le modèle ci-dessus ; leur texte exact est dans les contenus de la page, pas dans `fr-FR.json` |

### Filtre " Les sous "
| Clé | Aujourd'hui | Proposition |
|---|---|---|
| `category.filters.globalTitle` | " Les sous " | " Prix " (si le groupe ne contient que des filtres de prix, comme l'audit le constate ; sinon " Prix et offres ") |

### Au passage (même lot)
- `feedback.tabs.idea.description` et `feedback.form.sections.idea.subtitle` : vouvoiement.
- `error.page.eyebrow` : " Page introuvable " ou " Erreur ".
- `partners.affiliation.title` : " Nos marchands partenaires " ; `partners.cta.eyebrow` : " Devenir partenaire ".
- `product.price.competition.*` et `product.price.noOffersBanner` : sans point d'exclamation.
- Notes de version : français, sans émoji, avec un résumé lisible des changements (côté génération des notes).

## 5. Accord avec GOU-3055 / GOU-3060

La ligne éditoriale du blog (GOU-3060, `ligne-editoriale` et `skill-redaction`, approuvée le 29/11) est reprise telle quelle : signature " l'équipe Nudger ", vouvoiement, " nous ", trois convictions, " Notre choix " et " À éviter " sans marque sans fait sourcé, références interdites (" Plongeons ", " N'hésitez pas "...). Ce document ne la remplace pas : il l'étend à l'interface et aux pages. La décision de GOU-3055 " référence de ton : Back Market " est respectée avec ses réserves (on écarte le ton commercial).

**Aucune contradiction avec les décisions de Goulven.** Quatre points de frottement à connaître :
1. **Émojis** : GOU-3060 propose de les retirer des intertitres (" proposition ") ; cette charte les retire partout. C'est une extension, pas un conflit, mais elle touche l'accueil, les versions et le blog.
2. **Tutoiement** : GOU-3060 fixe le vouvoiement ; la page Feedback tutoie encore. C'est le site qui contredit la ligne, pas l'inverse.
3. **Conviction n° 1 de GOU-3060** (" le meilleur achat est souvent celui qu'on ne fait pas ") : défendable par des chiffres dans un article, mais proche du moralisateur si elle sert de verdict ou de titre. Règle M4 : l'écrire comme une option chiffrée.
4. **Humour et anecdote** (autorisés par GOU-3060) : ils restent, limités à une comparaison courte et concrète (règle X5), pour ne pas rouvrir " gadget ".

## 6. Décisions de Goulven (07/12/2026)
1. **Slogan** : " Acheter mieux. Sans dépenser plus. " est conservé.
2. **Émojis** : zéro dans tout le texte du site, blog compris.
3. **Photo d'un homme qui crie et cartes inclinées** : remplacées par des captures du produit (phase 4).
4. **Synthèse IA et bouton de crédits** : retirer pour l'instant.
5. **Équipe** : oui, accord de Louis et de l'équipe à obtenir sur la formulation et l'intitulé " équipe ".
6. **Vouvoiement sur Feedback** : confirmé.

Ces décisions sont appliquées dans les lots de la phase 4.

## 7. Limites
- Les chaînes viennent du dépôt (branche de travail du 04/12, v1.0.98 sur main) ; les textes de la page équipe, en base de contenu ou dans `static-content-blocs.ts`, ne sont pas tous dans `fr-FR.json` : seuls ceux que j'ai lus sont cités.
- Les constats visuels (cartes inclinées, photo, bandeaux) viennent de l'audit du 02/12 ; je n'ai pas de capture et je n'ai pas relu la prod page par page.
- Les chiffres entre accolades du verdict sont des exemples de format, non mesurés.
- Cette charte ne couvre pas les textes en anglais ni les pages d'administration.

## 8. Vérification
Chaque règle porte au moins un exemple du site actuel ou, à défaut, du blog déjà approuvé (E1 à G5, X1 à M5, cas d'usage). Les exemples " non " viennent tous de `fr-FR.json`, du code ou de l'audit du 02/12 ; les exemples " oui " viennent des mêmes sources, sauf trois reformulations proposées (verdict complété, titre " Prix ", " Louis développe Nudger ") signalées comme propositions.

