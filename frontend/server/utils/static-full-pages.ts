import type { Edition } from '~~/shared/utils/editions'
import type { CmsFullPage } from '~~/shared/utils/cms-full-page'

interface StaticFullPageEntry {
  pageTitle: string
  metaTitle: string
  metaDescription: string
  width: 'container' | 'container-fluid' | 'container-semi-fluid'
  /** By edition, not by language: a legal text names its site and the law of its market. */
  html: Partial<Record<Edition, string>>
}

/**
 * Real editorial copy for the XWiki full pages that used to be fetched live, extracted
 * 2026-09-09 from the owner-provided export archive (`/opt/open4goods/backup/xwiki-export.xar`)
 * rather than the live wiki -- anonymous XWiki REST access is down (see
 * incident_xwiki_blog_locked_down_sept2026), and authenticated access with the app's own
 * `xwiki.username`/`xwiki.password` service account (application-devsec.yml) redirects to a
 * login page too, confirming the lockdown is not merely an anonymous-access restriction.
 *
 * An edition has no page until its own text is written (ADR 0025, section 3). `fr-BE` is a text of its own, validated by
 * the owner: a change to one French text does not reach the other by itself.
 */
const STATIC_FULL_PAGES: Record<string, StaticFullPageEntry> = {
  'webpages:default:legal-notice:WebHome': {
    pageTitle: 'Les mentions légales et les CGU de Nudger',
    metaTitle: 'Mentions légales | Nudger',
    metaDescription: 'Les mentions légales de Nudger',
    width: 'container-semi-fluid',
    html: {
      'fr-FR': `<h2>1. Présentation du site et de l’éditeur</h2>
<p><strong>Nom du site :</strong> <a href="https://nudger.fr">https://nudger.fr</a><br>
<strong>Activité :</strong> Comparateur de prix et d’Impact Score (B2C).</p>
<p><strong>Éditeur (ci-après « Nudger ») :</strong><br>
Goulven FURET, entrepreneur individuel (micro-entreprise), exploitant le Site sous le nom « Nudger »<br>
Adresse : 8 Venelle de Keralloche, 29200 Brest, France<br>
SIRET : 945 307 593 00018 – Code APE : 6202A<br>
TVA : franchise en base, TVA non applicable (art. 293 B du CGI)<br>
Contact : <a href="https://nudger.fr/contact">formulaire de contact</a><br>
Responsable de la publication : Goulven FURET</p>
<p><strong>Hébergement :</strong><br>
Hetzner Online GmbH,<br>
Industriestr. 25<br>
91710 Gunzenhausen – Allemagne</p>
<h2>2. Objet et acceptation des présentes conditions</h2>
<p>Le présent document a pour objet de définir les conditions générales d’utilisation (CGU) du site <a href="https://nudger.fr">https://nudger.fr</a> (ci-après « le Site »). Toute connexion et navigation sur le Site implique l’acceptation pleine et entière des présentes CGU.</p>
<p>L’éditeur (Nudger) se réserve le droit de modifier à tout moment ces CGU. Les utilisateurs sont invités à les consulter régulièrement.</p>
<h2>3. Services fournis - Comparateur de prix et d’Impact Score</h2>
<p>Nudger propose un comparateur de produits permettant :</p>
<ul>
<li>La comparaison des prix auprès de divers marchands (B2C).</li>
<li>L’affichage d’un <strong>Impact Score</strong> indicatif, concernant l’empreinte environnementale potentielle d’un produit.</li>
</ul>
<h3>Avertissement sur l’Impact Score</h3>
<p>L’Impact Score fourni par Nudger est purement indicatif. Il peut comporter des imprécisions ou des erreurs, liées à la qualité ou à la disponibilité des données (ex. informations partielles sur la chaîne de production, codes-barres, etc.). L’utilisateur reconnaît que l’Impact Score ne peut se substituer à une analyse complète du produit, et que Nudger n’est pas responsable de l’exactitude ou de l’exhaustivité de ces informations.</p>
<h3>Gratuité du service</h3>
<p>Le Site est entièrement gratuit pour l’utilisateur. Nudger ne vend pas de produits directement et n’est pas responsable des éventuelles variations de prix pratiquées par des marchands tiers.</p>
<h3>Liens d’affiliation</h3>
<p>Les liens vers les marchands sont des liens d’affiliation : Nudger peut percevoir une commission sur les achats effectués après un clic, sans surcoût pour l’utilisateur. En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises. Cette rémunération n’influence aucun classement : les critères de classement des produits et des offres, et les conditions de référencement des marchands, sont décrits dans la rubrique <a href="https://nudger.fr/classement-et-referencement">Classement et référencement</a>.</p>
<h2>4. Contenu UGC et commentaires</h2>
<p>Les utilisateurs ont la possibilité de poster des commentaires ou du contenu (UGC). En contrepartie, Nudger se réserve le droit de modérer ou de supprimer tout contenu sans avertissement préalable, notamment en cas de contenu illicite, diffamatoire, injurieux, ou contraire aux présentes CGU.</p>
<h2>5. Limitation de responsabilité</h2>
<ol>
<li><strong>Disponibilité des produits et prix</strong><br>
Nudger agit en tant que simple comparateur. Les offres, tarifs et disponibilités sont susceptibles d’être modifiés par les marchands sans préavis. Nudger ne saurait être tenu responsable si le prix ou la disponibilité d’un produit diffère de ce qui est indiqué sur le Site.</li>
<li><strong>Dommages matériels ou immatériels</strong><br>
L’utilisateur s’engage à accéder au Site via un équipement récent et sécurisé. Nudger ne pourra être tenu responsable des dommages directs ou indirects (perte de marché, perte de profit…) résultant de l’utilisation ou de l’impossibilité d’utiliser le Site.</li>
<li><strong>Interruption pour maintenance</strong><br>
Nudger peut être amené à interrompre l’accès au Site pour effectuer des opérations de maintenance. Il s’efforcera de communiquer au préalable les dates et heures d’intervention, sans toutefois que cette obligation soit de résultat.</li>
</ol>
<h2>6. Propriété intellectuelle</h2>
<h3>6.1 Code source et données ouvertes (Open Source / Open Data)</h3>
<ul>
<li>Le code source du projet est disponible sous licence <strong>GNU Affero General Public License</strong> (avec exceptions concernant la vente). Voir le dépôt GitHub : <a href="https://github.com/open4good/open4goods">https://github.com/open4good/open4goods</a>.</li>
<li>Certaines données, notamment les extractions de codes-barres ISBN et GTIN, sont proposées en <strong>Open Data</strong> sous licence <strong>ODbL</strong> (Open Database License). Elles sont consultables à l’adresse <a href="https://nudger.fr/opendata">https://nudger.fr/opendata</a>.</li>
</ul>
<h3>6.2 Éléments graphiques et contenus textuels</h3>
<ul>
<li>Les logos, chartes graphiques, éléments visuels de Nudger demeurent la propriété exclusive de l’Éditeur.</li>
<li>Les textes et contenus éditoriaux présents sur le Site ne sont <strong>pas</strong> réutilisables ni modifiables, sans autorisation écrite préalable de l’Éditeur.</li>
</ul>
<p>Toute reproduction, représentation, adaptation ou exploitation non autorisée engage la responsabilité de son auteur et constitue une contrefaçon réprimée par les articles L.335-2 et suivants du Code de la Propriété Intellectuelle.</p>
<h2>7. Données personnelles</h2>
<p>Nudger traite les données à caractère personnel conformément au Règlement Général sur la Protection des Données (RGPD) n°2016/679. Les informations détaillées sur la collecte et le traitement des données, ainsi que sur vos droits (accès, rectification, suppression, etc.), figurent dans notre <a href="https://nudger.fr/politique-confidentialite">Politique de Confidentialité</a>.</p>
<h2>8. Droit applicable et juridiction</h2>
<p>Les présentes Mentions Légales et CGU sont soumises au droit français. En cas de litige, et sauf dispositions légales impératives contraires, les tribunaux compétents de BREST (France) sont expressément désignés.</p>
<h2>9. Liens utiles</h2>
<ul>
<li><a href="https://nudger.fr/contact">Contact</a></li>
<li><a href="https://nudger.fr/politique-confidentialite">Politique de Confidentialité</a></li>
</ul>
<hr>
<p><em>« Dernière mise à jour : 29 décembre 2026 »</em></p>`,
      'fr-BE': `<h2>1. Présentation du site et de l’éditeur</h2>
<p><strong>Nom du site :</strong> <a href="https://nudger.be">https://nudger.be</a><br>
<strong>Activité :</strong> Comparateur de prix et d’Impact Score (B2C).</p>
<p><strong>Éditeur (ci-après « Nudger ») :</strong><br>
Goulven FURET, entrepreneur individuel (micro-entreprise), exploitant le Site sous le nom « Nudger »<br>
Adresse : 8 Venelle de Keralloche, 29200 Brest, France<br>
SIRET : 945 307 593 00018 – Code APE : 6202A<br>
TVA : franchise en base, TVA non applicable (art. 293 B du Code général des impôts français)<br>
Contact : <a href="https://nudger.be/contact">formulaire de contact</a><br>
Responsable de la publication : Goulven FURET</p>
<p><strong>Hébergement :</strong><br>
Hetzner Online GmbH,<br>
Industriestr. 25<br>
91710 Gunzenhausen – Allemagne</p>
<h2>2. Objet et acceptation des présentes conditions</h2>
<p>Le présent document a pour objet de définir les conditions générales d’utilisation (CGU) du site <a href="https://nudger.be">https://nudger.be</a> (ci-après « le Site »). Toute connexion et navigation sur le Site implique l’acceptation pleine et entière des présentes CGU.</p>
<p>L’éditeur (Nudger) se réserve le droit de modifier à tout moment ces CGU. Les utilisateurs sont invités à les consulter régulièrement.</p>
<h2>3. Services fournis - Comparateur de prix et d’Impact Score</h2>
<p>Nudger propose un comparateur de produits permettant :</p>
<ul>
<li>La comparaison des prix auprès de divers marchands (B2C).</li>
<li>L’affichage d’un <strong>Impact Score</strong> indicatif, concernant l’empreinte environnementale potentielle d’un produit.</li>
</ul>
<h3>Avertissement sur l’Impact Score</h3>
<p>L’Impact Score fourni par Nudger est purement indicatif. Il peut comporter des imprécisions ou des erreurs, liées à la qualité ou à la disponibilité des données (ex. informations partielles sur la chaîne de production, codes-barres, etc.). L’utilisateur reconnaît que l’Impact Score ne peut se substituer à une analyse complète du produit, et que Nudger n’est pas responsable de l’exactitude ou de l’exhaustivité de ces informations.</p>
<h3>Gratuité du service</h3>
<p>Le Site est entièrement gratuit pour l’utilisateur. Nudger ne vend pas de produits directement et n’est pas responsable des éventuelles variations de prix pratiquées par des marchands tiers.</p>
<h3>Marchands établis dans un autre pays</h3>
<p>Certaines offres viennent de marchands établis dans un autre pays que la Belgique, par exemple en France. Elles portent la mention « Marchand situé dans un autre pays ». Les frais et le délai de livraison sont indiqués sur le site du marchand avant la commande.</p>
<h3>Liens d’affiliation</h3>
<p>Les liens vers les marchands sont des liens d’affiliation : Nudger peut percevoir une commission sur les achats effectués après un clic, sans surcoût pour l’utilisateur. En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises. Cette rémunération n’influence aucun classement : les critères de classement des produits et des offres, et les conditions de référencement des marchands, sont décrits dans la rubrique <a href="https://nudger.be/classement-et-referencement">Classement et référencement</a>.</p>
<h2>4. Contenu UGC et commentaires</h2>
<p>Les utilisateurs ont la possibilité de poster des commentaires ou du contenu (UGC). En contrepartie, Nudger se réserve le droit de modérer ou de supprimer tout contenu sans avertissement préalable, notamment en cas de contenu illicite, diffamatoire, injurieux, ou contraire aux présentes CGU.</p>
<h2>5. Limitation de responsabilité</h2>
<ol>
<li><strong>Disponibilité des produits et prix</strong><br>
Nudger agit en tant que simple comparateur. Les offres, tarifs et disponibilités sont susceptibles d’être modifiés par les marchands sans préavis. Nudger ne saurait être tenu responsable si le prix ou la disponibilité d’un produit diffère de ce qui est indiqué sur le Site.</li>
<li><strong>Dommages matériels ou immatériels</strong><br>
L’utilisateur s’engage à accéder au Site via un équipement récent et sécurisé. Nudger ne pourra être tenu responsable des dommages directs ou indirects (perte de marché, perte de profit…) résultant de l’utilisation ou de l’impossibilité d’utiliser le Site.</li>
<li><strong>Interruption pour maintenance</strong><br>
Nudger peut être amené à interrompre l’accès au Site pour effectuer des opérations de maintenance. Il s’efforcera de communiquer au préalable les dates et heures d’intervention, sans toutefois que cette obligation soit de résultat.</li>
</ol>
<h2>6. Propriété intellectuelle</h2>
<h3>6.1 Code source et données ouvertes (Open Source / Open Data)</h3>
<ul>
<li>Le code source du projet est disponible sous licence <strong>GNU Affero General Public License</strong> (avec exceptions concernant la vente). Voir le dépôt GitHub : <a href="https://github.com/open4good/open4goods">https://github.com/open4good/open4goods</a>.</li>
<li>Certaines données, notamment les extractions de codes-barres ISBN et GTIN, sont proposées en <strong>Open Data</strong> sous licence <strong>ODbL</strong> (Open Database License). Elles sont consultables à l’adresse <a href="https://nudger.be/opendata">https://nudger.be/opendata</a>.</li>
</ul>
<h3>6.2 Éléments graphiques et contenus textuels</h3>
<ul>
<li>Les logos, chartes graphiques, éléments visuels de Nudger demeurent la propriété exclusive de l’Éditeur.</li>
<li>Les textes et contenus éditoriaux présents sur le Site ne sont <strong>pas</strong> réutilisables ni modifiables, sans autorisation écrite préalable de l’Éditeur.</li>
</ul>
<p>Toute reproduction, représentation, adaptation ou exploitation non autorisée engage la responsabilité de son auteur et peut constituer une contrefaçon.</p>
<h2>7. Données personnelles</h2>
<p>Nudger traite les données à caractère personnel conformément au Règlement Général sur la Protection des Données (RGPD) n°2016/679. Les informations détaillées sur la collecte et le traitement des données, ainsi que sur vos droits (accès, rectification, suppression, etc.), figurent dans notre <a href="https://nudger.be/politique-confidentialite">Politique de Confidentialité</a>.</p>
<h2>8. Droit applicable et juridiction</h2>
<p>Les présentes Mentions Légales et CGU sont soumises au droit français. En cas de litige, et sauf dispositions légales impératives contraires, les tribunaux compétents de BREST (France) sont expressément désignés.</p>
<p>Si vous êtes un consommateur résidant en Belgique, vous conservez la protection des dispositions impératives du droit belge et vous pouvez saisir les tribunaux belges.</p>
<h2>9. Liens utiles</h2>
<ul>
<li><a href="https://nudger.be/contact">Contact</a></li>
<li><a href="https://nudger.be/politique-confidentialite">Politique de Confidentialité</a></li>
</ul>
<hr>
<p><em>« Dernière mise à jour : 29 décembre 2026 »</em></p>`,
    },
  },
  'webpages:default:data-privacy:WebHome': {
    pageTitle: 'Politique de confidentialité',
    metaTitle: 'Politique de confidentialité | Nudger',
    metaDescription: 'La Politique de confidentialité de Nudger',
    width: 'container-fluid',
    html: {
      'fr-FR': `<h2>1. Introduction</h2>
<p>La présente Politique de Confidentialité décrit les modalités de collecte, d’utilisation et de protection des données personnelles lors de votre navigation sur le site <a href="https://nudger.fr">https://nudger.fr</a> (ci-après « le Site »). Nous respectons le Règlement Général sur la Protection des Données (RGPD) (UE 2016/679) et la loi Informatique et Libertés.</p>
<h2>2. Identité du responsable de traitement</h2>
<p><strong>Responsable du traitement :</strong><br>
<a href="https://www.linkedin.com/in/goulven-furet-b448b582/">Goulven FURET</a><br>
8 Venelle de Keralloche, 29200 Brest, France<br>
SIRET : 945 307 593 00018<br>
Contact : <a href="https://nudger.fr/contact">formulaire de contact</a></p>
<p><strong>Délégué à la Protection des Données (DPO) :</strong><br>
Goulven FURET (contact identique)</p>
<h2>3. Données collectées et finalités</h2>
<h3>3.1 Données collectées automatiquement</h3>
<ul>
<li>
<strong>Adresse IP</strong> et <strong>User Agent</strong> : collectés à des fins de sécurité (prévenir la fraude, garantir la maintenance du Site) et pour établir les compteurs servant à calculer le don aux associations.
<ul><li><strong>Base légale</strong> : intérêt légitime (sécuriser le Site, produire des statistiques d’accès).</li></ul>
</li>
</ul>
<h3>3.2 Formulaire de contact et alertes prix (à venir)</h3>
<ul>
<li>
<strong>Adresse e-mail</strong> (lorsque vous remplissez le formulaire de contact ou que vous demandez une alerte prix).
<ul><li><strong>Base légale</strong> : intérêt légitime (répondre aux demandes) ou consentement explicite (lors de l’inscription aux alertes).</li></ul>
</li>
</ul>
<h3>3.3 Cookies : aucun suivi</h3>
<p>Nudger n’utilise <strong>aucun</strong> cookie pour vous suivre ou tracer vos comportements. Nous utilisons l’outil de mesure d’audience <strong>Plausible</strong>, qui est sans cookie et conforme au RGPD. Le Site utilise des cookies nécessaires à son fonctionnement ou qui retiennent vos réglages d’affichage. Par exemple, le cookie <code>open4goods-preferred-theme</code> retient le thème clair ou sombre pendant un an ; il contient seulement « light » ou « dark », aucun identifiant. Vous pouvez effacer ces cookies à tout moment dans votre navigateur.</p>
<h3>3.4 Assistant IA (serveur MCP)</h3>
<p>Nudger propose un serveur MCP, à l’adresse <strong>mcp.nudger.fr</strong>, que votre assistant IA (Claude, ChatGPT, Le Chat…) peut interroger : voir <a href="https://nudger.fr/assistant-ia">Nudger dans votre assistant IA</a>. Il s’utilise sans compte et sans cookie.</p>
<ul>
<li><strong>Ce que Nudger reçoit</strong> : uniquement les paramètres que votre assistant transmet à l’outil qu’il appelle (catégorie, filtres, code produit, texte de recherche), jamais votre conversation. Ces paramètres servent seulement à produire la réponse.</li>
<li><strong>Journaux du serveur MCP</strong> : le nom de l’outil appelé et la catégorie ou le code produit (GTIN) concernés. Le texte que vous tapez et votre adresse IP n’y figurent jamais.</li>
<li>
<strong>Adresse IP</strong> : l’adresse de l’appelant figure dans le journal d’accès du serveur web, comme pour le Site. Elle sert aussi à limiter le nombre de requêtes par appelant : elle est alors gardée en mémoire seulement, deux minutes après la dernière requête. Quand votre assistant est un service en ligne, cette adresse est celle de ses serveurs, pas la vôtre.
<ul><li><strong>Base légale</strong> : intérêt légitime (sécuriser le service et en limiter les abus).</li></ul>
</li>
<li><strong>Mesure d’usage</strong> : des statistiques agrégées (outil appelé, famille d’assistant, résultat obtenu) sont envoyées à notre outil Plausible, sans adresse IP, sans identifiant de navigateur et sans le texte saisi.</li>
<li><strong>Liens vers les marchands</strong> : un lien marchand ouvert depuis votre assistant passe par le Site ; il est traité comme une visite du Site (paragraphe 3.1).</li>
<li><strong>Acheminement</strong> : les requêtes vers mcp.nudger.fr transitent par Cloudflare, qui protège et achemine le trafic.</li>
<li><strong>Votre assistant IA</strong> : son éditeur (Anthropic, OpenAI, Mistral AI…) traite votre conversation selon sa propre politique de confidentialité.</li>
</ul>
<h3>3.5 Mesure des visites récurrentes</h3>
<p>Pour connaître, de façon agrégée, la part de visiteurs qui reviennent sur Nudger, votre navigateur conserve dans son stockage local (localStorage) une seule information : la date de votre dernière visite (clé <code>nudger_derniere_visite</code>, par exemple <code>2026-11-30</code>). Aucun identifiant n’est stocké ni transmis. Au premier affichage de page de la journée, notre outil de mesure d’audience Plausible reçoit seulement l’indication « retour dans les 28 jours : oui / non ». Cette date est remplacée à chaque visite et reste dans votre navigateur jusqu’à votre prochaine visite ou jusqu’à ce que vous l’effaciez en supprimant les données du site dans votre navigateur. Pour vous opposer à cette mesure, activez « Do Not Track » dans votre navigateur : le marqueur n’est alors ni lu ni écrit.</p>
<h2>4. Durée de conservation</h2>
<ul>
<li><strong>Adresses IP</strong> et logs de navigation : conservés pour une durée maximale de <strong>1 an</strong>, puis supprimés.</li>
<li><strong>Adresses e-mail</strong> (via formulaire de contact ou alertes prix) : conservées le temps nécessaire au traitement de la demande ou à l’envoi des alertes, puis supprimées ou anonymisées si inactives.</li>
</ul>
<h2>5. Destinataires et sous-traitants</h2>
<p>Nous ne communiquons aucune donnée personnelle à des tiers, sauf obligation légale.<br>
Nous avons recours aux prestataires suivants :</p>
<ul>
<li><strong>Hébergeur</strong> : Hetzner (dans l’Union Européenne).</li>
<li><strong>Cloudflare</strong> : protège et achemine le trafic du Site.</li>
<li><strong>hCaptcha</strong> : protège nos formulaires contre les robots, lorsque vous en utilisez un.</li>
</ul>
<h2>6. Vos droits</h2>
<p>En vertu du RGPD, vous disposez des droits suivants :</p>
<ul>
<li><strong>Droit d’accès</strong> : obtenir une copie de vos données personnelles.</li>
<li><strong>Droit de rectification</strong> : corriger les données inexactes ou incomplètes.</li>
<li><strong>Droit d’effacement</strong> : demander la suppression de vos données (sauf obligation légale de conservation).</li>
<li><strong>Droit d’opposition</strong> : vous opposer à certains traitements fondés sur l’intérêt légitime.</li>
<li><strong>Droit à la limitation</strong> : dans certains cas, limiter le traitement de vos données.</li>
<li><strong>Droit à la portabilité</strong> : récupérer les données que vous nous avez fournies, dans un format structuré.</li>
</ul>
<p>Pour exercer vos droits, veuillez nous contacter à l’adresse postale ci-dessus ou par le <a href="https://nudger.fr/contact">formulaire de contact</a>.<br>
Pensez à joindre un justificatif d’identité en cas de demande sensible.</p>
<h2>7. Sécurité des données</h2>
<p>Nous mettons en œuvre des mesures techniques et organisationnelles pour protéger vos données contre la perte, la divulgation ou l’accès non autorisé (chiffrement, pare-feu, etc.). Toutefois, aucun système n’est infaillible et nous ne pouvons garantir une sécurité absolue.</p>
<h2>8. Transfert hors de l’Union Européenne</h2>
<p>Nos serveurs sont situés en Allemagne (UE), chez Hetzner. Cloudflare et hCaptcha, cités au point 5, sont des services de sociétés américaines : des données techniques, comme votre adresse IP, peuvent être traitées hors de l’Union Européenne.</p>
<h2>9. Évolution de la Politique de Confidentialité</h2>
<p>Nous nous réservons le droit de modifier la présente Politique de Confidentialité à tout moment, pour nous adapter aux évolutions légales ou techniques. Toute nouvelle version sera publiée sur cette même page.</p>
<h2>10. Contact et réclamations</h2>
<p>En cas de question ou de réclamation concernant vos données, vous pouvez nous écrire :<br>
<strong>Adresse :</strong><br>
Nudger – Goulven FURET</p>
<p>Si vous estimez que vos droits ne sont pas respectés, vous pouvez introduire une réclamation auprès de l’autorité de contrôle compétente (CNIL en France : <a href="https://www.cnil.fr/fr/plaintes">https://www.cnil.fr/fr/plaintes</a>).</p>
<hr>
<p><em>« Dernière mise à jour : 29 décembre 2026 »</em></p>`,
      'fr-BE': `<h2>1. Introduction</h2>
<p>La présente Politique de Confidentialité décrit les modalités de collecte, d’utilisation et de protection des données personnelles lors de votre navigation sur le site <a href="https://nudger.be">https://nudger.be</a> (ci-après « le Site »). Nous respectons le Règlement Général sur la Protection des Données (RGPD) (UE 2016/679).</p>
<h2>2. Identité du responsable de traitement</h2>
<p><strong>Responsable du traitement :</strong><br>
<a href="https://www.linkedin.com/in/goulven-furet-b448b582/">Goulven FURET</a><br>
8 Venelle de Keralloche, 29200 Brest, France<br>
SIRET : 945 307 593 00018<br>
Contact : <a href="https://nudger.be/contact">formulaire de contact</a></p>
<p><strong>Délégué à la Protection des Données (DPO) :</strong><br>
Goulven FURET (contact identique)</p>
<h2>3. Données collectées et finalités</h2>
<h3>3.1 Données collectées automatiquement</h3>
<ul>
<li>
<strong>Adresse IP</strong> et <strong>User Agent</strong> : collectés à des fins de sécurité (prévenir la fraude, garantir la maintenance du Site) et pour établir les compteurs servant à calculer le don aux associations.
<ul><li><strong>Base légale</strong> : intérêt légitime (sécuriser le Site, produire des statistiques d’accès).</li></ul>
</li>
</ul>
<h3>3.2 Formulaire de contact et alertes prix (à venir)</h3>
<ul>
<li>
<strong>Adresse e-mail</strong> (lorsque vous remplissez le formulaire de contact ou que vous demandez une alerte prix).
<ul><li><strong>Base légale</strong> : intérêt légitime (répondre aux demandes) ou consentement explicite (lors de l’inscription aux alertes).</li></ul>
</li>
</ul>
<h3>3.3 Cookies : aucun suivi</h3>
<p>Nudger n’utilise <strong>aucun</strong> cookie pour vous suivre ou tracer vos comportements. Nous utilisons l’outil de mesure d’audience <strong>Plausible</strong>, qui est sans cookie et conforme au RGPD. Le Site utilise des cookies nécessaires à son fonctionnement ou qui retiennent vos réglages d’affichage. Par exemple, le cookie <code>open4goods-preferred-theme</code> retient le thème clair ou sombre pendant un an ; il contient seulement « light » ou « dark », aucun identifiant. Vous pouvez effacer ces cookies à tout moment dans votre navigateur.</p>
<h3>3.4 Assistant IA (serveur MCP)</h3>
<p>Nudger propose un serveur MCP, à l’adresse <strong>mcp.nudger.fr</strong>, que votre assistant IA (Claude, ChatGPT, Le Chat…) peut interroger : voir <a href="https://nudger.be/assistant-ia">Nudger dans votre assistant IA</a>. Il s’utilise sans compte et sans cookie.</p>
<ul>
<li><strong>Ce que Nudger reçoit</strong> : uniquement les paramètres que votre assistant transmet à l’outil qu’il appelle (catégorie, filtres, code produit, texte de recherche), jamais votre conversation. Ces paramètres servent seulement à produire la réponse.</li>
<li><strong>Journaux du serveur MCP</strong> : le nom de l’outil appelé et la catégorie ou le code produit (GTIN) concernés. Le texte que vous tapez et votre adresse IP n’y figurent jamais.</li>
<li>
<strong>Adresse IP</strong> : l’adresse de l’appelant figure dans le journal d’accès du serveur web, comme pour le Site. Elle sert aussi à limiter le nombre de requêtes par appelant : elle est alors gardée en mémoire seulement, deux minutes après la dernière requête. Quand votre assistant est un service en ligne, cette adresse est celle de ses serveurs, pas la vôtre.
<ul><li><strong>Base légale</strong> : intérêt légitime (sécuriser le service et en limiter les abus).</li></ul>
</li>
<li><strong>Mesure d’usage</strong> : des statistiques agrégées (outil appelé, famille d’assistant, résultat obtenu) sont envoyées à notre outil Plausible, sans adresse IP, sans identifiant de navigateur et sans le texte saisi.</li>
<li><strong>Liens vers les marchands</strong> : un lien marchand ouvert depuis votre assistant passe par le Site ; il est traité comme une visite du Site (paragraphe 3.1).</li>
<li><strong>Acheminement</strong> : les requêtes vers mcp.nudger.fr transitent par Cloudflare, qui protège et achemine le trafic.</li>
<li><strong>Votre assistant IA</strong> : son éditeur (Anthropic, OpenAI, Mistral AI…) traite votre conversation selon sa propre politique de confidentialité.</li>
</ul>
<h3>3.5 Mesure des visites récurrentes</h3>
<p>Pour connaître, de façon agrégée, la part de visiteurs qui reviennent sur Nudger, votre navigateur conserve dans son stockage local (localStorage) une seule information : la date de votre dernière visite (clé <code>nudger_derniere_visite</code>, par exemple <code>2026-11-30</code>). Aucun identifiant n’est stocké ni transmis. Au premier affichage de page de la journée, notre outil de mesure d’audience Plausible reçoit seulement l’indication « retour dans les 28 jours : oui / non ». Cette date est remplacée à chaque visite et reste dans votre navigateur jusqu’à votre prochaine visite ou jusqu’à ce que vous l’effaciez en supprimant les données du site dans votre navigateur. Pour vous opposer à cette mesure, activez « Do Not Track » dans votre navigateur : le marqueur n’est alors ni lu ni écrit.</p>
<h2>4. Durée de conservation</h2>
<ul>
<li><strong>Adresses IP</strong> et logs de navigation : conservés pour une durée maximale de <strong>1 an</strong>, puis supprimés.</li>
<li><strong>Adresses e-mail</strong> (via formulaire de contact ou alertes prix) : conservées le temps nécessaire au traitement de la demande ou à l’envoi des alertes, puis supprimées ou anonymisées si inactives.</li>
</ul>
<h2>5. Destinataires et sous-traitants</h2>
<p>Nous ne communiquons aucune donnée personnelle à des tiers, sauf obligation légale.<br>
Nous avons recours aux prestataires suivants :</p>
<ul>
<li><strong>Hébergeur</strong> : Hetzner (dans l’Union Européenne).</li>
<li><strong>Cloudflare</strong> : protège et achemine le trafic du Site.</li>
<li><strong>hCaptcha</strong> : protège nos formulaires contre les robots, lorsque vous en utilisez un.</li>
</ul>
<h2>6. Vos droits</h2>
<p>En vertu du RGPD, vous disposez des droits suivants :</p>
<ul>
<li><strong>Droit d’accès</strong> : obtenir une copie de vos données personnelles.</li>
<li><strong>Droit de rectification</strong> : corriger les données inexactes ou incomplètes.</li>
<li><strong>Droit d’effacement</strong> : demander la suppression de vos données (sauf obligation légale de conservation).</li>
<li><strong>Droit d’opposition</strong> : vous opposer à certains traitements fondés sur l’intérêt légitime.</li>
<li><strong>Droit à la limitation</strong> : dans certains cas, limiter le traitement de vos données.</li>
<li><strong>Droit à la portabilité</strong> : récupérer les données que vous nous avez fournies, dans un format structuré.</li>
</ul>
<p>Pour exercer vos droits, veuillez nous contacter à l’adresse postale ci-dessus ou par le <a href="https://nudger.be/contact">formulaire de contact</a>.<br>
Pensez à joindre un justificatif d’identité en cas de demande sensible.</p>
<h2>7. Sécurité des données</h2>
<p>Nous mettons en œuvre des mesures techniques et organisationnelles pour protéger vos données contre la perte, la divulgation ou l’accès non autorisé (chiffrement, pare-feu, etc.). Toutefois, aucun système n’est infaillible et nous ne pouvons garantir une sécurité absolue.</p>
<h2>8. Transfert hors de l’Union Européenne</h2>
<p>Nos serveurs sont situés en Allemagne (UE), chez Hetzner. Cloudflare et hCaptcha, cités au point 5, sont des services de sociétés américaines : des données techniques, comme votre adresse IP, peuvent être traitées hors de l’Union Européenne.</p>
<h2>9. Évolution de la Politique de Confidentialité</h2>
<p>Nous nous réservons le droit de modifier la présente Politique de Confidentialité à tout moment, pour nous adapter aux évolutions légales ou techniques. Toute nouvelle version sera publiée sur cette même page.</p>
<h2>10. Contact et réclamations</h2>
<p>En cas de question ou de réclamation concernant vos données, vous pouvez nous écrire :<br>
<strong>Adresse :</strong><br>
Nudger – Goulven FURET</p>
<p>Si vous estimez que vos droits ne sont pas respectés, vous pouvez introduire une réclamation auprès de l’Autorité de protection des données belge (<a href="https://www.autoriteprotectiondonnees.be/citoyen">https://www.autoriteprotectiondonnees.be/citoyen</a>). L’éditeur étant établi en France, vous pouvez aussi vous adresser à la CNIL (<a href="https://www.cnil.fr/fr/plaintes">https://www.cnil.fr/fr/plaintes</a>).</p>
<hr>
<p><em>« Dernière mise à jour : 29 décembre 2026 »</em></p>`,
    },
  },
}

/**
 * Looks up a real static full page for a page id, mirroring `getStaticContentBloc`. Returns
 * `null` when the page has no text for the edition.
 */
export function getStaticFullPage(
  pageId: string,
  edition: Edition
): CmsFullPage | null {
  const entry = STATIC_FULL_PAGES[pageId]
  if (!entry) {
    return null
  }
  const htmlContent = entry.html[edition]
  if (!htmlContent) {
    return null
  }
  return {
    htmlContent,
    pageTitle: entry.pageTitle,
    metaTitle: entry.metaTitle,
    metaDescription: entry.metaDescription,
    width: entry.width,
  }
}
