package org.open4goods.ui.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.Localisable;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductIndexRule;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.SiteNaming;
import org.open4goods.model.vertical.BuyingGuide;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.WikiPageConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.ui.config.yml.UiConfig;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class SitemapGenerationServiceTest {

	private static final String BASE_URL = "https://nudger.fr/";
	private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");

	@TempDir
	Path rootFolder;

	private ProductRepository repository;
	private VerticalsConfigService verticalsConfigService;
	private SimpleMeterRegistry meterRegistry;
	private SitemapGenerationService service;
	private VerticalConfig tv;
	private UiConfig uiConfig;
	private Localisable<String, String> baseUrls;

	@BeforeEach
	void setUp() {
		uiConfig = mock(UiConfig.class);
		when(uiConfig.siteMapFolder()).thenReturn(rootFolder.resolve("sitemap").toFile());
		when(uiConfig.logsFolder()).thenReturn(rootFolder.resolve("logs") + File.separator);
		SiteNaming naming = new SiteNaming();
		baseUrls = new Localisable<>();
		baseUrls.put("fr", BASE_URL);
		naming.setBaseUrls(baseUrls);
		when(uiConfig.getNamings()).thenReturn(naming);

		tv = vertical("tv", "televiseurs");
		verticalsConfigService = mock(VerticalsConfigService.class);
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(tv));
		when(verticalsConfigService.getDefaultGuides()).thenReturn(List.of());

		repository = mock(ProductRepository.class);
		meterRegistry = new SimpleMeterRegistry();
		service = new SitemapGenerationService(repository, uiConfig, verticalsConfigService, meterRegistry,
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	void productSitemapListsExactlyTheCanonicalFullSlugs() throws Exception {
		Product renamed = product(1L, "tv", "1-smart-tv-qe32ls03cbu-32-pouces");
		Product other = product(2L, "tv", "/2-oled-55/");
		Product movedToDishwashers = product(3L, "dishwasher", "3-lave-vaisselle");
		Product withoutSlug = new Product(4L);
		withoutSlug.setVertical("tv");
		Product duplicate = product(1L, "tv", "1-smart-tv-qe32ls03cbu-32-pouces");
		Product bareGtinSlug = product(5L, "tv", "3701657201556");
		Product blankSlug = product(6L, "tv", "  ");
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any())).thenReturn(
				Stream.of(renamed, other, movedToDishwashers, withoutSlug, duplicate, bareGtinSlug, blankSlug));

		assertThat(service.generate()).isTrue();

		Document xml = parse(rootFolder.resolve("sitemap/fr/product-pages.xml"));
		assertThat(texts(xml, "loc")).containsExactly(
				"https://nudger.fr" + ProductCanonicalUrl.fullSlug(renamed, tv, Edition.FR_FR),
				"https://nudger.fr" + ProductCanonicalUrl.fullSlug(other, tv, Edition.FR_FR));
		assertThat(texts(xml, "loc")).containsExactly(
				"https://nudger.fr/televiseurs/1-smart-tv-qe32ls03cbu-32-pouces",
				"https://nudger.fr/televiseurs/2-oled-55");
		// No product URL of the sitemap lacks its name part (GOU-4310): "/vertical/<gtin>" answers 404.
		assertThat(texts(xml, "loc")).noneMatch(loc -> loc.matches("https://nudger\\.fr/[a-z-]+/\\d{6,}"));
		assertThat(texts(xml, "lastmod")).hasSize(2).allMatch(value -> value.startsWith("2026-10-2"));
		assertThat(texts(xml, "changefreq")).isEmpty();
		assertThat(texts(xml, "priority")).isEmpty();

		assertThat(meterRegistry.get("sitemap.generation").tag("result", "success").counter().count()).isEqualTo(1);
		assertThat(meterRegistry.get("sitemap.generation.last.success").gauge().value()).isPositive();
		assertThat(meterRegistry.get("sitemap.product.urls").tag("language", "fr").gauge().value()).isEqualTo(2);
		assertThat(Files.exists(rootFolder.resolve("sitemap/fr/category-pages.xml"))).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/category-pages.xml")), "loc"))
				.contains("https://nudger.fr/televiseurs/ecoscore");
		// Category pages carry the latest product change of their vertical as lastmod.
		Document categoryXml = parse(rootFolder.resolve("sitemap/fr/category-pages.xml"));
		assertThat(texts(categoryXml, "lastmod")).isNotEmpty().allMatch(value -> value.startsWith("2026-10-2"));
		assertThat(texts(categoryXml, "changefreq")).isEmpty();
		assertThat(Files.exists(rootFolder.resolve("sitemap/fr/sitemap.xml"))).isTrue();
		assertThat(Files.exists(rootFolder.resolve("sitemap/fr/guides.xml"))).isFalse();
		assertThat(leftoverTemporaryFiles()).isEmpty();
	}

	@Test
	void productSitemapListsOnlyIndexableProducts() throws Exception {
		VerticalConfig v2Tv = vertical("tv", "televiseurs");
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setMethodologyVersionOverride(2);
		v2Tv.setImpactScoreConfig(impactScoreConfig);
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(v2Tv));

		Product withFreshOffer = unscored(1L, "1-fresh-offer");
		withFreshOffer.getPrice().getOffers().add(offer(NOW.minus(Duration.ofHours(5))));
		Product withV2Score = product(2L, "tv", "2-v2-score");
		withV2Score.setImpactScoreMeta(meta(2));
		withV2Score.getImpactScoreMeta().setMethodologyRevision(impactScoreConfig.getMethodologyRevision());
		withV2Score.setOffersCount(0);
		Product withV1ScoreOnly = product(3L, "tv", "3-v1-score");
		withV1ScoreOnly.setImpactScoreMeta(meta(1));
		// GOU-4734: without offers, a score of an older revision of the matrix is not shown
		Product withOldRevisionScore = product(6L, "tv", "6-old-revision-score");
		withOldRevisionScore.setImpactScoreMeta(meta(2));
		withOldRevisionScore.getImpactScoreMeta().setMethodologyRevision("00000000");
		withOldRevisionScore.setOffersCount(0);
		Product withStaleOfferOnly = unscored(4L, "4-stale-offer");
		withStaleOfferOnly.getPrice().getOffers().add(offer(NOW.minus(Duration.ofDays(3))));
		Product withNothing = unscored(5L, "5-nothing");
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(2), any(), any()))
				.thenReturn(Stream.of(withFreshOffer, withV2Score, withV1ScoreOnly, withOldRevisionScore,
						withStaleOfferOnly, withNothing));

		assertThat(service.generate()).isTrue();

		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc")).containsExactly(
				"https://nudger.fr/televiseurs/1-fresh-offer",
				"https://nudger.fr/televiseurs/2-v2-score");
		assertThat(meterRegistry.get("sitemap.product.urls").tag("language", "fr").gauge().value()).isEqualTo(2);
	}

	@Test
	void productSitemapLeavesOutDuplicatePagesOfEnabledVerticalsOnly() throws Exception {
		VerticalConfig enabledTv = vertical("tv", "televiseurs");
		enabledTv.getMasterCanonical().setEnabled(true);
		VerticalConfig disabledOven = vertical("oven", "fours");
		VerticalConfig smartphones = vertical("smartphones", "smartphones");
		smartphones.getMasterCanonical().setEnabled(true);
		when(verticalsConfigService.getConfigsWithoutDefault(true))
				.thenReturn(List.of(enabledTv, disabledOven, smartphones));

		Product tvMaster = grouped(product(1L, "tv", "1-tv-master"), 1L, 1L, 2L);
		Product tvDuplicate = grouped(product(2L, "tv", "2-tv-duplicate"), 1L, 1L, 2L);
		Product ovenMaster = grouped(product(3L, "oven", "3-oven-master"), 3L, 3L, 4L);
		Product ovenDuplicate = grouped(product(4L, "oven", "4-oven-duplicate"), 3L, 3L, 4L);
		Product phoneMaster = grouped(product(5L, "smartphones", "5-phone-master"), 5L, 5L, 6L);
		Product phoneVariant = grouped(product(6L, "smartphones", "6-phone-variant"), 5L, 5L, 6L);
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any())).thenReturn(Stream.of(tvMaster, tvDuplicate));
		when(repository.exportVerticalForSitemap(eq("oven"), any(), eq(1), any(), any())).thenReturn(Stream.of(ovenMaster, ovenDuplicate));
		when(repository.exportVerticalForSitemap(eq("smartphones"), any(), eq(1), any(), any())).thenReturn(Stream.of(phoneMaster, phoneVariant));

		assertThat(service.generate()).isTrue();

		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc")).containsExactlyInAnyOrder(
				"https://nudger.fr/televiseurs/1-tv-master",
				"https://nudger.fr/fours/3-oven-master",
				"https://nudger.fr/fours/4-oven-duplicate",
				"https://nudger.fr/smartphones/5-phone-master",
				"https://nudger.fr/smartphones/6-phone-variant");
	}

	@Test
	void failedProductExportKeepsThePreviousFileAndIsCounted() throws Exception {
		Path productPages = rootFolder.resolve("sitemap/fr/product-pages.xml");
		Files.createDirectories(productPages.getParent());
		Files.writeString(productPages, "previous complete sitemap");
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any()))
				.thenThrow(new NullPointerException("elasticsearchOperations is null"));

		assertThat(service.generate()).isFalse();

		assertThat(Files.readString(productPages)).isEqualTo("previous complete sitemap");
		assertThat(meterRegistry.get("sitemap.generation").tag("result", "failure").counter().count()).isEqualTo(1);
		assertThat(meterRegistry.get("sitemap.generation.last.success").gauge().value()).isZero();
		// The other files of the language are still refreshed.
		assertThat(Files.exists(rootFolder.resolve("sitemap/fr/category-pages.xml"))).isTrue();
		assertThat(leftoverTemporaryFiles()).isEmpty();
	}

	@Test
	void productExportFollowsTheEffectiveImpactScoreMethodology() {
		assertThat(SitemapGenerationService.currentMethodologyVersion(vertical("oven", "fours"))).isEqualTo(1);

		VerticalConfig piloted = vertical("tv", "televiseurs");
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		piloted.setImpactScoreConfig(impactScoreConfig);
		assertThat(SitemapGenerationService.currentMethodologyVersion(piloted)).isEqualTo(1);

		impactScoreConfig.setMethodologyVersionOverride(2);
		assertThat(SitemapGenerationService.currentMethodologyVersion(piloted)).isEqualTo(2);
	}

	@Test
	void anotherEditionListsOnlyItsTranslatedPagesThatMeetItsRule() throws Exception {
		baseUrls.put("de", "https://nudger.at/");
		VerticalConfig v2Tv = vertical("tv", "televiseurs");
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setMethodologyVersionOverride(2);
		v2Tv.setImpactScoreConfig(impactScoreConfig);
		v2Tv.getI18n().put("de", translatedTexts("fernseher"));
		v2Tv.addGuide(Edition.FR_FR, new BuyingGuide("bien-choisir", null, null));
		v2Tv.addGuide(Edition.DE_AT, new BuyingGuide("welcher-fernseher", null, LocalDate.parse("2026-12-20")));
		v2Tv.setSubCategories(List.of(subCategory("oled", "oled-fernseher"), subCategory("led", null)));
		VerticalConfig frenchOnly = vertical("oven", "fours");
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(v2Tv, frenchOnly));

		Product sold = translated(1L, Market.AT);
		Product withoutAustrianOffer = translated(2L, Market.FR);
		Product withoutGermanTitle = translated(3L, Market.AT);
		withoutGermanTitle.getNames().getPageTitle().remove("de");
		Product withoutV2Score = translated(4L, Market.AT);
		withoutV2Score.getScores().clear();
		when(repository.exportVerticalForSitemap(eq("tv"), eq(Market.AT), eq(2), any(), any())).thenAnswer(
				call -> Stream.of(sold, withoutAustrianOffer, withoutGermanTitle, withoutV2Score));
		when(repository.exportVerticalForSitemap(eq("oven"), any(), eq(1), any(), any())).thenAnswer(
				call -> Stream.of(product(5L, "oven", "5-four")));

		assertThat(service.generate()).isTrue();

		assertThat(texts(parse(rootFolder.resolve("sitemap/de/product-pages.xml")), "loc"))
				.containsExactly("https://nudger.at/fernseher/1-tv-zoll");
		assertThat(texts(parse(rootFolder.resolve("sitemap/de/category-pages.xml")), "loc")).containsExactlyInAnyOrder(
				"https://nudger.at/fernseher", "https://nudger.at/fernseher/umweltbewertung",
				"https://nudger.at/fernseher/oled-fernseher", "https://nudger.at/fernseher/welcher-fernseher");
		assertThat(lastModsByLoc(parse(rootFolder.resolve("sitemap/de/category-pages.xml"))))
				.containsEntry("https://nudger.at/fernseher/welcher-fernseher", "2026-12-20");
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/category-pages.xml")), "loc")).containsExactlyInAnyOrder(
				"https://nudger.fr/televiseurs", "https://nudger.fr/televiseurs/ecoscore",
				"https://nudger.fr/televiseurs/oled", "https://nudger.fr/televiseurs/led",
				"https://nudger.fr/televiseurs/bien-choisir", "https://nudger.fr/fours",
				"https://nudger.fr/fours/ecoscore");

		// The rule is a setting of the edition: it can be relaxed without code
		when(uiConfig.getSitemapIndexRules()).thenReturn(Map.of(Edition.DE_AT, ProductIndexRule.OFFER_OR_SCORE));
		assertThat(service.generate()).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/de/product-pages.xml")), "loc")).containsExactly(
				"https://nudger.at/fernseher/1-tv-zoll", "https://nudger.at/fernseher/2-tv-zoll",
				"https://nudger.at/fernseher/4-tv-zoll");
	}

	@Test
	void twoEditionsOfTheSameLanguageNeverShareAFile() throws Exception {
		baseUrls.put("fr-BE", "https://nudger.be/");
		VerticalConfig v2Tv = vertical("tv", "televiseurs");
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setMethodologyVersionOverride(2);
		v2Tv.setImpactScoreConfig(impactScoreConfig);
		v2Tv.addGuide(Edition.FR_FR, new BuyingGuide("bien-choisir", null, null));
		WikiPageConfig wikiPage = new WikiPageConfig();
		wikiPage.setVerticalUrl("indice-de-reparabilite");
		ProductI18nElements texts = translatedTexts("televiseurs");
		texts.setWikiPages(List.of(wikiPage));
		v2Tv.getI18n().put("fr", texts);
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(v2Tv));
		Product french = translated(1L, Market.FR);
		Product belgian = translated(2L, Market.BE);
		for (Product product : List.of(french, belgian)) {
			product.getNames().getPageTitle().put("fr", "TV " + product.getId());
		}
		for (Market market : List.of(Market.FR, Market.BE)) {
			when(repository.exportVerticalForSitemap(eq("tv"), eq(market), eq(2), any(), any())).thenAnswer(
					call -> Stream.of(french, belgian));
		}

		assertThat(service.generate()).isTrue();

		assertThat(texts(parse(rootFolder.resolve("sitemap/fr-BE/product-pages.xml")), "loc"))
				.containsExactly("https://nudger.be/televiseurs/2-tv-pouces");
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr-BE/category-pages.xml")), "loc"))
				.containsExactlyInAnyOrder("https://nudger.be/televiseurs", "https://nudger.be/televiseurs/ecoscore");
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc")).containsExactly(
				"https://nudger.fr/televiseurs/1-tv-pouces", "https://nudger.fr/televiseurs/2-tv-pouces");
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/category-pages.xml")), "loc")).contains(
				"https://nudger.fr/televiseurs/bien-choisir", "https://nudger.fr/televiseurs/indice-de-reparabilite");
	}

	@Test
	void aLanguageWithoutEditionWritesNoFileAndIsAFailure() {
		baseUrls.put("en", "https://nudger.example/");
		when(repository.exportVerticalForSitemap(any(), any(), any(Integer.class), any(), any())).thenAnswer(call -> Stream.of());

		assertThat(service.generate()).isFalse();

		assertThat(Files.exists(rootFolder.resolve("sitemap/en"))).isFalse();
		assertThat(Files.exists(rootFolder.resolve("sitemap/fr/product-pages.xml"))).isTrue();
	}

	@Test
	void indexRulesAreBoundByEditionTag() {
		UiConfig bound = new Binder(new MapConfigurationPropertySource(
				Map.of("sitemap-index-rules.de-AT", "offer-or-score"))).bind("", UiConfig.class).get();

		assertThat(bound.getSitemapIndexRules()).containsExactly(
				Map.entry(Edition.DE_AT, ProductIndexRule.OFFER_OR_SCORE));
	}

	/** A product with an ImpactScore V2, an offer on the market and its page in French and German. */
	private static Product translated(long gtin, Market market) {
		Product product = product(gtin, "tv", gtin + "-tv-pouces");
		product.getNames().getUrl().put("de", gtin + "-tv-zoll");
		product.getNames().getPageTitle().put("de", "TV " + gtin);
		product.setImpactScoreMeta(meta(2));
		AggregatedPrice offer = offer(NOW);
		offer.setMarket(market);
		product.getPrice().addOffer(offer);
		return product;
	}

	private static ProductI18nElements translatedTexts(String homeUrl) {
		ProductI18nElements de = new ProductI18nElements();
		de.setVerticalHomeUrl(homeUrl);
		de.setVerticalHomeTitle("Fernseher");
		de.setVerticalMetaTitle("Fernseher vergleichen");
		de.setVerticalMetaDescription("Fernseher nach ihrer Umweltbilanz vergleichen");
		return de;
	}

	/** A sub-category with a French slug, and its German page when it has a German slug. */
	private static VerticalSubCategory subCategory(String frSlug, String deSlug) {
		VerticalSubCategory subCategory = new VerticalSubCategory();
		subCategory.getSlug().put("fr", frSlug);
		if (deSlug != null) {
			subCategory.getSlug().put("de", deSlug);
			subCategory.getH1Title().put("de", deSlug);
			subCategory.getMetaTitle().put("de", deSlug);
			subCategory.getMetaDescription().put("de", deSlug);
		}
		return subCategory;
	}

	@Test
	void languageKeysMapToEditions() {
		assertThat(SitemapGenerationService.toEdition("fr")).isEqualTo(Edition.FR_FR);
		assertThat(SitemapGenerationService.toEdition("de-AT")).isEqualTo(Edition.DE_AT);
		assertThat(SitemapGenerationService.toEdition("fr-BE")).isEqualTo(Edition.FR_BE);
		assertThat(SitemapGenerationService.toEdition("default")).isNull();
		assertThat(SitemapGenerationService.toEdition(null)).isNull();
	}

	private List<Path> leftoverTemporaryFiles() throws IOException {
		try (Stream<Path> files = Files.walk(rootFolder.resolve("sitemap"))) {
			return files.filter(path -> path.getFileName().toString().endsWith(".tmp")).toList();
		}
	}

	/** A product of the vertical with an impact score (legacy, no methodology version). */
	private static Product product(long gtin, String vertical, String frSlug) {
		Product product = new Product(gtin);
		product.setVertical(vertical);
		product.getNames().getUrl().put("fr", frSlug);
		product.setLastChange(java.time.Instant.parse("2026-10-28T08:00:00Z").toEpochMilli());
		Map<String, Score> scores = new HashMap<>();
		scores.put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 14.0));
		product.setScores(scores);
		product.setOffersCount(1);
		return product;
	}

	/** Stores on a product the group the batch computes (GOU-2733). */
	private static Product grouped(Product product, long masterId, long... ids) {
		ProductDuplicateGroup group = new ProductDuplicateGroup();
		group.setKey(product.getVertical() + "|BRAND|MODEL");
		group.setVertical(product.getVertical());
		group.setMasterId(masterId);
		for (long id : ids) {
			group.getGtins().add(String.valueOf(id));
		}
		product.setDuplicateGroup(group);
		return product;
	}

	private static Product unscored(long gtin, String frSlug) {
		Product product = product(gtin, "tv", frSlug);
		product.getScores().clear();
		return product;
	}

	private static AggregatedPrice offer(Instant timeStamp) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(499.0);
		offer.setDatasourceName("shop");
		offer.setTimeStamp(timeStamp.toEpochMilli());
		return offer;
	}

	private static ImpactScoreMeta meta(int methodologyVersion) {
		ImpactScoreMeta meta = new ImpactScoreMeta();
		meta.setMethodologyVersion(methodologyVersion);
		return meta;
	}

	@Test
	void categorySitemapDatesGuidesFromTheirFrontMatterOnly() throws Exception {
		tv.addGuide(Edition.FR_FR, new BuyingGuide("guide-date", null, LocalDate.parse("2026-09-15")));
		tv.addGuide(Edition.FR_FR, new BuyingGuide("guide-sans-date", null, null));
		WikiPageConfig wikiPage = new WikiPageConfig();
		wikiPage.setVerticalUrl("comment-choisir");
		tv.i18n("fr").getWikiPages().add(wikiPage);
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any())).thenReturn(Stream.of(product(1L, "tv", "1-oled-55")));

		assertThat(service.generate()).isTrue();

		Map<String, String> lastMods = lastModsByLoc(parse(rootFolder.resolve("sitemap/fr/category-pages.xml")));
		// The vertical home lists products: it keeps the latest product change.
		assertThat(lastMods.get("https://nudger.fr/televiseurs")).startsWith("2026-10-2");
		// A dated guide carries its front-matter date, an undated guide no lastmod.
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/guide-date", "2026-09-15");
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/guide-sans-date", null);
		// The Impact Score page and the editorial pages do not follow the products.
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/ecoscore", null);
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/comment-choisir", null);
	}

	private static Map<String, String> lastModsByLoc(Document xml) {
		NodeList urls = xml.getElementsByTagNameNS("*", "url");
		Map<String, String> lastMods = new HashMap<>();
		for (int i = 0; i < urls.getLength(); i++) {
			Element url = (Element) urls.item(i);
			NodeList lastMod = url.getElementsByTagNameNS("*", "lastmod");
			lastMods.put(url.getElementsByTagNameNS("*", "loc").item(0).getTextContent().trim(),
					lastMod.getLength() == 0 ? null : lastMod.item(0).getTextContent().trim());
		}
		return lastMods;
	}

	private static VerticalConfig vertical(String id, String frHomeUrl) {
		VerticalConfig config = new VerticalConfig();
		config.setId(id);
		ProductI18nElements fr = new ProductI18nElements();
		fr.setVerticalHomeUrl(frHomeUrl);
		config.getI18n().put("fr", fr);
		return config;
	}

	private static Document parse(Path file) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		return factory.newDocumentBuilder().parse(new InputSource(new StringReader(Files.readString(file))));
	}

	private static List<String> texts(Document xml, String localName) {
		NodeList nodes = xml.getElementsByTagNameNS("*", localName);
		List<String> values = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++) {
			values.add(nodes.item(i).getTextContent().trim());
		}
		return values;
	}
}
