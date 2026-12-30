import type { Edition } from '~~/shared/utils/editions'
import type { CmsFullPage } from '~~/shared/utils/cms-full-page'

interface StaticFullPageText {
  pageTitle: string
  metaTitle: string
  metaDescription: string
  html: string
}

interface StaticFullPageEntry {
  width: 'container' | 'container-fluid' | 'container-semi-fluid'
  /** By edition, not by language: a legal text names its site and the law of its market. */
  texts: Partial<Record<Edition, StaticFullPageText>>
}

/**
 * Real editorial copy for the XWiki full pages that used to be fetched live, extracted
 * 2026-09-09 from the owner-provided export archive (`/opt/open4goods/backup/xwiki-export.xar`)
 * rather than the live wiki -- anonymous XWiki REST access is down (see
 * incident_xwiki_blog_locked_down_sept2026), and authenticated access with the app's own
 * `xwiki.username`/`xwiki.password` service account (application-devsec.yml) redirects to a
 * login page too, confirming the lockdown is not merely an anonymous-access restriction.
 *
 * An edition has no page until its own text is written (ADR 0025, section 3). Each edition has a text of its own, which the
 * owner approves before it is online: a change to one of them does not reach the others by itself.
 */
const STATIC_FULL_PAGES: Record<string, StaticFullPageEntry> = {
  'webpages:default:legal-notice:WebHome': {
    width: 'container-semi-fluid',
    texts: {
      'fr-FR': {
        pageTitle: 'Les mentions légales et les CGU de Nudger',
        metaTitle: 'Mentions légales | Nudger',
        metaDescription: 'Les mentions légales de Nudger',
        html: `<h2>1. Présentation du site et de l’éditeur</h2>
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
      },
      'fr-BE': {
        pageTitle: 'Les mentions légales et les CGU de Nudger',
        metaTitle: 'Mentions légales | Nudger',
        metaDescription: 'Les mentions légales de Nudger',
        html: `<h2>1. Présentation du site et de l’éditeur</h2>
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
      'de-AT': {
        pageTitle: 'Impressum und Nutzungsbedingungen',
        metaTitle: 'Impressum | Nudger',
        metaDescription: 'Das Impressum von Nudger',
        html: `<h2>1. Angaben zur Website und zum Herausgeber</h2>
<p><strong>Name der Website:</strong> <a href="https://nudger.at">https://nudger.at</a><br>
<strong>Tätigkeit:</strong> Vergleich von Preisen und ImpactScore (B2C).</p>
<p><strong>Herausgeber (im Folgenden „Nudger“):</strong><br>
Goulven FURET, Einzelunternehmer (Kleinstunternehmen nach französischem Recht, „micro-entreprise“), betreibt die Website unter dem Namen „Nudger“<br>
Adresse: 8 Venelle de Keralloche, 29200 Brest, Frankreich<br>
Französische Unternehmensnummer (SIRET): 945 307 593 00018, Tätigkeitscode (APE): 6202A<br>
Umsatzsteuer: von der Umsatzsteuer befreit, es wird keine Umsatzsteuer ausgewiesen (Art. 293 B des französischen Steuergesetzbuchs, Code général des impôts)<br>
Kontakt: <a href="https://nudger.at/kontakt">Kontaktformular</a><br>
Für den Inhalt verantwortlich: Goulven FURET</p>
<p><strong>Hosting:</strong><br>
Hetzner Online GmbH,<br>
Industriestr. 25<br>
91710 Gunzenhausen, Deutschland</p>
<h2>2. Gegenstand und Annahme dieser Bedingungen</h2>
<p>Dieses Dokument legt die allgemeinen Nutzungsbedingungen der Website <a href="https://nudger.at">https://nudger.at</a> fest (im Folgenden „die Website“). Mit dem Zugriff auf die Website und ihrer Nutzung nehmen Sie diese Nutzungsbedingungen vollständig an.</p>
<p>Der Herausgeber (Nudger) behält sich das Recht vor, diese Nutzungsbedingungen jederzeit zu ändern. Wir laden Sie ein, sie regelmäßig zu lesen.</p>
<h2>3. Angebotene Dienste: Vergleich von Preisen und ImpactScore</h2>
<p>Nudger bietet einen Produktvergleich, der Folgendes ermöglicht:</p>
<ul>
<li>den Vergleich der Preise verschiedener Händler (B2C);</li>
<li>die Anzeige eines indikativen <strong>ImpactScore</strong> zum möglichen Umweltfußabdruck eines Produkts.</li>
</ul>
<h3>Hinweis zum ImpactScore</h3>
<p>Der von Nudger angegebene ImpactScore dient nur der Orientierung. Er kann Ungenauigkeiten oder Fehler enthalten, die mit der Qualität oder der Verfügbarkeit der Daten zusammenhängen (zum Beispiel unvollständige Angaben zur Produktionskette, Strichcodes usw.). Sie erkennen an, dass der ImpactScore eine vollständige Analyse des Produkts nicht ersetzen kann und dass Nudger für die Richtigkeit oder Vollständigkeit dieser Angaben nicht verantwortlich ist.</p>
<h3>Kostenloser Dienst</h3>
<p>Die Website ist für Sie vollständig kostenlos. Nudger verkauft selbst keine Produkte und ist nicht verantwortlich für mögliche Preisänderungen bei dritten Händlern.</p>
<h3>Händler mit Sitz in einem anderen Land</h3>
<p>Manche Angebote stammen von Händlern mit Sitz in einem anderen Land als Österreich, zum Beispiel in Deutschland. Sie tragen den Hinweis „Händler in einem anderen Land“. Versandkosten und Lieferzeit stehen vor der Bestellung auf der Website des Händlers.</p>
<h3>Affiliate-Links</h3>
<p>Die Links zu den Händlern sind Affiliate-Links: Nudger kann eine Provision für Käufe erhalten, die nach einem Klick getätigt werden, ohne Mehrkosten für Sie. Als Amazon-Partner verdiene ich an qualifizierten Verkäufen. Diese Vergütung beeinflusst keine Rangfolge: Die Kriterien für die Reihung der Produkte und Angebote und die Bedingungen für die Listung der Händler sind auf der Seite <a href="https://nudger.at/ranking-und-listung">Rangfolge und Listung</a> beschrieben.</p>
<h2>4. Nutzerinhalte und Kommentare</h2>
<p>Sie können Kommentare oder andere Inhalte veröffentlichen (Nutzerinhalte). Nudger behält sich dafür das Recht vor, Inhalte ohne vorherige Ankündigung zu moderieren oder zu löschen, insbesondere wenn sie rechtswidrig, verleumderisch oder beleidigend sind oder gegen diese Nutzungsbedingungen verstoßen.</p>
<h2>5. Haftungsbeschränkung</h2>
<ol>
<li><strong>Verfügbarkeit der Produkte und Preise</strong><br>
Nudger handelt als reiner Vergleichsdienst. Die Händler können Angebote, Preise und Verfügbarkeiten ohne Vorankündigung ändern. Nudger haftet nicht, wenn der Preis oder die Verfügbarkeit eines Produkts von den Angaben auf der Website abweicht.</li>
<li><strong>Materielle oder immaterielle Schäden</strong><br>
Sie verpflichten sich, mit einem aktuellen und sicheren Gerät auf die Website zuzugreifen. Nudger haftet nicht für direkte oder indirekte Schäden (entgangene Aufträge, entgangener Gewinn usw.), die aus der Nutzung der Website oder aus der Unmöglichkeit ihrer Nutzung entstehen.</li>
<li><strong>Unterbrechung wegen Wartung</strong><br>
Nudger kann den Zugang zur Website für Wartungsarbeiten unterbrechen. Wir bemühen uns, Datum und Uhrzeit vorab bekannt zu geben, ohne dies zu garantieren.</li>
</ol>
<h2>6. Geistiges Eigentum</h2>
<h3>6.1 Quellcode und offene Daten (Open Source / Open Data)</h3>
<ul>
<li>Der Quellcode des Projekts ist unter der <strong>GNU Affero General Public License</strong> verfügbar (mit Ausnahmen für den Verkauf). Siehe das GitHub-Repository: <a href="https://github.com/open4good/open4goods">https://github.com/open4good/open4goods</a>.</li>
<li>Bestimmte Daten, insbesondere die Auszüge der ISBN- und GTIN-Strichcodes, werden als <strong>Open Data</strong> unter der Lizenz <strong>ODbL</strong> (Open Database License) angeboten. Sie sind unter <a href="https://nudger.at/opendata">https://nudger.at/opendata</a> abrufbar.</li>
</ul>
<h3>6.2 Grafische Elemente und Texte</h3>
<ul>
<li>Die Logos, das Erscheinungsbild und die visuellen Elemente von Nudger bleiben ausschließliches Eigentum des Herausgebers.</li>
<li>Die Texte und redaktionellen Inhalte der Website dürfen ohne vorherige schriftliche Genehmigung des Herausgebers <strong>nicht</strong> wiederverwendet oder verändert werden.</li>
</ul>
<p>Jede nicht genehmigte Vervielfältigung, Wiedergabe, Bearbeitung oder Verwertung begründet die Haftung der verantwortlichen Person und kann eine Verletzung von Schutzrechten darstellen.</p>
<h2>7. Personenbezogene Daten</h2>
<p>Nudger verarbeitet personenbezogene Daten gemäß der Datenschutz-Grundverordnung (DSGVO), Verordnung (EU) 2016/679. Einzelheiten zur Erhebung und Verarbeitung der Daten und zu Ihren Rechten (Auskunft, Berichtigung, Löschung usw.) finden Sie in unserer <a href="https://nudger.at/datenschutz">Datenschutzerklärung</a>.</p>
<h2>8. Anwendbares Recht und Gerichtsstand</h2>
<p>Dieses Impressum und diese Nutzungsbedingungen unterliegen französischem Recht. Im Streitfall sind, sofern keine zwingenden gesetzlichen Bestimmungen entgegenstehen, ausdrücklich die Gerichte in BREST (Frankreich) zuständig.</p>
<p>Wenn Sie als Verbraucherin oder Verbraucher in Österreich wohnen, behalten Sie den Schutz der zwingenden Bestimmungen des österreichischen Rechts und können die österreichischen Gerichte anrufen.</p>
<h2>9. Nützliche Links</h2>
<ul>
<li><a href="https://nudger.at/kontakt">Kontakt</a></li>
<li><a href="https://nudger.at/datenschutz">Datenschutzerklärung</a></li>
</ul>
<hr>
<p><em>Letzte Aktualisierung: [Datum der Veröffentlichung]</em></p>`,
      },
    },
  },
  'webpages:default:data-privacy:WebHome': {
    width: 'container-fluid',
    texts: {
      'fr-FR': {
        pageTitle: 'Politique de confidentialité',
        metaTitle: 'Politique de confidentialité | Nudger',
        metaDescription: 'La Politique de confidentialité de Nudger',
        html: `<h2>1. Introduction</h2>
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
      },
      'fr-BE': {
        pageTitle: 'Politique de confidentialité',
        metaTitle: 'Politique de confidentialité | Nudger',
        metaDescription: 'La Politique de confidentialité de Nudger',
        html: `<h2>1. Introduction</h2>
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
      'de-AT': {
        pageTitle: 'Datenschutzerklärung',
        metaTitle: 'Datenschutzerklärung | Nudger',
        metaDescription: 'Die Datenschutzerklärung von Nudger',
        html: `<h2>1. Einleitung</h2>
<p>Diese Datenschutzerklärung beschreibt, wie personenbezogene Daten beim Besuch der Website <a href="https://nudger.at">https://nudger.at</a> (im Folgenden „die Website“) erhoben, verwendet und geschützt werden. Wir halten die Datenschutz-Grundverordnung (DSGVO) ein (Verordnung (EU) 2016/679).</p>
<h2>2. Verantwortlicher</h2>
<p><strong>Verantwortlicher für die Verarbeitung:</strong><br>
<a href="https://www.linkedin.com/in/goulven-furet-b448b582/">Goulven FURET</a><br>
8 Venelle de Keralloche, 29200 Brest, Frankreich<br>
Französische Unternehmensnummer (SIRET): 945 307 593 00018<br>
Kontakt: <a href="https://nudger.at/kontakt">Kontaktformular</a></p>
<p><strong>Datenschutzbeauftragter:</strong><br>
Goulven FURET (gleicher Kontakt)</p>
<h2>3. Erhobene Daten und Zwecke</h2>
<h3>3.1 Automatisch erhobene Daten</h3>
<ul>
<li>
<strong>IP-Adresse</strong> und <strong>User-Agent</strong>: werden aus Sicherheitsgründen erhoben (Betrug vorbeugen, Wartung der Website sicherstellen) sowie für die Zähler, nach denen die Spende an Vereine berechnet wird.
<ul><li><strong>Rechtsgrundlage</strong>: berechtigtes Interesse (die Website absichern, Zugriffsstatistiken erstellen).</li></ul>
</li>
</ul>
<h3>3.2 Kontaktformular und Preisalarme (in Vorbereitung)</h3>
<ul>
<li>
<strong>E-Mail-Adresse</strong> (wenn Sie das Kontaktformular ausfüllen oder einen Preisalarm anfordern).
<ul><li><strong>Rechtsgrundlage</strong>: berechtigtes Interesse (Anfragen beantworten) oder ausdrückliche Einwilligung (bei der Anmeldung zu Preisalarmen).</li></ul>
</li>
</ul>
<h3>3.3 Cookies: kein Tracking</h3>
<p>Nudger verwendet <strong>keine</strong> Cookies, um Sie zu verfolgen oder Ihr Verhalten aufzuzeichnen. Zur Reichweitenmessung verwenden wir <strong>Plausible</strong>, ein Werkzeug ohne Cookies, das der DSGVO entspricht. Die Website verwendet Cookies, die für ihren Betrieb notwendig sind oder Ihre Anzeigeeinstellungen speichern. Das Cookie <code>open4goods-preferred-theme</code> speichert zum Beispiel ein Jahr lang das helle oder dunkle Design; es enthält nur „light“ oder „dark“, keine Kennung. Sie können diese Cookies jederzeit in Ihrem Browser löschen.</p>
<h3>3.4 KI-Assistent (MCP-Server)</h3>
<p>Nudger bietet unter der Adresse <strong>mcp.nudger.fr</strong> einen MCP-Server, den Ihr KI-Assistent (Claude, ChatGPT, Le Chat usw.) abfragen kann: siehe <a href="https://nudger.at/ki-assistent">Nudger in Ihrem KI-Assistenten</a>. Er funktioniert ohne Konto und ohne Cookies.</p>
<ul>
<li><strong>Was Nudger erhält</strong>: nur die Parameter, die Ihr Assistent an das aufgerufene Werkzeug übergibt (Kategorie, Filter, Produktcode, Suchtext), nie Ihre Unterhaltung. Diese Parameter dienen nur dazu, die Antwort zu erstellen.</li>
<li><strong>Protokolle des MCP-Servers</strong>: der Name des aufgerufenen Werkzeugs und die betroffene Kategorie oder der betroffene Produktcode (GTIN). Der Text, den Sie eingeben, und Ihre IP-Adresse stehen nie darin.</li>
<li>
<strong>IP-Adresse</strong>: Die Adresse des Aufrufers steht im Zugriffsprotokoll des Webservers, wie bei der Website. Sie dient auch dazu, die Anzahl der Anfragen je Aufrufer zu begrenzen: Dafür bleibt sie nur im Arbeitsspeicher, bis zwei Minuten nach der letzten Anfrage. Ist Ihr Assistent ein Onlinedienst, handelt es sich um die Adresse seiner Server, nicht um Ihre.
<ul><li><strong>Rechtsgrundlage</strong>: berechtigtes Interesse (den Dienst absichern und Missbrauch begrenzen).</li></ul>
</li>
<li><strong>Nutzungsmessung</strong>: Zusammengefasste Statistiken (aufgerufenes Werkzeug, Art des Assistenten, Ergebnis) werden an unser Werkzeug Plausible gesendet, ohne IP-Adresse, ohne Browserkennung und ohne den eingegebenen Text.</li>
<li><strong>Links zu den Händlern</strong>: Ein Händlerlink, den Sie aus Ihrem Assistenten öffnen, führt über die Website; er wird wie ein Besuch der Website behandelt (Abschnitt 3.1).</li>
<li><strong>Übertragung</strong>: Die Anfragen an mcp.nudger.fr laufen über Cloudflare, das den Datenverkehr schützt und weiterleitet.</li>
<li><strong>Ihr KI-Assistent</strong>: Sein Anbieter (Anthropic, OpenAI, Mistral AI usw.) verarbeitet Ihre Unterhaltung nach seiner eigenen Datenschutzerklärung.</li>
</ul>
<h3>3.5 Messung wiederkehrender Besuche</h3>
<p>Um zusammengefasst zu erfahren, welcher Anteil der Besucherinnen und Besucher zu Nudger zurückkehrt, speichert Ihr Browser in seinem lokalen Speicher (localStorage) eine einzige Information: das Datum Ihres letzten Besuchs (Schlüssel <code>nudger_derniere_visite</code>, zum Beispiel <code>2026-11-30</code>). Es wird keine Kennung gespeichert oder übertragen. Beim ersten Seitenaufruf des Tages erhält unser Werkzeug zur Reichweitenmessung Plausible nur die Angabe „Rückkehr innerhalb von 28 Tagen: ja / nein“. Dieses Datum wird bei jedem Besuch ersetzt und bleibt in Ihrem Browser bis zu Ihrem nächsten Besuch oder bis Sie es löschen, indem Sie die Websitedaten in Ihrem Browser entfernen. Um dieser Messung zu widersprechen, aktivieren Sie „Do Not Track“ in Ihrem Browser: Die Information wird dann weder gelesen noch geschrieben.</p>
<h2>4. Speicherdauer</h2>
<ul>
<li><strong>IP-Adressen</strong> und Zugriffsprotokolle: höchstens <strong>1 Jahr</strong> gespeichert, danach gelöscht.</li>
<li><strong>E-Mail-Adressen</strong> (über das Kontaktformular oder Preisalarme): so lange gespeichert, wie es für die Bearbeitung der Anfrage oder den Versand der Alarme nötig ist, danach gelöscht oder bei Inaktivität anonymisiert.</li>
</ul>
<h2>5. Empfänger und Auftragsverarbeiter</h2>
<p>Wir geben keine personenbezogenen Daten an Dritte weiter, außer bei gesetzlicher Verpflichtung.<br>
Wir setzen folgende Dienstleister ein:</p>
<ul>
<li><strong>Hosting</strong>: Hetzner (in der Europäischen Union).</li>
<li><strong>Cloudflare</strong>: schützt den Datenverkehr der Website und leitet ihn weiter.</li>
<li><strong>hCaptcha</strong>: schützt unsere Formulare vor Bots, wenn Sie eines verwenden.</li>
</ul>
<h2>6. Ihre Rechte</h2>
<p>Nach der DSGVO haben Sie folgende Rechte:</p>
<ul>
<li><strong>Recht auf Auskunft</strong>: eine Kopie Ihrer personenbezogenen Daten erhalten.</li>
<li><strong>Recht auf Berichtigung</strong>: unrichtige oder unvollständige Daten berichtigen lassen.</li>
<li><strong>Recht auf Löschung</strong>: die Löschung Ihrer Daten verlangen (außer bei gesetzlicher Aufbewahrungspflicht).</li>
<li><strong>Widerspruchsrecht</strong>: bestimmten Verarbeitungen widersprechen, die auf dem berechtigten Interesse beruhen.</li>
<li><strong>Recht auf Einschränkung</strong>: in bestimmten Fällen die Verarbeitung Ihrer Daten einschränken lassen.</li>
<li><strong>Recht auf Datenübertragbarkeit</strong>: die Daten, die Sie uns bereitgestellt haben, in einem strukturierten Format erhalten.</li>
</ul>
<p>Um Ihre Rechte auszuüben, schreiben Sie uns an die oben genannte Postadresse oder über das <a href="https://nudger.at/kontakt">Kontaktformular</a>.<br>
Bitte legen Sie bei einer sensiblen Anfrage einen Identitätsnachweis bei.</p>
<h2>7. Datensicherheit</h2>
<p>Wir setzen technische und organisatorische Maßnahmen ein, um Ihre Daten vor Verlust, Offenlegung oder unbefugtem Zugriff zu schützen (Verschlüsselung, Firewall usw.). Kein System ist jedoch unfehlbar, und wir können keine absolute Sicherheit garantieren.</p>
<h2>8. Übermittlung außerhalb der Europäischen Union</h2>
<p>Unsere Server stehen in Deutschland (EU), bei Hetzner. Cloudflare und hCaptcha, in Abschnitt 5 genannt, sind Dienste amerikanischer Unternehmen: Technische Daten wie Ihre IP-Adresse können außerhalb der Europäischen Union verarbeitet werden.</p>
<h2>9. Änderung dieser Datenschutzerklärung</h2>
<p>Wir behalten uns das Recht vor, diese Datenschutzerklärung jederzeit zu ändern, um sie an rechtliche oder technische Entwicklungen anzupassen. Jede neue Fassung wird auf dieser Seite veröffentlicht.</p>
<h2>10. Kontakt und Beschwerden</h2>
<p>Bei Fragen oder Beschwerden zu Ihren Daten können Sie uns schreiben:<br>
<strong>Adresse:</strong><br>
Nudger, Goulven FURET</p>
<p>Wenn Sie der Ansicht sind, dass Ihre Rechte nicht gewahrt werden, können Sie eine Beschwerde bei der Österreichischen Datenschutzbehörde einreichen (<a href="https://www.dsb.gv.at/eingabe-an-die-dsb/beschwerde">https://www.dsb.gv.at/eingabe-an-die-dsb/beschwerde</a>). Da der Herausgeber seinen Sitz in Frankreich hat, können Sie sich auch an die französische Behörde CNIL wenden (<a href="https://www.cnil.fr/fr/plaintes">https://www.cnil.fr/fr/plaintes</a>).</p>
<hr>
<p><em>Letzte Aktualisierung: [Datum der Veröffentlichung]</em></p>`,
      },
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
  const text = entry.texts[edition]
  if (!text) {
    return null
  }
  const { html, ...metadata } = text
  return { ...metadata, htmlContent: html, width: entry.width }
}
