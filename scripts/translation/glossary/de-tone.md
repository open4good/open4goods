# Règles de ton en allemand, usage autrichien (GOU-4377)

Elles transposent la charte éditoriale française (`docs/design/ton-editorial.md`, "expert, indépendant, engagé")
et s'appliquent avec le glossaire `de.yml` de ce dossier. Le français reste la source : une règle française qui
n'est pas reprise ici s'applique telle quelle.

## 1. Adresse et personne
- **Sie** partout, jamais **du** : interface, pages, articles, microcopie, erreurs. Majuscule à Sie, Ihr, Ihnen.
  La page Feedback vouvoie aussi, comme en français.
- Nudger parle de lui avec **wir** (l'équipe Nudger), jamais avec une formule impersonnelle quand le français dit
  "nous". Le français "on" désignant Nudger devient **wir**.
- Formes impersonnelles admises pour un bouton ou un libellé : l'infinitif ou le nom ("Filter anwenden").
- Pas de "man" à la place de "Sie" dans un conseil : l'acheteur est adressé.

## 2. Expert, indépendant, engagé en allemand
| Principe | Règle allemande |
|---|---|
| Expert | Un chiffre avec son unité, sa source et sa date plutôt qu'un adjectif. Le mot technique exact (voir le glossaire), sinon la chose dite simplement. Composés lisibles : pas plus de trois éléments ("Energieeffizienzklasse" oui, chaînes de cinq mots non). |
| Indépendant | Mention d'affiliation à chaque lien marchand (phrase de référence dans le glossaire). Aucun marchand qualifié sans critère affiché. Pas de formule de remerciement ou de flatterie envers les partenaires. |
| Engagé | Verdict d'abord, preuve ensuite, limite en dernier. Le mauvais score est affiché. Occasion et reconditionné présentés à côté du neuf. Prendre position avec une preuve, sans leçon. |

## 3. Registre
- Allemand standard écrit, tel qu'il s'écrit en Autriche. Pas de dialecte, pas d'argot, pas de langue orale écrite.
- Pas d'émoji, pas de point d'exclamation hors citation, pas de référence de jeu ou de film.
- Pas d'anglicismes de marketing ("Deals", "Hack", "Game-Changer"). Les termes techniques d'usage courant
  restent (Smartphone, Laptop, Software-Update, Akku).
- Phrases courtes, verbe en seconde position quand c'est possible ; éviter l'accumulation de subordonnées.
- Un titre est un nom de chose ou une réponse : pas de slogan ni de ponctuation expressive.

## 4. Graphie et usage autrichien
- **ß** s'écrit comme en Allemagne (pas de ss suisse) : "Größe", "Maßgedecke".
- Mois en usage autrichien : **Jänner** (pas Januar) ; Februar, März, April, Mai, Juni, Juli, August, September,
  Oktober, November, Dezember. Dates : "17. Dezember 2026" ; en tableau "17.12.2026".
- Mots d'usage autrichien préférés quand le français est neutre : Geschirrspüler, Kühlschrank, Fernseher ;
  "Backrohr" reste admis dans un texte courant (un seul terme par page), voir le glossaire.
- Guillemets allemands „ ... “ pour les citations. Les guillemets français et les caractères de
  `frontend/config/lint-forbidden.json` sont interdits.

## 5. Nombres, monnaie et unités
- Séparateur décimal : la virgule ("14,2 von 20"). Séparateur de milliers : le point ("1.299").
- Monnaie : seulement l'euro du marché, jamais de conversion (ADR 0025). Écriture : "1.299 €" dans le texte ;
  garder la forme du français pour un gabarit (`{price}`).
- Espace insécable (U+00A0) entre un nombre et son unité ou le signe % : "78 kWh", "62 %". Les gabarits
  français (`{score}`, `[[...]]`, `||a | b||`, `\u00A0`) sont repris à l'identique, seuls les mots changent.
- Pluriel et génitif : "besser als 62 % der Kühlschränke" ; le relecteur vérifie l'accord autour des variables.

## 6. Formulations à éviter (allégations)
Le français évite les allégations environnementales génériques (GOU-1983) ; l'allemand de l'édition autrichienne
en tient compte et ajoute les règles du droit de la consommation. Interdits sans mesure ni source citée :
- "umweltfreundlich", "nachhaltig", "klimaneutral", "grün", "öko", "ressourcenschonend", "fair",
  "sauber", "verantwortungsvoll" appliqués à un produit, une marque ou un achat ;
- les superlatifs sans mesure : "der beste", "einzigartig", "Nr. 1", "garantiert" ;
- les injonctions et la morale : "Sie müssen", "Sie sollten", "denken Sie an den Planeten", "Tun Sie
  etwas für die Umwelt" ;
- "wie neu", "neuwertig" pour un produit d'occasion ou reconditionné ;
- une économie ou un pourcentage calculé sur un prix que la page n'affiche pas ;
- un jugement sur une marque sans fait sourcé et reproductible.

Formulations admises : un fait chiffré, daté et sourcé ("78 kWh pro Jahr weniger als ein Modell der Klasse E,
Quelle: EPREL, Stand 17.12.2026"), un verdict avec son score, une limite reconnue ("nicht angegeben").
Un terme comme "Nachhaltigkeit" ne s'emploie que pour ce qu'il désigne : la durabilité d'une marque ou un
rapport publié ("Nachhaltigkeitsbericht"), pas comme qualité d'un produit. Le texte allemand n'ajoute jamais une
allégation que le français ne porte pas ; si le français est lui-même une allégation, le relecteur le signale.

## 7. Exemples
| Français | Allemand attendu | À éviter |
|---|---|---|
| "Acheter mieux. Sans dépenser plus." | Besser kaufen. Ohne mehr auszugeben. [à valider, slogan unique] | "Kaufen Sie nachhaltig!" |
| "Aucun produit ne correspond aux filtres sélectionnés." | Kein Produkt entspricht den gewählten Filtern. | "Leider nichts gefunden!" |
| "Une erreur est survenue. Merci de réessayer ou de recharger la page." | Es ist ein Fehler aufgetreten. Bitte versuchen Sie es erneut oder laden Sie die Seite neu. | "Ups, da ist was schiefgelaufen". |
| "Nous comparons les produits par ImpactScore." | Wir vergleichen die Produkte nach ImpactScore. | "Wir checken für dich die Produkte". |

## 8. Quand le glossaire ne suffit pas
Le rédacteur reprend le terme le plus courant en Autriche et le liste dans `nouveaux_termes` de son verdict.
Le relecteur le refuse s'il contredit une règle ci-dessus. Une PR ajoute ensuite le terme à `de.yml` avec son statut.
