import {
  getEditionLanguage,
  type Edition,
  type EditionLanguage,
} from '~~/shared/utils/editions'

/**
 * Real editorial copy for XWiki bloc ids that used to be fetched live, extracted 2026-09-09 from
 * the owner-provided export archive (`/opt/open4goods/backup/xwiki-export.xar`) rather than the
 * live wiki -- anonymous XWiki REST access is down (see
 * incident_xwiki_blog_locked_down_sept2026), and `xwiki-editorial-content-to-nuxt-content`'s AC1
 * needs this content to be real, not fabricated placeholder text.
 *
 * Per bloc id, the plain-text content per language actually authored in the archive. English is
 * missing for several team bios and for two partner descriptions. German is not in the archive: it is
 * translated from the French and required for every bloc (GOU-4381). One correction was
 * made against the source: `pages/ecosystem/frenchtech.xml`'s French content was a copy-paste of
 * the Wekey blurb (a pre-existing data bug in XWiki, not a translation choice here) -- its `fr`
 * value below is translated from the correct English content instead of repeating that error.
 */
export const STATIC_CONTENT_BLOCS: Record<
  string,
  // `en`: kept for the later English edition (ADR 0025), served by none today.
  Partial<Record<EditionLanguage | 'en', string>>
> = {
  // Team member bios and titles (front-api's team-config.{cores,contributors}[].bloc-id)
  'pages:team:goulven-furet:': {
    fr: "Goulven est le fondateur de cette initiative. CTO/CEO augmenté à l'IA, encore bien incapable de dire ce qui lui plait le plus...",
    en: 'Goulven is the founder of this initiative. Carrying the trajectory and technical coherence of the platform, he believes in it so much that he decided to dedicate himself fully to this project. Juggling everything at once, he switches between the role of CTO and that of CEO, still quite unable to say which one he enjoys most...',
    de: 'Goulven ist der Gründer dieser Initiative. Er ist ein mit KI verstärkter CTO/CEO und kann noch immer nicht sagen, was ihm am meisten gefällt.',
  },
  'pages:team:goulven-furet-title:': { fr: 'CEO / CTO', de: 'CEO / CTO' },
  'pages:team:berangere-leven:': {
    fr: 'Bérangère assure la communication et la PMO de ce projet. Grâce à elle, nos jalons sont (souvent) respectés, et nos présentations sont (toujours) compréhensibles et agréables à regarder. Bérangère assure également la stratégie de communication sur les réseaux sociaux.',
    de: 'Bérangère übernimmt die Kommunikation und das Projektmanagement. Dank ihr werden unsere Meilensteine (oft) eingehalten, und unsere Präsentationen sind (immer) verständlich und angenehm anzusehen. Bérangère verantwortet außerdem die Kommunikationsstrategie in den sozialen Netzwerken.',
  },
  'pages:team:berangere-leven-title:': {
    fr: 'Communication et pilotage',
    en: 'Communication and pilotage',
    de: 'Kommunikation und Projektsteuerung',
  },
  'pages:team:thomas-vandewalle:': {
    fr: "Thomas est notre expert SEO. Ancré depuis longtemps dans ce secteur, les autorités de noms de domaines et stratégies de backlinking n'ont pas de secret pour lui. Il aide également sur la rédaction des contenus et -pour ne rien gâcher- il est toujours de bonne humeur.",
    de: 'Thomas ist unser SEO-Experte. Er ist seit Langem in dieser Branche verankert, und Domain-Autorität und Backlink-Strategien haben für ihn keine Geheimnisse. Er hilft auch beim Verfassen der Inhalte und ist obendrein immer gut gelaunt.',
  },
  'pages:team:thomas-vandewalle-title:': {
    fr: 'Stratégie SEO & contenus',
    de: 'SEO-Strategie und Inhalte',
  },
  'pages:team:candide-cherel:': {
    fr: "Candide est une touche-à-tout engagée, curieuse et passionnée. Elle met son savoir-faire en matière de conduite de projet et de développement business au profit de l'aventure Nudger. Si vous y voyez clair dans la roadmap de Nudger, c'est grâce à Candide !",
    de: 'Candide ist eine engagierte, neugierige und leidenschaftliche Allrounderin. Sie stellt ihr Können in Projektleitung und Geschäftsentwicklung in den Dienst des Abenteuers Nudger. Wenn Sie sich in der Roadmap von Nudger zurechtfinden, ist das Candide zu verdanken.',
  },
  'pages:team:candide-cherel-title:': {
    fr: 'Gestion et conduite de projet',
    de: 'Projektmanagement und Projektleitung',
  },
  'pages:team:louis-marie-toudoire:': {
    fr: "Louis est notre Padawan, qui profite de son envie de bien commun pour prendre de l'XP en développant sur Nudger. Que ce soit sur les intégrations IA génératives ou sur les sujets open-data, il est fort probable que vous utilisiez son travail quand vous nudgez vos articles !",
    de: 'Louis ist unser Padawan und nutzt sein Interesse an digitalen Gemeingütern, um bei der Entwicklung von Nudger Erfahrungspunkte zu sammeln. Ob bei generativer KI oder bei Open-Data-Themen: Sehr wahrscheinlich nutzen Sie seine Arbeit, wenn Sie Ihre Artikel nudgen.',
  },
  'pages:team:louis-marie-toudoire-title:': {
    fr: 'Développeur Backend',
    de: 'Backend-Entwickler',
  },
  'pages:team:laurent-blondel:': {
    fr: 'Laurent est notre spécialiste front, qui a l\'art de traduire le "mot joli" en réalité technique. Entre les désirs des uns et le manque d\'intérêt des autres, il est la personne grâce à qui notre volonté de "communs" s\'inscrit dans une interface agréable et facile à utiliser.',
    de: 'Laurent ist unser Frontend-Spezialist und versteht es, das „schöne Wort“ in technische Wirklichkeit zu übersetzen. Zwischen den Wünschen der einen und dem Desinteresse der anderen sorgt er dafür, dass sich unser Anspruch, ein digitales Gemeingut zu schaffen, in einer angenehmen und leicht bedienbaren Oberfläche wiederfindet.',
  },
  'pages:team:laurent-blondel-title:': {
    fr: 'Développeur & intégrateur frontend',
    de: 'Frontend-Entwickler und -Integrator',
  },
  'pages:team:max-ziliani:': {
    fr: "Max est à l'origine de l'identité visuelle de Nudger. C'est grâce à lui que le site est beau, et que Laurent peut transformer les rêves de beauté des uns en réalité pour tous.",
    de: 'Max steht hinter der visuellen Identität von Nudger. Ihm verdanken wir, dass die Website schön ist und dass Laurent die Schönheitsträume der einen für alle Wirklichkeit werden lassen kann.',
  },
  'pages:team:max-ziliani-title:': {
    fr: 'Identité visuelle et artistique',
    de: 'Visuelle und künstlerische Identität',
  },
  'pages:team:loic-gourmelon:': {
    fr: "Loïc donne un coup de main sur la plateforme de Nudger. Mise à niveau et modernisation de notre infrastructure, il nous démontre que les approches cloud modernes peuvent aussi s'inscrire dans une logique de souveraineté.",
    de: 'Loïc unterstützt die Plattform von Nudger. Mit der Aktualisierung und Modernisierung unserer Infrastruktur zeigt er uns, dass moderne Cloud-Ansätze auch mit Souveränität vereinbar sind.',
  },
  'pages:team:loic-gourmelon-title:': { fr: 'Devops', de: 'DevOps' },
  'pages:team:thierry-ledan:': {
    fr: "Thierry a contribué sur la partie technique, notamment sur l'intégration Xwiki, qui permet à toute l'équipe d'éditer les contenus de Nudger.",
    de: 'Thierry hat im technischen Bereich mitgewirkt, vor allem bei der Integration von XWiki, mit der das ganze Team die Inhalte von Nudger bearbeiten kann.',
  },
  'pages:team:thierry-ledan-title:': {
    fr: 'Développements backend',
    de: 'Backend-Entwicklung',
  },
  'pages:team:nicolas-bonamy:': {
    fr: 'Nicolas est un expert backend, il a fait une passe sur différents aspects techniques du site, développé plusieurs optimisations pour le système et travaillé sur la prise en main technique de Nudger.',
    de: 'Nicolas ist Backend-Experte. Er hat verschiedene technische Aspekte der Website durchgesehen, mehrere Optimierungen am System entwickelt und an der technischen Einarbeitung in Nudger mitgearbeitet.',
  },
  'pages:team:nicolas-bonamy-title:': {
    fr: 'Dev backend & infra',
    de: 'Backend-Entwicklung und Infrastruktur',
  },
  'pages:team:stephane-castrec:': {
    fr: "Stéphane est architecte logiciel et développeur multi facettes. Il donne un peu de son temps pour explorer la mise en place d'une extension de navigateur pour nudger.",
    de: 'Stéphane ist Softwarearchitekt und vielseitiger Entwickler. Er schenkt dem Projekt etwas von seiner Zeit, um die Entwicklung einer Browser-Erweiterung für Nudger zu erkunden.',
  },
  // The source title bloc's own content is literally the person's name, not a role -- kept as-is,
  // it is still real authored content and not this document's place to invent a job title.
  'pages:team:stephane-castrec-title:': {
    fr: 'Stephane Castrec',
    de: 'Stephane Castrec',
  },
  'pages:team:yann-mingant:': {
    fr: "Yann est dev UX / UI. Définition des maquettes et mise en musique dans une approche technique moderne, les arcanes de l'expérience utilisateur et des interfaces graphiques vibrantes n'ont pas de secrets pour lui.",
    de: 'Yann ist UX-/UI-Entwickler. Vom Entwurf der Mockups bis zur Umsetzung mit moderner Technik: Die Feinheiten der Nutzererfahrung und lebendiger grafischer Oberflächen haben für ihn keine Geheimnisse.',
  },
  'pages:team:yann-mingant-title:': { fr: 'Lead UX / UI', de: 'Lead UX / UI' },
  'pages:team:albert-ljv:': {
    fr: "Albert file un coup de main sur Nudger, en contribuant aux développements de l'interface graphique et en mettant l'accent sur l'indispensable phase de recette du site.",
    de: 'Albert unterstützt Nudger, indem er zur Entwicklung der grafischen Oberfläche beiträgt und besonderes Augenmerk auf die unverzichtbaren Abnahmetests der Website legt.',
  },
  'pages:team:albert-ljv-title:': {
    fr: 'Devs UX / Recette',
    de: 'UX-Entwicklung / Abnahmetests',
  },

  // Team page hero sections
  'pages:team:hero-core-team:': {
    fr: "Nudger, c'est avant tout une équipe de passionnés qui donne son temps et ses compétences de façon désintéressée. Voici le noyau dur, l'équipe des réguliers qui ne conçoit pas une semaine sans travailler ou penser à ce beau projet.",
    de: 'Nudger ist vor allem ein Team von Menschen, die ihre Zeit und ihr Können mit Leidenschaft und uneigennützig einbringen. Das ist der harte Kern: das Team, das regelmäßig mitarbeitet und sich keine Woche vorstellen kann, ohne an diesem schönen Projekt zu arbeiten oder daran zu denken.',
  },
  'pages:team:hero-contributors-team:': {
    fr: 'Un grand merci également à tous nos contributeurs, qui ont donné de leur temps et de leur expertise pour aider Nudger à aller plus loin.',
    en: 'Big up !',
    de: 'Ein großes Dankeschön auch an alle Mitwirkenden, die ihre Zeit und ihr Fachwissen gegeben haben, um Nudger weiterzubringen.',
  },
  'pages:team:partenaires:': {
    fr: 'Ce comparateur de prix et d’Impact Score de bien commun ne serait pas non plus possible sans nos nombreux partenaires. Merci à nos mentors et aux plateformes marchandes qui ont accepté de jouer le jeu de Nudger !',
    de: 'Dieser Preis- und ImpactScore-Vergleich als digitales Gemeingut wäre auch ohne unsere zahlreichen Partner nicht möglich. Danke an unsere Mentoren und an die Handelsplattformen, die sich auf Nudger eingelassen haben.',
  },

  // Mentor and ecosystem partners (front.partners.{mentors,ecosystem}[].bloc-id)
  'pages:partners:ecotree': {
    fr: 'EcoTree accompagne entreprises et particuliers dans l’investissement durable : posséder des arbres, restaurer des écosystèmes, séquestrer du carbone, protéger la biodiversité — des actions concrètes et mesurables.',
    en: 'EcoTree enables companies and individuals to invest sustainably: own trees, restore ecosystems, sequester carbon, protect biodiversity — concrete and measurable actions.',
    de: 'EcoTree begleitet Unternehmen und Privatpersonen bei nachhaltigen Investitionen: Bäume besitzen, Ökosysteme wiederherstellen, Kohlenstoff binden, die Artenvielfalt schützen. Das sind konkrete und messbare Maßnahmen.',
  },
  'pages:partners:les-imparfaits': {
    fr: 'Les Imparfaits créent des déjeuners responsables pour les entreprises à Brest et Vannes, en cuisine d’insertion, avec des produits locaux et une livraison en vélo-cargo — pour des repas bons pour les gens et la planète.',
    en: 'Les Imparfaits make responsible lunches for companies in Brest and Vannes, via social kitchens, local ingredients and cargo-bike delivery — meals that are good for people and planet.',
    de: 'Les Imparfaits bereiten Mittagessen für Unternehmen in Brest und Vannes zu: in einer Küche, die Menschen bei der beruflichen Eingliederung unterstützt, mit regionalen Produkten und Lieferung per Lastenrad.',
  },
  'pages:partners:moovance': {
    fr: 'Moovance propose une application qui motive chacun à adopter une mobilité durable, en valorisant les gestes éco-responsables par des récompenses. Une démarche concrète pour réduire l’empreinte carbone collective.',
    en: 'Moovance offers an app that encourages everyone to adopt sustainable mobility by rewarding eco-friendly actions. A concrete approach to reduce collective carbon footprint.',
    de: 'Moovance bietet eine App, die dazu motiviert, nachhaltige Mobilität zu wählen, indem sie umweltbewusste Handlungen mit Belohnungen würdigt. Ein konkreter Ansatz, um den gemeinsamen CO₂-Fußabdruck zu verringern.',
  },
  // No English translation was ever authored for these two -- fr is served for both languages.
  'pages:partners:polaria': {
    fr: 'Polaria accompagne entreprises, institutions et collectivités dans l’intégration concrète de l’intelligence artificielle. Elle propose de construire des stratégies "humain + IA" visant à transformer les organisations de façon éthique, durable et mesurable.',
    de: 'Polaria begleitet Unternehmen, Institutionen und Gebietskörperschaften bei der konkreten Einführung künstlicher Intelligenz. Sie bietet an, Strategien „Mensch + KI“ zu entwickeln, die Organisationen auf ethische, dauerhafte und messbare Weise verändern sollen.',
  },
  'pages:partners:wekey': {
    fr: 'Wekey accompagne les entreprises dans leurs projets digitaux en mobilisant des consultants experts - de la stratégie à la réalisation - tout en aidant les freelances à trouver des missions alignées avec leurs compétences et leurs ambitions.',
    de: 'Wekey begleitet Unternehmen bei ihren digitalen Projekten mit fachkundigen Beraterinnen und Beratern, von der Strategie bis zur Umsetzung, und hilft Freelancern, Aufträge zu finden, die zu ihren Fähigkeiten und Zielen passen.',
  },
  'pages:ecosystem:frenchtech': {
    fr: 'French Tech Brest Bretagne Ouest fédère l’écosystème des startups de l’ouest de la Bretagne. Elle organise des événements, des programmes d’accélération et des temps de réseautage pour soutenir l’innovation locale.',
    en: 'French Tech Brest Bretagne Ouest unites the startup ecosystem of western Brittany. It organizes events, acceleration programs, and networking to support local innovation.',
    de: 'French Tech Brest Bretagne Ouest vernetzt das Start-up-Ökosystem im Westen der Bretagne. Sie organisiert Veranstaltungen, Accelerator-Programme und Netzwerktreffen, um lokale Innovation zu unterstützen.',
  },
  // No English translation authored -- fr is served for both languages.
  'pages:ecosystem:icecat': {
    fr: 'Icecat est un fournisseur international de données produits. Il collecte, normalise et diffuse des fiches techniques enrichies pour les fabricants, distributeurs et e-commerçants afin d’optimiser la présentation des produits et améliorer l’expérience d’achat en ligne.',
    de: 'Icecat ist ein internationaler Anbieter von Produktdaten. Er sammelt, vereinheitlicht und verbreitet angereicherte Datenblätter für Hersteller, Händler und Onlinehändler, um die Darstellung der Produkte zu optimieren und das Einkaufserlebnis im Internet zu verbessern.',
  },

  // Opensource page (app/pages/opensource/index.vue)
  'webpages:opensource:hero-description': {
    fr: 'Découvrez les coulisses de Nudger pour comprendre comment est construit votre comparateur préféré.',
    en: 'Open4goods makes its code, data, and decision logs public so anyone can verify how the comparator works and suggest improvements.',
    de: 'Entdecken Sie die Hintergründe von Nudger und erfahren Sie, wie Ihr bevorzugtes Vergleichsportal gebaut ist.',
  },
  'webpages:opensource:pillars-intro': {
    fr: 'Nos piliers open source garantissent que chaque partie prenante puisse comprendre, réutiliser et améliorer la plateforme en toute confiance.',
    en: 'Our open-source pillars ensure every stakeholder can understand, reuse, and enhance the platform with confidence.',
    de: 'Dank unserer Open-Source-Säulen kann jede beteiligte Person die Plattform verstehen, ohne Bedenken wiederverwenden und verbessern.',
  },
  'webpages:opensource:pillars-transparency': {
    fr: 'Consultez l’architecture modulaire, les pipelines CI et les standards de codage qui assurent la maintenabilité du projet.',
    en: 'Review the modular architecture, CI pipelines, and coding standards that keep the project maintainable.',
    de: 'Sehen Sie sich die modulare Architektur, die CI-Pipelines und die Programmierstandards an, die die Wartbarkeit des Projekts sichern.',
  },
  'webpages:opensource:pillars-methodology': {
    fr: 'Plongez dans notre documentation sur l’Impact Score pour voir comment les indicateurs sont sourcés, pondérés et régulièrement mis à jour.',
    en: 'Dive into our Impact Score documentation to see how indicators are sourced, weighted, and regularly updated.',
    de: 'Auf der Seite zum ImpactScore erfahren Sie, woher die Indikatoren stammen und wie sie gewichtet werden. Sie werden regelmäßig aktualisiert.',
  },
  'webpages:opensource:contribute-intro': {
    fr: 'Contribuer est un parcours collaboratif - suivez ces étapes pour configurer votre environnement et commencer à jouer avec la bête !',
    en: 'Contributing is a collaborative journey. Follow these steps to set up your environment and ship value quickly.',
    de: 'Mitmachen ist ein gemeinsamer Weg: Folgen Sie diesen Schritten, um Ihre Umgebung einzurichten und mit dem Projekt loszulegen.',
  },
  'webpages:opensource:contribute-setup': {
    fr: 'Clonez le dépôt et explorez la documentation pour comprendre l’espace de travail.',
    en: 'Clone the repository, and explore the documentation to understand the workspace.',
    de: 'Klonen Sie das Repository und lesen Sie die Dokumentation, um den Arbeitsbereich zu verstehen.',
  },
  'webpages:opensource:contribute-issues': {
    fr: 'Choisissez une issue étiquetée pour les nouveaux arrivants ou les champions de l’impact, puis discutez de votre approche avec les mainteneurs.',
    en: 'Choose an issue tagged for newcomers or impact champions, then discuss your approach with the maintainers.',
    de: 'Wählen Sie ein Issue, das für Neueinsteiger oder für Impact-Champions gekennzeichnet ist, und besprechen Sie Ihren Ansatz mit den Maintainern.',
  },
  'webpages:opensource:contribute-share': {
    fr: 'Ouvrez une pull request, demandez des revues et célébrez les apprentissages avec la communauté une fois la fusion réalisée.',
    en: 'Open a pull request, request reviews, and celebrate the learnings with the community once it’s merged.',
    de: 'Öffnen Sie einen Pull Request, bitten Sie um Reviews und feiern Sie mit der Community, was Sie gelernt haben, sobald der Merge erfolgt ist.',
  },
  'webpages:opensource:resources-intro': {
    fr: 'Trouvez l’essentiel pour contribuer sur le code, en design ou en idées sans perdre de temps à chercher le bon lien.',
    en: 'Find the essentials to contribute code, design, or insights without losing time searching for the right link.',
    de: 'Finden Sie das Wichtigste, um beim Code, beim Design oder mit Ideen mitzuarbeiten, ohne Zeit mit der Suche nach dem richtigen Link zu verlieren.',
  },
  'webpages:opensource:resources-guide': {
    fr: 'Lisez le guide de contribution pour la stratégie de branches, les conventions de code et la cadence de publication.',
    en: 'Read the contribution guide for branching strategy, coding conventions, and release cadence.',
    de: 'Lesen Sie den Leitfaden zum Mitmachen, um die Branch-Strategie, die Code-Konventionen und den Veröffentlichungsrhythmus kennenzulernen.',
  },
  'webpages:opensource:resources-issues': {
    fr: 'Parcourez le suivi des issues sur GitHub pour vous porter volontaire sur des bugs, des fonctionnalités ou des tâches de recherche.',
    en: 'Browse the GitHub issue tracker to volunteer on bugs, features, or research tasks.',
    de: 'Durchsuchen Sie die Issues auf GitHub, um sich für Fehler, Funktionen oder Recherche-Aufgaben zu melden.',
  },
  'webpages:opensource:resources-updates': {
    fr: 'Restez informé grâce aux mises à jour du blog mettant en avant les nouvelles versions, partenariats et décisions produit.',
    en: 'Stay tuned with blog updates highlighting new releases, partnerships, and product decisions.',
    de: 'Bleiben Sie auf dem Laufenden über neue Versionen, Partnerschaften und Produktentscheidungen.',
  },
  'webpages:opensource:community-callout': {
    fr: 'Vous préférez une conversation directe ? Contactez l’équipe et nous co-concevrons le chemin de contribution qui vous convient.',
    en: 'Prefer a direct conversation? Reach out to the team and we’ll co-design the contribution path that suits you.',
    de: 'Sie bevorzugen ein direktes Gespräch? Kontaktieren Sie das Team, und wir gestalten gemeinsam den Weg zum Mitmachen, der zu Ihnen passt.',
  },

  // Opendata pages (app/pages/opendata/{gtin,isbn}.vue) -- no English translation authored yet.
  'webpages:opendata:gtin-hero-overview': {
    fr: 'Accédez à notre base de données GTIN. Ces données sont mises à jour une fois par semaine et proviennent de notre agrégation de données autour des produits disponibles sur Nudger.',
    de: 'Greifen Sie auf unsere GTIN-Datenbank zu. Die Daten werden einmal pro Woche aktualisiert und stammen aus unserer Zusammenführung von Daten zu den auf Nudger verfügbaren Produkten.',
  },
  'webpages:opendata:isbn-hero-overview': {
    fr: 'Accédez à notre base de données ISBN, mise à jour une fois par semaine. Ces données proviennent des différentes informations que nous collectons sur les livres.',
    de: 'Greifen Sie auf unsere ISBN-Datenbank zu, die einmal pro Woche aktualisiert wird. Die Daten stammen aus den verschiedenen Informationen, die wir zu Büchern sammeln.',
  },
}

const escapeHtml = (value: string): string =>
  value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')

/**
 * Looks up real static content for a bloc id, HTML-escaped and paragraph-wrapped the way
 * `TextContent.vue` expects `htmlContent` to already be (it renders the value with `v-html`
 * unmodified). Returns `null` when the bloc has no text in the language of the edition.
 */
export function getStaticContentBloc(
  blocId: string,
  edition: Edition
): string | null {
  const entry = STATIC_CONTENT_BLOCS[blocId]
  if (!entry) {
    return null
  }
  const text = entry[getEditionLanguage(edition)]
  if (!text) {
    return null
  }
  return `<p>${escapeHtml(text)}</p>`
}
