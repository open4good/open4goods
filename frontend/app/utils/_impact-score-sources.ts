import type { ImpactScoreAuditSourceDto } from '~~/shared/api-client'

/**
 * Titles of the sources of the stored AI audits, by language of the page (GOU-5336). The audits (`impactscores/*.yml`)
 * are a trace: they keep one title, often in English, for every edition.
 */

type SourceLanguage = 'fr' | 'de' | 'en'

interface EuDocument {
  /** Identifier in EUR-Lex (`uri` parameter), the same in every language. */
  uri: string
  /** URLs under which the audits quote the document. */
  urls: string[]
  titles: Record<SourceLanguage, string>
}

/**
 * Official titles, copied from the database behind EUR-Lex (Publications Office, publications.europa.eu/webapi/rdf/sparql)
 * without the mention "Text with EEA relevance". Never translate one by hand.
 */
const EU_DOCUMENTS: EuDocument[] = [
  {
    uri: 'CELEX:32008R1275',
    urls: ['https://eur-lex.europa.eu/eli/reg/2008/1275/oj/eng'],
    titles: {
      fr: "Règlement (CE) n° 1275/2008 de la Commission du 17 décembre 2008 portant application de la directive 2005/32/CE du Parlement européen et du Conseil en ce qui concerne les exigences d'écoconception relatives à la consommation d'électricité en mode veille et en mode arrêt des équipements ménagers et de bureau électriques et électroniques",
      de: 'Verordnung (EG) Nr. 1275/2008 der Kommission vom 17. Dezember 2008 zur Durchführung der Richtlinie 2005/32/EG des Europäischen Parlaments und des Rates im Hinblick auf die Festlegung von Ökodesign-Anforderungen an den Stromverbrauch elektrischer und elektronischer Haushalts- und Bürogeräte im Bereitschafts- und im Aus-Zustand',
      en: 'Commission Regulation (EC) No 1275/2008 of 17 December 2008 implementing Directive 2005/32/EC of the European Parliament and of the Council with regard to ecodesign requirements for standby and off mode electric power consumption of electrical and electronic household and office equipment',
    },
  },
  {
    uri: 'CELEX:32009L0125',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/ALL/?uri=CELEX%3A32009L0125',
    ],
    titles: {
      fr: "Directive 2009/125/CE du Parlement européen et du Conseil du 21 octobre 2009 établissant un cadre pour la fixation d'exigences en matière d'écoconception applicables aux produits liés à l'énergie (refonte)",
      de: 'Richtlinie 2009/125/EG des Europäischen Parlaments und des Rates vom 21. Oktober 2009 zur Schaffung eines Rahmens für die Festlegung von Anforderungen an die umweltgerechte Gestaltung energieverbrauchsrelevanter Produkte (Neufassung)',
      en: 'Directive 2009/125/EC of the European Parliament and of the Council of 21 October 2009 establishing a framework for the setting of ecodesign requirements for energy-related products (recast)',
    },
  },
  {
    uri: 'CELEX:32013H0179',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/TXT/PDF/?uri=CELEX:32013H0179',
      'https://eur-lex.europa.eu/legal-content/EN/TXT/HTML/?uri=CELEX%3A32013H0179',
    ],
    titles: {
      fr: "2013/179/UE: Recommandation de la Commission du 9 avril 2013 relative à l'utilisation de méthodes communes pour mesurer et indiquer la performance environnementale des produits et des organisations sur l'ensemble du cycle de vie",
      de: '2013/179/EU: Empfehlung der Kommission vom 9. April 2013 für die Anwendung gemeinsamer Methoden zur Messung und Offenlegung der Umweltleistung von Produkten und Organisationen',
      en: '2013/179/EU: Commission Recommendation of 9 April 2013 on the use of common methods to measure and communicate the life cycle environmental performance of products and organisations',
    },
  },
  {
    uri: 'CELEX:32014R0065',
    urls: ['https://eur-lex.europa.eu/eli/reg_del/2014/65/oj/eng'],
    titles: {
      fr: "Règlement délégué (UE) n° 65/2014 de la Commission du 1er octobre 2013 complétant la directive 2010/30/UE du Parlement européen et du Conseil en ce qui concerne l'étiquetage énergétique des fours et des hottes domestiques",
      de: 'Delegierte Verordnung (EU) Nr. 65/2014 der Kommission vom 1. Oktober 2013 zur Ergänzung der Richtlinie 2010/30/EU des Europäischen Parlaments und des Rates im Hinblick auf die Energieverbrauchskennzeichnung von Haushaltsbacköfen und -dunstabzugshauben',
      en: 'Commission Delegated Regulation (EU) No 65/2014 of 1 October 2013 supplementing Directive 2010/30/EU of the European Parliament and of the Council with regard to the energy labelling of domestic ovens and range hoods',
    },
  },
  {
    uri: 'CELEX:32014R0066',
    urls: [
      'https://eur-lex.europa.eu/LexUriServ/LexUriServ.do?uri=OJ%3AL%3A2014%3A029%3A0033%3A0047%3Aen%3APDF',
    ],
    titles: {
      fr: "Règlement (UE) n° 66/2014 de la Commission du 14 janvier 2014 portant application de la directive 2009/125/CE du Parlement européen et du Conseil en ce qui concerne les exigences d'écoconception applicables aux fours, plaques de cuisson et hottes domestiques",
      de: 'Verordnung (EU) Nr. 66/2014 der Kommission vom 14. Januar 2014 zur Durchführung der Richtlinie 2009/125/EG des Europäischen Parlaments und des Rates im Hinblick auf die Festlegung von Anforderungen an die umweltgerechte Gestaltung von Haushaltsbacköfen, -kochmulden und -dunstabzugshauben',
      en: 'Commission Regulation (EU) No 66/2014 of 14 January 2014 implementing Directive 2009/125/EC of the European Parliament and of the Council with regard to ecodesign requirements for domestic ovens, hobs and range hoods',
    },
  },
  {
    uri: 'CELEX:32019L0771',
    urls: ['https://eur-lex.europa.eu/eli/dir/2019/771/oj/eng'],
    titles: {
      fr: 'Directive (UE) 2019/771 du Parlement européen et du Conseil du 20 mai 2019 relative à certains aspects concernant les contrats de vente de biens, modifiant le règlement (UE) 2017/2394 et la directive 2009/22/CE et abrogeant la directive 1999/44/CE',
      de: 'Richtlinie (EU) 2019/771 des Europäischen Parlaments und des Rates vom 20. Mai 2019 über bestimmte vertragsrechtliche Aspekte des Warenkaufs, zur Änderung der Verordnung (EU) 2017/2394 und der Richtlinie 2009/22/EG sowie zur Aufhebung der Richtlinie 1999/44/EG',
      en: 'Directive (EU) 2019/771 of the European Parliament and of the Council of 20 May 2019 on certain aspects concerning contracts for the sale of goods, amending Regulation (EU) 2017/2394 and Directive 2009/22/EC, and repealing Directive 1999/44/EC',
    },
  },
  {
    uri: 'CELEX:32019R2013',
    urls: ['https://eur-lex.europa.eu/eli/reg_del/2019/2013/oj/eng'],
    titles: {
      fr: "Règlement délégué (UE) 2019/2013 de la Commission du 11 mars 2019 complétant le règlement (UE) 2017/1369 du Parlement européen et du Conseil en ce qui concerne l'indication, par voie d'étiquetage, de la consommation d'énergie des dispositifs d'affichage électroniques et abrogeant le règlement délégué (UE) n° 1062/2010 de la Commission",
      de: 'Delegierte Verordnung (EU) 2019/2013 der Kommission vom 11. März 2019 zur Ergänzung der Verordnung (EU) 2017/1369 des Europäischen Parlaments und des Rates in Bezug auf die Energieverbrauchskennzeichnung elektronischer Displays und zur Aufhebung der Delegierten Verordnung (EU) Nr. 1062/2010 der Kommission',
      en: 'Commission Delegated Regulation (EU) 2019/2013 of 11 March 2019 supplementing Regulation (EU) 2017/1369 of the European Parliament and of the Council with regard to energy labelling of electronic displays and repealing Commission Delegated Regulation (EU) No 1062/2010',
    },
  },
  {
    uri: 'CELEX:32019R2014',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/TXT/HTML/?uri=CELEX%3A32019R2014',
    ],
    titles: {
      fr: "Règlement délégué (UE) 2019/2014 de la Commission du 11 mars 2019 complétant le règlement (UE) 2017/1369 du Parlement européen et du Conseil relatif à l'étiquetage énergétique des lave-linge ménagers et des lave-linge séchants ménagers et abrogeant le règlement délégué (UE) n° 1061/2010 de la Commission et la directive 96/60/CE de la Commission",
      de: 'Delegierte Verordnung (EU) 2019/2014 der Kommission vom 11. März 2019 zur Ergänzung der Verordnung (EU) 2017/1369 des Europäischen Parlaments und des Rates in Bezug auf die Energieverbrauchskennzeichnung von Haushaltswaschmaschinen und Haushaltswaschtrocknern sowie zur Aufhebung der Delegierten Verordnung (EU) Nr. 1061/2010 der Kommission und der Richtlinie 96/60/EG der Kommission',
      en: 'Commission Delegated Regulation (EU) 2019/2014 of 11 March 2019 supplementing Regulation (EU) 2017/1369 of the European Parliament and of the Council with regard to energy labelling of household washing machines and household washer-dryers and repealing Commission Delegated Regulation (EU) No 1061/2010 and Commission Directive 96/60/EC',
    },
  },
  {
    uri: 'CELEX:32019R2016',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/TXT/?uri=celex:32019R2016',
    ],
    titles: {
      fr: "Règlement délégué (UE) 2019/2016 de la Commission du 11 mars 2019 complétant le règlement (UE) 2017/1369 du Parlement européen et du Conseil en ce qui concerne l'étiquetage énergétique des appareils de réfrigération et abrogeant le règlement délégué (UE) n° 1060/2010 de la Commission",
      de: 'Delegierte Verordnung (EU) 2019/2016 der Kommission vom 11. März 2019 zur Ergänzung der Verordnung (EU) 2017/1369 des Europäischen Parlaments und des Rates im Hinblick auf die Energieverbrauchskennzeichnung von Kühlgeräten und zur Aufhebung der Delegierten Verordnung (EU) Nr. 1060/2010 der Kommission',
      en: 'Commission Delegated Regulation (EU) 2019/2016 of 11 March 2019 supplementing Regulation (EU) 2017/1369 of the European Parliament and of the Council with regard to energy labelling of refrigerating appliances and repealing Commission Delegated Regulation (EU) No 1060/2010',
    },
  },
  {
    uri: 'CELEX:32019R2017',
    urls: ['https://eur-lex.europa.eu/eli/reg/2019/2017/oj'],
    titles: {
      fr: "Règlement délégué (UE) 2019/2017 de la Commission du 11 mars 2019 complétant le règlement (UE) 2017/1369 du Parlement européen et du Conseil en ce qui concerne l'étiquetage énergétique des lave-vaisselle ménagers et abrogeant le règlement délégué (UE) n° 1059/2010 de la Commission",
      de: 'Delegierte Verordnung (EU) 2019/2017 der Kommission vom 11. März 2019 zur Ergänzung der Verordnung (EU) 2017/1369 des Europäischen Parlaments und des Rates in Bezug auf die Energieverbrauchskennzeichnung von Haushaltsgeschirrspülern und zur Aufhebung der Delegierten Verordnung (EU) Nr. 1059/2010 der Kommission',
      en: 'Commission Delegated Regulation (EU) 2019/2017 of 11 March 2019 supplementing Regulation (EU) 2017/1369 of the European Parliament and of the Council with regard to energy labelling of household dishwashers and repealing Commission Delegated Regulation (EU) No 1059/2010',
    },
  },
  {
    uri: 'CELEX:32019R2019',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/TXT/?uri=celex:32019R2019',
    ],
    titles: {
      fr: "Règlement (UE) 2019/2019 de la Commission du 1er octobre 2019 établissant des exigences d'écoconception pour les appareils de réfrigération en vertu de la directive 2009/125/CE du Parlement européen et du Conseil et abrogeant le règlement (CE) n° 643/2009 de la Commission",
      de: 'Verordnung (EU) 2019/2019 der Kommission vom 1. Oktober 2019 zur Festlegung von Ökodesign-Anforderungen an Kühlgeräte gemäß der Richtlinie 2009/125/EG des Europäischen Parlaments und des Rates und zur Aufhebung der Verordnung (EG) Nr. 643/2009 der Kommission',
      en: 'Commission Regulation (EU) 2019/2019 of 1 October 2019 laying down ecodesign requirements for refrigerating appliances pursuant to Directive 2009/125/EC of the European Parliament and of the Council and repealing Commission Regulation (EC) No 643/2009',
    },
  },
  {
    uri: 'CELEX:32019R2021',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/TXT/PDF/?from=DE&uri=CELEX%3A32019R2021',
    ],
    titles: {
      fr: "Règlement (UE) 2019/2021 de la Commission du 1er octobre 2019 fixant des exigences d'écoconception pour les dispositifs d'affichage électroniques conformément à la directive 2009/125/CE du Parlement européen et du Conseil, modifiant le règlement (CE) n° 1275/2008 de la Commission et abrogeant le règlement (CE) n° 642/2009 de la Commission",
      de: 'Verordnung (EU) 2019/2021 der Kommission vom 1. Oktober 2019 zur Festlegung von Ökodesign-Anforderungen an elektronische Displays gemäß der Richtlinie 2009/125/EG des Europäischen Parlaments und des Rates, zur Änderung der Verordnung (EG) Nr. 1275/2008 der Kommission und zur Aufhebung der Verordnung (EG) Nr. 642/2009 der Kommission',
      en: 'Commission Regulation (EU) 2019/2021 of 1 October 2019 laying down ecodesign requirements for electronic displays pursuant to Directive 2009/125/EC of the European Parliament and of the Council, amending Commission Regulation (EC) No 1275/2008 and repealing Commission Regulation (EC) No 642/2009',
    },
  },
  {
    uri: 'CELEX:32019R2022',
    urls: ['https://eur-lex.europa.eu/eli/reg/2019/2022/oj/eng'],
    titles: {
      fr: "Règlement (UE) 2019/2022 de la Commission du 1er octobre 2019 définissant des exigences d'écoconception applicables aux lave-vaisselle ménagers conformément à la directive 2009/125/CE du Parlement européen et du Conseil, modifiant le règlement (CE) n° 1275/2008 de la Commission et abrogeant le règlement (UE) n° 1016/2010 de la Commission",
      de: 'Verordnung (EU) 2019/2022 der Kommission vom 1. Oktober 2019 zur Festlegung von Ökodesign-Anforderungen an Haushaltsgeschirrspüler gemäß der Richtlinie 2009/125/EG des Europäischen Parlaments und des Rates, zur Änderung der Verordnung (EG) Nr. 1275/2008 der Kommission und zur Aufhebung der Verordnung (EU) Nr. 1016/2010 der Kommission',
      en: 'Commission Regulation (EU) 2019/2022 of 1 October 2019 laying down ecodesign requirements for household dishwashers pursuant to Directive 2009/125/EC of the European Parliament and of the Council amending Commission Regulation (EC) No 1275/2008 and repealing Commission Regulation (EU) No 1016/2010',
    },
  },
  {
    uri: 'CELEX:32019R2023',
    urls: [
      'https://eur-lex.europa.eu/legal-content/EN/TXT/PDF/?uri=CELEX%3A32019R2023',
    ],
    titles: {
      fr: "Règlement (UE) 2019/2023 de la Commission du 1er octobre 2019 établissant des exigences en matière d'écoconception applicables aux lave-linge ménagers et aux lave-linge séchants ménagers conformément à la directive 2009/125/CE du Parlement européen et du Conseil, modifiant le règlement (CE) n° 1275/2008 de la Commission et abrogeant le règlement (UE) n° 1015/2010 de la Commission",
      de: 'Verordnung (EU) 2019/2023 der Kommission vom 1. Oktober 2019 zur Festlegung von Ökodesign-Anforderungen an Haushaltswaschmaschinen und Haushaltswaschtrockner gemäß der Richtlinie 2009/125/EG des Europäischen Parlaments und des Rates, zur Änderung der Verordnung (EG) Nr. 1275/2008 der Kommission und zur Aufhebung der Verordnung (EU) Nr. 1015/2010 der Kommission',
      en: 'Commission Regulation (EU) 2019/2023 of 1 October 2019 laying down ecodesign requirements for household washing machines and household washer-dryers pursuant to Directive 2009/125/EC of the European Parliament and of the Council, amending Commission Regulation (EC) No 1275/2008 and repealing Commission Regulation (EU) No 1015/2010',
    },
  },
  {
    uri: 'CELEX:32021H2279',
    urls: ['https://eur-lex.europa.eu/eli/reco/2021/2279/oj/eng'],
    titles: {
      fr: "Recommandation (UE) 2021/2279 de la Commission du 15 décembre 2021 relative à l'utilisation de méthodes d'empreinte environnementale pour mesurer et indiquer la performance environnementale des produits et des organisations sur l'ensemble du cycle de vie",
      de: 'Empfehlung (EU) 2021/2279 der Kommission vom 15. Dezember 2021 zur Anwendung der Methoden für die Berechnung des Umweltfußabdrucks zur Messung und Offenlegung der Umweltleistung von Produkten und Organisationen entlang ihres Lebenswegs',
      en: 'Commission Recommendation (EU) 2021/2279 of 15 December 2021 on the use of the Environmental Footprint methods to measure and communicate the life cycle environmental performance of products and organisations',
    },
  },
  {
    uri: 'LEGISSUM:4421919',
    urls: [
      'https://eur-lex.europa.eu/EN/legal-content/summary/ecodesign-and-energy-labelling-electronic-displays.html',
    ],
    titles: {
      fr: "Écoconception et étiquetage énergétique — Dispositifs d'affichage électroniques",
      de: 'Ökodesign und Energieverbrauchskennzeichnung — elektronische Displays',
      en: 'Ecodesign and energy labelling — electronic displays',
    },
  },
]

