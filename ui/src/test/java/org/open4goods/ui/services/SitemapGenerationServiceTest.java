package org.open4goods.ui.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductIndexRule;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.SiteNaming;
import org.open4goods.model.vertical.BuyingGuide;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.WikiPageConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.ui.config.properties.IndexNowProperties;
import org.open4goods.ui.config.yml.UiConfig;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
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
	private MutableClock clock;
	/** Products the repository exports for the vertical {@code tv}, read again by each generation. */
	private final List<Product> catalogue = new ArrayList<>();

	@BeforeEach
	void setUp() {
		uiConfig = mock(UiConfig.class);
		when(uiConfig.siteMapFolder()).thenReturn(rootFolder.resolve("sitemap").toFile());
		when(uiConfig.sitemapStateFolder()).thenReturn(rootFolder.resolve("sitemap-state").toFile());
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
		clock = new MutableClock(NOW);
		service = service(new IndexNowService(new IndexNowProperties(), uiConfig, meterRegistry));
	}

	private SitemapGenerationService service(IndexNowService indexNowService) {
		return new SitemapGenerationService(repository, uiConfig, verticalsConfigService, meterRegistry, indexNowService,
				clock);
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
		// First generation: the pages are recorded without a date (GOU-5590), whatever their lastChange.
		assertThat(texts(xml, "lastmod")).isEmpty();
		assertThat(texts(xml, "changefreq")).isEmpty();
		assertThat(texts(xml, "priority")).isEmpty();

		assertThat(meterRegistry.get("sitemap.generation").tag("result", "success").counter().count()).isEqualTo(1);
		assertThat(meterRegistry.get("sitemap.generation.last.success").gauge().value()).isPositive();
		assertThat(meterRegistry.get("sitemap.product.urls").tag("language", "fr").gauge().value()).isEqualTo(2);
		assertThat(Files.exists(rootFolder.resolve("sitemap/fr/category-pages.xml"))).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/category-pages.xml")), "loc"))
				.contains("https://nudger.fr/televiseurs/ecoscore");
		// Category pages follow the same signal: no product date known yet, no lastmod.
		Document categoryXml = parse(rootFolder.resolve("sitemap/fr/category-pages.xml"));
		assertThat(texts(categoryXml, "lastmod")).isEmpty();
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

	/** GOU-5820: the pages without offers of a vertical whose batch scores them too keep their score of version 2. */
	@Test
	void productExportAsksForNoRevisionWhenTheBatchScoresTheProductsWithoutOffers() throws Exception {
		VerticalConfig scoredWithoutOffers = vertical("tv", "televiseurs");
		ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
		impactScoreConfig.setMethodologyVersion(3);
		scoredWithoutOffers.setImpactScoreConfig(impactScoreConfig);
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(scoredWithoutOffers));
		Product withV2Score = product(2L, "tv", "2-v2-score");
		withV2Score.setImpactScoreMeta(meta(2));
		withV2Score.getImpactScoreMeta().setMethodologyRevision("0123abcd");
		withV2Score.setOffersCount(0);
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(3), any(), any()))
				.thenAnswer(call -> Stream.of(withV2Score));

		assertThat(service.generate()).isTrue();
		verify(repository, atLeastOnce()).exportVerticalForSitemap(eq("tv"), any(), eq(3),
				eq(impactScoreConfig.getMethodologyRevision()), any());
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc")).isEmpty();

		impactScoreConfig.setScoredWithoutOffers(true);
		assertThat(service.generate()).isTrue();
		verify(repository, atLeastOnce()).exportVerticalForSitemap(eq("tv"), any(), eq(3), isNull(), any());
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc"))
				.containsExactly("https://nudger.fr/televiseurs/2-v2-score");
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

	/**
	 * GOU-5765: an exact duplicate of a smartphone variant points its canonical to the head of its joined pages, so it
	 * leaves the sitemap; only when the variants are sent to Google.
	 */
	@Test
	void productSitemapLeavesOutTheExactDuplicatesOfAVariantHeadOnlyWhenGoogleIsOn() throws Exception {
		VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
				.getConfigById("smartphones");
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(smartphones));
		when(repository.exportVerticalForSitemap(eq("smartphones"), any(), anyInt(), any(), any()))
				.thenAnswer(call -> Stream.of(joined(product(5L, "smartphones", "5-galaxy-s25"), 5L),
						joined(product(6L, "smartphones", "6-galaxy-s25"), 5L)));

		assertThat(service.generate()).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc"))
				.as("flag off: nothing changes").hasSize(2);

		service.setGoogleVariantVerticals(Set.of("smartphones"));
		assertThat(service.generate()).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc")).singleElement()
				.asString().endsWith("/5-galaxy-s25");
	}

	/**
	 * GOU-5783: an exact duplicate of a head that the sitemap leaves out (noindex) keeps its own canonical, so it stays
	 * in the sitemap; read before its head or after it.
	 */
	@Test
	void productSitemapKeepsTheExactDuplicateOfANoindexHead() throws Exception {
		VerticalConfig smartphones = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver())
				.getConfigById("smartphones");
		when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(smartphones));
		service.setGoogleVariantVerticals(Set.of("smartphones"));
		when(repository.exportVerticalForSitemap(eq("smartphones"), any(), anyInt(), any(), any()))
				.thenAnswer(call -> Stream.of(joined(product(6L, "smartphones", "6-galaxy-s25"), 5L),
						joined(product(5L, "smartphones", "5-galaxy-s25"), 5L)));

		assertThat(service.generate()).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc"))
				.as("the head read after its duplicate").singleElement().asString().endsWith("/5-galaxy-s25");

		when(repository.exportVerticalForSitemap(eq("smartphones"), any(), anyInt(), any(), any()))
				.thenAnswer(call -> {
					Product head = joined(product(5L, "smartphones", "5-galaxy-s25"), 5L);
					// Neither a score nor a fresh offer: the rule of the edition leaves it out
					head.getScores().clear();
					head.getPrice().getOffers().clear();
					return Stream.of(head, joined(product(6L, "smartphones", "6-galaxy-s25"), 5L));
				});
		assertThat(service.generate()).isTrue();
		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc"))
				.as("a noindex head: its duplicate keeps its canonical").singleElement().asString()
				.endsWith("/6-galaxy-s25");
	}

	/** Joins a page to its head as the batch does for two pages of the same product (ADR 0031). */
	private static Product joined(Product product, long headId) {
		ProductModelGroup group = new ProductModelGroup();
		group.setVertical(product.getVertical());
		group.setRelation(ProductModelGroup.Relation.SAME_PRODUCT);
		group.setConfidence(ProductModelGroup.Confidence.CERTAIN);
		group.setHeadId(headId);
		group.setVariants(new VariantList(1, List.of(new VariantList.Variant(String.valueOf(headId), 128.0, 12.0,
				"Bleu", "BLEU NUIT", Map.of("fr", headId + "-galaxy-s25"), null))));
		product.setModelGroup(group);
		product.getPrice().getOffers().add(offer(NOW.minus(Duration.ofHours(5))));
		return product;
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
		// The vertical home lists products: no visible change of its products is known at the first generation.
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs", null);
		// A dated guide carries its front-matter date, an undated guide no lastmod.
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/guide-date", "2026-09-15");
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/guide-sans-date", null);
		// The Impact Score page and the editorial pages do not follow the products.
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/ecoscore", null);
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/comment-choisir", null);
	}

	@Test
	void offerReadingsAndPricesDoNotDateAPage() throws Exception {
		Product product = product(1L, "tv", "1-oled-55");
		withOffers(product, day(1));
		attribute(product, "SCREEN_SIZE", "55");
		attribute(product, "COLOR", "noir");
		catalogue.add(product);
		stubCatalogue();
		generateOn(1);

		// A new reading of the offers: other prices, another count, other dates, other order, a raw score that
		// the page rounds to the same value
		withOffers(product, day(2), day(2).minus(Duration.ofHours(3)));
		product.getPrice().getOffers().forEach(offer -> offer.setPrice(offer.getPrice() - 100));
		product.setLastChange(day(2).toEpochMilli());
		Map<String, IndexedAttribute> reordered = new LinkedHashMap<>();
		reordered.put("COLOR", product.getAttributes().getIndexed().get("COLOR"));
		reordered.put("SCREEN_SIZE", product.getAttributes().getIndexed().get("SCREEN_SIZE"));
		product.getAttributes().setIndexed(reordered);
		product.getScores().get(Product.ECOSCORE_NAME).setValue(14.04);
		generateOn(2);

		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", null);
		assertThat(service.getLastGenerationChanges().get("fr").changedUrls()).isEmpty();

		product.getNames().getPageTitle().put("fr", "OLED 55 pouces");
		generateOn(3);
		withOffers(product, day(4));
		product.setLastChange(day(4).toEpochMilli());
		generateOn(4);

		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", date(3));
	}

	@Test
	void eachVisibleGroupDatesThePage() throws Exception {
		tv.getAttributesConfig().getExclusions().add("HIDDEN");
		for (long gtin = 1; gtin <= 9; gtin++) {
			Product product = product(gtin, "tv", gtin + "-tv");
			attribute(product, "SCREEN_SIZE", "55");
			attribute(product, "HIDDEN", "a");
			product.getDescriptionsByDatasource().put("icecat", "Un téléviseur.");
			product.setCoverImagePath("/images/" + gtin + ".webp");
			catalogue.add(product);
		}
		withOffers(catalogue.get(6), day(1));
		// Without offers, 7-tv keeps its score, of the current revision, so its page stays listed (GOU-4734)
		catalogue.get(6).setImpactScoreMeta(meta(1));
		catalogue.get(6).getImpactScoreMeta().setMethodologyRevision(tv.getImpactScoreConfig().getMethodologyRevision());
		stubCatalogue();
		generateOn(1);

		catalogue.get(0).getNames().getPageTitle().put("fr", "Nouveau titre");
		attribute(catalogue.get(1), "SCREEN_SIZE", "65");
		catalogue.get(2).getDescriptionsByDatasource().put("icecat", "Un autre texte.");
		catalogue.get(3).setCoverImagePath("/images/autre.webp");
		catalogue.get(4).getScores().get(Product.ECOSCORE_NAME).setValue(15.0);
		withOffers(catalogue.get(5), day(2));
		catalogue.get(6).setPrice(new AggregatedPrices());
		catalogue.get(6).setOffersCount(0);
		// A hidden attribute is not seen; 9-tv does not change at all
		attribute(catalogue.get(7), "HIDDEN", "b");
		generateOn(2);

		Map<String, String> lastMods = productLastMods();
		for (int i = 1; i <= 7; i++) {
			assertThat(lastMods).as("page %d-tv", i).containsEntry("https://nudger.fr/televiseurs/" + i + "-tv", date(2));
		}
		assertThat(lastMods).containsEntry("https://nudger.fr/televiseurs/8-tv", null)
				.containsEntry("https://nudger.fr/televiseurs/9-tv", null);
		SitemapGenerationChanges changes = service.getLastGenerationChanges().get("fr");
		assertThat(changes.changedUrls()).hasSize(7).allMatch(url -> url.matches("https://nudger\\.fr/televiseurs/[1-7]-tv"));
		assertThat(changes.enteredUrls()).isEmpty();
		assertThat(changes.exitedUrls()).isEmpty();
		// The vertical pages carry the latest visible change of their products
		assertThat(lastModDays("category-pages.xml")).containsEntry("https://nudger.fr/televiseurs", date(2));
	}

	@Test
	void aSecondGenerationWithoutChangeKeepsEveryDate() throws Exception {
		catalogue.add(product(1L, "tv", "1-oled-55"));
		catalogue.add(product(2L, "tv", "2-qled-50"));
		stubCatalogue();
		generateOn(1);
		catalogue.get(0).getNames().getPageTitle().put("fr", "OLED 55");
		generateOn(2);
		String products = Files.readString(rootFolder.resolve("sitemap/fr/product-pages.xml"));
		String categories = Files.readString(rootFolder.resolve("sitemap/fr/category-pages.xml"));

		generateOn(3);
		generateOn(3);

		assertThat(Files.readString(rootFolder.resolve("sitemap/fr/product-pages.xml"))).isEqualTo(products);
		assertThat(Files.readString(rootFolder.resolve("sitemap/fr/category-pages.xml"))).isEqualTo(categories);
		assertThat(service.getLastGenerationChanges().get("fr").changedUrls()).isEmpty();
	}

	@Test
	void aPageThatLeftAndCameBackUnchangedKeepsItsDate() throws Exception {
		Product leaving = product(1L, "tv", "1-oled-55");
		catalogue.add(leaving);
		catalogue.add(product(2L, "tv", "2-qled-50"));
		stubCatalogue();
		generateOn(1);
		leaving.getNames().getPageTitle().put("fr", "OLED 55");
		generateOn(2);

		catalogue.remove(leaving);
		generateOn(3);
		assertThat(service.getLastGenerationChanges().get("fr").exitedUrls())
				.containsExactly("https://nudger.fr/televiseurs/1-oled-55");

		catalogue.add(leaving);
		catalogue.add(product(3L, "tv", "3-new"));
		generateOn(4);

		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", date(2))
				.containsEntry("https://nudger.fr/televiseurs/3-new", date(4))
				.containsEntry("https://nudger.fr/televiseurs/2-qled-50", null);
		assertThat(service.getLastGenerationChanges().get("fr").enteredUrls()).containsExactlyInAnyOrder(
				"https://nudger.fr/televiseurs/1-oled-55", "https://nudger.fr/televiseurs/3-new");

		// A page gone for more than the retention is forgotten: back, it is new and dated of its return
		catalogue.remove(leaving);
		generateOn(5);
		generateOn(5 + 91);
		assertThat(Files.readString(stateFile())).doesNotContain("/televiseurs/1-oled-55");
		catalogue.add(leaving);
		generateOn(5 + 92);
		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", date(5 + 92));
	}

	@Test
	void anUnreadableStateRecordsThePagesWithoutDate() throws Exception {
		catalogue.add(product(1L, "tv", "1-oled-55"));
		stubCatalogue();
		Files.createDirectories(stateFile().getParent());
		Files.writeString(stateFile(), "sitemap-lastmod-state\t1\n/televiseurs/1-oled-55\ttv\tnot-a-fingerprint\t1\t-\n");

		generateOn(1);

		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", null);
		assertThat(Files.readString(stateFile())).startsWith("sitemap-lastmod-state\t1\n")
				.contains("/televiseurs/1-oled-55\ttv\t").doesNotContain("not-a-fingerprint");
		assertThat(service.getLastGenerationChanges().get("fr").enteredUrls()).isEmpty();
	}

	@Test
	void anotherFingerprintVersionKeepsTheDates() throws Exception {
		Product product = product(1L, "tv", "1-oled-55");
		catalogue.add(product);
		stubCatalogue();
		Files.createDirectories(stateFile().getParent());
		Files.writeString(stateFile(), "sitemap-lastmod-state\t0\n/televiseurs/1-oled-55\ttv\tab,cd\t"
				+ day(0).toEpochMilli() + "\t-\n");

		generateOn(1);
		generateOn(2);

		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", date(0));
		assertThat(Files.readString(stateFile())).startsWith("sitemap-lastmod-state\t" + ProductPageFingerprint.VERSION + "\n");
		assertThat(service.getLastGenerationChanges().get("fr").changedUrls()).isEmpty();

		product.getNames().getPageTitle().put("fr", "OLED 55");
		generateOn(3);
		assertThat(productLastMods()).containsEntry("https://nudger.fr/televiseurs/1-oled-55", date(3));
	}

	@Test
	void aFailedExportLeavesTheStateAsItWas() throws Exception {
		catalogue.add(product(1L, "tv", "1-oled-55"));
		stubCatalogue();
		generateOn(1);
		catalogue.getFirst().getNames().getPageTitle().put("fr", "OLED 55");
		generateOn(2);
		String state = Files.readString(stateFile());
		SitemapGenerationChanges changes = service.getLastGenerationChanges().get("fr");

		catalogue.getFirst().getNames().getPageTitle().put("fr", "OLED 55 pouces");
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any()))
				.thenThrow(new IllegalStateException("Elasticsearch unavailable"));
		clock.set(day(3));
		assertThat(service.generate()).isFalse();

		assertThat(Files.readString(stateFile())).isEqualTo(state);
		assertThat(service.getLastGenerationChanges().get("fr")).isEqualTo(changes);
	}

	@Test
	void aMassiveExitKeepsThePreviousStateOfTheVertical() throws Exception {
		IntStream.rangeClosed(1, 20).forEach(gtin -> catalogue.add(product(gtin, "tv", gtin + "-tv")));
		stubCatalogue();
		generateOn(1);
		String state = Files.readString(stateFile());

		// Half of the vertical leaves at once, and a page changes
		List<Product> leaving = List.copyOf(catalogue.subList(10, 20));
		catalogue.removeAll(leaving);
		catalogue.getFirst().getNames().getPageTitle().put("fr", "Nouveau titre");
		generateOn(2);

		assertThat(Files.readString(stateFile())).isEqualTo(state.replaceFirst("\n", "\nheld\ttv\t1\n"));
		SitemapGenerationChanges changes = service.getLastGenerationChanges().get("fr");
		assertThat(changes.changedUrls()).isEmpty();
		assertThat(changes.exitedUrls()).isEmpty();
		assertThat(productLastMods()).hasSize(10).containsEntry("https://nudger.fr/televiseurs/1-tv", null);

		// The vertical is held three generations at most, then its exits are accepted
		generateOn(3);
		generateOn(4);
		assertThat(service.getLastGenerationChanges().get("fr").exitedUrls()).isEmpty();
		generateOn(5);
		changes = service.getLastGenerationChanges().get("fr");
		assertThat(changes.exitedUrls()).hasSize(10);
		assertThat(changes.changedUrls()).containsExactly("https://nudger.fr/televiseurs/1-tv");
		assertThat(Files.readString(stateFile())).doesNotContain("held\t");
	}

	@Test
	void theRatingIsComparedAsTheProductPageShowsIt() {
		Product product = product(1L, "tv", "1-tv");
		Score score = product.getScores().get(Product.ECOSCORE_NAME);
		Map<Double, String> shown = new LinkedHashMap<>();
		for (double value : new double[] { 14.0, 14.04, 14.05, 14.25, 14.249, 19.96, 21.0, -1.0 }) {
			score.setValue(value);
			shown.put(value, ProductPageFingerprint.shownRating(product, tv));
		}
		assertThat(shown).containsExactly(Map.entry(14.0, "14"), Map.entry(14.04, "14"), Map.entry(14.05, "14.1"),
				Map.entry(14.25, "14.3"), Map.entry(14.249, "14.2"), Map.entry(19.96, "20"), Map.entry(21.0, "20"),
				Map.entry(-1.0, "0"));

		// A score of an older methodology is not shown
		ImpactScoreConfig v2 = new ImpactScoreConfig();
		v2.setMethodologyVersionOverride(2);
		VerticalConfig v2Tv = vertical("tv", "televiseurs");
		v2Tv.setImpactScoreConfig(v2);
		product.setImpactScoreMeta(meta(1));
		assertThat(ProductPageFingerprint.shownRating(product, v2Tv)).isEmpty();
	}

	@Test
	void indexNowReceivesTheChangesOfEachGenerationOnce() throws Exception {
		Product changing = product(1L, "tv", "1-oled-55");
		Product leaving = product(2L, "tv", "2-qled-50");
		catalogue.addAll(List.of(changing, leaving, product(3L, "tv", "3-led-43")));
		stubCatalogue();
		try (StubIndexNow indexNow = new StubIndexNow()) {
			service = service(indexNow.service(true, uiConfig, meterRegistry));
			// First base: the pages are recorded, nothing is dated nor sent
			generateOn(1);
			assertThat(indexNow.requests()).isEmpty();

			changing.getNames().getPageTitle().put("fr", "OLED 55");
			catalogue.remove(leaving);
			catalogue.add(product(4L, "tv", "4-new"));
			// The files are written and the run is over before the network is used
			List<Double> successesAtRequest = new ArrayList<>();
			indexNow.onUrls(() -> successesAtRequest
					.add(meterRegistry.get("sitemap.generation").tag("result", "success").counter().count()));
			generateOn(2);
			assertThat(indexNow.sent()).containsExactly(List.of("https://nudger.fr/televiseurs/1-oled-55",
					"https://nudger.fr/televiseurs/4-new", "https://nudger.fr/televiseurs/2-qled-50"));
			assertThat(successesAtRequest).containsExactly(2.0);

			// Restart of the ui, no change: nothing leaves again
			service = service(indexNow.service(true, uiConfig, new SimpleMeterRegistry()));
			generateOn(3);
			assertThat(indexNow.sent()).hasSize(1);
		}
	}

	@Test
	void aFailedGenerationNeverSendsThePreviousChangesAgain() throws Exception {
		Product product = product(1L, "tv", "1-oled-55");
		catalogue.add(product);
		stubCatalogue();
		try (StubIndexNow indexNow = new StubIndexNow()) {
			service = service(indexNow.service(true, uiConfig, meterRegistry));
			generateOn(1);
			product.getNames().getPageTitle().put("fr", "OLED 55");
			generateOn(2);
			assertThat(indexNow.sent()).hasSize(1);

			when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any()))
					.thenThrow(new IllegalStateException("Elasticsearch unavailable"));
			clock.set(day(3));
			assertThat(service.generate()).isFalse();
			assertThat(service.getLastGenerationChanges().get("fr").changedUrls()).isNotEmpty();
			assertThat(indexNow.sent()).hasSize(1);
		}
	}

	@Test
	void indexNowFailureKeepsTheUrlsForTheNextGenerationEvenAfterARestart() throws Exception {
		Product product = product(1L, "tv", "1-oled-55");
		catalogue.add(product);
		stubCatalogue();
		try (StubIndexNow indexNow = new StubIndexNow()) {
			service = service(indexNow.service(true, uiConfig, meterRegistry));
			generateOn(1);
			product.getNames().getPageTitle().put("fr", "OLED 55");
			indexNow.answer(503);
			// The generation is a success all the same
			generateOn(2);
			assertThat(Files.readString(pendingFile())).isEqualTo("https://nudger.fr/televiseurs/1-oled-55\n");

			service = service(indexNow.service(true, uiConfig, new SimpleMeterRegistry()));
			indexNow.answer(200);
			product.getNames().getPageTitle().put("fr", "OLED 55 pouces");
			generateOn(3);
			generateOn(4);
			// The page changed twice, and is sent once
			assertThat(indexNow.sent()).containsExactly(List.of("https://nudger.fr/televiseurs/1-oled-55"),
					List.of("https://nudger.fr/televiseurs/1-oled-55"));
			assertThat(indexNow.accepted()).hasSize(1);
			assertThat(pendingFile()).doesNotExist();
		}
	}

	@Test
	void aStopBeforeTheStateIsWrittenLosesNoUrlAndSendsItOnce() throws Exception {
		Product product = product(1L, "tv", "1-oled-55");
		catalogue.add(product);
		stubCatalogue();
		try (StubIndexNow indexNow = new StubIndexNow()) {
			service = service(indexNow.service(true, uiConfig, meterRegistry));
			generateOn(1);
			String state = Files.readString(stateFile());
			product.getNames().getPageTitle().put("fr", "OLED 55");
			// A folder in place of the temporary file makes the write of the state fail
			Path obstacle = Files.createDirectories(stateFile().resolveSibling(".fr.tsv.tmp").resolve("obstacle"));
			clock.set(day(2));
			assertThat(service.generate()).isFalse();
			assertThat(Files.readString(stateFile())).isEqualTo(state);
			assertThat(pendingFile()).hasContent("https://nudger.fr/televiseurs/1-oled-55");
			assertThat(indexNow.requests()).isEmpty();

			Files.delete(obstacle);
			Files.delete(obstacle.getParent());
			generateOn(3);
			generateOn(4);
			assertThat(indexNow.sent()).containsExactly(List.of("https://nudger.fr/televiseurs/1-oled-55"));
		}
	}

	@Test
	void indexNowIsSilentWhenDisabledOrOutsideNudgerFr() throws Exception {
		Product product = product(1L, "tv", "1-oled-55");
		catalogue.add(product);
		stubCatalogue();
		try (StubIndexNow indexNow = new StubIndexNow()) {
			int day = 1;
			for (String baseUrl : List.of(BASE_URL, "https://beta.nudger.fr/", "https://nudger.be/", "https://nudger.at/",
					"http://nudger.fr/", "https://nudger.fr.example/", "http://localhost:8082/")) {
				baseUrls.put("fr", baseUrl);
				// Enabled everywhere but on the site itself
				service = service(indexNow.service(!BASE_URL.equals(baseUrl), uiConfig, new SimpleMeterRegistry()));
				generateOn(day++);
				product.getNames().getPageTitle().put("fr", "OLED 55, " + day);
				generateOn(day++);
				assertThat(service.getLastGenerationChanges().get("fr").changedUrls()).as(baseUrl).hasSize(1);
				assertThat(pendingFile()).as(baseUrl).doesNotExist();
			}
			assertThat(indexNow.requests()).isEmpty();

			// Enabled: the next changes only. The base URL is accepted without its slash, the URLs keep theirs
			baseUrls.put("fr", "https://nudger.fr");
			service = service(indexNow.service(true, uiConfig, meterRegistry));
			generateOn(day++);
			assertThat(indexNow.requests()).isEmpty();
			product.getNames().getPageTitle().put("fr", "OLED 55 pouces");
			generateOn(day);
			assertThat(indexNow.sent()).containsExactly(List.of("https://nudger.fr/televiseurs/1-oled-55"));
		}
	}

	private Path pendingFile() {
		return stateFile().resolveSibling(IndexNowService.PENDING_FILE);
	}

	private void stubCatalogue() {
		when(repository.exportVerticalForSitemap(eq("tv"), any(), eq(1), any(), any()))
				.thenAnswer(call -> List.copyOf(catalogue).stream());
	}

	private void generateOn(int day) {
		clock.set(day(day));
		assertThat(service.generate()).isTrue();
	}

	/** Ten o'clock UTC of a day of November 2026, day 0 being October 31. */
	private static Instant day(int day) {
		return Instant.parse("2026-10-31T10:00:00Z").plus(Duration.ofDays(day));
	}

	/** The day of the {@code lastmod} the sitemap writes for a page dated {@link #day(int)}. */
	private static String date(int day) {
		return day(day).atZone(ZoneId.systemDefault()).toLocalDate().toString();
	}

	/** The day of each {@code lastmod} of a sitemap file of {@code fr}, by URL. */
	private Map<String, String> lastModDays(String file) throws Exception {
		Map<String, String> days = new HashMap<>();
		lastModsByLoc(parse(rootFolder.resolve("sitemap/fr/" + file)))
				.forEach((loc, lastMod) -> days.put(loc, lastMod == null ? null : lastMod.substring(0, 10)));
		return days;
	}

	private Map<String, String> productLastMods() throws Exception {
		return lastModDays("product-pages.xml");
	}

	private Path stateFile() {
		return rootFolder.resolve("sitemap-state/fr.tsv");
	}

	/** Replaces the offers of a product by active French offers of the given dates. */
	private static void withOffers(Product product, Instant... timeStamps) {
		product.setPrice(new AggregatedPrices());
		for (int i = 0; i < timeStamps.length; i++) {
			AggregatedPrice offer = offer(timeStamps[i]);
			offer.setDatasourceName("shop-" + i);
			offer.setMarket(Market.FR);
			product.getPrice().addOffer(offer);
		}
		product.setOffersCount(timeStamps.length);
	}

	private static void attribute(Product product, String key, String value) {
		product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
	}

	/** A clock the test moves from one generation to the next. */
	private static final class MutableClock extends Clock {
		private Instant instant;

		MutableClock(Instant instant) {
			this.instant = instant;
		}

		void set(Instant instant) {
			this.instant = instant;
		}

		@Override
		public Instant instant() {
			return instant;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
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
