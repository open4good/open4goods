package org.open4goods.services.feedservice.service;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.text.ParseException;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.config.yml.datasource.FeedFormat;
import org.open4goods.commons.helper.InStockParser;
import org.open4goods.commons.helper.ProductConditionParser;
import org.open4goods.commons.helper.ResourceHelper;
import org.open4goods.commons.helper.ShippingCostParser;
import org.open4goods.commons.helper.ShippingTimeParser;
import org.open4goods.commons.helper.StockQuantityParser;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.rating.Rating;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.util.ManufacturerPartNumbers;
import org.open4goods.services.feedservice.config.FeedIndexingProperties.PresumedStock;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
import org.open4goods.services.remotefilecaching.service.DownloadCancellation;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.databind.MappingIterator;
import tools.jackson.databind.ObjectReader;
import tools.jackson.dataformat.csv.CsvMapper;
import tools.jackson.dataformat.csv.CsvReadFeature;
import tools.jackson.dataformat.csv.CsvSchema;


/**
 * Worker thread that continuously dequeues {@link DataSourceProperties} entries from
 * the {@link FeedIndexingService} queue, downloads the remote CSV file, detects its
 * dialect, and indexes each row as a {@link org.open4goods.model.datafragment.DataFragment}.
 * An XML feed ({@link FeedFormat#XML}) is read by {@link XmlFeedReader}, whose products become
 * rows with the same column mapping.
 *
 * <p>One worker processes one feed at a time. Multiple workers run in parallel, one per
 * configured thread in {@link org.open4goods.services.feedservice.config.FeedIndexingProperties#getConcurrentFetcherTask()}.
 *
 * <p>The lenient {@link #CSV_MAPPER} tolerates trailing columns and missing columns so that a
 * single malformed row does not abort the whole feed. Dialect (separator, quote) is
 * auto-detected by {@link CsvDialectDetector} and may be overridden
 * per-datasource in YAML.
 *
 * <p>An error, {@link Error} included, ends the import of the feed with a {@code Critical exception} line in the feed
 * log and never stops the worker. An import cut by the api shutdown is logged by
 * {@link #logImportInterruptedByShutdown()} (GOU-3118).
 *
 * <p>When enabled, the file of the next feed URL is downloaded while the current one is processed, one file ahead at
 * most (GOU-5247, {@link NextFeedFile}). Files are still processed one at a time, in the same order.
 *
 * @author goulven
 */
public class FeedIndexingWorker implements Runnable {

	private static final Logger logger = LoggerFactory.getLogger(FeedIndexingWorker.class);

	/**
	 * Lenient CSV mapper shared across all worker instances (CsvMapper is thread-safe after
	 * construction). IGNORE_TRAILING_UNMAPPABLE silently drops extra columns instead of throwing
	 * CsvReadException, recovering rows that the dialect detector might still mis-parse.
	 * INSERT_NULLS_FOR_MISSING_COLUMNS fills short rows rather than failing.
	 * SKIP_EMPTY_LINES avoids NPE on blank lines at end-of-file.
	 */
	private static final CsvMapper CSV_MAPPER = CsvMapper.builder()
	        .enable(CsvReadFeature.SKIP_EMPTY_LINES)
	        .enable(CsvReadFeature.IGNORE_TRAILING_UNMAPPABLE)
	        .enable(CsvReadFeature.INSERT_NULLS_FOR_MISSING_COLUMNS)
	        .enable(CsvReadFeature.TRIM_SPACES)
	        .build();

	private static final String CLASSPATH_PREFIX = "classpath:";

	// Default columns; a source can declare its own
	static final List<String> DEFAULT_URL_COLUMNS = List.of(
	        "product_url",
	        "product URL",
	        "product page URL",
	        "page url",
	        "url",
	        "URL",
	        "link",
	        "aw_deep_link",
	        "merchant_deep_link",
	        "productURL",
	        "url_product",
	        "URL produit",
	        "URL page produit",
	        "URLproduit",
	        "urlficheproduit");

	static final List<String> DEFAULT_AFFILIATED_URL_COLUMNS = List.of(
	        "tracking_url",
	        "tracked_url",
	        "tracking link",
	        "affiliated_url",
	        "affiliate_url",
	        "aw_deep_link",
	        "deep_link",
	        "link",
	        "productURL",
	        "URL produit",
	        "URL page produit",
	        "URLproduit",
	        "urlficheproduit");

	private static final List<String> DEFAULT_NAME_COLUMNS = List.of(
	        "product_name",
	        "product name",
	        "name of the product",
	        "name",
	        "title",
	        "nomproduit",
	        "nom usuel du produit",
	        "Nom",
	        "Désignation",
	        "designation",
	        // Shopify export without a usual name column: SEO title of the product, empty on some rows (GOU-5020)
	        "Metafield: title_tag [string]");

	static final List<String> DEFAULT_PRICE_COLUMNS = List.of(
	        "price",
	        "Price",
	        "current price",
	        "Current price",
	        "Prix actuel",
	        "Prix actuel TTC",
	        "prix actuel",
	        "prix actuel ttc",
	        "prix actuel TTC du produit",
	        "product_price",
	        "sale_price",
	        "search_price",
	        "price_vat_inc",
	        "base_price",
	        "prix",
	        "prix ttc",
	        "prix_ttc",
	        "prix barré",
	        "prix barre",
	        "prix barré TTC",
	        "Prix barré TTC",
	        "prix barré TTC du produit",
	        "prix barre TTC du produit",
	        "StrikePrice",
	        // Shopify product export (Concept Usine, GOU-4853)
	        "Variant Price");

	private static final List<String> DEFAULT_DESCRIPTION_COLUMNS = List.of(
	        "description",
	        "short_description",
	        "short description",
	        "long_description",
	        "long description",
	        "product_description",
	        "product description",
	        "product_short_description",
	        "product short description",
	        "descriptif");

	static final List<String> DEFAULT_IMAGE_COLUMNS = List.of(
	        "image",
	        "Image",
	        "image_url",
	        "image URL",
	        "Image URL",
	        "big image",
	        "URL related to the big image",
	        "large_image",
	        "large image",
	        "product_image",
	        "product image",
	        "picture",
	        "picture_url",
	        "aw_image_url",
	        "merchant_image_url",
	        "url_image",
	        "URL image",
	        "URL image produit",
	        "URL image grande",
	        "URL image moyenne",
	        "URL image petite",
	        "urlimageoriginal");

	private static final List<String> DEFAULT_PRODUCT_STATE_COLUMNS = List.of(
	        "condition",
	        "product condition",
	        "item condition",
	        "state",
	        "etat",
	        "état",
	        "etat produit",
	        "état produit");

	static final List<String> DEFAULT_IN_STOCK_COLUMNS = List.of(
	        "availability",
	        "Availability",
	        "product availability",
	        "stock indicator",
	        "StockIndicator",
	        "stock status",
	        "Stock status",
	        "stock_status",
	        "in_stock",
	        "indicateur de stock",
	        "Indicateur de stock",
	        "disponibilite",
	        "disponibilité",
	        "stock");

	/** Also read as "Pre Order" or "preorder", see {@link #comparableCsvHeader}. */
	static final String PRE_ORDER_COLUMN = "pre_order";
	private static final Set<String> PRE_ORDER_VALUES = Set.of("1", "true", "yes");

	static final List<String> DEFAULT_QUANTITY_IN_STOCK_COLUMNS = List.of(
	        "quantity",
	        "quantity_in_stock",
	        "stock quantity",
	        "stock_quantity",
	        "stock qty",
	        "qty",
	        "indicateur de stock",
	        "Indicateur de stock",
	        "available quantity");

	private static final List<String> DEFAULT_SHIPPING_COST_COLUMNS = List.of(
	        "shipping costs",
	        "shipping cost",
	        "shipping_cost",
	        "delivery cost",
	        "delivery_cost",
	        "frais de port",
	        "frais de port ttc",
	        "frais de livraison");

	private static final List<String> DEFAULT_SHIPPING_TIME_COLUMNS = List.of(
	        "shipping time",
	        "shipping_time",
	        "delivery time",
	        "delivery delay",
	        "delivery_time",
	        "delais de livraison",
	        "délais de livraison",
	        "délai de livraison",
	        "Délai de livraison");

	/**
	 * Fallback columns per referentiel key, read when the datasource mapping gives no value. The BRAND list must
	 * hold no retailer column: Awin's {@code merchant_name} is the advertiser ("ManoMano FR"), so a row with an
	 * empty brand would take the shop name as brand (GOU-2991).
	 */
	private static final Map<ReferentielKey, List<String>> DEFAULT_REFERENTIEL_COLUMNS = Map.of(
	        ReferentielKey.GTIN, List.of("EAN or ISBN", "EAN", "ISBN", "gtin", "GTIN", "ean", "ean13", "EAN13",
	                "barcode", "product_GTIN", "upc", "codebarre", "Code barre",
	                // Shopify product export: the header changed from plural to singular between two reads (GOU-4853)
	                "Variant Barcode", "Variant Barcodes"),
	        ReferentielKey.BRAND, List.of("brand", "Brand", "brand name", "Brand name", "brand_name", "manufacturer",
	                "Manufacturer", "manufacturer name", "Marque", "marque"),
	        ReferentielKey.MODEL, List.of("manufacturer reference", "Manufacturer reference", "internal reference",
	                "Internal reference", "model", "Model", "reference", "product_reference", "mpn", "MPN",
	                "model_number", "product_model", "Référence fabricant", "reference fabriquant",
	                "référence fabricant", "Référence interne", "reference interne"));

	private static final List<String> DEFAULT_MPN_COLUMNS = List.of("manufacturer reference", "Manufacturer reference",
	        "mpn", "MPN", "model_number", "product_model", "reference", "Référence fabricant",
	        "reference fabriquant", "référence fabricant");

	private static final List<String> DEFAULT_SKU_COLUMNS = List.of("sku", "SKU", "internal reference", "Internal reference",
	        "merchant_product_id", "aw_product_id", "Référence interne", "reference interne", "ID");

	/** The service used to "atomically" fetch and store / update DataFragments **/
	private final FeedIndexingService csvService;
	private final DataFragmentIndexer dataFragmentIndexer;

	private final DataFragmentCompletionService completionService;	
	private final RemoteFileCachingService remoteFileCachingService;

	/**
	 * The duration of the worker thread pause when nothing to get from the queue
	 **/
	private final int pauseDuration;

	private String logsFolder;

	/**
	 * State flag
	 */
//	private volatile boolean stop;

	/**
	 * Lines read and offers indexed of the current feed url. Written by the worker thread only, read by the api
	 * shutdown thread ({@link #logImportInterruptedByShutdown()}).
	 */
	private volatile long linesRead;
	private volatile long offersIndexed;

	/** Read of the feed URL in progress, {@code null} between reads and once its end is reported (GOU-4801). */
	private final AtomicReference<CurrentRead> currentRead = new AtomicReference<>();

	/**
	 * Per-worker cache that maps config column-name → actual CSV header key for the current URL.
	 * Cleared between URLs. Accessed only by the owning worker thread — plain HashMap is
	 * sufficient and avoids CAS overhead.
	 */
	private final Map<String, String> resolvedKeysCache = new java.util.HashMap<>();

	/** Compiled {@link CsvDataSourceProperties#getTrackedUrlPattern()} regular expressions, by source. */
	private static final Map<String, Pattern> TRACKED_URL_PATTERNS = new ConcurrentHashMap<>();

	/** Lines of the current feed url whose untracked url was rewritten with the tracking link template. */
	private int trackingRewrittenItems;

	/** Distinct unknown condition labels met in the current feed url, kept for the one-line skip summary. */
	private final Set<String> unknownConditionSamples = new LinkedHashSet<>();

