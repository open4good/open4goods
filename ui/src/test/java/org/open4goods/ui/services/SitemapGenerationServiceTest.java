package org.open4goods.ui.services;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.SiteNaming;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.ui.config.yml.UiConfig;
import org.open4goods.verticals.VerticalsConfigService;
import org.w3c.dom.Document;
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

	@BeforeEach
	void setUp() {
		UiConfig uiConfig = mock(UiConfig.class);
		when(uiConfig.siteMapFolder()).thenReturn(rootFolder.resolve("sitemap").toFile());
		when(uiConfig.logsFolder()).thenReturn(rootFolder.resolve("logs") + File.separator);
		SiteNaming naming = new SiteNaming();
		Localisable<String, String> baseUrls = new Localisable<>();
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
		when(repository.exportVerticalForSitemap("tv", 1))
				.thenReturn(Stream.of(renamed, other, movedToDishwashers, withoutSlug, duplicate));

		assertThat(service.generate()).isTrue();

		Document xml = parse(rootFolder.resolve("sitemap/fr/product-pages.xml"));
		assertThat(texts(xml, "loc")).containsExactly(
				"https://nudger.fr" + ProductCanonicalUrl.fullSlug(renamed, tv, DomainLanguage.fr),
				"https://nudger.fr" + ProductCanonicalUrl.fullSlug(other, tv, DomainLanguage.fr));
		assertThat(texts(xml, "loc")).containsExactly(
				"https://nudger.fr/televiseurs/1-smart-tv-qe32ls03cbu-32-pouces",
				"https://nudger.fr/televiseurs/2-oled-55");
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
		Product withV1ScoreOnly = product(3L, "tv", "3-v1-score");
		withV1ScoreOnly.setImpactScoreMeta(meta(1));
		Product withStaleOfferOnly = unscored(4L, "4-stale-offer");
		withStaleOfferOnly.getPrice().getOffers().add(offer(NOW.minus(Duration.ofDays(3))));
		Product withNothing = unscored(5L, "5-nothing");
		when(repository.exportVerticalForSitemap("tv", 2))
				.thenReturn(Stream.of(withFreshOffer, withV2Score, withV1ScoreOnly, withStaleOfferOnly, withNothing));

		assertThat(service.generate()).isTrue();

		assertThat(texts(parse(rootFolder.resolve("sitemap/fr/product-pages.xml")), "loc")).containsExactly(
				"https://nudger.fr/televiseurs/1-fresh-offer",
				"https://nudger.fr/televiseurs/2-v2-score");
		assertThat(meterRegistry.get("sitemap.product.urls").tag("language", "fr").gauge().value()).isEqualTo(2);
	}

	@Test
	void failedProductExportKeepsThePreviousFileAndIsCounted() throws Exception {
		Path productPages = rootFolder.resolve("sitemap/fr/product-pages.xml");
		Files.createDirectories(productPages.getParent());
		Files.writeString(productPages, "previous complete sitemap");
		when(repository.exportVerticalForSitemap("tv", 1))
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
	void languageKeysMapToDomainLanguages() {
		assertThat(SitemapGenerationService.toDomainLanguage("fr")).isEqualTo(DomainLanguage.fr);
		assertThat(SitemapGenerationService.toDomainLanguage("default")).isEqualTo(DomainLanguage.en);
		assertThat(SitemapGenerationService.toDomainLanguage("en")).isEqualTo(DomainLanguage.en);
		assertThat(SitemapGenerationService.toDomainLanguage("de")).isNull();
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