/** Documents published in English only. */
const ENGLISH_ONLY_URLS = new Set([
  'https://eplca.jrc.ec.europa.eu/permalink/PEFCR_guidance_v6.3-2.pdf',
  'https://eplca.jrc.ec.europa.eu/permalink/Guide_EF_DATA.pdf',
  'https://eplca.jrc.ec.europa.eu/EnvironmentalFootprint.html',
  'https://pmc.ncbi.nlm.nih.gov/articles/PMC6886560/',
  'https://pmc.ncbi.nlm.nih.gov/articles/PMC6472650/',
  'https://www.eea.europa.eu/en/analysis/publications/product-lifespans-monitoring-trends',
  'https://ecodesign-fridges.eu/sites/ecodesign-fridges.eu/files/Household%20Refrigeration%20Review%20FINAL%20REPORT%2020160304.pdf',
  'https://op.europa.eu/en/publication-detail/-/publication/533fa096-d971-11e7-a506-01aa75ed71a1/language-en',
])

const EU_DOCUMENT_BY_URL = new Map(
  EU_DOCUMENTS.flatMap(document =>
    document.urls.map(url => [url, document] as const)
  )
)

const toSourceLanguage = (locale: string): SourceLanguage => {
  const language = locale.split('-')[0]
  return language === 'fr' || language === 'de' ? language : 'en'
}