	/** Distinct foreign currencies met in the current feed url, kept for the one-line skip summary. */
	private final Set<String> foreignCurrencySamples = new LinkedHashSet<>();

	/** Maximum number of distinct labels quoted in a skip summary. */
	private static final int MAX_SAMPLES = 5;

	/** Maximum length of the column names written in the log line of a row without price. */
	private static final int MAX_LOGGED_COLUMNS_LENGTH = 500;

	/** Offers of the current feed url skipped because their condition is present but not recognised. */
	private int unknownConditionItems;

	/** Offers of the current feed url skipped because their price is not in the datasource currency. */
	private int foreignCurrencyItems;

	/** Offers of the current feed url given OCCASION from the {@code utm_campaign} of their url. */
	private int occasionFromUtmItems;

	/** Offers of the current feed url given REFURBISHED from their name. */
	private int refurbishedFromNameItems;

	/** Offers of the current feed url whose line says NEW but whose name announces a refurbished item: REFURBISHED. */
	private int refurbishedOverNewStateItems;

	/** Currency columns of the feeds that carry one. */
	private static final List<String> DEFAULT_CURRENCY_COLUMNS = List.of("currency", "currency_code", "devise");

	/** Historic ISO 4217 codes replaced by the euro. */
	private static final Set<String> EURO_REPLACED_CODES = Set.of("FRF", "DEM", "ITL", "ESP", "BEF", "NLG", "ATS", "PTE",
			"FIM", "IEP", "GRD", "LUF", "CYP", "MTL", "SKK", "SIT", "EEK", "LVL", "LTL", "HRK", "BGN");

	/** Active ISO 4217 codes (no-fraction codes such as XXX and {@link #EURO_REPLACED_CODES} excluded). */
	private static final Set<String> ISO_CURRENCY_CODES = java.util.Currency.getAvailableCurrencies().stream()
			.map(java.util.Currency::getCurrencyCode)
			// Codes without fraction digits (XXX, XTS, XAU, XAG...) are test/metal/fund codes, the others were replaced
			// by the euro: filler values. XPF, XOF, XAF, XCD are real currencies.
			.filter(code -> java.util.Currency.getInstance(code).getDefaultFractionDigits() >= 0
					&& !EURO_REPLACED_CODES.contains(code))
			.collect(Collectors.toUnmodifiableSet());

	/** Symbols of currencies other than the euro found in price texts. */
	private static final Map<String, String> CURRENCY_SYMBOLS = Map.of("$", "USD", "\u00a3", "GBP", "\u00a5", "JPY");

	/** A currency code or symbol in an upper case price text. */
	private static final Pattern CURRENCY_IN_TEXT = Pattern.compile("(?<![A-Z])[A-Z]{3}(?![A-Z])|[$\u00a3\u00a5]");

	/** Generic hint: a campaign name that announces used goods (see {@link UsedKeywordMatcher}). */
	private UsedKeywordMatcher usedKeywordMatcher = new UsedKeywordMatcher(UsedKeywordMatcher.DEFAULT_KEYWORDS);

	/** Overrides the used-goods keywords applied to the {@code utm_campaign} of offer urls. */
	void setUsedKeywordMatcher(UsedKeywordMatcher usedKeywordMatcher) {
		this.usedKeywordMatcher = usedKeywordMatcher;
	}

	/**
	 * Base of the offers skipped at ingestion: {@link UnknownConditionException} (a condition that is present but not
	 * a known one) and {@link ForeignCurrencyException} (a price in another currency than its market). A
	 * skipped offer never reaches the completion service, which would give it the datasource default condition or
	 * currency. No stack trace: feeds have millions of lines.
	 */
	static class SkippedOfferException extends ValidationException {

		private static final long serialVersionUID = 1L;

		SkippedOfferException(String message) {
			super(message);
		}

		@Override
		public synchronized Throwable fillInStackTrace() {
			return this;
		}
	}

	/** Raised when an offer is priced in another currency than its market: no conversion exists (ADR 0025). */
	static final class ForeignCurrencyException extends SkippedOfferException {

		private static final long serialVersionUID = 1L;

		private final String currency;

		ForeignCurrencyException(String currency) {
			super("Foreign currency : " + currency);
			this.currency = currency;
		}

		String currency() {
			return currency;
		}
	}

	/** Raised when an offer states an unknown condition. */
	static final class UnknownConditionException extends SkippedOfferException {

		private static final long serialVersionUID = 1L;

		private final String conditionLabel;

		UnknownConditionException(String label) {
			super("Unknown product condition : " + label);
			this.conditionLabel = label;
		}

		String conditionLabel() {
			return conditionLabel;
		}
	}

	/** Lines of the current feed url rejected because their url is untracked and no tracking link template applies. */
	private int untrackedRejectedItems;

	/** True to download the next file while the current one is processed (GOU-5247). */
	private final boolean downloadAhead;

	/**
	 * The only file downloaded ahead, {@code null} when there is none. Written by the worker, read by the api shutdown.
	 * It stays here until the worker has the file, so that the shutdown also stops a download the worker waits for.
	 */
	private volatile NextFeedFile nextFile;

	/** Stops the download made by the worker itself, {@code null} outside such a download (GOU-5870). */
	private volatile DownloadCancellation currentDownload;

	/**
	 * Global cache shared across all worker threads: raw CSV header → comparable (lower-case,
	 * accent-stripped, alphanumeric-only) form.
	 */
	private static final Map<String, String> COMPARABLE_HEADER_CACHE = new ConcurrentHashMap<>();

	/** Matches Unicode combining diacritics (used in NFD-based accent stripping). */
	private static final java.util.regex.Pattern DIACRITIC_PATTERN = java.util.regex.Pattern.compile("\\p{M}");


	/** Matches any character that is not a lower-case ASCII letter or digit. */
	private static final java.util.regex.Pattern NON_ALPHANUM_PATTERN = java.util.regex.Pattern.compile("[^a-z0-9]");

	/** Comparable header form of the attribute names that hold the condition of an item. */
	private static final Set<String> CONDITION_ATTRIBUTE_NAMES = Stream.of("condition", "etat", "etat produit",
			"product condition", "item condition").map(FeedIndexingWorker::comparableCsvHeader)
			.collect(Collectors.toUnmodifiableSet());

	/**
	 * Constructor
	 * 
	 * @param csvService
	 * @param toConsole
	 * @param dequeuePageSize
	 */
	public FeedIndexingWorker(final FeedIndexingService csvService, DataFragmentCompletionService completionService, DataFragmentIndexer dataFragmentIndexer, final int pauseDuration,
			String logsFolder, RemoteFileCachingService remoteFileCachingService) {
		this(csvService, completionService, dataFragmentIndexer, pauseDuration, logsFolder, remoteFileCachingService, false);
	}

	/**
	 * @param downloadAhead true to download the next file while the current one is processed (GOU-5247)
	 */
	FeedIndexingWorker(final FeedIndexingService csvService, DataFragmentCompletionService completionService, DataFragmentIndexer dataFragmentIndexer, final int pauseDuration,
			String logsFolder, RemoteFileCachingService remoteFileCachingService, boolean downloadAhead) {
		this.downloadAhead = downloadAhead;
		this.csvService = csvService;
		this.pauseDuration = pauseDuration;
		this.completionService = completionService;
		this.dataFragmentIndexer = dataFragmentIndexer;
		this.logsFolder = logsFolder;
		this.remoteFileCachingService = remoteFileCachingService;
	}

	@Override
	public void run() {
		while (true) {
			try {
				if (csvService.isStopping()) {
					// The api stops: no new feed is read (GOU-4801)
					logger.info("Api shutdown: the feed indexing worker stops");
					return;
				}
				if (!csvService.isQueueEmpty()) {
					// There is data to consume and queue consummation is enabled

					FeedIndexingService.QueuedFeed feed = csvService.take();
					DataSourceProperties ds = feed.datasource();
					try {
						if (csvService.isStopping()) {
							continue;
						}
						logger.info("will index {}", ds.getDatasourceConfigName());
						fetch(ds, feed.passStartedAt());
						logger.info("indexed {}", ds.getDatasourceConfigName());
					} finally {
						discardNextFileOf(ds);
						csvService.ended(feed);
					}

				} else {
					try {
						logger.debug("No DataFragments to dequeue. Will sleep {}ms", pauseDuration);
						Thread.sleep(pauseDuration);
					} catch (final InterruptedException e) {
					}
				}
			} catch (final Exception | Error e) {
				// An Error must not end the worker thread: the next feeds would never be imported
				logger.error("Error while dequeing DataFragments", e);
			}
		}
	}

	/** Reads the feeds of a datasource outside a feed pass. */
	public void fetch(DataSourceProperties dsProperties) {
		fetch(dsProperties, null);
	}

