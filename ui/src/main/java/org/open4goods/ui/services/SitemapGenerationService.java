package org.open4goods.ui.services;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.commons.helper.GenericFileLogger;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.ProductIndexRule;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.vertical.BuyingGuide;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.WikiPageConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.ui.config.yml.UiConfig;
import org.open4goods.ui.services.ProductPageFingerprint.Group;
import org.open4goods.ui.services.SitemapLastModState.Observation;
import org.open4goods.ui.services.SitemapLastModState.Outcome;
import org.open4goods.ui.services.SitemapLastModState.VerticalReport;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;

import ch.qos.logback.classic.Level;
import cz.jiripinkas.jsitemapgenerator.AbstractGenerator;
import cz.jiripinkas.jsitemapgenerator.WebPage;
import cz.jiripinkas.jsitemapgenerator.generator.SitemapGenerator;
import cz.jiripinkas.jsitemapgenerator.generator.SitemapIndexGenerator;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Generates the XML sitemaps of each edition of the site (ADR 0025).
 *
 * <p>One sitemap file is produced per edition and per content type, in the folder named after the key of
 * {@code namings.baseUrls}: two editions of the same language have a key each ({@code fr}, {@code fr-BE}).
 *
 * <ul>
 *   <li><b>category-pages.xml</b>: vertical landing pages, sub-category pages
 *       (including auto-generated sub-categories from
 *       {@code classpath*:categories/<vertical>/*.yml}), and vertical-specific
 *       editorial pages.</li>
 *   <li><b>product-pages.xml</b>: individual product pages, at the canonical
 *       path given by {@link ProductCanonicalUrl} (the front-api
 *       {@code fullSlug}), so that no listed URL redirects.</li>
 * </ul>
 * A sitemap index file ({@code sitemap.xml}) is produced alongside each set.</p>
 *
 * <p>An edition other than the default one only lists the pages written in its
 * language: a missing text never falls back to French. Whether the edition is
 * open to indexing is not known here: the frontend neither announces nor serves
 * the files of a closed edition.</p>
 *
 * <p>{@code lastmod} of a product page is the date of its last change a visitor sees, not
 * {@code Product.lastChange}, which moves with every reading of the offers (GOU-5590): each generation compares a
 * {@link ProductPageFingerprint} of every page with the previous generation's, kept in a
 * {@link SitemapLastModState} file per edition under {@link UiConfig#sitemapStateFolder()}. The comparison of the
 * last generation is exposed by {@link #getLastGenerationChanges()}, and sent to IndexNow by
 * {@link IndexNowService} when it is enabled.</p>
 *
 * <p>Generation runs a few minutes after startup, then daily. Every file is
 * written to a temporary sibling and moved over the previous one, so a
 * partial file is never served; a failed file keeps the previous version.
 * Failures are logged at ERROR and counted in the
 * {@value #METRIC_GENERATION} metric ({@code result=failure}); the
 * {@value #METRIC_LAST_SUCCESS} gauge exposes the epoch second of the last
 * fully successful run. Concurrent invocations are rejected via an
 * {@link AtomicBoolean} guard.</p>
 *
 * @author Goulven.Furet
 */
public class SitemapGenerationService {

	private static final Logger LOGGER = LoggerFactory.getLogger(SitemapGenerationService.class);

	static final String SITEMAP_NAME_PRODUCT_PAGES = "product-pages.xml";
	static final String SITEMAP_NAME_VERTICAL_PAGES = "category-pages.xml";
	static final String SITEMAP_NAME_DEFAULT_GUIDES = "guides.xml";
	static final String SITEMAP_NAME_INDEX = "sitemap.xml";

	/** Counter of generation runs, tagged {@code result=success|failure}. */
	static final String METRIC_GENERATION = "sitemap.generation";
	/** Epoch second of the last fully successful generation, 0 before the first one. */
	static final String METRIC_LAST_SUCCESS = "sitemap.generation.last.success";
	/** Number of URLs written in the last product sitemap, tagged by language. */
	static final String METRIC_PRODUCT_URLS = "sitemap.product.urls";

	/** A product slug made of the GTIN alone, without its name part (GOU-4310). */
	private static final Pattern BARE_GTIN_SLUG = Pattern.compile("\\d+");

	/** Path segment of the Impact Score page of a vertical, as in {@code resolveEcoscorePath} of the frontend. */
	private static final Map<String, String> ECOSCORE_SEGMENTS = Map.of("fr", "ecoscore", "de", "umweltbewertung");

	/** Maximum age of an active offer, the api re-aggregation rule that front-api follows by default. */
	static final Duration MAX_OFFER_AGE = Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION);

	private final ProductRepository aggregatedDataRepository;
	private final UiConfig uiConfig;
	private final AtomicBoolean exportRunning = new AtomicBoolean(false);
	private final Logger statsLogger;
	private final VerticalsConfigService verticalsConfigService;
	private final MeterRegistry meterRegistry;
	private final Counter successCounter;
	private final Counter failureCounter;
	private final AtomicLong lastSuccessEpochSeconds = new AtomicLong();
	private final Map<String, AtomicLong> productUrlCounts = new ConcurrentHashMap<>();
	private final Clock clock;
	private final IndexNowService indexNowService;
	private final Map<String, SitemapGenerationChanges> lastGenerationChanges = new ConcurrentHashMap<>();
	private Set<String> googleVariantVerticals = Set.of();

	public SitemapGenerationService(ProductRepository aggregatedDataRepository, UiConfig uiConfig,
			VerticalsConfigService verticalConfigService, MeterRegistry meterRegistry,
			IndexNowService indexNowService) {
		this(aggregatedDataRepository, uiConfig, verticalConfigService, meterRegistry, indexNowService,
				Clock.systemUTC());
	}

	/**
	 * Build the service with an explicit clock, which dates the offers (tests).
	 */
	SitemapGenerationService(ProductRepository aggregatedDataRepository, UiConfig uiConfig,
			VerticalsConfigService verticalConfigService, MeterRegistry meterRegistry,
			IndexNowService indexNowService, Clock clock) {
		this.clock = clock;
		this.indexNowService = indexNowService;
		this.aggregatedDataRepository = aggregatedDataRepository;
		this.verticalsConfigService = verticalConfigService;
		this.statsLogger = GenericFileLogger.initLogger("stats-sitemap", Level.INFO, uiConfig.logsFolder());
		this.uiConfig = uiConfig;
		this.meterRegistry = meterRegistry;
		this.successCounter = Counter.builder(METRIC_GENERATION).tag("result", "success")
				.description("Sitemap generation runs").register(meterRegistry);
		this.failureCounter = Counter.builder(METRIC_GENERATION).tag("result", "failure")
				.description("Sitemap generation runs").register(meterRegistry);
		Gauge.builder(METRIC_LAST_SUCCESS, lastSuccessEpochSeconds, AtomicLong::get)
				.description("Epoch second of the last successful sitemap generation")
				.baseUnit("seconds")
				.register(meterRegistry);
	}

	/**
	 * Verticals whose variants go to Google in this environment whatever {@code variants.google} of their YAML: their
	 * exact duplicates leave the sitemap, as the front-api points their canonical to their variant head (ADR 0031,
	 * § 6, GOU-5765). Must equal {@code variants.google-verticals} of the front-api, profile by profile.
	 *
	 * @param verticals vertical ids, empty by default
	 */
	@Value("${" + VariantLines.GOOGLE_VERTICALS_PROPERTY + ":}")
	void setGoogleVariantVerticals(Set<String> verticals) {
		this.googleVariantVerticals = verticals == null ? Set.of() : Set.copyOf(verticals);
	}

	/**
	 * Builds all sitemap files for every configured language, five minutes
	 * after startup and then every day.
	 *
	 * <p>Guarded by {@link AtomicBoolean}: if a previous run is still in progress
	 * the method returns immediately without starting a second generation.</p>
	 *
	 * <p>IndexNow is called last, once the files are written and the guard is released, for the editions whose files
	 * were all written by this run.</p>
	 *
	 * @return {@code true} when every file was written, {@code false} when a
	 *         file failed or a run was already in progress
	 */
	@Scheduled(initialDelay = 5, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
	public boolean generate() {
		if (!exportRunning.compareAndSet(false, true)) {
			LOGGER.warn("Sitemap generation already in progress, skipping");
			return false;
		}

		boolean success = true;
		List<String> generatedBaseUrls = new ArrayList<>();
		try {
			LOGGER.info("Starting sitemap generation");
			statsLogger.info("Starting sitemap generation");

			for (Map.Entry<String, String> e : uiConfig.getNamings().getBaseUrls().entrySet()) {
				if (generateLanguage(e.getKey(), e.getValue())) {
					generatedBaseUrls.add(e.getValue());
				} else {
					success = false;
				}
			}

			if (success) {
				successCounter.increment();
				lastSuccessEpochSeconds.set(Instant.now().getEpochSecond());
				statsLogger.info("Sitemap generated");
				LOGGER.info("Sitemap generated");
			} else {
				failureCounter.increment();
				statsLogger.error("Sitemap generation failed, previous files kept for the failed parts");
				LOGGER.error("Sitemap generation failed, previous files kept for the failed parts");
			}
		} catch (RuntimeException e) {
			failureCounter.increment();
			statsLogger.error("Sitemap generation failed: {}", e.getMessage());
			LOGGER.error("Sitemap generation failed", e);
			success = false;
		} finally {
			exportRunning.set(false);
		}
		generatedBaseUrls.forEach(indexNowService::send);
		return success;
	}

	/**
	 * The product pages that changed, entered or left the sitemap at the last generation of each edition whose
	 * product sitemap was written. An edition whose product sitemap failed keeps the result of its previous
	 * generation.
	 *
	 * @return the result per key of {@code namings.baseUrls}
	 */
	public Map<String, SitemapGenerationChanges> getLastGenerationChanges() {
		return Map.copyOf(lastGenerationChanges);
	}

	/**
	 * Writes every sitemap file of one language. A failing file is logged and
	 * keeps its previous version; the other files are still written.
	 *
	 * @param lang    language key of {@code namings.baseUrls}, also the folder name
	 * @param baseUrl site base URL for this language
	 * @return {@code true} when every file of the language was written
	 */
	private boolean generateLanguage(String lang, String baseUrl) {
		Edition edition = toEdition(lang);
		if (edition == null) {
			LOGGER.error("No edition for sitemap language '{}', sitemaps not generated", lang);
			return false;
		}
		boolean success = true;
		// Latest visible product change per vertical id, filled by the product pass and used as the
		// category pages' lastmod.
		Map<String, Date> verticalLastMods = new HashMap<>();

		try {
			writeProductPages(baseUrl, lang, edition, verticalLastMods);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Error while generating product sitemap for language {}", lang, e);
			success = false;
		}

		try {
			writeSitemap(addVerticalPages(baseUrl, edition, verticalLastMods), SITEMAP_NAME_VERTICAL_PAGES, lang);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Error while generating category sitemap for language {}", lang, e);
			success = false;
		}

		boolean hasDefaultGuides = false;
		try {
			// The guides without vertical are written for France
			hasDefaultGuides = edition == Edition.DEFAULT && addDefaultGuidePages(baseUrl, lang);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Error while generating default guides sitemap for language {}", lang, e);
			success = false;
		}

		try {
			SitemapIndexGenerator index = SitemapIndexGenerator.of(baseUrl + "sitemap/")
					.addPage(SITEMAP_NAME_VERTICAL_PAGES)
					.addPage(SITEMAP_NAME_PRODUCT_PAGES);
			if (hasDefaultGuides) {
				index = index.addPage(SITEMAP_NAME_DEFAULT_GUIDES);
			}
			writeSitemap(index, SITEMAP_NAME_INDEX, lang);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Error while generating sitemap index for language {}", lang, e);
			success = false;
		}
		return success;
	}

	/**
	 * Writes the product sitemap of one language.
	 *
	 * <p>Only indexable products of enabled verticals, not excluded, are
	 * listed: they meet the rule of the edition on the offers of its market
	 * ({@link ProductIndexability}, the rule the product page follows for its
	 * {@code noindex}, GOU-2705), and have a title in its language. The repository export is a
	 * pre-filter; the predicate decides. Before it, the duplicate pages of a
	 * vertical that enables {@code masterCanonical} are left out: their
	 * canonical is their master page ({@link ProductDuplicateGroups}, GOU-2733).
	 * Pages of disabled verticals are
	 * {@code noindex}, uncategorised products are not listed. Each URL is the
	 * base URL followed by {@link ProductCanonicalUrl#fullSlug}, the value the
	 * front-api exposes as {@code fullSlug}. {@code lastmod} is the date of the
	 * last change a visitor sees on the page ({@link SitemapLastModState}),
	 * omitted when unknown.</p>
	 *
	 * <p>The state is written after the sitemap only: a failed export leaves
	 * the previous state as it was. The changes are queued for IndexNow between
	 * the two: once the state is written, no generation finds them again.</p>
	 *
	 * @param baseUrl  site base URL for the target language
	 * @param language language key of {@code namings.baseUrls}
	 * @param edition  edition of the sitemap
	 * @param verticalLastMods receives, per vertical id, the latest visible change of its products
	 * @throws IOException when the file cannot be written
	 */
	private void writeProductPages(String baseUrl, String language, Edition edition, Map<String, Date> verticalLastMods)
			throws IOException {
		ProductIndexRule rule = uiConfig.getSitemapIndexRules().getOrDefault(edition, ProductIndexRule.defaultFor(edition));
		Set<String> paths = new LinkedHashSet<>();
		List<Observation> observed = new ArrayList<>();
		Set<String> exportedVerticals = new HashSet<>();
		long now = clock.millis();

		for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault(true)) {
			int verticalUrls = 0;
			int canonicalisedDuplicates = 0;
			try (Stream<Product> products = aggregatedDataRepository
					.exportVerticalForSitemap(vertical.getId(), edition.market(), currentMethodologyVersion(vertical),
							currentMethodologyRevision(vertical), cohortMarkets(vertical))) {
				// The exact duplicates of a smartphone line wait for the pages of the vertical: they leave the sitemap
				// for their head only when that head is in it (GOU-5765, GOU-5783)
				List<Product> duplicates = new ArrayList<>();
				Set<Long> listed = new HashSet<>();
				for (Product product : (Iterable<Product>) products::iterator) {
					// Single index rule: a duplicate page canonicalised to its master leaves the sitemap
					// (GOU-2733), otherwise D2 decides (GOU-2705)
					if (ProductDuplicateGroups.isCanonicalisedDuplicate(product, vertical, null)) {
						canonicalisedDuplicates++;
						continue;
					}
					if (VariantLines.variantHead(product, vertical, googleVariantVerticals) != null) {
						duplicates.add(product);
						continue;
					}
					if (addProductPage(product, vertical, rule, edition, now, paths, observed)) {
						listed.add(product.getId());
						verticalUrls++;
					}
				}
				for (Product product : duplicates) {
					if (VariantLines.isCanonicalisedVariant(product, vertical, googleVariantVerticals, listed::contains)) {
						canonicalisedDuplicates++;
					} else if (addProductPage(product, vertical, rule, edition, now, paths, observed)) {
						verticalUrls++;
					}
				}
			}
			exportedVerticals.add(vertical.getId());
			statsLogger.info("{} product URLs of vertical {} for language {}, {} duplicate pages canonicalised to their master left out",
					verticalUrls, vertical.getId(), language, canonicalisedDuplicates);
		}

		Path stateFile = stateFile(language);
		Outcome outcome = SitemapLastModState.update(readState(stateFile, language), observed, exportedVerticals, now);
		SitemapGenerator sitemap = SitemapGenerator.of(baseUrl);
		for (Observation observation : observed) {
			Long lastChange = outcome.lastChanges().get(observation.path());
			Date lastMod = lastChange == null ? null : new Date(lastChange);
			if (lastMod != null) {
				verticalLastMods.merge(observation.vertical(), lastMod, (a, b) -> a.after(b) ? a : b);
			}
			sitemap = sitemap.addPage(getWebPage(observation.path().substring(1), lastMod));
		}

		writeSitemap(sitemap, SITEMAP_NAME_PRODUCT_PAGES, language);
		SitemapGenerationChanges changes = new SitemapGenerationChanges(language, urls(baseUrl, outcome.changed()),
				urls(baseUrl, outcome.entered()), urls(baseUrl, outcome.exited()));
		indexNowService.enqueue(baseUrl, changes);
		outcome.state().write(stateFile);
		logChanges(language, outcome);
		lastGenerationChanges.put(language, changes);
		productUrlCounts.computeIfAbsent(language, this::registerProductUrlsGauge).set(paths.size());
		statsLogger.info("{} product URLs written for language {}", paths.size(), language);
	}

	/**
	 * Adds a product page to the sitemap when it is indexable in the edition (GOU-2705) and has a path not listed yet.
	 *
	 * @return whether the page was added
	 */
	private boolean addProductPage(Product product, VerticalConfig vertical, ProductIndexRule rule, Edition edition,
			long now, Set<String> paths, List<Observation> observed) {
		if (!ProductIndexability.isIndexable(product, vertical, rule, edition.market(), now, MAX_OFFER_AGE)
				|| !isTranslated(product, edition)) {
			return false;
		}
		String path = productPath(product, vertical, edition);
		if (path == null || !paths.add(path)) {
			return false;
		}
		LOGGER.debug("Adding product page to sitemap : {}", path);
		observed.add(new Observation(path, vertical.getId(),
				ProductPageFingerprint.of(product, vertical, edition, now, MAX_OFFER_AGE)));
		return true;
	}

	/**
	 * State file of an edition, outside the sitemap folder served to the public.
	 */
	private Path stateFile(String language) {
		return uiConfig.sitemapStateFolder().toPath().resolve(language + ".tsv");
	}

	/**
	 * The previous state of an edition, {@code null} when absent or unreadable: the pages are then recorded without
	 * a date.
	 */
	private SitemapLastModState readState(Path stateFile, String language) {
		try {
			SitemapLastModState state = SitemapLastModState.read(stateFile);
			if (state == null) {
				statsLogger.info("No sitemap state for language {}: product pages recorded without lastmod", language);
			}
			return state;
		} catch (IOException | RuntimeException e) {
			statsLogger.error("Unreadable sitemap state {} for language {}, product pages recorded without lastmod: {}",
					stateFile, language, e.getMessage());
			LOGGER.error("Unreadable sitemap state {} for language {}, product pages recorded without lastmod",
					stateFile, language, e);
			return null;
		}
	}

	/**
	 * Writes in {@code stats-sitemap} the pages changed per group, entered and left, per vertical: the proof that a
	 * {@code lastmod} follows a visible change. A vertical held by the massive exit guard is logged at ERROR.
	 */
	private void logChanges(String language, Outcome outcome) {
		outcome.reports().forEach((vertical, report) -> {
			if (report.held()) {
				statsLogger.error(
						"Sitemap lastmod of vertical {} for language {}: {} listed pages left at once, previous state kept",
						vertical, language, report.heldExits());
				LOGGER.error("Sitemap lastmod of vertical {} for language {}: {} listed pages left at once, previous state kept",
						vertical, language, report.heldExits());
				return;
			}
			statsLogger.info("Sitemap lastmod of vertical {} for language {}: {} pages changed ({}), {} entered, {} exited",
					vertical, language, report.changed(), causes(report), report.entered(), report.exited());
		});
		statsLogger.info("Sitemap lastmod for language {}: {} pages changed, {} entered, {} exited{}", language,
				outcome.changed().size(), outcome.entered().size(), outcome.exited().size(),
				outcome.baseline() ? ", first generation without dates" : "");
	}

	private static String causes(VerticalReport report) {
		List<String> causes = new ArrayList<>();
		for (Group group : Group.values()) {
			causes.add(group.label() + " " + report.changedByGroup().getOrDefault(group, 0));
		}
		return String.join(", ", causes);
	}

	private static List<String> urls(String baseUrl, List<String> paths) {
		String origin = StringUtils.removeEnd(baseUrl, "/");
		return paths.stream().map(path -> origin + path).toList();
	}

	/**
	 * The default edition is the language the catalogue is written in. Elsewhere the page needs its title in the
	 * edition's language, as {@code EditionIndexingService} of front-api requires; its URL is checked by
	 * {@link #productPath}.
	 */
	private static boolean isTranslated(Product product, Edition edition) {
		return edition == Edition.DEFAULT || product.getNames() != null
				&& StringUtils.isNotBlank(edition.localise(product.getNames().getPageTitle()));
	}

	/**
	 * The vertical's effective ImpactScore methodology version, environment override included: the sitemap keeps the
	 * impact scores the site shows, those that version accepts ({@link ImpactScoreConfig#currentMethodologyVersions(int)},
	 * design {@code docs/impactscore/v2-design.md}, 4.2).
	 *
	 * @param vertical enabled vertical
	 * @return the effective version, 1 without ImpactScore configuration
	 */
	static int currentMethodologyVersion(VerticalConfig vertical) {
		ImpactScoreConfig impactScoreConfig = vertical.getImpactScoreConfig();
		return impactScoreConfig == null ? ImpactScoreConfig.METHODOLOGY_V1
				: impactScoreConfig.effectiveMethodologyVersion();
	}

	/**
	 * The vertical's matrix fingerprint: without offers, the sitemap keeps the impact scores of that revision only
	 * (GOU-4734).
	 *
	 * @param vertical enabled vertical
	 * @return the revision, {@code null} for no revision rule: without ImpactScore configuration, or when the batch also
	 *         scores the products without offers ({@link ImpactScoreConfig#requiredRevisionWithoutOffers()})
	 */
	static String currentMethodologyRevision(VerticalConfig vertical) {
		ImpactScoreConfig impactScoreConfig = vertical.getImpactScoreConfig();
		return impactScoreConfig == null ? null : impactScoreConfig.requiredRevisionWithoutOffers();
	}

	/**
	 * Markets whose offers keep the vertical's products in the ImpactScore cohort (GOU-4375), France alone without
	 * ImpactScore configuration.
	 */
	private static Set<Market> cohortMarkets(VerticalConfig vertical) {
		ImpactScoreConfig impactScoreConfig = vertical.getImpactScoreConfig();
		return impactScoreConfig == null ? Set.of(Market.FR) : impactScoreConfig.getCohortMarkets();
	}

	/**
	 * Canonical path of a product in the sitemap, or {@code null} when the
	 * product must not be listed.
	 *
	 * @param product        exported product
	 * @param vertical       enabled vertical the product was exported from
	 * @param edition        edition of the sitemap
	 * @return canonical path starting with a slash, or {@code null}
	 */
	static String productPath(Product product, VerticalConfig vertical, Edition edition) {
		if (product == null || !vertical.getId().equals(product.getVertical())) {
			return null;
		}
		String path = ProductCanonicalUrl.fullSlug(product, vertical, edition);
		if (path == null) {
			return null;
		}
		// A slug made of the GTIN alone (no name part, GOU-4310) is not a product URL of the site: the
		// frontend route requires "<gtin>-<name>" and answers 404, so such a page is not listed.
		String slug = path.substring(path.lastIndexOf('/') + 1);
		return BARE_GTIN_SLUG.matcher(slug).matches() ? null : path;
	}

	/**
	 * Maps a {@code namings.baseUrls} key to an edition, by its tag ({@code fr-BE}) or its language ({@code fr}). A
	 * language alone is the first edition that opened in it: {@code fr} is {@code fr-FR}, never {@code fr-BE}.
	 *
	 * @param language language key
	 * @return edition, or {@code null} when none matches
	 */
	static Edition toEdition(String language) {
		return Arrays.stream(Edition.values())
				.filter(edition -> edition.language().equalsIgnoreCase(language) || edition.tag().equalsIgnoreCase(language))
				.findFirst().orElse(null);
	}

	private AtomicLong registerProductUrlsGauge(String language) {
		AtomicLong count = new AtomicLong();
		Gauge.builder(METRIC_PRODUCT_URLS, count, AtomicLong::get)
				.description("URLs written in the last product sitemap")
				.tag("language", language)
				.register(meterRegistry);
		return count;
	}

	/**
	 * Adds vertical landing pages, sub-category pages, and vertical-specific
	 * editorial pages to the category sitemap.
	 *
	 * <p>Only the pages that list products (vertical home, sub-categories) carry
	 * the latest visible change of the vertical's products as {@code lastmod},
	 * none while no date is known. A guide
	 * carries the {@code updatedAt} (or {@code date}) of its front-matter, and no
	 * {@code lastmod} without one; the Impact Score page and the editorial pages
	 * carry none, as their content does not follow the products (GOU-4453).</p>
	 *
	 * <p>Sub-categories include both those defined inline in the vertical YAML
	 * and those auto-generated from
	 * {@code classpath*:categories/<vertical>/*.yml}, both are available via
	 * {@link VerticalConfig#getSubCategories()}.</p>
	 *
	 * <p>An edition other than the default one lists the verticals and the
	 * sub-categories translated in its language, its own guides, and no
	 * editorial page: they are written for France.</p>
	 *
	 * @param baseUrl  site base URL for the target language
	 * @param edition  edition of the sitemap
	 * @param verticalLastMods latest visible product change per vertical id, {@code lastmod} of its pages
	 * @return the category sitemap
	 */
	private SitemapGenerator addVerticalPages(String baseUrl, Edition edition, Map<String, Date> verticalLastMods) {
		SitemapGenerator sitemap = SitemapGenerator.of(baseUrl);
		for (VerticalConfig v : verticalsConfigService.getConfigsWithoutDefault(true)) {
			if (edition != Edition.DEFAULT && !v.isTranslatedIn(edition)) {
				continue;
			}
			ProductI18nElements i18n = edition.localise(v.getI18n());
			Date lastMod = verticalLastMods.get(v.getId());

			// Vertical home page
			sitemap = sitemap.addPage(getWebPage(baseUrl + i18n.getVerticalHomeUrl(), lastMod));

			// Impact Score method page of the vertical (rendered by app/pages/[categorySlug]/ecoscore.vue)
			sitemap = sitemap.addPage(getWebPage(baseUrl + i18n.getVerticalHomeUrl() + "/" + ECOSCORE_SEGMENTS.get(edition.language()), null));

			// Sub-category pages (inline + auto-generated from categories/*.yml)
			for (VerticalSubCategory subCategory : v.getSubCategories()) {
				String subCategorySlug = edition.localise(subCategory.getSlug());
				if (StringUtils.isBlank(subCategorySlug) || !isTranslated(subCategory, edition)) {
					continue;
				}
				String url = baseUrl + i18n.getVerticalHomeUrl() + "/" + subCategorySlug;
				LOGGER.debug("Adding sub-category page to sitemap : {}", url);
				sitemap = sitemap.addPage(getWebPage(url, lastMod));
			}

			// Buying guide pages discovered from guides/{vertical-id}/
			for (BuyingGuide guide : v.guides(edition)) {
				String url = baseUrl + i18n.getVerticalHomeUrl() + "/" + guide.slug();
				LOGGER.debug("Adding guide page to sitemap : {}", url);
				sitemap = sitemap.addPage(getWebPage(url, toDate(guide.lastModified())));
			}

			// Vertical-specific editorial pages (rendered by CategoryPage.vue /
			// CategoryFiltersSidebar.vue from VerticalConfig i18n, no longer XWiki-backed)
			for (WikiPageConfig wikiPage : edition == Edition.DEFAULT ? i18n.getWikiPages() : List.<WikiPageConfig>of()) {
				String url = baseUrl + i18n.getVerticalHomeUrl() + "/" + wikiPage.getVerticalUrl();
				LOGGER.debug("Adding to sitemap : {}", url);
				sitemap = sitemap.addPage(getWebPage(url, null));
			}
		}
		return sitemap;
	}

	private static boolean isTranslated(VerticalSubCategory subCategory, Edition edition) {
		return edition == Edition.DEFAULT
				|| Stream.of(subCategory.getH1Title(), subCategory.getMetaTitle(), subCategory.getMetaDescription())
						.map(edition::localise).noneMatch(StringUtils::isBlank);
	}

	/**
	 * Adds non-vertical buying guides (stored under {@code guides/default/}) to the
	 * dedicated {@code guides.xml} sitemap, served at {@code /guides/{slug}}.
	 *
	 * <p>{@code guides/default/} is empty today, so the file is not written and
	 * the frontend does not list it in its sitemap index.</p>
	 *
	 * @param baseUrl  site base URL for the target language
	 * @param language language key of {@code namings.baseUrls}
	 * @return {@code true} if at least one guide was written, {@code false} if skipped
	 * @throws IOException when the file cannot be written
	 */
	private boolean addDefaultGuidePages(String baseUrl, String language) throws IOException {
		List<BuyingGuide> guides = verticalsConfigService.getDefaultGuides();
		if (guides.isEmpty()) {
			return false;
		}

		SitemapGenerator sitemap = SitemapGenerator.of(baseUrl);
		for (BuyingGuide guide : guides) {
			String url = baseUrl + "guides/" + guide.slug();
			LOGGER.debug("Adding default guide page to sitemap : {}", url);
			sitemap = sitemap.addPage(getWebPage(url, toDate(guide.lastModified())));
		}

		writeSitemap(sitemap, SITEMAP_NAME_DEFAULT_GUIDES, language);
		return true;
	}

	private void writeSitemap(AbstractGenerator<?> generator, String name, String language) throws IOException {
		writeAtomically(getSitemapFile(name, language).toPath(), generator.toString());
	}

	/**
	 * Writes a file atomically: the text goes to a hidden temporary file in
	 * the same folder, which is then moved over the target. Readers see either
	 * the previous complete file or the new complete file.
	 *
	 * @param target  file to write, in an existing folder
	 * @param content text of the file
	 * @throws IOException when the file cannot be written or moved
	 */
	static void writeAtomically(Path target, String content) throws IOException {
		// Not Files.createTempFile: it creates owner-only files, and the frontend
		// process reads the sitemaps. The name is fixed: callers never write the
		// same target at the same time (run guard, IndexNowService file lock).
		Path tmp = target.resolveSibling("." + target.getFileName() + ".tmp");
		try {
			Files.writeString(tmp, content, StandardCharsets.UTF_8);
			try {
				Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(tmp);
		}
	}

	/**
	 * Returns a {@link File} handle for the given sitemap name under the
	 * language-specific subfolder, creating intermediate directories as needed.
	 *
	 * @param name     sitemap file name (e.g. {@code "product-pages.xml"})
	 * @param language language key of {@code namings.baseUrls}, used as subfolder name
	 * @return the target {@link File}
	 */
	public File getSitemapFile(String name, String language) {
		try {
			Files.createDirectories(Path.of(uiConfig.siteMapFolder().getAbsolutePath() + "/" + language + "/"));
		} catch (IOException e) {
			LOGGER.error("Error while creating sitemap folder", e);
		}
		return new File(uiConfig.siteMapFolder().getAbsolutePath() + "/" + language + "/" + name);
	}

	/**
	 * Builds a {@link WebPage} with an optional last-modification date. No
	 * {@code changefreq} nor {@code priority}: they were uniform and search engines ignore them.
	 *
	 * @param path    page path relative to the base URL
	 * @param lastMod last modification date, or {@code null} to omit the field
	 * @return configured {@link WebPage}
	 */
	/**
	 * A calendar date as the start of that day in the JVM time zone, which the
	 * sitemap writes as the bare date ({@code 2026-11-19}).
	 *
	 * @param date calendar date, or {@code null}
	 * @return the date, or {@code null}
	 */
	static Date toDate(LocalDate date) {
		return date == null ? null : Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant());
	}

	private WebPage getWebPage(String path, Date lastMod) {
		WebPage w = WebPage.of(path);
		if (lastMod != null) {
			w.setLastMod(lastMod);
		}
		return w;
	}
}