/** Stored audits may hold the URL as a Markdown link ("[u](u)"): keep the target. */
const toSourceUrl = (source: ImpactScoreAuditSourceDto): string | undefined => {
  const raw = source.url?.trim() ?? ''
  const markdown = /^\[[^\]]*\]\(([^)\s]+)\)$/u.exec(raw)
  const href = markdown?.[1] ?? raw
  return /^https?:\/\//iu.test(href) ? href : undefined
}

export interface ImpactScoreSourceLink {
  label: string
  href?: string
}

/**
 * Label and link of a source in the language of the page. The official title of an EU act already names its author and
 * its date; any other source keeps its stored title, author and year.
 *
 * @param inEnglish adds the mention "(in English)" to a title, in the language of the page
 */
export const resolveImpactScoreSource = (
  source: ImpactScoreAuditSourceDto,
  locale: string,
  inEnglish: (title: string) => string
): ImpactScoreSourceLink => {
  const language = toSourceLanguage(locale)
  const href = toSourceUrl(source)
  const document = href ? EU_DOCUMENT_BY_URL.get(href) : undefined
  if (document) {
    return {
      label: document.titles[language],
      href: `https://eur-lex.europa.eu/legal-content/${language.toUpperCase()}/TXT/?uri=${document.uri}`,
    }
  }
  const title =
    source.title && href && language !== 'en' && ENGLISH_ONLY_URLS.has(href)
      ? inEnglish(source.title)
      : source.title
  return {
    label: [title, source.authorsOrOrg, source.year]
      .filter(part => part != null && part !== '')
      .join(' · '),
    href,
  }
}