	/**
	 * Reads the feeds of a datasource.
	 *
	 * @param passStartedAt start of the feed pass that queued it, {@code null} outside a pass (GOU-4952)
	 */
	void fetch(DataSourceProperties dsProperties, Long passStartedAt) {
		String safeName = safeName(dsProperties);
		Logger dedicatedLogger = csvService.createDatasourceLogger(safeName, dsProperties, logsFolder + "/feeds/");
		String dsConfName = dsProperties.getDatasourceConfigName();
		final CsvDataSourceProperties config = dsProperties.getCsvDatasource();
		Set<String> urls = config.getDatasourceUrls();
		dedicatedLogger.warn("STARTING FEED INDEXING OF {} - {} - urls={}", feedLogToken(dsProperties, urls), dsProperties,
				urls.stream().map(FeedIndexingWorker::loggableFeedUrl).toList());

		if (urls.size() == 0) {
			// Triggering healthcheck down in the CsvService
			csvService.incrementFeedNoUrls();
			logger.error("No url's defined for datasource {}",dsProperties.getDatasourceConfigName());
			dedicatedLogger.error("No url's defined for datasource {}",dsProperties.getDatasourceConfigName());
			
		}
		
		List<String> orderedUrls = urlsToRead(dsProperties, passStartedAt);
		if (orderedUrls.size() < urls.size()) {
			dedicatedLogger.warn("{} of {} urls already read by this pass before the api stopped: not read again",
					urls.size() - orderedUrls.size(), urls.size());
		}
		for (int urlIndex = 0; urlIndex < orderedUrls.size(); urlIndex++) {
			if (csvService.isStopping()) {
				// The next URL is not read, so not reported to the read journal
				break;
			}
			String url = orderedUrls.get(urlIndex);
			resolvedKeysCache.clear();
			trackingRewrittenItems = 0;
			unknownConditionSamples.clear();
			foreignCurrencySamples.clear();
			unknownConditionItems = 0;
			foreignCurrencyItems = 0;
			occasionFromUtmItems = 0;
			refurbishedFromNameItems = 0;
			refurbishedOverNewStateItems = 0;
			untrackedRejectedItems = 0;
			// Feed URLs can carry API keys (Awin, Effinity): logs and health details only use this label
			String feedLabel = loggableFeedUrl(url);
			dedicatedLogger.warn("STARTING FEED URL {} - {}", feedLabel, dsProperties);
			linesRead = 0;
			offersIndexed = 0;
			NextFeedFile ahead = nextFileFor(dsProperties, url);
			// Start of the download, even made ahead: the read gives the picture of the feed at this date (GOU-5247)
			long startedAt = ahead == null ? System.currentTimeMillis() : ahead.startedAt();
			long fetchStart = System.nanoTime();
			long fileReady = 0;
			long aheadDownloadMs = 0;

			int okItems = 0;
			int validationFailedItems = 0;
			int errorItems = 0;

			FeedRows rows = null;
			File destFile = null;
			boolean xmlFeed = config.getFeedFormat() == FeedFormat.XML;
			boolean xmlColumnsLogged = false;
			// Read journal (GOU-4801): FAILED unless the file is read to its end
			CurrentRead read = new CurrentRead(FeedKeys.fromLabel(dsConfName, feedLabel), startedAt,
					dsConfName + " - " + feedLabel, dedicatedLogger);
			currentRead.set(read);
			csvService.feedReadStarted(read.feedKey(), dsConfName, read.startedAt(), passStartedAt, dsProperties.getImportedAt());
			// Presumed stock (GOU-5306), judged on the previous OK read of this feed
			PresumedStock presumedStock = csvService.presumedStock();
			FeedStockValues previousStock = csvService.lastOkStockValues(read.feedKey());
			boolean stockProvesNothing = previousStock != null && previousStock.constant();
			// Line registry (GOU-5704): no fingerprint computed when it records nothing
			FeedLineRegistry.FeedLineRead lineRead = csvService.feedLineReadStarted(read.feedKey(), dsConfName,
					dsProperties.getName(), read.startedAt(), passStartedAt, dsProperties.getImportedAt());
			long lineSeed = lineRead == null ? 0 : FeedLineFingerprint.seed(dsProperties, stockProvesNothing);
			FeedLineColumns lineColumns = lineRead == null ? null : FeedLineColumns.of(config);
			long fingerprintNanos = 0;
			long skippedLines = 0;
			StockValueCounter stockValues = new StockValueCounter();
			long presumedOffers = 0;
			FeedReadOutcome outcome = FeedReadOutcome.FAILED;
			// Exceptions of the reader itself (unclosed quote...): the rest of the file may be lost
			int readerErrors = 0;
			boolean interrupted = false;
			try {
				NextFeedFile.Ready ready = null;
				try {
					if (ahead == null) {
						destFile = download(url, safeName);
					} else {
						ready = ahead.await();
						destFile = ready.file();
						aheadDownloadMs = ready.downloadMs();
					}
					boolean decompressed = ready != null && ready.decompressed();
					if (!decompressed && (destFile ==null || !destFile.exists() || destFile.length() == 0)) {
						dedicatedLogger.error("Non existing or empty downloaded file : {}", feedLabel);
						continue;
					}
				} catch (Exception e) {
					if (csvService.isStopping()) {
						// Stopped by the shutdown, not failed
						outcome = FeedReadOutcome.INTERRUPTED;
						logImportInterruptedByShutdown();
					} else {
						dedicatedLogger.error("Exception while downloading feed  {}", feedLabel, e);
					}
					continue;
				} finally {
					if (ahead != null) {
						nextFile = null;
					}
				}

				if (ready != null && ready.decompressionFailure() != null) {
					throw ready.decompressionFailure();
				}
				if (ready != null && ready.decompressed()) {
					dedicatedLogger.info("File decompressed ahead: {}", destFile);
				} else if (config.getGzip()) {
					destFile = remoteFileCachingService.decompressGzipAndDeleteSource(destFile);
				} else if (config.getZiped()) {
					destFile = remoteFileCachingService.unzipFileAndDeleteSource(destFile);
				}
				fileReady = System.nanoTime();
				downloadNextFile(dsProperties, orderedUrls, urlIndex + 1);

				rows = xmlFeed ? openXmlRows(config, destFile, dedicatedLogger) : openCsvRows(config, destFile, dedicatedLogger);

				while (true) {
					if (csvService.isStopping()) {
						// The fragment queue closes: the next offers would be refused (GOU-5092)
						interrupted = true;
						logImportInterruptedByShutdown();
						break;
					}
					Map<String, String> line = null;
					try {

						// NOTE : can raise exception if further line is invalid
						boolean hasNext;
						try {
							hasNext = rows.hasNext();
							if (hasNext) {
								line = rows.next();
							}
						} catch (RuntimeException e) {
							readerErrors++;
							throw e;
						}
						if (!hasNext) {
							break;
						}

						// Count only after a successful read so the count matches actual rows attempted
						linesRead++;
						if (line == null) {
							throw new ValidationException("Null line encountered");
						}
						if (xmlFeed) {
							if (!xmlColumnsLogged) {
								logXmlColumns(line, dedicatedLogger);
								xmlColumnsLogged = true;
							}
							// XML products do not all carry the same elements: a column missing from one product
							// must still be resolved on the next ones
							resolvedKeysCache.clear();
						}

						// Normalise cell values; guard against null values (sparse rows from INSERT_NULLS_FOR_MISSING_COLUMNS)
						 line = line.entrySet().stream()
							    .collect(Collectors.toMap(
							        e -> e.getKey(),
							        e -> e.getValue() == null ? "" : normalizeCsvValue(e.getValue())
							    ));
						// Before the parsing, which removes the columns it reads from the line
						stockValues.add(rawStockValue(line, config));
						FeedLineFingerprint.Line fingerprint = null;
						if (lineRead != null) {
							long fingerprintStart = System.nanoTime();
							fingerprint = FeedLineFingerprint.of(lineSeed, line, lineColumns);
							fingerprintNanos += System.nanoTime() - fingerprintStart;
							if (lineRead.skips(fingerprint, dsProperties.getMarket())) {
								// Unchanged, its offer is in the index (GOU-5707): it counts as read, or the feed would seem to lose offers
								offersIndexed++;
								okItems++;
								skippedLines++;
								continue;
							}
						}
						DataFragment df = parseCsvLine(dsProperties, line, dsConfName, dedicatedLogger, feedLabel);
						// Read outside a pass (GOU-5438): its offers correct those of the feed, without opening a run
						df.setOffPassReadStartedAt(passStartedAt == null ? read.startedAt() : null);
						boolean presumed = stockProvesNothing && announcedInStock(df);
						if (presumed && presumedStock == PresumedStock.ON) {
							df.setInStock(InStock.PRESUMED);
						}

						// Store the feed label (never the URL, which can carry an API key) as an attribute (for debug)
						df.addAttribute("feed_url", feedLabel, languageCode(dsProperties), null);

						if (lineRead != null) {
							// Before the queue: a worker may aggregate the fragment at once
							lineRead.sending(df, fingerprint);
						}
						dataFragmentIndexer.index(df, dsConfName);
						offersIndexed++;
						okItems++;
						if (lineRead != null) {
							lineRead.accepted(df.gtin(), fingerprint);
						}
						if (presumed) {
							presumedOffers++;
						}
						
					} catch (XmlFeedReader.XmlFeedException e) {
						// The XML stream cannot be read further: the feed is broken from this point
						throw e;
					} catch (UnknownConditionException e) {
						// Counted and summarized once per feed, never logged per line
						refused(lineRead);
						unknownConditionItems++;
						if (unknownConditionSamples.size() < MAX_SAMPLES) {
							unknownConditionSamples.add(e.conditionLabel());
						}
					} catch (ForeignCurrencyException e) {
						refused(lineRead);
						foreignCurrencyItems++;
						if (foreignCurrencySamples.size() < MAX_SAMPLES) {
							foreignCurrencySamples.add(e.currency());
						}
					} catch (ValidationException e) {
						refused(lineRead);
						validationFailedItems++;
						dedicatedLogger.info("Validation exception ({}) while parsing {} (url={})", e.getMessage(), dataFragment(line), feedLabel);
					} catch (Exception e) {
						refused(lineRead);
						errorItems++;
						dedicatedLogger.warn("Error in {}, while parsing {} ({} cols)", dsConfName, feedLabel, line == null ? 0 : line.size(), e);
					}
				}

				// OK only when read to its end and with offers: a file without offers (a header alone, an error page)
				// or cut by a reader error gives no picture of the feed
				outcome = readerErrors == 0 && offersIndexed > 0 ? FeedReadOutcome.OK : FeedReadOutcome.FAILED;
				if (interrupted) {
					outcome = FeedReadOutcome.INTERRUPTED;
				} else if (outcome == FeedReadOutcome.FAILED) {
					dedicatedLogger.warn("Read FAILED in the feed read journal: {} lines read, {} offers indexed, {} reader errors - {}",
							linesRead, offersIndexed, readerErrors, feedLabel);
				}
				dedicatedLogger.info("Removing fetched feed file at {}", destFile);

			} catch (Exception | Error e) {
				// An Error (OutOfMemoryError...) is logged as well: the run must not end without a line in the feed log
				// Triggering healthcheck down in the CsvService
				csvService.brokenCsv(feedLabel);
				logger.error("Critical exception while parsing CSV file: {} : {}", dsConfName, feedLabel, e);
				dedicatedLogger.error("Critical exception while parsing CSV file:  : {} : {}", dsConfName, feedLabel, e);
			} finally {
				// Not reported when the api shutdown already reported this read as INTERRUPTED
				if (currentRead.compareAndSet(read, null)) {
					csvService.feedReadEnded(read.feedKey(), read.startedAt(), outcome, linesRead, offersIndexed, stockValues.summary());
				}
				if (lineRead != null) {
					lineRead.ended(outcome, fingerprintNanos);
				}
				if (presumedStock == PresumedStock.DRY_RUN || presumedStock == PresumedStock.ON) {
					logPresumedStock(read.feedKey(), presumedStock, outcome, stockValues.summary(), previousStock, presumedOffers);
				}
				closeRows(rows, dedicatedLogger);
				deleteTemporaryFile(url, destFile, dedicatedLogger);
				long end = System.nanoTime();
				long waitMs = TimeUnit.NANOSECONDS.toMillis((fileReady == 0 ? end : fileReady) - fetchStart);
				dedicatedLogger.warn("Feed timings: download={}ms wait={}ms processing={}ms ahead={} - {}",
						ahead == null ? waitMs : aheadDownloadMs, waitMs,
						fileReady == 0 ? 0 : TimeUnit.NANOSECONDS.toMillis(end - fileReady), ahead != null, feedLabel);
			}

			if (interrupted) {
				// Its counts are in the interruption line
				break;
			}
			dedicatedLogger.warn("Done: {} (imported: {}, errors: {}, not_validable: {}, skipped_unknown_condition: {}, skipped_foreign_currency: {}, refurbished_from_name: {}, refurbished_over_new_state: {}, occasion_from_utm_campaign: {}, tracking_rewritten: {}, untracked_rejected: {}) - {}",
					dsConfName, okItems, errorItems, validationFailedItems, unknownConditionItems, foreignCurrencyItems, refurbishedFromNameItems, refurbishedOverNewStateItems, occasionFromUtmItems,
					trackingRewrittenItems, untrackedRejectedItems, feedLabel);
			if (skippedLines > 0) {
				dedicatedLogger.warn("{} lines unchanged, not sent again - {}", skippedLines, feedLabel);
			}
			if (unknownConditionItems > 0) {
				logger.warn("{} offers skipped in {} ({}): condition present but not recognised, e.g. {}", unknownConditionItems, dsConfName,
						feedLabel, unknownConditionSamples);
				dedicatedLogger.warn("{} offers skipped: condition present but not recognised, e.g. {} - {}", unknownConditionItems,
						unknownConditionSamples, feedLabel);
				long lines = linesRead;
				if (unknownConditionItems > 100 && unknownConditionItems * 5L > lines) {
					logger.error("Condition vocabulary gap: {} of {} lines skipped in {} ({}), e.g. {}", unknownConditionItems, lines,
							dsConfName, feedLabel, unknownConditionSamples);
					dedicatedLogger.error("Condition vocabulary gap: {} of {} lines skipped, e.g. {} - {}", unknownConditionItems, lines,
							unknownConditionSamples, feedLabel);
				}
			}
			if (foreignCurrencyItems > 0) {
				logger.warn("{} offers skipped in {} ({}): price not in the datasource currency, found {}", foreignCurrencyItems, dsConfName,
						feedLabel, foreignCurrencySamples);
				dedicatedLogger.warn("{} offers skipped: price not in the datasource currency, found {} - {}", foreignCurrencyItems,
						foreignCurrencySamples, feedLabel);
			}
			if (refurbishedFromNameItems > 0) {
				dedicatedLogger.warn("{} offers marked REFURBISHED from their name - {}", refurbishedFromNameItems, feedLabel);
			}
			if (refurbishedOverNewStateItems > 0) {
				dedicatedLogger.warn("{} offers marked REFURBISHED from their name over a NEW condition on the line - {}",
						refurbishedOverNewStateItems, feedLabel);
			}
			if (occasionFromUtmItems > 0) {
				dedicatedLogger.warn("{} offers marked OCCASION from the utm_campaign of their url - {}", occasionFromUtmItems, feedLabel);
			}
		}
		dedicatedLogger.info("End CSV feed indexing for {}", dsConfName);
	}

	

