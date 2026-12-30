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
        html: `<h2>1. Impressum und Offenlegung</h2>
<p><strong>Name der Website:</strong> <a href="https://nudger.at">https://nudger.at</a></p>
<p><strong>Diensteanbieter, Medieninhaber und Herausgeber (im Folgenden „Nudger“):</strong><br>
Goulven FURET, entrepreneur individuel (EI)<br>
Einzelunternehmer nach französischem Recht (Regelung „micro-entreprise“), Geschäftsbezeichnung „Nudger“<br>
8 Venelle de Keralloche, 29200 Brest, Frankreich</p>
<p><strong>Kontakt:</strong><br>
E-Mail: <a href="mailto:goulven@nudger.fr">goulven@nudger.fr</a><br>
<a href="https://nudger.at/kontakt">Kontaktformular</a></p>
<p><strong>Unternehmensgegenstand:</strong> Betrieb einer kostenlosen Website, die Preise und Umweltmerkmale von Produkten für Verbraucherinnen und Verbraucher vergleicht. Die Website finanziert sich durch Affiliate-Provisionen.</p>
<p><strong>Register:</strong> eingetragen im französischen Unternehmensregister (Registre national des entreprises, RNE), SIREN 945 307 593, SIRET 945 307 593 00018, Tätigkeitscode (APE) 6202A<br>
<strong>Umsatzsteuer:</strong> Kleinunternehmerregelung nach französischem Recht (franchise en base de TVA)</p>
<p><strong>Für den Inhalt verantwortlich (directeur de la publication):</strong> Goulven FURET</p>
<p><strong>Grundlegende Richtung der Website:</strong> Information von Verbraucherinnen und Verbrauchern über Preise, technische Merkmale und Umweltmerkmale von Produkten.</p>
<p><strong>Hosting:</strong><br>
Hetzner Online GmbH, Industriestr. 25, 91710 Gunzenhausen, Deutschland<br>
Telefon: +49 (0)9831 505-0</p>
<h2>2. Gegenstand dieser Nutzungsbedingungen</h2>
<p>Diese Bedingungen beschreiben die kostenlose Nutzung der Website <a href="https://nudger.at">https://nudger.at</a> (im Folgenden „die Website“). Für das bloße Lesen der Website ist weder eine Registrierung noch eine Zustimmung zu diesen Bedingungen erforderlich.</p>
<p>Wenn wir diese Bedingungen ändern, veröffentlichen wir die neue Fassung mit ihrem Datum auf dieser Seite. Änderungen gelten nur für die Nutzung nach ihrer Veröffentlichung.</p>
<h2>3. Angebotene Dienste: Produktvergleich nach Preis und ImpactScore</h2>
<p>Nudger bietet einen Produktvergleich, der Folgendes ermöglicht:</p>
<ul>
<li>den Vergleich der Preise verschiedener Händler (B2C);</li>
<li>die Anzeige des <strong>ImpactScore</strong>, einer vergleichenden Note nach veröffentlichten Kriterien.</li>
</ul>
<h3>Hinweis zum ImpactScore</h3>
<p>Der ImpactScore ist eine eigene Note von Nudger von 0 bis 20; 20 ist der beste Wert. Er vergleicht Produkte derselben Kategorie anhand veröffentlichter Kriterien. Er ist weder ein Gütesiegel noch eine Zertifizierung und sagt nicht aus, dass ein Produkt umweltfreundlich ist.</p>
<p>Die Daten stammen aus öffentlichen Datenbanken, von Herstellern und von Händlern. Diese Daten können unvollständig oder veraltet sein, und keine externe Stelle prüft sie für uns. Kriterien, Gewichtung, Versionen und Grenzen der Methode finden Sie auf der Seite <a href="https://nudger.at/impact-score">ImpactScore</a>.</p>
<h3>Kostenloser Dienst, Preise und Verfügbarkeit</h3>
<p>Die Nutzung der Website ist für Sie kostenlos. Nudger verkauft keine Produkte: Ein Kaufvertrag kommt nur zwischen Ihnen und dem Händler zustande.</p>
<p>Preise und Verfügbarkeit stammen aus den Angaben der Händler und können sich seit der letzten Aktualisierung geändert haben. Versandkosten zeigen wir an, wenn der Händler sie uns übermittelt; andernfalls können sie hinzukommen. Prüfen Sie den Gesamtpreis vor der Bestellung auf der Website des Händlers.</p>
<h3>Händler mit Sitz in einem anderen Land</h3>
<p>Manche Angebote stammen von Händlern mit Sitz in einem anderen Land als Österreich, zum Beispiel in Deutschland. Diese Angebote tragen den Hinweis „Händler in einem anderen Land“. Versandkosten und Lieferzeit zeigen wir dabei nicht an; Sie finden beides vor der Bestellung auf der Website des Händlers.</p>
<h3>Affiliate-Links</h3>
<p>Die Links zu den Händlern sind Affiliate-Links: Nudger kann eine Provision für Käufe erhalten, die nach einem Klick getätigt werden. Für Sie entstehen dadurch keine Mehrkosten. Als Amazon-Partner verdiene ich an qualifizierten Verkäufen. Gelistet sind nur Händler, an deren Affiliate-Programm Nudger teilnimmt. Der Vergleich deckt daher nicht den gesamten Markt ab.</p>
<p>Die Höhe einer Provision beeinflusst keine Rangfolge. Die Kriterien stehen auf der Seite <a href="https://nudger.at/ranking-und-listung">Rangfolge und Listung</a>.</p>
<h2>4. Rückmeldungen</h2>
<p>Die Website hat keine Kommentarfunktion. Auf der Seite <a href="https://nudger.at/feedback">Feedback</a> können Sie Fehler melden und Ideen vorschlagen. Ihr Beitrag wird samt dem Namen, den Sie angeben, auf der Plattform GitHub veröffentlicht und ist dort für alle sichtbar. Sein Titel kann auch auf der Website erscheinen.</p>
<p>Nicht zulässig sind rechtswidrige oder beleidigende Beiträge, Werbung, personenbezogene Daten anderer Personen und Beiträge ohne Bezug zur Website. Wir können solche Beiträge entfernen. Automatische Tools helfen uns, die Beiträge zu sichten; über eine Entfernung entscheidet ein Mensch. Wenn uns Ihre elektronischen Kontaktdaten bekannt sind, teilen wir Ihnen die Gründe mit. Sie können uns um eine neuerliche Prüfung bitten; der Rechtsweg bleibt Ihnen offen.</p>
<p><strong>Kontaktstelle nach dem Gesetz über digitale Dienste (Verordnung (EU) 2022/2065), auch für Meldungen rechtswidriger Inhalte:</strong> <a href="mailto:goulven@nudger.fr">goulven@nudger.fr</a>. Sprachen: Französisch und Englisch. Bitte nennen Sie bei einer Meldung die genaue Internetadresse des Inhalts, die Gründe sowie Ihren Namen und Ihre E-Mail-Adresse, und bestätigen Sie, dass Sie in gutem Glauben davon überzeugt sind, dass Ihre Angaben richtig und vollständig sind.</p>
<h2>5. Haftung</h2>
<p>Nudger haftet nach den gesetzlichen Bestimmungen. Diese Nutzungsbedingungen schränken Ihre gesetzlichen Rechte nicht ein.</p>
<p>Für die Angebote, die Lieferung und die Inhalte auf den Websites der Händler ist der jeweilige Händler verantwortlich. Die Website kann wegen Wartungsarbeiten oder technischer Störungen vorübergehend nicht erreichbar sein.</p>
<h2>6. Geistiges Eigentum</h2>
<h3>6.1 Quellcode und offene Daten (Open Source / Open Data)</h3>
<ul>
<li>Der Quellcode des Projekts ist unter der <strong>GNU Affero General Public License</strong> verfügbar. Abweichende Lizenzen können auf Anfrage vereinbart werden. Siehe das GitHub-Repository: <a href="https://github.com/open4good/open4goods">https://github.com/open4good/open4goods</a>.</li>
<li>Bestimmte Daten, insbesondere die Datensätze zu ISBN- und GTIN-Strichcodes, werden als <strong>Open Data</strong> unter der Lizenz <strong>ODbL</strong> (Open Database License) angeboten. Sie sind unter <a href="https://nudger.at/opendata">https://nudger.at/opendata</a> abrufbar.</li>
</ul>
<h3>6.2 Grafische Elemente und Texte</h3>
<ul>
<li>Die Logos, das Erscheinungsbild und die visuellen Elemente von Nudger bleiben ausschließliches Eigentum des Herausgebers.</li>
<li>Die Texte und redaktionellen Inhalte der Website dürfen ohne vorherige schriftliche Genehmigung des Herausgebers <strong>nicht</strong> wiederverwendet oder verändert werden.</li>
</ul>
<p>Wer diese Elemente oder Texte ohne Genehmigung vervielfältigt, wiedergibt, bearbeitet oder verwertet, haftet dafür und kann damit Schutzrechte verletzen.</p>
<h2>7. Personenbezogene Daten</h2>
<p>Nudger verarbeitet personenbezogene Daten gemäß der Datenschutz-Grundverordnung (DSGVO), Verordnung (EU) 2016/679. Einzelheiten zur Erhebung und Verarbeitung der Daten und zu Ihren Rechten (Auskunft, Berichtigung, Löschung usw.) finden Sie in unserer <a href="https://nudger.at/datenschutz">Datenschutzerklärung</a>.</p>
<h2>8. Anwendbares Recht und Gerichtsstand</h2>
<p>Es gilt französisches Recht. Wenn Sie Verbraucherin oder Verbraucher mit gewöhnlichem Aufenthalt in Österreich sind, behalten Sie zusätzlich den Schutz der zwingenden Bestimmungen des österreichischen Rechts (Art. 6 Abs. 2 der Verordnung (EG) Nr. 593/2008).</p>
<p>Als Verbraucherin oder Verbraucher können Sie Nudger vor dem zuständigen Gericht an Ihrem Wohnsitz in Österreich oder vor den Gerichten in Frankreich klagen. Nudger kann Sie nur vor den Gerichten des Staates klagen, in dem Sie Ihren Wohnsitz haben.</p>
<h2>9. Nützliche Links</h2>
<ul>
<li><a href="https://nudger.at/kontakt">Kontakt</a></li>
<li><a href="https://nudger.at/datenschutz">Datenschutzerklärung</a></li>
</ul>
<hr>
<p><em>Letzte Aktualisierung: 30. Dezember 2026</em></p>`,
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
<p>Diese Datenschutzerklärung beschreibt, wie personenbezogene Daten beim Besuch der Website <a href="https://nudger.at">https://nudger.at</a> (im Folgenden „die Website“) erhoben, verwendet und geschützt werden. Wir beachten die Datenschutz-Grundverordnung (DSGVO), Verordnung (EU) 2016/679.</p>
<h2>2. Verantwortlicher</h2>
<p>Goulven FURET, entrepreneur individuel (EI), Geschäftsbezeichnung „Nudger“<br>
8 Venelle de Keralloche, 29200 Brest, Frankreich<br>
E-Mail: <a href="mailto:goulven@nudger.fr">goulven@nudger.fr</a><br>
<a href="https://nudger.at/kontakt">Kontaktformular</a></p>
<p>Ein Datenschutzbeauftragter ist nicht benannt. Bitte richten Sie Ihre Fragen direkt an den Verantwortlichen.</p>
<h2>3. Erhobene Daten und Zwecke</h2>
<h3>3.1 Aufruf der Website</h3>
<p>Beim Aufruf der Website verarbeiten wir Ihre IP-Adresse, Datum und Uhrzeit, die aufgerufene Adresse und die Kennung Ihres Browsers (User-Agent). Diese Angaben stehen im Zugriffsprotokoll des Webservers. Wir brauchen diese Daten, um die Website auszuliefern, sie zu schützen, Fehler zu finden und die Zählungen durchzuführen, nach denen wir unsere Spende an Vereine berechnen.</p>
<p><strong>Rechtsgrundlage:</strong> Art. 6 Abs. 1 lit. f DSGVO. Unsere berechtigten Interessen sind ein sicherer und funktionierender Dienst und die richtige Berechnung der Spende.</p>
<h3>3.2 Kontaktformular</h3>
<p>Wenn Sie uns schreiben, verarbeiten wir zur Beantwortung Ihrer Anfrage Ihren Namen, Ihre E-Mail-Adresse, den Betreff, Ihre Nachricht und die Seite, von der aus Sie schreiben. Sie sind nicht verpflichtet, uns zu schreiben. Ohne Ihren Namen, Ihre E-Mail-Adresse, einen Betreff und eine Nachricht kann das Formular aber nicht abgeschickt werden. Der Dienst hCaptcha prüft dabei, ob das Formular von einem Menschen ausgefüllt wird, und verarbeitet dafür technische Daten wie Ihre IP-Adresse. hCaptcha kann dabei eigene Cookies verwenden.</p>
<p><strong>Rechtsgrundlage:</strong> Art. 6 Abs. 1 lit. f DSGVO. Unsere berechtigten Interessen sind die Beantwortung Ihrer Anfrage und der Schutz vor automatisierten Nachrichten.</p>
<h3>3.3 Öffentliche Rückmeldungen</h3>
<p>Beiträge von der Seite <a href="https://nudger.at/feedback">Feedback</a> werden mit Titel, Text und dem Namen, den Sie angeben, auf GitHub veröffentlicht und sind dort für alle sichtbar. Sie müssen nicht Ihren echten Namen verwenden. Wenn Sie für einen Beitrag stimmen, verwenden wir Ihre IP-Adresse, um die Anzahl der Stimmen pro Tag zu begrenzen. Dafür bleibt sie höchstens 48 Stunden im Arbeitsspeicher; sie steht außerdem in unseren Protokollen. Auch dieses Formular schützt hCaptcha (Abschnitt 3.2). Sie können die Löschung Ihres Beitrags verlangen.</p>
<p><strong>Rechtsgrundlage:</strong> Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist die offene Weiterentwicklung der Website.</p>
<h3>3.4 Cookies, lokaler Speicher und Reichweitenmessung</h3>
<p>Wir verwenden keine Cookies, um Ihr Verhalten zu verfolgen. Zur Messung der Besuche verwenden wir <strong>Plausible</strong>, ein Tool ohne Cookies. <strong>Rechtsgrundlage:</strong> Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist es, die Nutzung der Website in zusammengefasster Form zu verstehen.</p>
<p>Folgende Angaben speichert Ihr Browser, damit die Website funktioniert oder Ihre Einstellungen behält. Keine davon enthält eine Kennung, mit der wir Ihr Verhalten verfolgen:</p>
<ul>
<li><code>open4goods-preferred-theme</code> (Cookie, 1 Jahr) und <code>open4goods-preferred-theme-source</code> (lokaler Speicher): helles oder dunkles Design.</li>
<li><code>nudger_nav</code> (Cookie, 24 Stunden): wird beim Öffnen einer Seite gesetzt und schützt die Händlerlinks vor automatisierten Aufrufen. Es enthält immer denselben Wert „1“.</li>
<li><code>nudger_contrib_gateway</code> (Sitzungsspeicher, bis zum Schließen des Tabs): verhindert eine Endlosschleife, wenn Sie einen Händlerlink aus einem KI-Assistenten öffnen.</li>
<li><code>csrf_token</code> (Cookie, 24 Stunden): schützt Formulare vor Missbrauch. Es enthält einen zufälligen Wert.</li>
<li><code>nudger-pwa-install-dismissed</code> (Cookie, 30 Tage): merkt sich, dass Sie den Hinweis zur Installation der App geschlossen haben.</li>
<li><code>refine-category-page-filters-collapsed</code> (Cookie bis zum Ende der Sitzung und lokaler Speicher) und <code>category-page-filters-width</code> (lokaler Speicher): Anzeige der Filter.</li>
<li><code>open4goods:compare-list</code> und <code>open4goods:compare-list:collapsed</code> (lokaler Speicher): Ihre Vergleichsliste.</li>
<li><code>nudger-ip-quota-v1</code> (lokaler Speicher): Anzahl Ihrer verbleibenden Stimmen auf der Seite Feedback.</li>
</ul>
<p>Angaben im lokalen Speicher bleiben, bis Sie sie in Ihrem Browser löschen.</p>
<h3>3.5 Klick auf einen Händlerlink</h3>
<p>Wenn Sie einen Händlerlink öffnen, speichern wir den Zeitpunkt, den Händler, das Produkt, die Seite, von der der Klick kommt, und eine zufällige Nummer. Ihre IP-Adresse und die Kennung Ihres Browsers speichern wir in diesem Datensatz nicht; sie stehen nur im Zugriffsprotokoll (Abschnitt 3.1). Mit den Angaben in diesem Datensatz zählen wir Klicks und prüfen Provisionen. Die zufällige Nummer übermitteln wir an manche Affiliate-Netzwerke, damit sie uns einen Kauf zuordnen können.</p>
<p>Ihr Browser wird dann direkt oder über ein Affiliate-Netzwerk (zum Beispiel Awin) zum Händler weitergeleitet. Das Netzwerk und der Händler erhalten dabei Ihre IP-Adresse und Angaben zu Ihrem Browser. Netzwerk und Händler können eigene Cookies setzen, um einen Kauf dem Klick zuzuordnen. Dafür gelten deren Datenschutzerklärungen.</p>
<p><strong>Rechtsgrundlage:</strong> Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist die Finanzierung der Website durch Provisionen und deren Kontrolle.</p>
<h3>3.6 KI-Assistent (MCP-Server)</h3>
<p>Nudger bietet unter der Adresse <strong>mcp.nudger.fr</strong> einen MCP-Server, den Ihr KI-Assistent (Claude, ChatGPT, Le Chat usw.) abfragen kann: siehe <a href="https://nudger.at/ki-assistent">Nudger in Ihrem KI-Assistenten</a>. Er funktioniert ohne Konto und ohne Cookies.</p>
<ul>
<li><strong>Was Nudger aus Ihrer Unterhaltung erhält</strong>: nur die Parameter, die Ihr Assistent an das aufgerufene Tool übergibt (Kategorie, Filter, Produktcode, Suchtext), nie die Unterhaltung selbst. Den Suchtext verwenden wir nur, um die Antwort zu erstellen.</li>
<li><strong>Protokolle des MCP-Servers</strong>: der Name des aufgerufenen Tools und die betroffene Kategorie oder der betroffene Produktcode (GTIN). Der Text, den Sie eingeben, und Ihre IP-Adresse stehen nie darin.</li>
<li>
<strong>IP-Adresse</strong>: Die Adresse des Aufrufers steht im Zugriffsprotokoll des Webservers, wie bei der Website. Sie dient auch dazu, die Anzahl der Anfragen je Aufrufer zu begrenzen: Dafür bleibt sie nur im Arbeitsspeicher, bis höchstens 26 Stunden nach der letzten Anfrage. Ist Ihr Assistent ein Onlinedienst, handelt es sich um die Adresse seiner Server, nicht um Ihre.
<ul><li><strong>Rechtsgrundlage</strong>: Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist es, den Dienst abzusichern und Missbrauch zu begrenzen.</li></ul>
</li>
<li><strong>Nutzungsmessung</strong>: Zusammengefasste Statistiken (aufgerufenes Tool, Art des Assistenten, Ergebnis) werden an Plausible gesendet, ohne IP-Adresse, ohne Browserkennung und ohne den eingegebenen Text.</li>
<li><strong>Links zu den Händlern</strong>: Ein Händlerlink, den Sie aus Ihrem Assistenten öffnen, führt über die Website; er wird wie ein Klick auf der Website behandelt (Abschnitte 3.1 und 3.5).</li>
<li><strong>Übertragung</strong>: Die Anfragen an mcp.nudger.fr laufen über Cloudflare, das den Datenverkehr schützt und weiterleitet.</li>
<li><strong>Ihr KI-Assistent</strong>: Sein Anbieter (Anthropic, OpenAI, Mistral AI usw.) verarbeitet Ihre Unterhaltung nach seiner eigenen Datenschutzerklärung.</li>
</ul>
<h3>3.7 Anmeldung mit Google</h3>
<p>Die Website ist ohne Konto nutzbar. Die Anmeldung mit Google ist dem Team von Nudger vorbehalten. Wenn Sie sie dennoch verwenden, übermittelt uns Google Ihre E-Mail-Adresse. Wir prüfen damit nur, ob diese Adresse freigeschaltet ist, und legen kein Nutzerkonto an.</p>
<p>Dafür setzt die Website das Cookie <code>google_sso_pending</code> (5 Minuten) und nach einer erfolgreichen Anmeldung die Cookies <code>access_token</code> und <code>refresh_token</code> (bis zum Ende der Browsersitzung).</p>
<p><strong>Rechtsgrundlage:</strong> Art. 6 Abs. 1 lit. f DSGVO. Unser berechtigtes Interesse ist der Schutz der internen Bereiche der Website.</p>
<h2>4. Speicherdauer</h2>
<ul>
<li><strong>Protokolle mit IP-Adresse</strong>: höchstens 1 Jahr.</li>
<li><strong>Nachrichten über das Kontaktformular oder per E-Mail</strong>: höchstens 12 Monate nach der letzten Nachricht, außer ein Gesetz oder ein laufender Rechtsstreit verlangt eine längere Aufbewahrung.</li>
<li><strong>Angaben zu Klicks auf Händlerlinks</strong> (ohne IP-Adresse): so lange, wie wir sie zum Zählen der Klicks und zur Prüfung der Provisionen brauchen.</li>
<li><strong>Öffentliche Rückmeldungen</strong>: bis zu ihrer Löschung auf GitHub.</li>
</ul>
<h2>5. Empfänger</h2>
<p>Wir verkaufen Ihre Daten nicht. Folgende Dienstleister erhalten Daten, soweit sie diese für ihre Aufgabe brauchen:</p>
<ul>
<li><strong>Hetzner Online GmbH</strong> (Deutschland): Hosting.</li>
<li><strong>Cloudflare, Inc.</strong> (USA): Schutz und Weiterleitung des Datenverkehrs.</li>
<li><strong>Intuition Machines, Inc.</strong> (USA): hCaptcha, Schutz der Formulare.</li>
<li><strong>ImprovMX Incorporation</strong> (USA): Weiterleitung Ihrer Nachrichten.</li>
<li><strong>Google</strong> (Gmail): Versand, Empfang und Speicherung Ihrer Nachrichten sowie die Anmeldung mit Google.</li>
<li><strong>Anthropic</strong> (Claude): Unterstützung bei der Bearbeitung Ihrer Nachrichten und Rückmeldungen.</li>
<li><strong>GitHub, Inc.</strong> (USA): Veröffentlichung der Beiträge von der Seite Feedback.</li>
</ul>
<p>Wenn Sie einen Händlerlink öffnen, erhalten auch das Affiliate-Netzwerk und der Händler Daten (Abschnitt 3.5).</p>
<p>Behörden erhalten Daten nur, wenn wir gesetzlich dazu verpflichtet sind.</p>
<h2>6. Ihre Rechte</h2>
<p>Nach der DSGVO haben Sie folgende Rechte:</p>
<ul>
<li><strong>Recht auf Auskunft</strong>: erfahren, ob und wie wir Ihre personenbezogenen Daten verarbeiten, und eine Kopie dieser Daten erhalten.</li>
<li><strong>Recht auf Berichtigung</strong>: unrichtige Daten berichtigen und unvollständige Daten vervollständigen lassen.</li>
<li><strong>Recht auf Löschung</strong>: die Löschung Ihrer Daten verlangen (außer bei gesetzlichen Ausnahmen, zum Beispiel einer Aufbewahrungspflicht oder einem laufenden Rechtsstreit).</li>
<li><strong>Recht auf Einschränkung der Verarbeitung</strong>: in bestimmten Fällen die Verarbeitung Ihrer Daten einschränken lassen.</li>
<li><strong>Recht auf Datenübertragbarkeit</strong>: die Daten, die Sie uns bereitgestellt haben, in einem strukturierten, gängigen und maschinenlesbaren Format erhalten, wenn deren automatisierte Verarbeitung auf Ihrer Einwilligung oder einem Vertrag beruht.</li>
<li><strong>Widerruf der Einwilligung</strong>: Beruht eine Verarbeitung auf Ihrer Einwilligung, können Sie diese jederzeit mit Wirkung für die Zukunft widerrufen.</li>
</ul>
<h3>Ihr Widerspruchsrecht</h3>
<p><strong>Sie können jederzeit aus Gründen, die sich aus Ihrer besonderen Situation ergeben, der Verarbeitung Ihrer Daten widersprechen, die auf einem berechtigten Interesse beruht (Art. 21 DSGVO).</strong></p>
<h3>So üben Sie Ihre Rechte aus</h3>
<p>Schreiben Sie an <a href="mailto:goulven@nudger.fr">goulven@nudger.fr</a>, an die oben genannte Postadresse oder über das <a href="https://nudger.at/kontakt">Kontaktformular</a>. Wir antworten innerhalb eines Monats; bei komplexen Anfragen kann sich diese Frist um zwei Monate verlängern. Nur wenn wir begründete Zweifel an Ihrer Identität haben, bitten wir Sie um zusätzliche Angaben.</p>
<p>Wir treffen keine automatisierten Entscheidungen, die Ihnen gegenüber rechtliche Wirkung haben oder Sie in ähnlicher Weise erheblich beeinträchtigen.</p>
<h2>7. Datensicherheit</h2>
<p>Wir treffen technische und organisatorische Maßnahmen, um Ihre Daten vor Verlust, unbefugter Offenlegung und unbefugtem Zugriff zu schützen (Verschlüsselung, Firewall usw.). Kein System bietet jedoch lückenlosen Schutz, und wir können keine absolute Sicherheit garantieren.</p>
<h2>8. Übermittlung in Länder außerhalb der Europäischen Union</h2>
<p>Unsere Server stehen in Deutschland. Einige der in Abschnitt 5 genannten Dienstleister haben ihren Sitz in den USA oder können Daten dort verarbeiten. Cloudflare, Intuition Machines (hCaptcha), GitHub und Google geben an, nach dem Datenschutzrahmen EU-USA (Data Privacy Framework) zertifiziert zu sein. Für zertifizierte Unternehmen hat die Europäische Kommission ein angemessenes Schutzniveau festgestellt (Durchführungsbeschluss (EU) 2023/1795). Anthropic stützt sich auf Angemessenheitsbeschlüsse und Standardvertragsklauseln der Europäischen Kommission, ImprovMX auf Standardvertragsklauseln. Weitere Informationen und eine Kopie der Garantien erhalten Sie unter <a href="mailto:goulven@nudger.fr">goulven@nudger.fr</a>.</p>
<h2>9. Änderung dieser Datenschutzerklärung</h2>
<p>Wir passen diese Datenschutzerklärung an, wenn sich die Website oder die Rechtslage ändert. Die geltende Fassung und ihr Datum stehen auf dieser Seite.</p>
<h2>10. Kontakt und Beschwerden</h2>
<p>Bei Fragen zu Ihren Daten schreiben Sie uns: Goulven FURET (Nudger), 8 Venelle de Keralloche, 29200 Brest, Frankreich, <a href="mailto:goulven@nudger.fr">goulven@nudger.fr</a>.</p>
<p>Sie haben das Recht, sich bei einer Datenschutzbehörde zu beschweren. In Österreich ist das die Österreichische Datenschutzbehörde, Barichgasse 40-42, 1030 Wien, <a href="mailto:dsb@dsb.gv.at">dsb@dsb.gv.at</a>, <a href="https://www.dsb.gv.at/eingabe-an-die-dsb/beschwerde">Beschwerdeformular</a>. Da der Verantwortliche seinen Sitz in Frankreich hat, können Sie sich auch an die französische Behörde CNIL wenden (<a href="https://www.cnil.fr/fr/plaintes">https://www.cnil.fr/fr/plaintes</a>).</p>
<hr>
<p><em>Letzte Aktualisierung: 30. Dezember 2026</em></p>`,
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