	/**
	 * @return the URLs of a datasource to read, in order: without those its pass had read before the api stopped, when it
	 *         resumes that pass (GOU-5539)
	 */
	private List<String> urlsToRead(DataSourceProperties datasource, Long passStartedAt) {
		String name = datasource.getDatasourceConfigName();
		return datasource.getCsvDatasource().getDatasourceUrls().stream()
				.filter(url -> !csvService.readBeforeResume(FeedKeys.of(name, url), passStartedAt)).toList();
	}

	/**
	 * Starts the download of the file to read after the current one: the next URL of the datasource, otherwise the first
	 * URL of the next queued datasource, which stays in the queue. Local files are not downloaded.
	 *
	 * @param index position of the next URL of the datasource
	 */
	private void downloadNextFile(DataSourceProperties current, List<String> urls, int index) {
		if (!downloadAhead || csvService.isStopping()) {
			return;
		}
		try {
			DataSourceProperties datasource = current;
			List<String> candidates = urls.subList(Math.min(index, urls.size()), urls.size());
			if (candidates.isEmpty()) {
				FeedIndexingService.QueuedFeed queued = csvService.nextQueuedFeed();
				if (queued == null || queued.datasource().getCsvDatasource() == null) {
					return;
				}
				datasource = queued.datasource();
				candidates = urlsToRead(datasource, queued.passStartedAt());
			}
			String url = candidates.isEmpty() ? null : candidates.getFirst();
			if (url == null || !url.startsWith("http")) {
				return;
			}
			NextFeedFile next = new NextFeedFile(datasource, url, safeName(datasource), remoteFileCachingService);
			nextFile = next;
			next.start();
			if (csvService.isStopping()) {
				// The shutdown may have looked for the file before it was set
				next.discard();
			}
		} catch (RuntimeException | Error e) {
			// Never fails the current read: the next file is downloaded when its turn comes
			nextFile = null;
			logger.warn("Cannot download the next feed file ahead", e);
		}
	}

	/**
	 * Returns the file downloaded ahead when it is the one of this URL, and discards any other one.
	 *
	 * @return {@code null} when the file is not downloaded ahead
	 */
	private NextFeedFile nextFileFor(DataSourceProperties datasource, String url) {
		NextFeedFile next = nextFile;
		if (next == null || next.isFor(datasource, url)) {
			return next;
		}
		next.discard();
		nextFile = null;
		return null;
	}

	/** Discards the file downloaded ahead for a datasource whose import ended without reading it. */
	private void discardNextFileOf(DataSourceProperties datasource) {
		NextFeedFile next = nextFile;
		if (next != null && next.isOf(datasource)) {
			next.discard();
			nextFile = null;
		}
	}

	/**
	 * Downloads a file in the thread of the worker, until {@link #stopDownloadsAtShutdown()}.
	 *
	 * @return the file, to be deleted by the caller
	 */
	private File download(String url, String safeName) throws IOException {
		DownloadCancellation cancellation = new DownloadCancellation();
		currentDownload = cancellation;
		try {
			if (csvService.isStopping()) {
				// The shutdown may have looked for the download before it was set
				cancellation.cancel();
			}
			File file = remoteFileCachingService.downloadToTmpFile(url, safeName, cancellation);
			if (!cancellation.handOver()) {
				throw new IOException("Download cancelled");
			}
			return file;
		} finally {
			currentDownload = null;
			// Deletes what an Error may leave; does nothing on a file handed over
			cancellation.cancel();
		}
	}

	/**
	 * Stops the downloads when the api shuts down, the one of the worker and the one made ahead, and deletes their files,
	 * without waiting for their threads. None is tried again.
	 */
	void stopDownloadsAtShutdown() {
		DownloadCancellation current = currentDownload;
		if (current != null) {
			current.cancel();
		}
		NextFeedFile next = nextFile;
		if (next != null) {
			next.discard();
		}
	}

	private static String safeName(DataSourceProperties datasource) {
		return IdHelper.azCharAndDigitsPointsDash(datasource.getName()).toLowerCase();
	}

	/**
	 * Logs, in the main log and in the feed log, the import this worker runs when the api shuts down: without this line
	 * the feed log stops with no error (GOU-3118). Called by the worker when it leaves the file before its end, and by the
	 * shutdown for a worker that has not (a download in progress): the first call wins. The read in progress is reported
	 * {@link FeedReadOutcome#INTERRUPTED} to the read listener, and its own end, if the JVM still reaches it, is no
	 * longer reported (GOU-4801). Does nothing between imports.
	 */
	void logImportInterruptedByShutdown() {
		CurrentRead read = currentRead.getAndSet(null);
		long rows = linesRead;
		long indexed = offersIndexed;
		if (read == null) {
			return;
		}
		csvService.feedReadEnded(read.feedKey(), read.startedAt(), FeedReadOutcome.INTERRUPTED, rows, indexed, null);
		logger.error("Feed import interrupted by the api shutdown: {} ({} rows read, {} indexed). The feed keeps its previous offers until the next feed indexation",
				read.feed(), rows, indexed);
		read.feedLogger().error("Feed import interrupted by the api shutdown: {} ({} rows read, {} indexed). The feed keeps its previous offers until the next feed indexation",
				read.feed(), rows, indexed);
	}

	/**
	 * Builds a {@link CsvSchema} for {@code destFile} by running dialect auto-detection and then
	 * applying any explicit overrides from the datasource YAML configuration.
	 * <p>
	 * Explicit YAML overrides always win over auto-detection, which is useful for feeds whose
	 * content would confuse the heuristics (e.g. very short files or unusual encodings).
	 * </p>
	 *
	 * @param config       datasource CSV configuration (may contain explicit separator/quote)
	 * @param destFile     the local CSV file to analyse
	 * @param dedicatedLogger feed-specific logger
	 * @return configured {@link CsvSchema}
	 * @throws IOException if the file cannot be read during detection
	 */
	private CsvSchema configureCsvSchema(CsvDataSourceProperties config, File destFile, Logger dedicatedLogger) throws IOException
	{
	    Charset charset = Charset.forName(config.getCsvEncoding() != null ? config.getCsvEncoding() : "UTF-8");
	    dedicatedLogger.info("Detecting schema for {} (charset {})", destFile.getAbsolutePath(), charset);

	    CsvSchema schema = csvService.detectSchema(destFile, charset);

	    schema = applyCsvSchemaOverrides(schema, config);

	    dedicatedLogger.warn("Final schema: quoteChar:{} separatorChar:{} escapeChar:{}",
	        schema.getQuoteChar() == -1 ? "none" : Character.toString((char) schema.getQuoteChar()),
	        schema.getColumnSeparator() == -1 ? "none" : Character.toString((char) schema.getColumnSeparator()),
	        schema.getEscapeChar() == -1 ? "none" : Character.toString((char) schema.getEscapeChar()));

	    logCsvHeader(destFile, charset, dedicatedLogger);

	    return schema;
	}

	/**
	 * Logs (WARN, so it survives production log levels) the header line of the feed: column names only, never row values.
	 * Lets operators diagnose column-mapping gaps (e.g. GTIN column not covered by the configured aliases).
	 */
	private void logCsvHeader(File destFile, Charset charset, Logger dedicatedLogger)
	{
	    try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(destFile), charset)))
	    {
	        String header = reader.readLine();
	        dedicatedLogger.warn("CSV header: {}", header == null ? "<empty>" : (header.length() > 2000 ? header.substring(0, 2000) : header));
	    }
	    catch (IOException e)
	    {
	        dedicatedLogger.warn("Unable to read CSV header of {}", destFile.getName(), e);
	    }
	}

	static CsvSchema applyCsvSchemaOverrides(CsvSchema schema, CsvDataSourceProperties config)
	{
	    if (config.getCsvQuoteChar() != null)
	    {
	        schema = schema.withQuoteChar(config.getCsvQuoteChar());
	    }
	    if (config.getCsvEscapeChar() != null)
	    {
	        schema = schema.withEscapeChar(config.getCsvEscapeChar());
	    }
	    if (config.getCsvSeparator() != null)
	    {
	        schema = schema.withColumnSeparator(config.getCsvSeparator());
	    }
	    return schema;
	}

	private String normalizeCsvValue(String value)
	{
	    String normalized = IdHelper.sanitizeAndNormalize(value);
	    if (normalized.length() >= 2 && normalized.charAt(0) == '"' && normalized.charAt(normalized.length() - 1) == '"')
	    {
	        return normalized.substring(1, normalized.length() - 1);
	    }
	    return normalized;
	}

	private void closeRows(FeedRows rows, Logger logger) {
		if (rows != null) {
			try {
				rows.close();
			} catch (Exception e) {
				logger.warn("Error while closing the feed file", e);
			}
		}
	}

	/**
	 * Rows of a feed file, read one at a time.
	 */
	private interface FeedRows extends AutoCloseable {

		boolean hasNext();

		Map<String, String> next();
	}

	/**
	 * Opens a CSV file with its detected (or configured) dialect.
	 */
	private FeedRows openCsvRows(CsvDataSourceProperties config, File destFile, Logger dedicatedLogger) throws IOException {
		CsvSchema schema = configureCsvSchema(config, destFile, dedicatedLogger);
		Charset charset = Charset.forName(config.getCsvEncoding() != null ? config.getCsvEncoding() : "UTF-8");
		ObjectReader oReader = CSV_MAPPER.readerFor(Map.class).with(schema);
		MappingIterator<Map<String, String>> mi = oReader.readValues(new InputStreamReader(new FileInputStream(destFile), charset));
		return new FeedRows() {
			@Override
			public boolean hasNext() {
				return mi.hasNext();
			}

			@Override
			public Map<String, String> next() {
				return mi.next();
			}

			@Override
			public void close() {
				mi.close();
			}
		};
	}

	/**
	 * Opens an XML file with {@link XmlFeedReader}. The encoding comes from the XML declaration.
	 *
	 * @throws XmlFeedReader.XmlFeedException if the file is larger than the configured limit or is not XML
	 */
	private FeedRows openXmlRows(CsvDataSourceProperties config, File destFile, Logger dedicatedLogger) throws IOException {
		long maxFileSize = config.getXml().getMaxFileSize();
		if (destFile.length() > maxFileSize) {
			throw new XmlFeedReader.XmlFeedException("XML feed of " + destFile.length() + " bytes, larger than " + maxFileSize + " bytes");
		}
		dedicatedLogger.warn("XML feed: {} bytes, product elements {}", destFile.length(), config.getXml().getItemElements());
		FileInputStream input = new FileInputStream(destFile);
		XmlFeedReader reader;
		try {
			reader = new XmlFeedReader(input, config.getXml());
		} catch (RuntimeException e) {
			input.close();
			throw e;
		}
		return new FeedRows() {
			@Override
			public boolean hasNext() {
				return reader.hasNext();
			}

			@Override
			public Map<String, String> next() {
				return reader.next();
			}

			@Override
			public void close() throws IOException {
				reader.close();
			}
		};
	}

	/**
	 * Logs (WARN, so it survives production log levels) the column names of the first XML product, never its values,
	 * as {@link #logCsvHeader(File, Charset, Logger)} does for a CSV feed.
	 */
	private void logXmlColumns(Map<String, String> firstItem, Logger dedicatedLogger) {
		String columns = String.join(",", firstItem.keySet());
		dedicatedLogger.warn("XML columns: {}", columns.length() > 2000 ? columns.substring(0, 2000) : columns);
	}

	private void deleteTemporaryFile(String url, File destFile, Logger logger) {
		// We delete only downloaded files, to preserve the local files (used for debug)
		if (url.startsWith("http") && destFile != null && destFile.exists()) {
			try {
				Files.delete(destFile.toPath());
			} catch (IOException e) {
				logger.error("Error while deleting temporary file", e);
			}
		}
	}
	
	/**
	 * Parses a CSV line into a DataFragment object.
	 *
	 * @param config DataSourceProperties for configuration settings
	 * @param item Map representing a CSV line
	 * @param datasourceConfigName Name of the data source configuration
	 * @param dedicatedLogger Logger for logging information
	 * @param feedLabel loggable label of the dataset being parsed (see {@link #loggableFeedUrl(String)})
	 * @return DataFragment object containing parsed data
	 * @throws ValidationException if validation fails
	 */
	DataFragment parseCsvLine(final DataSourceProperties config, final Map<String, String> item, final String datasourceConfigName, final Logger dedicatedLogger, String feedLabel) throws ValidationException {
	    dedicatedLogger.debug("Parsing line : {}", item);
	    
	    DataFragment dataFragment = new DataFragment();
	    dataFragment.setFragmentHashCode(item.hashCode());
	    // Feed of the offer (GOU-4802): configuration name and URL label, never the URL, which can carry an API key
	    dataFragment.setFeedKey(FeedKeys.fromLabel(datasourceConfigName, feedLabel));
	    dataFragment.setMarket(config.getMarket());
	    dataFragment.setSecondMarkets(config.getSecondMarkets());
	    dataFragment.setLanguage(languageCode(config));
	    dataFragment.setImportedAt(config.getImportedAt());
	    
	    setAffiliatedUrl(dataFragment, item, config, dedicatedLogger);
	    setUrl(dataFragment, item, config, dedicatedLogger, feedLabel);
	    // The url before any trimming still carries the utm_campaign
	    String merchantUrl = dataFragment.getUrl();
	    trimUrlParameters(dataFragment, config);
	    setPrice(dataFragment, item, config, dedicatedLogger);
	    checkCurrency(dataFragment, item, config.getMarket());
	    setNameAndTags(dataFragment, item, config);
	    setAttributes(dataFragment, item, config, dedicatedLogger);
	    setRating(dataFragment, item, config, dedicatedLogger);
	    setDescription(dataFragment, item, config);
	    addResources(dataFragment, item, config, dedicatedLogger);
	    boolean preOrder = readPreOrder(item, config.getCsvDatasource());
	    boolean explicitStockAvailability = setInStock(dataFragment, item, config, dedicatedLogger);
	    setShippingDetails(dataFragment, item, config, dedicatedLogger, explicitStockAvailability);
	    if (preOrder && dataFragment.getInStock() == InStock.INSTOCK) {
	        // On pre-order, as on back order, the offer is kept but not in stock; an announced shortage stays one
	        dataFragment.setInStock(InStock.UNKNOWN);
	    }
	    boolean refurbishedFromName = false;
	    boolean occasionFromUtm = false;
	    boolean refurbishedOverNewState = false;
	    if (!setProductState(dataFragment, item, config)) {
	        // No condition on the line: its name, then its utm_campaign, are more precise than the datasource default
	        if (config.getDefaultItemCondition() != ProductCondition.REFURBISHED
	                && dataFragment.getNames().stream().anyMatch(ProductConditionParser::announcesRefurbished)) {
	            dataFragment.setProductState(ProductCondition.REFURBISHED);
	            refurbishedFromName = true;
	        } else if (config.isUsedFromUtmCampaign() && ProductCondition.NEW.equals(config.getDefaultItemCondition())
	                && usedFromCampaign(merchantUrl)) {
	            dataFragment.setProductState(ProductCondition.OCCASION);
	            occasionFromUtm = true;
	        }
	    } else if (ProductCondition.NEW.equals(dataFragment.getProductState())
	            && dataFragment.getNames().stream().anyMatch(ProductConditionParser::announcesRefurbished)) {
	        // A NEW read on the line does not hold against a name that announces a refurbished item (fnac, darty)
	        dataFragment.setProductState(ProductCondition.REFURBISHED);
	        refurbishedOverNewState = true;
	    }
	    addReferentielAttributes(dataFragment, item, config, dedicatedLogger);
	    addExternalIds(dataFragment, item, config);
	    
	    importAllAttributes(dataFragment, item, config);
	    completionService.complete(dataFragment, datasourceConfigName, config, dedicatedLogger);
	    enforceAffiliatedUrl(dataFragment);
	    enforceTrackedUrl(dataFragment, config);
	    dataFragment.validate(config.getValidationFields());
	    // Counted once the offer is valid, so that skipped lines do not inflate it
	    if (refurbishedFromName) {
	        refurbishedFromNameItems++;
	    }
	    if (refurbishedOverNewState) {
	        refurbishedOverNewStateItems++;
	    }
	    if (occasionFromUtm) {
	        occasionFromUtmItems++;
	    }
	    
	    return dataFragment;
	}

	/**
	 * Sets the URL of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the URL
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 * @param feedLabel loggable label of the dataset being parsed (see {@link #loggableFeedUrl(String)})
	 */
	private void setUrl(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger, String feedLabel) {
	    try {
	        CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	        String url = !StringUtils.isEmpty(csvProperties.getExtractUrlFromParam()) ? extractUrlFromParam(item, csvProperties) : null;
	        if (StringUtils.isEmpty(url)) {
	            url = getFromCsvRow(item, candidateColumns(csvProperties.getUrl(), DEFAULT_URL_COLUMNS));
	        }
	        dataFragment.setUrl(url);
	        // revove from the source to prevent further integration
	        removeFromSource(item, candidateColumns(csvProperties.getUrl(), DEFAULT_URL_COLUMNS));
	        
	    } catch (Exception e) {
	        logger.info("Error while extracting url in dataset {} ({} columns)", feedLabel, item.size());
	    }
	}


	/**
	 * Extracts a URL from a query-string parameter embedded in the value of {@code csvProperties.url}.
	 * <p>
	 * Example: if the CSV cell contains {@code https://tracker.example.com?target=https%3A%2F%2Fshop.com%2Fproduct}
	 * and {@code extractUrlFromParam = "target"}, returns the decoded {@code https://shop.com/product}.
	 * </p>
	 *
	 * @param item          CSV row
	 * @param csvProperties datasource configuration carrying the column name and param key
	 * @return decoded URL, or {@code null} if the param is absent from the cell value
	 */
	private String extractUrlFromParam(Map<String, String> item, CsvDataSourceProperties csvProperties)
	{
	    String raw = getFromCsvRow(item, csvProperties.getUrl());
	    if (StringUtils.isEmpty(raw))
	    {
	        return null;
	    }
	    UriComponents parsedUrl = UriComponentsBuilder.fromUriString(raw).build();
	    String paramValue = parsedUrl.getQueryParams().getFirst(csvProperties.getExtractUrlFromParam());
	    if (paramValue == null)
	    {
	        logger.debug("Query param '{}' not found in URL cell '{}'", csvProperties.getExtractUrlFromParam(), raw);
	        return null;
	    }
	    return URLDecoder.decode(paramValue, StandardCharsets.UTF_8);
	}

	/**
	 * Sets the affiliated URL of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the affiliated URL
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setAffiliatedUrl(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    if (!StringUtils.isEmpty(csvProperties.getAffiliatedUrl())) {
	        String url = getFromCsvRow(item, candidateColumns(csvProperties.getAffiliatedUrl(), DEFAULT_AFFILIATED_URL_COLUMNS));
	        if (url != null && csvProperties.getAffiliatedUrlReplacementTokens() != null) {
	            for (Map.Entry<String, String> token : csvProperties.getAffiliatedUrlReplacementTokens().entrySet()) {
	                url = url.replace(token.getKey(), token.getValue());
	            }
	        }
	        dataFragment.setAffiliatedUrl(url);
	    }
	}

	/**
	 * Trims URL parameters from the DataFragment's URL.
	 *
	 * @param dataFragment DataFragment to trim the URL
	 * @param config DataSourceProperties for configuration settings
	 */
	private void trimUrlParameters(DataFragment dataFragment, DataSourceProperties config) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    if (csvProperties.getTrimUrlParameters()) {
	        int pos = dataFragment.getUrl().indexOf('?');
	        if (pos != -1) {
	            dataFragment.setUrl(dataFragment.getUrl().substring(0, pos));
	        }
	    }
	}

	/**
	 * Sets the price of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the price
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setPrice(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) throws ForeignCurrencyException {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    Set<String> configuredPriceColumns = csvProperties.getPrice();
	    Set<String> attemptedPriceColumns = new LinkedHashSet<>();
	    if (configuredPriceColumns != null) {
	        attemptedPriceColumns.addAll(configuredPriceColumns);
	        trySetPriceFromColumns(dataFragment, item, configuredPriceColumns, config, logger);
	    }
	    if (null == dataFragment.getPrice() || null == dataFragment.getPrice().getPrice()) {
	        List<String> fallbackPriceColumns = DEFAULT_PRICE_COLUMNS.stream()
	                .filter(candidate -> attemptedPriceColumns.stream()
	                        .noneMatch(attempted -> comparableCsvHeader(attempted).equals(comparableCsvHeader(candidate))))
	                .toList();
	        trySetPriceFromColumns(dataFragment, item, fallbackPriceColumns, config, logger);
	    }
	    if (null == dataFragment.getPrice() || null == dataFragment.getPrice().getPrice()) {
	        // Column names only, cut: a row can weigh 10 kB and this line is written for each row (GOU-4853)
	        logger.warn("No price extracted for row with {} columns; configured price columns {}; row columns {}",
	                item.size(),
	                csvProperties.getPrice(),
	                StringUtils.abbreviate(String.join(", ", item.keySet()), MAX_LOGGED_COLUMNS_LENGTH));
	    }
	    
	    
	}

	/**
	 * Tries to set the DataFragment price from the first non-empty matching CSV column.
	 *
	 * @param dataFragment DataFragment to set the price
	 * @param item Map representing a CSV line
	 * @param priceColumns candidate column names containing the price
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 * @throws ForeignCurrencyException when the price states another currency than the market one
	 */
	private void trySetPriceFromColumns(DataFragment dataFragment, Map<String, String> item, Iterable<String> priceColumns, DataSourceProperties config, Logger logger) throws ForeignCurrencyException {
	    for (String priceColumn : priceColumns) {
	        String value = getFromCsvRow(item, priceColumn);
	        if (StringUtils.isEmpty(value)) {
	            continue;
	        }
	        try {
	            readPrice(dataFragment, value, config);
	            // Delete from source
	            removeFromSource(item, priceColumn);
	            return;
	        } catch (ParseException e) {
	            // A currency read without its price must not go to the price of the next column
	            dataFragment.setPrice(null);
	            logger.warn("No price read from column '{}' at {}", priceColumn, dataFragment.getUrl());
	        }
	    }
	}

	/**
	 * Reads a price with the currency its text states, that of the datasource otherwise
	 * ({@link DataSourceProperties#effectiveCurrency()}). A number followed by words ({@code 12,90 EUR TTC}) gives
	 * the number.
	 *
	 * @param dataFragment DataFragment to set the price
	 * @param value price text
	 * @param config DataSourceProperties for configuration settings
	 * @throws ParseException when the text does not start with a price
	 * @throws ForeignCurrencyException when the words around the number name another currency than the market one
	 */
	private void readPrice(DataFragment dataFragment, String value, DataSourceProperties config) throws ParseException, ForeignCurrencyException {
	    Locale locale = Locale.forLanguageTag(config.getLanguage().toUpperCase());
	    try {
	        dataFragment.setPriceAndCurrency(value, locale);
	    } catch (ParseException e) {
	        String marketCurrency = config.getMarket().currency().name();
	        Matcher codes = CURRENCY_IN_TEXT.matcher(value.toUpperCase(Locale.ROOT));
	        while (codes.find()) {
	            String code = CURRENCY_SYMBOLS.getOrDefault(codes.group(), codes.group());
	            if (ISO_CURRENCY_CODES.contains(code) && !code.equals(marketCurrency)) {
	                throw new ForeignCurrencyException(code);
	            }
	        }
	        Price price = new Price();
	        price.setPriceValue(value, locale);
	        dataFragment.setPrice(price);
	    }
	    if (dataFragment.getPrice().getCurrency() == null) {
	        dataFragment.getPrice().setCurrency(config.effectiveCurrency());
	    }
	}

	/**
	 * Refuses an offer priced in another currency than its market (ADR 0025), whether the currency comes from the
	 * price text, from the datasource settings or from a currency column. No conversion exists: a GBP or USD price
	 * must never be shown as euros. A blank or non ISO 4217 column value does not count.
	 *
	 * @param dataFragment DataFragment whose price is set
	 * @param item Map representing a CSV line
	 * @param market market of the datasource
	 * @throws ForeignCurrencyException when the price or the row states another valid currency
	 */
	private void checkCurrency(DataFragment dataFragment, Map<String, String> item, Market market) throws ForeignCurrencyException {
	    if (dataFragment.hasPrice() && dataFragment.getPrice().getCurrency() != market.currency()) {
	        throw new ForeignCurrencyException(dataFragment.getPrice().getCurrency().name());
	    }
	    String value = getFromCsvRow(item, DEFAULT_CURRENCY_COLUMNS);
	    if (StringUtils.isBlank(value)) {
	        return;
	    }
	    String code = value.trim().toUpperCase(Locale.ROOT);
	    if ("\u20ac".equals(code) || "EURO".equals(code) || "EUROS".equals(code)) {
	        code = "EUR";
	    }
	    if (ISO_CURRENCY_CODES.contains(code) && !code.equals(market.currency().name())) {
	        throw new ForeignCurrencyException(code);
	    }
	}

	/**
	 * @return the ISO 639-1 code of the datasource language, however it is written ({@code FR}, {@code fr_FR}: fr)
	 */
	private static String languageCode(DataSourceProperties config) {
	    return Locale.forLanguageTag(config.getLanguage().trim().replace('_', '-')).getLanguage();
	}

	/**
	 * Sets the name and tags of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the name and tags
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 */
	private void setNameAndTags(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    List<String> nameColumns = candidateColumns(csvProperties.getName(), DEFAULT_NAME_COLUMNS);
	    dataFragment.addName(getFromCsvRow(item, nameColumns));
	    
        // Delete from source
        removeFromSource(item, nameColumns);
        
	    dataFragment.addProductTags(getCategoryFromCsvRows(item));
	}

	/**
	 * Sets the attributes of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the attributes
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setAttributes(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    if (!StringUtils.isEmpty(csvProperties.getAttrs())) {
	        handleAttributes(dataFragment, config, getFromCsvRow(item, csvProperties.getAttrs()), logger);
            // Delete from source
            removeFromSource(item, csvProperties.getAttrs());
	    }
	}

	/**
	 * Sets the rating of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the rating
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setRating(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    if (csvProperties.getRating() != null) {
	        try {
	            Rating rating = new Rating();
	            rating.setMin(csvProperties.getRating().getMinValue());
	            rating.setMax(csvProperties.getRating().getMaxValue());
	            rating.addTag(csvProperties.getRating().getType());
	            rating.setValue(Double.valueOf(getFromCsvRow(item, csvProperties.getRating().getValue())));
	            dataFragment.addRating(rating);
	        } catch (Exception e) {
	            logger.warn("Error while adding rating: {}", e.getMessage());
	        }
	    }
	}

	/**
	 * Sets the description of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set the description
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 */
	private void setDescription(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    for (String descColumn : candidateColumns(csvProperties.getDescription(), DEFAULT_DESCRIPTION_COLUMNS)) {
	        String description = getFromCsvRow(item, descColumn);
	        if (!StringUtils.isEmpty(description) && config.getDescriptionRemoveToken() != null) {
	            for (String token : config.getDescriptionRemoveToken()) {
	                description = description.replace(token, "");
	            }
	        }
	        dataFragment.addDescription(dataFragment.getDatasourceName(), description);
            // Delete from source
            removeFromSource(item, descColumn);
	    }
	}

	/**
	 * Adds resources (e.g., images) to the DataFragment.
	 *
	 * @param dataFragment DataFragment to add resources
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void addResources(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) {
	    try {
	        CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	        for (String imgCell : candidateColumns(csvProperties.getImage(), DEFAULT_IMAGE_COLUMNS)) {
	            String resource = getFromCsvRow(item, imgCell);
	            if (!StringUtils.isEmpty(resource) && shouldIncludeResource(resource, csvProperties)) {
	                dataFragment.addResource(new Resource(resource));
	            }
	            
	            // Delete from source
                removeFromSource(item, imgCell);
                
	        }
	        
	        // Adding all resources patterns
	        Set<String> toRemove = new HashSet<String>();
	        for (Entry<String, String> attr : item.entrySet()) {
	        	
				if (ResourceHelper.isResource(attr.getValue())) {
					Resource r = new Resource(attr.getValue());
					dataFragment.addResource(r);
					toRemove.add( attr.getKey());
				}
	        }
	        toRemove.forEach(e -> {
	        	removeFromSource(item,e);
	        	
	        });
	        
	    } catch (ValidationException e) {
	        logger.warn("Problem while adding resource for row with {} columns", item.size());
	    }
	}

	/**
	 * Determines if a resource should be included based on exclusions.
	 *
	 * @param resource Resource string to check
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @return True if the resource should be included, false otherwise
	 */
	private boolean shouldIncludeResource(String resource, CsvDataSourceProperties csvProperties) {
	    if (csvProperties.getImageTokenExclusions() != null) {
	        for (String exclusion : csvProperties.getImageTokenExclusions()) {
	            if (resource.contains(exclusion)) {
	                return false;
	            }
	        }
	    }
	    return true;
	}

	/**
	 * Sets the stock availability of the DataFragment: {@code UNKNOWN} when no column gives a recognised value (empty,
	 * absent or unrecognised), so that an offer is never announced in stock by default (GOU-4896). Such an offer is
	 * kept: only {@code OUTOFSTOCK} removes one. {@link #setQuantityInStock} then {@link #readPreOrder} may settle it.
	 * A row whose first recognised column says in stock while another stock column says out of stock contradicts itself:
	 * its stock is {@code UNKNOWN} too, not {@code OUTOFSTOCK}, as the item may still be ordered (GOU-5189).
	 *
	 * @param dataFragment DataFragment to set stock availability
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 * @return true when a column gave a recognised value, {@code UNKNOWN} included (back order, contradicted stock)
	 */
	private boolean setInStock(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    dataFragment.setInStock(InStock.UNKNOWN);
	    List<String> inStockColumns = candidateColumns(csvProperties.getInStock(), DEFAULT_IN_STOCK_COLUMNS);
	    for (String inStockColumn : inStockColumns) {
	        InStock inStock = readInStock(item, inStockColumn, logger);
	        if (inStock != null) {
	            boolean contradicted = inStock == InStock.INSTOCK && inStockColumns.stream()
	                    .anyMatch(column -> readInStock(item, column, logger) == InStock.OUTOFSTOCK);
	            dataFragment.setInStock(contradicted ? InStock.UNKNOWN : inStock);
	            removeFromSource(item, inStockColumn);
	            return true;
	        }
	    }
	    return false;
	}

	/**
	 * Gives the raw stock value of a line (GOU-5306): its availability and quantity columns that are not empty, joined, so
	 * that a quantity that varies beside a constant availability remains a proof of the stock.
	 *
	 * @param item          Map representing a CSV line, not parsed yet
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @return the value, empty when no stock column is filled
	 */
	private String rawStockValue(Map<String, String> item, CsvDataSourceProperties csvProperties) {
	    return Stream.concat(candidateColumns(csvProperties.getInStock(), DEFAULT_IN_STOCK_COLUMNS).stream(),
	            candidateColumns(csvProperties.getQuantityInStock(), DEFAULT_QUANTITY_IN_STOCK_COLUMNS).stream())
	            .map(column -> actualCsvKey(item, column)).filter(Objects::nonNull).distinct()
	            .filter(column -> !StringUtils.isEmpty(item.get(column)))
	            .map(column -> column + '=' + item.get(column)).collect(Collectors.joining("|"));
	}

	/** @return true when the offer is written in stock: a quantity of 0 makes it out of stock, whatever its availability */
	private static boolean announcedInStock(DataFragment df) {
	    return df.getInStock() == InStock.INSTOCK && (df.getQuantityInStock() == null || df.getQuantityInStock() > 0);
	}

	/**
	 * Logs, once per read, what the presumed stock does to a feed (GOU-5306). In WARN, the only level written in prod.
	 */
	private static void logPresumedStock(String feedKey, PresumedStock mode, FeedReadOutcome outcome, FeedStockValues values,
	        FeedStockValues previous, long presumedOffers) {
	    logger.warn("Presumed stock ({}) of {}: {} offers {}; read {}: {} filled lines, {} distinct values, most frequent {}%, constant {}; previous OK read: {}",
	            mode, feedKey, presumedOffers, mode == PresumedStock.ON ? "presumed" : "would be presumed", outcome,
	            values.filledLines(), values.distinctValues(), String.format(Locale.ROOT, "%.2f", 100 * values.topShare()),
	            values.constant(), previous == null ? "unknown" : previous.constant() ? "constant" : "not constant");
	}

	/** @return the stock given by a column, {@code null} when it is absent, empty or not recognised */
	private InStock readInStock(Map<String, String> item, String column, Logger logger) {
	    String value = getFromCsvRow(item, column);
	    if (StringUtils.isEmpty(value)) {
	        return null;
	    }
	    try {
	        return InStockParser.parse(value);
	    } catch (Exception e) {
	        logger.info("Cannot parse InStock : {}", e.getMessage());
	        return null;
	    }
	}

	/**
	 * Tells whether a row is on pre-order (GOU-4950): its {@code pre_order} column is true, or its shipping time says
	 * so. Read before {@link #setShippingTime}, which removes the shipping time from the row. The {@code pre_order}
	 * column is removed whatever its value, so that it does not become an attribute of the product.
	 *
	 * @param item Map representing a CSV line
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @return true when the row announces a pre-order
	 */
	private boolean readPreOrder(Map<String, String> item, CsvDataSourceProperties csvProperties) {
	    String value = StringUtils.trimToEmpty(getFromCsvRow(item, PRE_ORDER_COLUMN)).toLowerCase(Locale.ROOT);
	    removeFromSource(item, PRE_ORDER_COLUMN);
	    return PRE_ORDER_VALUES.contains(value)
	            || candidateColumns(csvProperties.getShippingTime(), DEFAULT_SHIPPING_TIME_COLUMNS).stream()
	                    .anyMatch(column -> ShippingTimeParser.announcesPreOrder(getFromCsvRow(item, column)));
	}

	/**
	 * Sets the shipping details of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set shipping details
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setShippingDetails(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger, boolean explicitStockAvailability) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    setShippingTime(dataFragment, item, csvProperties, logger);
	    setShippingCost(dataFragment, item, csvProperties, logger);
	    setQuantityInStock(dataFragment, item, csvProperties, logger, explicitStockAvailability);
	    setWarranty(dataFragment, item, csvProperties, logger);
	}

	/**
	 * Sets the shipping time of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set shipping time
	 * @param item Map representing a CSV line
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setShippingTime(DataFragment dataFragment, Map<String, String> item, CsvDataSourceProperties csvProperties, Logger logger) {
	    for (String shippingTimeColumn : candidateColumns(csvProperties.getShippingTime(), DEFAULT_SHIPPING_TIME_COLUMNS)) {
	        String shippingTimeStr = getFromCsvRow(item, shippingTimeColumn);
	        if (StringUtils.isEmpty(shippingTimeStr)) {
	            continue;
	        }
	        try {
	            Integer shippingTime = ShippingTimeParser.parse(shippingTimeStr);
	            if (shippingTime != null) {
	                dataFragment.setShippingTime(shippingTime);
	                removeFromSource(item, shippingTimeColumn);
	                return;
	            }
	        } catch (Exception e) {
	            logger.info("Cannot parse shippingTime : {}", e.getMessage());
	        }
	    }
	}

	/**
	 * Sets the quantity in stock of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set quantity in stock
	 * @param item Map representing a CSV line
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setQuantityInStock(DataFragment dataFragment, Map<String, String> item, CsvDataSourceProperties csvProperties, Logger logger, boolean explicitStockAvailability) {
	    for (String quantityColumn : candidateColumns(csvProperties.getQuantityInStock(), DEFAULT_QUANTITY_IN_STOCK_COLUMNS)) {
	        String quantityStr = getFromCsvRow(item, quantityColumn);
	        if (StringUtils.isEmpty(quantityStr)) {
	            continue;
	        }
	        if (StockQuantityParser.isNegative(quantityStr)) {
	            // -1 says the stock is not known (GOU-4907): not a quantity, nor an attribute of the product
	            removeFromSource(item, quantityColumn);
	            continue;
	        }
	        try {
	            Integer quantity = StockQuantityParser.parse(quantityStr);
	            dataFragment.setQuantityInStock(quantity);
	            if (!explicitStockAvailability && quantity > 0) {
	                dataFragment.setInStock(InStock.INSTOCK);
	            } else if (!explicitStockAvailability && quantity == 0) {
	                dataFragment.setInStock(InStock.OUTOFSTOCK);
	            }
	            // Delete from source
                removeFromSource(item, quantityColumn);
                return;
	        } catch (Exception e) {
	            logger.info("Cannot parse QuantityInStock : {}", e.getMessage());
	        }
	    }
	}

	/**
	 * Sets the shipping cost of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set shipping cost
	 * @param item Map representing a CSV line
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setShippingCost(DataFragment dataFragment, Map<String, String> item, CsvDataSourceProperties csvProperties, Logger logger) {
	    for (String shippingCostColumn : candidateColumns(csvProperties.getShippingCost(), DEFAULT_SHIPPING_COST_COLUMNS)) {
	        String costStr = getFromCsvRow(item, shippingCostColumn);
	        if (StringUtils.isEmpty(costStr)) {
	            continue;
	        }
	        try {
	            dataFragment.setShippingCost(ShippingCostParser.parse(costStr));
	         // Delete from source
                removeFromSource(item, shippingCostColumn);
                return;
	        } catch (Exception e) {
	            logger.info("Cannot parse ShippingCost : {}", e.getMessage());
	        }
	    }
	}

	/**
	 * Sets the warranty of the DataFragment.
	 *
	 * @param dataFragment DataFragment to set warranty
	 * @param item Map representing a CSV line
	 * @param csvProperties CsvDataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void setWarranty(DataFragment dataFragment, Map<String, String> item, CsvDataSourceProperties csvProperties, Logger logger) {
	    if (!StringUtils.isEmpty(csvProperties.getWarranty())) {
	        String warrantyStr = getFromCsvRow(item, csvProperties.getWarranty());
	        try {
	            dataFragment.setWarranty(Integer.valueOf(warrantyStr));
                // Delete from source
                removeFromSource(item, csvProperties.getWarranty());
	        } catch (Exception e) {
	            logger.info("Cannot parse Warranty : {}", e.getMessage());
	        }
	    }
	}

	/**
	 * Sets the product state of the DataFragment from the first recognised condition of the candidate columns, then of
	 * the {@code key:value} attributes. Without any condition the datasource default stays, and
	 * {@link #parseCsvLine} then looks for a refurbished name.
	 * <p>
	 * A condition that is present but not recognised skips the offer (it is not indexed, and never reaches the
	 * completion service which would give it the default): see {@link UnknownConditionException}.
	 * </p>
	 *
	 * @param dataFragment DataFragment to set product state
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @return {@code true} when a condition was read from the line, {@code false} when the default applies
	 * @throws UnknownConditionException when a condition is present but no candidate gives a recognised one
	 */
	private boolean setProductState(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config) throws ValidationException {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    dataFragment.setProductState(config.getDefaultItemCondition());
	    String unknownLabel = null;
	    for (String productStateColumn : candidateColumns(csvProperties.getProductState(), DEFAULT_PRODUCT_STATE_COLUMNS)) {
	        ProductConditionParser.Classification condition = ProductConditionParser.classify(getFromCsvRow(item, productStateColumn));
	        if (condition.kind() == ProductConditionParser.Kind.RECOGNISED) {
	            dataFragment.setProductState(condition.condition());
	            // Delete from source
	            removeFromSource(item, productStateColumn);
	            return true;
	        }
	        if (condition.kind() == ProductConditionParser.Kind.UNKNOWN && unknownLabel == null) {
	            unknownLabel = condition.label();
	        }
	    }
	    // Feeds with a key:value column (TradeTracker "additional") give the condition as an attribute
	    for (Attribute attribute : dataFragment.getAttributes()) {
	        String name = attribute.getName();
	        if (name == null || name.length() > 20 || !CONDITION_ATTRIBUTE_NAMES.contains(comparableCsvHeader(name))) {
	            continue;
	        }
	        ProductConditionParser.Classification condition = ProductConditionParser.classify(attribute.getRawValue());
	        if (condition.kind() == ProductConditionParser.Kind.RECOGNISED) {
	            dataFragment.setProductState(condition.condition());
	            return true;
	        }
	        if (condition.kind() == ProductConditionParser.Kind.UNKNOWN && unknownLabel == null) {
	            unknownLabel = condition.label();
	        }
	    }
	    if (unknownLabel != null) {
	        // Present but not recognised: the offer is not indexed rather than given the datasource default
	        throw new UnknownConditionException(unknownLabel);
	    }
	    return false;
	}

	/**
	 * Tells whether the {@code utm_campaign} of an offer url announces used goods ("Telephones_d'occasion"). Only
	 * called for TradeTracker lines without any condition whose datasource default is NEW. The url is either the
	 * merchant url or a tracking link {@code tc.tradetracker.net/?c=..&m=..&a=..&u=<merchant url>} whose {@code u}
	 * target is encoded once, twice or not at all.
	 *
	 * @param url offer url, may be {@code null}
	 * @return {@code true} when the campaign matches the used-goods keywords
	 */
	private boolean usedFromCampaign(String url) {
	    if (url == null) {
	        return false;
	    }
	    if (campaignIsUsed(url)) {
	        return true;
	    }
	    String target = queryParameter(url, "u");
	    if (target == null) {
	        target = queryParameter(url, "url");
	    }
	    // The target is decoded up to twice: a url encoded twice shows its utm_campaign only after the second pass
	    for (int pass = 0; pass < 2 && target != null; pass++) {
	        String decoded = decodeOrNull(target);
	        if (decoded == null) {
	            // Stray %: keep the previous pass and read it as it is
	            break;
	        }
	        target = decoded;
	        if (campaignIsUsed(target)) {
	            return true;
	        }
	    }
	    return false;
	}

	/**
	 * Reads the raw (still encoded) value of a query parameter.
	 *
	 * @param url url to read
	 * @param name parameter name
	 * @return the raw value, or {@code null} when absent
	 */
	private static String queryParameter(String url, String name) {
	    int query = url.indexOf('?');
	    if (query < 0) {
	        return null;
	    }
	    String fragmentless = url.substring(query + 1);
	    for (String pair : fragmentless.split("&")) {
	        if (pair.startsWith(name + "=")) {
	            return pair.substring(name.length() + 1);
	        }
	    }
	    return null;
	}

	/**
	 * URL-decodes a value, tolerating a stray {@code %} (not followed by two hex digits), which is kept as it is.
	 */
	private static String decodeOrNull(String value) {
	    try {
	        return URLDecoder.decode(value.replaceAll("%(?![0-9A-Fa-f]{2})", "%25"), StandardCharsets.UTF_8);
	    } catch (IllegalArgumentException e) {
	        return null;
	    }
	}

	/**
	 * Tells whether the {@code utm_campaign} parameter of a plain (decoded) url matches the used-goods keywords.
	 */
	private boolean campaignIsUsed(String url) {
	    int from = 0;
	    while (true) {
	        int start = url.indexOf("utm_campaign=", from);
	        if (start < 0) {
	            return false;
	        }
	        from = start + 1;
	        if (start > 0 && url.charAt(start - 1) != '?' && url.charAt(start - 1) != '&') {
	            continue;
	        }
	        start += "utm_campaign=".length();
	        int end = start;
	        while (end < url.length() && url.charAt(end) != '&' && url.charAt(end) != '#') {
	            end++;
	        }
	        // A stray % makes the strict decoding fail: the raw value is read then
	        String campaign = decodeOrNull(url.substring(start, end));
	        if (campaign == null) {
	            campaign = url.substring(start, end);
	        }
	        if (usedKeywordMatcher.firstMatch(campaign.replace('_', ' ')) != null) {
	            return true;
	        }
	    }
	}

	/**
	 * Adds referentiel attributes to the DataFragment.
	 *
	 * @param dataFragment DataFragment to add referentiel attributes
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 * @param logger Logger for logging information
	 */
	private void addReferentielAttributes(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config, Logger logger) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    for (Map.Entry<ReferentielKey, Set<String>> entry : csvProperties.getReferentiel().entrySet()) {
	        for (String key : entry.getValue()) {
	            String value = getFromCsvRow(item, key);	            
	            if (!StringUtils.isEmpty(value)) {
	                dataFragment.addReferentielAttribute(entry.getKey(), value);
	                // Delete from source
	                removeFromSource(item, key);
	                continue;
	            }
	        }
	    }
	    for (Map.Entry<ReferentielKey, List<String>> entry : DEFAULT_REFERENTIEL_COLUMNS.entrySet()) {
	        if (dataFragment.getReferentielAttributes().containsKey(entry.getKey())) {
	            continue;
	        }
	        for (String key : entry.getValue()) {
	            String value = getFromCsvRow(item, key);
	            if (!StringUtils.isEmpty(value)) {
	                dataFragment.addReferentielAttribute(entry.getKey().name(), value);
	                if (ReferentielKey.MODEL.equals(entry.getKey()) && isDefaultMpnColumn(key)
	                        && ManufacturerPartNumbers.isPlausible(value)) {
	                    dataFragment.getExternalIds().getMpn().add(value);
	                }
	                removeFromSource(item, key);
	                break;
	            }
	        }
	    }
	}

	/**
	 * Adds structured external identifiers to the DataFragment.
	 *
	 * @param dataFragment DataFragment to add external ids
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 */
	private void addExternalIds(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    for (String key : candidateColumns(csvProperties.getMpn(), DEFAULT_MPN_COLUMNS)) {
	        String value = getFromCsvRow(item, key);
	        if (!StringUtils.isEmpty(value)) {
	            // Some feeds fill these columns with a category, a title or a seller name (GOU-3843)
	            if (ManufacturerPartNumbers.isPlausible(value)) {
	                dataFragment.getExternalIds().getMpn().add(value.trim());
	            }
	            removeFromSource(item, key);
	        }
	    }
	    for (String key : candidateColumns(csvProperties.getSku(), DEFAULT_SKU_COLUMNS)) {
	        String value = getFromCsvRow(item, key);
	        if (!StringUtils.isEmpty(value)) {
	            dataFragment.getExternalIds().getSku().add(value);
	            removeFromSource(item, key);
	        }
	    }
	}

	private boolean isDefaultMpnColumn(String key) {
	    return DEFAULT_MPN_COLUMNS.stream()
	            .anyMatch(candidate -> comparableCsvHeader(candidate).equals(comparableCsvHeader(key)));
	}

	/**
	 * Enforces the use of the affiliated URL if it is set.
	 *
	 * @param dataFragment DataFragment to enforce affiliated URL
	 */
	private void enforceAffiliatedUrl(DataFragment dataFragment) {
	    if (!StringUtils.isEmpty(dataFragment.getAffiliatedUrl())) {
	        dataFragment.setUrl(dataFragment.getAffiliatedUrl());
	    }
	    
	    if (StringUtils.isEmpty(dataFragment.getAffiliatedUrl())) {
	    	dataFragment.setAffiliatedUrl(dataFragment.getUrl());
	    }
	}

	/**
	 * Guarantees that an offer of a datasource declaring {@link CsvDataSourceProperties#getTrackedUrlPattern()} is
	 * never published with an untracked direct link: an url that does not match the pattern is rewritten with
	 * {@link CsvDataSourceProperties#getTrackingLinkTemplate()}, or the line is rejected when no usable template is set.
	 *
	 * @param dataFragment DataFragment whose final url (after {@link #enforceAffiliatedUrl(DataFragment)}) is checked
	 * @param config DataSourceProperties for configuration settings
	 * @throws ValidationException if the url is untracked and cannot be tracked
	 */
	void enforceTrackedUrl(DataFragment dataFragment, DataSourceProperties config) throws ValidationException {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    String url = dataFragment.getUrl();
	    if (StringUtils.isBlank(csvProperties.getTrackedUrlPattern()) || StringUtils.isEmpty(url)) {
	        return;
	    }
	    Pattern tracked = TRACKED_URL_PATTERNS.computeIfAbsent(csvProperties.getTrackedUrlPattern(), Pattern::compile);
	    if (tracked.matcher(url).find()) {
	        return;
	    }
	    String template = csvProperties.getTrackingLinkTemplate();
	    if (StringUtils.contains(template, CsvDataSourceProperties.TRACKING_LINK_PLACEHOLDER)) {
	        String trackedUrl = template.replace(CsvDataSourceProperties.TRACKING_LINK_PLACEHOLDER, URLEncoder.encode(url, StandardCharsets.UTF_8));
	        dataFragment.setUrl(trackedUrl);
	        dataFragment.setAffiliatedUrl(trackedUrl);
	        trackingRewrittenItems++;
	        return;
	    }
	    untrackedRejectedItems++;
	    throw new ValidationException("Untracked url and no tracking link template");
	}

	/**
	 * Imports all attributes from the CSV row into the DataFragment.
	 *
	 * @param dataFragment DataFragment to import attributes
	 * @param item Map representing a CSV line
	 * @param config DataSourceProperties for configuration settings
	 */
	private void importAllAttributes(DataFragment dataFragment, Map<String, String> item, DataSourceProperties config) {
	    CsvDataSourceProperties csvProperties = config.getCsvDatasource();
	    if (csvProperties.getImportAllAttributes()) {
	        for (Map.Entry<String, String> entry : item.entrySet()) {
	            dataFragment.addAttribute(entry.getKey(), entry.getValue(), config.getLanguage(), null);
	        }
	    }
	}
	/**
	 * Returns a safe log token for a CSV row: column count and key names only, never values.
	 * Avoids leaking affiliate API keys or PII that may appear in cell values.
	 */
	private static String dataFragment(Map<String, String> row)
	{
	    return row == null ? "null" : row.size() + " cols: " + row.keySet();
	}

	/**
	 * Remove an attribute from the source jackson csv map,
	 * @param item
	 * @param url
	 */
	private void removeFromSource(Map<String, String> item, String key) {
		if (item == null || key == null) {
			return;
		}
		String actualKey = actualCsvKey(item, key);
		if (actualKey != null) {
			item.remove(actualKey);
		}
		
	}

	private void removeFromSource(Map<String, String> item, Iterable<String> keys) {
		if (keys == null) {
			return;
		}
		for (String key : keys) {
			removeFromSource(item, key);
		}
	}
	
	
	
	
	
	
	
	



	private void handleAttributes(final DataFragment pd, final DataSourceProperties config, final String attrRaw, Logger dedicatedLogger) {

		if (StringUtils.isEmpty(attrRaw)) {
			return;
		}

		final String[] lines = attrRaw.split(config.getCsvDatasource().getAttributesSplitChar());

		for (final String line : lines) {

			// Limit to 2 so that values containing the separator (e.g. URLs with "://") are preserved intact.
			final String[] frags = line.split(config.getCsvDatasource().getAttributesKeyValSplitChar(), 2);
			if (frags.length != 2) {
				dedicatedLogger.info("Was expecting two fragments, got {} : {} at {}", frags.length, line, config.getName());
			} else {
				String key = frags[0];
				String value = frags[1];
				if (null != config.getCsvDatasource().getAttributesKeyKeepAfter()) {

					int pos = key.indexOf(config.getCsvDatasource().getAttributesKeyKeepAfter());
					if (-1 != pos) {
						key = key.substring(pos + 1).trim();
					}
				}

				// Splitters from conf
				pd.addAttribute(key, value, config.getLanguage(), null);
			}
		}

	}

	/**
	 * Get a value from a named csv row
	 *
	 * @param item
	 * @param colName
	 * @return
	 */
	private List<String> candidateColumns(String configuredColumn, List<String> defaultColumns) {
	    LinkedHashSet<String> candidates = new LinkedHashSet<>();
	    if (!StringUtils.isEmpty(configuredColumn)) {
	        candidates.add(configuredColumn);
	    }
	    candidates.addAll(defaultColumns);
	    return candidates.stream().toList();
	}

	private List<String> candidateColumns(Set<String> configuredColumns, List<String> defaultColumns) {
	    LinkedHashSet<String> candidates = new LinkedHashSet<>();
	    if (configuredColumns != null) {
	        candidates.addAll(configuredColumns);
	    }
	    candidates.addAll(defaultColumns);
	    return candidates.stream().toList();
	}

	private String getFromCsvRow(final Map<String, String> item, final String colName) {
		String actualKey = actualCsvKey(item, colName);
		return actualKey == null ? null : item.get(actualKey);
		
	}

	private String getFromCsvRow(final Map<String, String> item, final Iterable<String> colNames) {
		if (colNames == null) {
			return null;
		}
		for (String colName : colNames) {
			String value = getFromCsvRow(item, colName);
			if (!StringUtils.isEmpty(value)) {
				return value;
			}
		}
		return null;
	}

	private String actualCsvKey(final Map<String, String> item, final String colName)
	{
		if (item == null || colName == null)
		{
			return null;
		}
		if (item.containsKey(colName))
		{
			return colName;
		}
		if (resolvedKeysCache.containsKey(colName))
		{
			final String cached = resolvedKeysCache.get(colName);
			return "".equals(cached) ? null : cached;
		}

		final String normalized = colName.trim();
		final String comparable = comparableCsvHeader(colName);
		final String trimmedMatch = item.keySet().stream()
				.filter(key -> key != null && key.trim().equalsIgnoreCase(normalized))
				.findFirst()
				.orElse(null);
		if (trimmedMatch != null)
		{
			resolvedKeysCache.put(colName, trimmedMatch);
			return trimmedMatch;
		}
		final String comparableMatch = item.keySet().stream()
				.filter(key -> comparableCsvHeader(key).equals(comparable))
				.findFirst()
				.orElse(null);

		resolvedKeysCache.put(colName, comparableMatch != null ? comparableMatch : "");
		return comparableMatch;
	}

	static String comparableCsvHeader(String value)
	{
		if (value == null)
		{
			return "";
		}
		return COMPARABLE_HEADER_CACHE.computeIfAbsent(value, val -> {
			String normalized = IdHelper.sanitizeAndNormalize(val);
			if (!normalized.isEmpty() && normalized.charAt(0) == '\ufeff')
			{
				normalized = normalized.substring(1);
			}
			normalized = stripWrappingHeaderQuotes(normalized);
			// Use pre-compiled patterns to avoid Pattern.compile on every cache-miss invocation.
			normalized = DIACRITIC_PATTERN.matcher(
					Normalizer.normalize(normalized, Normalizer.Form.NFD))
					.replaceAll("")
					.toLowerCase(Locale.ROOT);
			return NON_ALPHANUM_PATTERN.matcher(normalized).replaceAll("");
		});
	}

	private static String stripWrappingHeaderQuotes(String value) {
		String trimmed = value.trim();
		while (trimmed.length() >= 2
				&& ((trimmed.charAt(0) == '"' && trimmed.charAt(trimmed.length() - 1) == '"')
						|| (trimmed.charAt(0) == '\'' && trimmed.charAt(trimmed.length() - 1) == '\''))) {
			trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
		}
		return trimmed;
	}

	private String feedLogToken(DataSourceProperties dsProperties, Set<String> urls) {
		if (!StringUtils.isEmpty(dsProperties.getFeedKey())) {
			return dsProperties.getFeedKey();
		}
		if (urls != null && urls.size() == 1) {
			return loggableFeedUrl(urls.iterator().next());
		}
		return dsProperties.getDatasourceConfigName();
	}

	/** Tells the line registry (GOU-5704) that a line was refused, when it records the read. */
	private static void refused(FeedLineRegistry.FeedLineRead lineRead) {
		if (lineRead != null) {
			lineRead.refused();
		}
	}

	/**
	 * Returns how a feed URL appears in logs and health details: feed URLs can carry API keys as path
	 * segments (Awin, Effinity {@code apiv3/{key}/...}) or query values. Only the scheme, host and port of the URL are
	 * kept (see {@link RemoteFileCachingService#loggableUrl(String)}), followed by the first characters of its SHA-256
	 * so that two feeds of the same host stay distinguishable.
	 *
	 * @param url feed URL
	 * @return text safe to log, or {@code null} when no URL was supplied
	 */
	static String loggableFeedUrl(String url) {
		return RemoteFileCachingService.loggableFeedUrl(url);
	}

	private List<String> getCategoryFromCsvRows(Map<String, String> item) {
		Set<String> catsColumns = new HashSet<String>(item.keySet());
		
		List<String> catCols = catsColumns.stream()
							.filter(e -> e.toLowerCase().contains("categor"))
							.toList();
		
		List<String> catValues = catCols.stream().sorted()
							.map(e -> item.get(e) )
							.filter(e -> !StringUtils.isEmpty(e))
							.toList();

		catCols.forEach(e -> {
            // Delete from source
            removeFromSource(item, e);
		});
		
		
		return catValues;
	}

	/**
	 * Read of a feed URL in progress: its {@link FeedKeys} key and its start (epoch ms), which identifies it, its
	 * datasource and feed label for the logs, and its feed log.
	 */
	private record CurrentRead(String feedKey, long startedAt, String feed, Logger feedLogger) {
	}
}
