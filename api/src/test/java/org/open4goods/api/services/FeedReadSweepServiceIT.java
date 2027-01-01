package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.dto.GroupExpiryReport;
import org.open4goods.api.services.FeedReadSweepService.GroupSweep;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.data.elasticsearch.core.query.Query;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.elasticsearch.indices.RefreshRequest;
import co.elastic.clients.elasticsearch.indices.RefreshResponse;

/**
 * GOU-4803, GOU-4952, GOU-4970: the sweep of the offers of a merchant once a pass validly read all its feeds, against
 * a real Elasticsearch with the production {@code product-mappings.json}. The products are found by {@code price.offerFeedKeys}, then take the newer
 * offer state still in the indexation queue, and the offers of the feed are filtered in memory in {@code price.offers}
 * and {@code price.feedOffers}. A dry run counts and writes nothing; in mode on the expired offers leave the products,
 * whose prices are recomputed and written by the guarded script, which leaves a product changed between the read and
 * the write as it is, and a product whose newer state still waits in the queue too. The offers of another feed of the
 * same merchant are never touched. Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -am -Dit.test=FeedReadSweepServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (Docker required).
 */
@SharedElasticsearch
class FeedReadSweepServiceIT {

	/** Offer of feed A seen before its read, a fresh offer of fnac.com without feed. */
	private static final long STALE = 3_000_000_000_031L;
	/** Offer of feed A seen during its read. */
	private static final long FRESH = 3_000_000_000_032L;
	/** Offer of feed A seen before its read, but the ingestion writes the product between the read and the write. */
	private static final long CHANGED_MEANWHILE = 3_000_000_000_033L;
	/** Offer of feed B of the same merchant, seen before the read of feed A: not selected. */
	private static final long OTHER_FEED = 3_000_000_000_034L;
	/** Offer of feed A seen before its read, kept apart; the fresh offer of feed B shown. */
	private static final long KEPT_APART = 3_000_000_000_035L;
	/** Offer of feed A seen before its read in the index, during it in the state waiting in the queue. */
	private static final long QUEUED_FRESH = 3_000_000_000_036L;
	/** Offer of feed A seen before its read, in the index and in a newer state waiting in the queue. */
	private static final long QUEUED_STALE = 3_000_000_000_037L;
	/** Offer of feed A seen before its read, shown; the fresh offer of feed B kept apart takes its place. */
	private static final long REPLACED = 3_000_000_000_038L;

	private static final long HOUR = Duration.ofHours(1).toMillis();
	private static final Duration SWEEP_DELAY = Duration.ofMinutes(5);
	private static final long NOW = System.currentTimeMillis();
	private static final long READ = NOW - 2 * HOUR;
	private static final long LAST_CHANGE = NOW - HOUR;
	private static final long QUEUED_LAST_CHANGE = NOW - HOUR / 4;
	private static final long CONCURRENT_LAST_CHANGE = NOW - HOUR / 60;

	private static final String URL_A = "https://feeds.example.org/darty.csv?key=secret";
	private static final String FEED_A = FeedKeys.of("darty.yml", URL_A);
	private static final String FEED_B = FeedKeys.of("darty-awin.yml", "https://productdata.awin.com/fid/1/feed.csv");

	static ElasticsearchClient client;
	static ElasticsearchOperations operations;

	@BeforeAll
	static void connect() {
		ClientConfiguration configuration = ClientConfiguration.builder()
				.connectedTo(SharedElasticsearchContainer.httpHostAddress()).build();
		client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(configuration));
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
		operations.indexOps(Product.class).createWithMapping();

		Product keptApart = product(KEPT_APART, LAST_CHANGE, offer("darty.com", 489.0, NOW - HOUR, FEED_B));
		keptApart.getPrice().getFeedOffers().add(offer("darty.com", 479.0, NOW - 20 * HOUR, FEED_A));
		keptApart.getPrice().refreshDatasources();
		Product replaced = product(REPLACED, LAST_CHANGE, offer("darty.com", 479.0, NOW - 20 * HOUR, FEED_A));
		replaced.getPrice().getFeedOffers().add(offer("darty.com", 489.0, NOW - HOUR, FEED_B));
		replaced.getPrice().refreshDatasources();
		operations.save(List.of(
				product(STALE, LAST_CHANGE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A),
						offer("fnac.com", 649.0, NOW - HOUR, null)),
				product(FRESH, LAST_CHANGE, offer("darty.com", 599.0, NOW - HOUR, FEED_A)),
				product(CHANGED_MEANWHILE, LAST_CHANGE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A),
						offer("fnac.com", 649.0, NOW - HOUR, null)),
				product(OTHER_FEED, LAST_CHANGE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_B)), keptApart,
				product(QUEUED_FRESH, LAST_CHANGE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A)),
				product(QUEUED_STALE, LAST_CHANGE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A),
						offer("fnac.com", 649.0, NOW - HOUR, null)),
				replaced), IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
	}

	@Test
	void aDryRunCountsThenOnExpiresTheOffersOfTheFeedAndKeepsConcurrentAndQueuedChanges() throws Exception {
		FeedReadJournalService journal = journal("darty.yml");
		// The realtime aggregation queued newer states of two products, not indexed yet (no worker)
		Product queuedFresh = product(QUEUED_FRESH, QUEUED_LAST_CHANGE,
				offer("darty.com", 589.0, NOW - HOUR / 2, FEED_A));
		Product queuedStale = product(QUEUED_STALE, QUEUED_LAST_CHANGE,
				offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A), offer("fnac.com", 639.0, NOW - HOUR / 2, null));
		// Reads like the production repository; once armed, the ingestion writes CHANGED_MEANWHILE once, after the
		// page that read it took the queued states and before its bulk
		AtomicBoolean armed = new AtomicBoolean();
		AtomicBoolean changed = new AtomicBoolean();
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations) {
			@Override
			public int applyNewerOfferStates(Collection<Product> products) {
				int replacedCount = super.applyNewerOfferStates(products);
				boolean readIt = products.stream().anyMatch(product -> product.getId() == CHANGED_MEANWHILE);
				if (readIt && armed.get() && changed.compareAndSet(false, true)) {
					try {
						client.update(u -> u.index(Product.INDEX_ALIAS).id(String.valueOf(CHANGED_MEANWHILE))
								.doc(Map.of("lastChange", CONCURRENT_LAST_CHANGE, "offersCount", 7)), Map.class);
					} catch (Exception e) {
						throw new IllegalStateException(e);
					}
				}
				return replacedCount;
			}
		};
		repository.addToFullindexationQueue(List.of(queuedFresh, queuedStale));

		// Dry run: the counts, nothing written, one INFO line without the feed URL
		Logger sweepLogger = (Logger) LoggerFactory.getLogger(FeedReadSweepService.class);
		ListAppender<ILoggingEvent> logs = new ListAppender<>();
		logs.start();
		sweepLogger.addAppender(logs);
		sweepLogger.setLevel(Level.INFO);
		List<GroupSweep> dryRun;
		try {
			dryRun = service(repository, journal, Mode.DRY_RUN).sweepSettledReads(() -> NOW);
		} finally {
			sweepLogger.detachAppender(logs);
			sweepLogger.setLevel(null);
		}
		assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
				.filteredOn(line -> line.startsWith("Sweep of group "))
				.singleElement().asString()
				.contains("darty.yml", "7 products, 7 offers (6 shown), 5 expired (4 shown)").doesNotContain("secret");

		// QUEUED_FRESH counts its queued fresh offer, not the expired one of the index
		assertThat(dryRun).singleElement().satisfies(sweep -> {
			assertThat(sweep.datasourceConfigName()).isEqualTo("darty.yml");
			assertThat(sweep.expiredBefore()).isEqualTo(READ);
			assertThat(List.of(sweep.products(), sweep.offers(), sweep.offersShown(), sweep.expired(),
					sweep.expiredShown())).containsExactly(7L, 7L, 6L, 5L, 4L);
			assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(0L, 0L, 0L);
		});
		assertThat(get(STALE).getPrice().getOffers()).hasSize(2);
		assertThat(get(KEPT_APART).getPrice().getFeedOffers()).hasSize(1);

		// On
		armed.set(true);
		FeedReadSweepService on = service(repository, journal, Mode.ON);
		GroupSweep sweep = on.sweep("darty.yml", READ, NOW);

		assertThat(List.of(sweep.products(), sweep.offers(), sweep.offersShown(), sweep.expired(), sweep.expiredShown()))
				.containsExactly(7L, 7L, 6L, 5L, 4L);
		assertThat(changed).isTrue();
		// STALE, KEPT_APART and REPLACED written; CHANGED_MEANWHILE and QUEUED_STALE left as they were
		assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(3L, 2L, 0L);
		Product stale = get(STALE);
		assertThat(stale.getLastChange()).isEqualTo(LAST_CHANGE);
		assertThat(stale.getOffersCount()).isEqualTo(1);
		assertThat(stale.getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
		assertThat(stale.getPrice().getOfferFeedKeys()).isEmpty();
		Product keptApart = get(KEPT_APART);
		assertThat(keptApart.getPrice().getFeedOffers()).isEmpty();
		assertThat(keptApart.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(keptApart.getPrice().getOfferFeedKeys()).containsExactly(FEED_B);
		// The offer of feed B kept apart takes the place of the expired offer of feed A
		Product replaced = get(REPLACED);
		assertThat(replaced.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(replaced.getPrice().getFeedOffers()).isEmpty();
		assertThat(replaced.getPrice().getMinPrice().getPrice()).isEqualTo(489.0);
		assertThat(replaced.getPrice().getOfferFeedKeys()).containsExactly(FEED_B);
		// The guard saw the new lastChange: the concurrent write is kept
		assertThat(get(CHANGED_MEANWHILE).getOffersCount()).isEqualTo(7);
		assertThat(get(CHANGED_MEANWHILE).getPrice().getOffers()).hasSize(2);
		// Newer state in the queue: the update carried its lastChange, so the guard left the index as it was until the
		// queue writes it; the queued product itself is not changed
		Product queuedStaleIndexed = get(QUEUED_STALE);
		assertThat(queuedStaleIndexed.getLastChange()).isEqualTo(LAST_CHANGE);
		assertThat(queuedStaleIndexed.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey)
				.containsExactlyInAnyOrder(FEED_A, null);
		assertThat(queuedStale.getPrice().getOffers()).hasSize(2);
		// Fresh offer of the feed in the queue: neither counted nor removed
		assertThat(get(QUEUED_FRESH).getLastChange()).isEqualTo(LAST_CHANGE);
		assertThat(get(QUEUED_FRESH).getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey)
				.containsExactly(FEED_A);
		assertThat(queuedFresh.getPrice().getOffers()).hasSize(1);
		// Fresh offer of the feed, offer of another feed of the same merchant: untouched
		assertThat(get(FRESH).getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
		assertThat(get(OTHER_FEED).getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(on.report()).extracting(GroupExpiryReport::lastSweep).containsExactly(sweep);

		// The next read gives the offer of STALE again: counted as come back
		Product cameBack = get(STALE);
		cameBack.getPrice().getOffers().add(offer("darty.com", 589.0, NOW - HOUR / 2, FEED_A));
		cameBack.getPrice().refreshDatasources();
		operations.save(cameBack, IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
		// The api restarts in between (GOU-4953): same measure, and the pass already swept is not swept again
		FeedReadSweepService restarted = service(repository, journal, Mode.ON);
		assertThat(restarted.report()).isEqualTo(on.report());
		assertThat(restarted.sweepSettledReads(() -> NOW)).isEmpty();
		GroupSweep next = restarted.sweep("darty.yml", NOW - 3 * HOUR / 2, NOW);
		assertThat(next.previousExpired()).isEqualTo(5);
		assertThat(next.cameBack()).isEqualTo(1);
	}

	/**
	 * GOU-4952: the two feeds of ManoMano are read in one pass, feed A first. Nothing is swept until feed Z is read too,
	 * then the merchant is swept once: only the product neither feed gives has expired, and the product that moved from
	 * A to Z counts in {@code movedShown}. The merchant whose name starts the same is not touched.
	 */
	@Test
	void aMerchantOfSeveralFeedsIsSweptOnceItsPassIsComplete() throws Exception {
		String urlA = "https://productdata.awin.com/fid/10/feed.csv";
		String urlZ = "https://productdata.awin.com/fid/36/feed.csv";
		String feedA = FeedKeys.of("manomano.fr", urlA);
		String feedZ = FeedKeys.of("manomano.fr", urlZ);
		String retired = FeedKeys.of("manomano.fr", "https://productdata.awin.com/fid/99/feed.csv");
		String otherMerchant = FeedKeys.of("manomano.fr-pro", urlA);
		long pass = NOW - 6 * HOUR;
		long before = NOW - 28 * HOUR;
		long gone = 3_000_000_000_041L;
		long moved = 3_000_000_000_042L;
		// Read in Z before A lost it: the rule by feed would not have made it disappear
		long movedEarly = 3_000_000_000_043L;
		long goneFromRetired = 3_000_000_000_044L;
		long other = 3_000_000_000_045L;
		Product movedProduct = product(moved, LAST_CHANGE, offer("manomano.fr", 90.0, pass + 4 * HOUR, feedZ));
		movedProduct.getPrice().getFeedOffers().add(offer("manomano.fr", 91.0, before, feedA));
		movedProduct.getPrice().refreshDatasources();
		Product movedEarlyProduct = product(movedEarly, LAST_CHANGE, offer("manomano.fr", 80.0, pass + HOUR, feedZ));
		movedEarlyProduct.getPrice().getFeedOffers().add(offer("manomano.fr", 81.0, before, feedA));
		movedEarlyProduct.getPrice().refreshDatasources();
		operations.save(List.of(product(gone, LAST_CHANGE, offer("manomano.fr", 70.0, before, feedA)), movedProduct,
				movedEarlyProduct, product(goneFromRetired, LAST_CHANGE, offer("manomano.fr", 60.0, before, retired)),
				product(other, LAST_CHANGE, offer("manomano-pro.fr", 50.0, before, otherMerchant))),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();

		long[] clock = { pass };
		FeedReadJournalService journal = journal(clock);
		DataSourceProperties manomano = new DataSourceProperties();
		manomano.setDatasourceConfigName("manomano.fr");
		manomano.setCsvDatasource(new CsvDataSourceProperties());
		manomano.getCsvDatasource().setDatasourceUrls(Set.of(urlA, urlZ));
		read(journal, feedA, before, null);
		read(journal, feedZ, before, null);
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);
		FeedReadSweepService service = service(repository, journal, Mode.ON);

		journal.startPass(List.of(manomano), List.of(manomano));
		clock[0] = pass + 3 * HOUR;
		read(journal, feedA, pass + 2 * HOUR, pass);
		assertThat(service.sweepSettledReads(() -> NOW)).isEmpty();
		assertThat(get(gone).getPrice().getOffers()).hasSize(1);

		clock[0] = pass + 5 * HOUR;
		read(journal, feedZ, pass + HOUR, pass);
		List<GroupSweep> sweeps = service.sweepSettledReads(() -> NOW);

		assertThat(sweeps).singleElement().satisfies(sweep -> {
			assertThat(sweep.datasourceConfigName()).isEqualTo("manomano.fr");
			assertThat(sweep.expiredBefore()).isEqualTo(pass);
			assertThat(List.of(sweep.products(), sweep.offers(), sweep.offersShown(), sweep.expired(),
					sweep.expiredShown(), sweep.movedShown())).containsExactly(4L, 6L, 4L, 4L, 2L, 1L);
			assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(4L, 0L, 0L);
		});
		assertThat(get(gone).getPrice().getOffers()).isEmpty();
		assertThat(get(goneFromRetired).getPrice().getOffers()).isEmpty();
		assertThat(get(moved).getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(feedZ);
		assertThat(get(moved).getPrice().getFeedOffers()).isEmpty();
		assertThat(get(other).getPrice().getOffers()).hasSize(1);
		// Swept once per pass; a read queued by hand afterwards sweeps nothing
		assertThat(service.sweepSettledReads(() -> NOW)).isEmpty();
		read(journal, feedA, pass + 5 * HOUR, null);
		assertThat(service.sweepSettledReads(() -> NOW)).isEmpty();
	}

	/** GOU-4375: the offer a feed no longer gives leaves the prices of its market, the French ones do not move. */
	@Test
	void theOffersOfAnotherMarketAreSweptInTheirMarket() throws Exception {
		String group = "mediamarkt.at.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		long both = 3_000_000_000_046L;
		long austrianOnly = 3_000_000_000_047L;
		long fresh = 3_000_000_000_048L;
		operations.save(List.of(
				austrian(product(both, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null)),
						offer("mediamarkt.at", 499.0, NOW - 20 * HOUR, feedKey),
						offer("cyberport.at", 549.0, NOW - HOUR, null)),
				austrian(new Product(austrianOnly), offer("mediamarkt.at", 499.0, NOW - 20 * HOUR, feedKey)),
				austrian(new Product(fresh), offer("mediamarkt.at", 499.0, NOW - HOUR, feedKey))),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();

		GroupSweep sweep = service(new ProductRepository(withoutWorkers(), operations), journal(group), Mode.ON)
				.sweep(group, READ, NOW);

		assertThat(List.of(sweep.products(), sweep.offers(), sweep.offersShown(), sweep.expired(), sweep.expiredShown()))
				.containsExactly(3L, 3L, 3L, 2L, 2L);
		assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(2L, 0L, 0L);
		Product soldInBoth = get(both);
		assertThat(soldInBoth.getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
		assertThat(soldInBoth.getOffersCount()).isEqualTo(1);
		assertThat(soldInBoth.getPrice().forMarket(Market.AT).getOffers())
				.extracting(AggregatedPrice::getDatasourceName).containsExactly("cyberport.at");
		assertThat(soldInBoth.getPrice().forMarket(Market.AT).getMinPrice().getPrice()).isEqualTo(549.0);
		assertThat(soldInBoth.offersCount(Market.AT)).isEqualTo(1);
		assertThat(soldInBoth.getPrice().getOfferFeedKeys()).isEmpty();
		assertThat(get(austrianOnly).offersCount(Market.AT)).isZero();
		assertThat(get(fresh).offersCount(Market.AT)).isEqualTo(1);
		assertThat(get(fresh).getPrice().getOfferFeedKeys()).containsExactly(feedKey);
	}

	/**
	 * GOU-5237: the row a feed no longer gives leaves both markets it was sold on; the Belgian offer of another declared
	 * source stays, with what the next computations need.
	 */
	@Test
	void theOffersOfASecondMarketAreSweptWithTheirRow() throws Exception {
		String group = "cdiscount.com.yml";
		long id = 3_000_000_000_049L;
		Product product = product(id, LAST_CHANGE,
				offer("cdiscount.com", 299.0, NOW - 20 * HOUR, FeedKeys.of(group, URL_A)),
				offer("fnac.com", 319.0, NOW - HOUR, null));
		product.setVertical("smartphones");
		SecondMarket belgium = new SecondMarket(Market.BE, Set.of("smartphones"));
		for (AggregatedPrice offer : List.copyOf(product.getPrice().getOffers())) {
			product.getPrice().addOffer(offer.forSecondMarket(belgium));
		}
		product.setOffersCount(Market.BE, 2);
		operations.save(product, IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();

		GroupSweep sweep = service(new ProductRepository(withoutWorkers(), operations), journal(group), Mode.ON)
				.sweep(group, READ, NOW);

		assertThat(List.of(sweep.products(), sweep.expired(), sweep.updated())).containsExactly(1L, 2L, 1L);
		Product swept = get(id);
		assertThat(swept.getOffersCount()).isEqualTo(1);
		assertThat(swept.getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
		assertThat(swept.offersCount(Market.BE)).isEqualTo(1);
		AggregatedPrice belgian = swept.getPrice().forMarket(Market.BE).getMinPrice();
		assertThat(belgian.getDatasourceName()).isEqualTo("fnac.com");
		assertThat(belgian.getHomeMarket()).isEqualTo(Market.FR);
		assertThat(belgian.getStockStatus()).isEqualTo(InStock.UNKNOWN);
		assertThat(belgian.isDeclaredFor("smartphones")).isTrue();
		assertThat(belgian.isDeclaredFor("tv")).isFalse();
	}

	/**
	 * GOU-4953: the pass was complete when the api stopped, before or during its sweep: nothing is recorded, and the
	 * sweep runs after the restart.
	 */
	@Test
	void aSweepCutByTheStopOfTheApiRunsAfterTheRestart() throws Exception {
		FeedReadJournalService journal = journal("darty.yml");
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);
		FeedReadSweepService stopped = service(repository, journal, Mode.DRY_RUN);
		stopped.stop();
		assertThat(stopped.sweepSettledReads(() -> NOW)).isEmpty();
		assertThat(stopped.report()).isEmpty();

		assertThat(service(repository, journal, Mode.DRY_RUN).sweepSettledReads(() -> NOW)).singleElement()
				.satisfies(sweep -> assertThat(sweep.expiredBefore()).isEqualTo(READ));
	}

	/**
	 * GOU-4970: the api stops during a write, which fails: the partial sweep is not recorded, and the group is swept
	 * after the restart.
	 */
	@Test
	void aSweepWhoseWriteIsCutByTheStopOfTheApiRunsAfterTheRestart() throws Exception {
		List<Long> ids = List.of(3_000_000_000_051L, 3_000_000_000_052L, 3_000_000_000_053L);
		FeedReadJournalService journal = journalOfExpiredProducts("boulanger.yml", ids);
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);
		AtomicReference<FeedReadSweepService> running = new AtomicReference<>();
		ElasticsearchClient cut = failingBulk(() -> running.get().stop());
		running.set(service(repository, cut, journal, Mode.ON));

		assertThat(running.get().sweepSettledReads(() -> NOW)).isEmpty();
		assertThat(running.get().report()).isEmpty();
		// Called directly: the failure of the write is the cause
		running.set(service(repository, cut, journal, Mode.ON));
		assertThatThrownBy(() -> running.get().sweep("boulanger.yml", READ, NOW))
				.isInstanceOf(CancellationException.class).hasCauseInstanceOf(IOException.class);

		assertThat(service(repository, journal, Mode.ON).sweepSettledReads(() -> NOW)).singleElement()
				.satisfies(sweep -> assertThat(List.of(sweep.products(), sweep.updated(), sweep.failed()))
						.containsExactly(3L, 3L, 0L));
		assertThat(ids).allSatisfy(id -> assertThat(get(id).getPrice().getOffers()).isEmpty());
	}

	/** A write that fails while the api runs ends the sweep, recorded with its failures: not done again (GOU-4970). */
	@Test
	void aSweepWhoseWriteFailsWithoutAStopIsRecorded() throws Exception {
		FeedReadJournalService journal = journalOfExpiredProducts("rueducommerce.yml",
				List.of(3_000_000_000_061L, 3_000_000_000_062L, 3_000_000_000_063L));
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);
		FeedReadSweepService service = service(repository, failingBulk(() -> { }), journal, Mode.ON);

		List<GroupSweep> sweeps = service.sweepSettledReads(() -> NOW);

		// Ended at its first page of two products
		assertThat(sweeps).singleElement().satisfies(sweep -> assertThat(
				List.of(sweep.products(), sweep.updated(), sweep.failed())).containsExactly(2L, 0L, 2L));
		assertThat(service.sweepSettledReads(() -> NOW)).isEmpty();
		FeedReadSweepService restarted = service(repository, journal, Mode.ON);
		assertThat(restarted.report()).extracting(GroupExpiryReport::lastSweep).containsExactlyElementsOf(sweeps);
		assertThat(restarted.sweepSettledReads(() -> NOW)).isEmpty();
	}

	/**
	 * GOU-5311: a pass whose last read was settled less than the sweep delay ago is not swept, and does not hold back the
	 * group after it; it is swept once the delay has passed.
	 */
	@Test
	void aGroupWaitsForTheSweepDelayWithoutHoldingBackTheOthers() throws Exception {
		long[] clock = { READ };
		FeedReadJournalService journal = journal(clock);
		readByPass(journal, "electrodepot.yml");
		journal.settleReads();
		readByPass(journal, "boulanger.fr");
		// Settled by the first sweep check
		clock[0] = NOW;
		assertThat(journal.groups()).containsExactlyInAnyOrder("boulanger.fr", "electrodepot.yml");
		FeedReadSweepService service = service(new ProductRepository(withoutWorkers(), operations), journal, Mode.DRY_RUN);

		assertThat(service.sweepSettledReads(() -> NOW)).extracting(GroupSweep::datasourceConfigName)
				.containsExactly("electrodepot.yml");
		assertThat(service.sweepSettledReads(() -> NOW + SWEEP_DELAY.toMillis() - 1)).isEmpty();
		assertThat(service.sweepSettledReads(() -> NOW + SWEEP_DELAY.toMillis())).singleElement().satisfies(sweep -> {
			assertThat(sweep.datasourceConfigName()).isEqualTo("boulanger.fr");
			assertThat(sweep.expiredBefore()).isEqualTo(READ);
		});
		assertThat(service.sweepSettledReads(() -> NOW + 2 * SWEEP_DELAY.toMillis())).isEmpty();
	}

	/**
	 * GOU-5311: the search still gives the version of a product from before the read, the fresh one is written after the
	 * refresh that starts the sweep. The guard compares with the real document: {@code noop}, the fresh offer stays.
	 */
	@Test
	void aFreshProductNotVisibleToTheSearchYetKeepsItsOffer() throws Exception {
		long id = 3_000_000_000_071L;
		String group = "brasero-artisan.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		FeedReadJournalService journal = journalOfExpiredProducts(group, List.of(id));
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations) {
			@Override
			public SearchHits<Product> search(Query query, String indexName) {
				operations.save(product(id, CONCURRENT_LAST_CHANGE, offer("merchant.example", 589.0, NOW - HOUR, feedKey)),
						IndexCoordinates.of(Product.INDEX_ALIAS));
				return super.search(query, indexName);
			}
		};

		List<GroupSweep> sweeps = service(repository, journal, Mode.ON).sweepSettledReads(() -> NOW);

		// Counted expired: the search gave the old version
		assertThat(sweeps).singleElement().satisfies(sweep -> assertThat(
				List.of(sweep.products(), sweep.expired(), sweep.updated(), sweep.noop(), sweep.failed()))
				.containsExactly(1L, 1L, 0L, 1L, 0L));
		refresh();
		assertThat(get(id).getLastChange()).isEqualTo(CONCURRENT_LAST_CHANGE);
		assertThat(get(id).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getTimeStamp()).isEqualTo(NOW - HOUR));
	}

	/**
	 * GOU-5708: an offer whose line the registry skips is older than the pass, and soon than 48 h. Without the registry
	 * the sweep leaves it out, as before. With it, such an offer is alive by its {@code expiresAt} and the registry
	 * decides: the one whose GTIN it no longer holds expires, the other stays. The sweep waits for the merge of the run.
	 */
	@Test
	void theLineRegistryDecidesForTheOffersItFollows() throws Exception {
		String group = "skipped.example.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		long held = 3_000_000_000_081L;
		long gone = 3_000_000_000_082L;
		long byDate = 3_000_000_000_083L;
		operations.save(List.of(
				product(held, LAST_CHANGE, extended(offer("merchant.example", 599.0, NOW - 72 * HOUR, feedKey))),
				product(gone, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null),
						extended(offer("merchant.example", 599.0, NOW - 72 * HOUR, feedKey))),
				product(byDate, LAST_CHANGE, offer("merchant.example", 599.0, NOW - 20 * HOUR, feedKey))),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);

		GroupSweep without = service(repository, journal(group), Mode.DRY_RUN).sweep(group, READ, NOW);
		assertThat(List.of(without.products(), without.offers(), without.expired())).containsExactly(3L, 1L, 1L);

		FeedReadJournalService journal = journal(group);
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(Mode.ON, 0.7, journal);
		AtomicBoolean merging = new AtomicBoolean(true);
		expiry.follow(new OfferExpiryByFeedRead.FollowedOffers() {
			@Override
			public boolean isAbsent(String datasourceConfigName, long gtin, long seenAt) {
				return group.equals(datasourceConfigName) && gtin == gone && seenAt < READ;
			}

			@Override
			public boolean isMerging(String datasourceConfigName) {
				return merging.get();
			}
		});
		FeedReadSweepService followed = new FeedReadSweepService(repository, client, Product.INDEX_ALIAS, 2, Mode.ON,
				SWEEP_DELAY, journal, expiry, new BatchPause(() -> null));
		assertThat(followed.sweepSettledReads(() -> NOW)).as("the run of the pass is not merged").isEmpty();
		merging.set(false);

		assertThat(followed.sweepSettledReads(() -> NOW)).singleElement().satisfies(sweep -> {
			assertThat(List.of(sweep.products(), sweep.offers(), sweep.expired())).containsExactly(3L, 3L, 2L);
			assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(2L, 0L, 0L);
		});
		assertThat(get(held).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getExpiresAt()).isEqualTo(NOW + 120 * HOUR));
		assertThat(get(gone).getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("fnac.com");
		assertThat(get(byDate).getPrice().getOffers()).isEmpty();
	}

	/**
	 * GOU-5708: the offers of the GTINs the registry no longer holds lose their {@code expiresAt}, in their group only and
	 * when seen before the merge; those older than 2 days leave the product. The write is the guarded one of the sweeps:
	 * a product the ingestion wrote meanwhile is left as it is, and done at the next call.
	 */
	@Test
	void theOffersOfTheGtinsTheRegistryNoLongerHoldsLoseTheirLongerValidity() throws Exception {
		String group = "absent.example.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		long merged = NOW - HOUR / 2;
		long old = 3_000_000_000_091L;
		long recent = 3_000_000_000_092L;
		long seenSince = 3_000_000_000_093L;
		long changedMeanwhile = 3_000_000_000_094L;
		long unknown = 3_000_000_000_095L;
		operations.save(List.of(
				product(old, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null),
						extended(offer("merchant.example", 599.0, NOW - 72 * HOUR, feedKey)),
						extended(offer("darty.com", 589.0, NOW - 72 * HOUR, FEED_B))),
				product(recent, LAST_CHANGE, extended(offer("merchant.example", 599.0, NOW - 2 * HOUR, feedKey))),
				product(seenSince, LAST_CHANGE, extended(offer("merchant.example", 599.0, NOW - HOUR / 4, feedKey))),
				product(changedMeanwhile, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null),
						extended(offer("merchant.example", 599.0, NOW - 72 * HOUR, feedKey)))),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		Path folder = Files.createTempDirectory("feed-line-absent");
		Path file = folder.resolve(FeedLineRegistryFiles.safeName(group) + "." + merged + FeedLineAbsentOffers.SUFFIX);
		try (FeedLineRegistryFiles.RecordWriter writer = new FeedLineRegistryFiles.RecordWriter(file,
				new FeedLineRegistryFiles.Header(FeedLineRegistryFiles.ABSENT_MAGIC, FeedLineRegistryFiles.CONFIRMED_VERSION,
						merged, 0, group, "merchant.example"))) {
			for (long id : List.of(old, recent, seenSince, changedMeanwhile, unknown)) {
				writer.write(id, 0, 0);
			}
			writer.finish();
		}
		// The ingestion writes a product once, between its read and its write
		AtomicBoolean changed = new AtomicBoolean();
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations) {
			@Override
			public int applyNewerOfferStates(Collection<Product> products) {
				if (products.stream().anyMatch(product -> product.getId() == changedMeanwhile)
						&& changed.compareAndSet(false, true)) {
					try {
						client.update(u -> u.index(Product.INDEX_ALIAS).id(String.valueOf(changedMeanwhile))
								.doc(Map.of("lastChange", CONCURRENT_LAST_CHANGE)), Map.class);
					} catch (Exception e) {
						throw new IllegalStateException(e);
					}
				}
				return super.applyNewerOfferStates(products);
			}
		};
		// As in mode on: the registry follows the offers, their expiresAt counts
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(Mode.OFF, 0.7, null);
		expiry.follow(new OfferExpiryByFeedRead.FollowedOffers() {
			@Override
			public boolean isAbsent(String datasourceConfigName, long gtin, long seenAt) {
				return false;
			}

			@Override
			public boolean isMerging(String datasourceConfigName) {
				return false;
			}
		});
		FeedLineAbsentOffers absent = new FeedLineAbsentOffers(folder, repository, client, Product.INDEX_ALIAS, expiry,
				() -> null);

		assertThat(absent.unfollowPending(NOW)).isEqualTo(2);

		Product oldOffer = get(old);
		assertThat(oldOffer.getLastChange()).isEqualTo(LAST_CHANGE);
		assertThat(oldOffer.getOffersCount()).isEqualTo(2);
		// The offer of another group keeps its longer validity
		assertThat(oldOffer.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName, AggregatedPrice::getExpiresAt)
				.containsExactlyInAnyOrder(tuple("fnac.com", null), tuple("darty.com", NOW + 120 * HOUR));
		assertThat(oldOffer.getPrice().getOfferFeedKeys()).containsExactly(FEED_B);
		// Seen within 2 days: it stays, on the rule of every offer
		assertThat(get(recent).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getExpiresAt()).isNull());
		assertThat(get(recent).getPrice().getMinPrice().getExpiresAt()).isNull();
		// Seen after the merge: not an offer of the line the registry let go
		assertThat(get(seenSince).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getExpiresAt()).isNotNull());
		// The guard saw the new lastChange: left as it was, and kept for the next call
		assertThat(changed).isTrue();
		assertThat(get(changedMeanwhile).getPrice().getOffers()).hasSize(2);
		assertThat(file).exists();

		assertThat(absent.unfollowPending(NOW)).isEqualTo(1);
		assertThat(get(changedMeanwhile).getLastChange()).isEqualTo(CONCURRENT_LAST_CHANGE);
		assertThat(get(changedMeanwhile).getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("fnac.com");
		assertThat(get(changedMeanwhile).getOffersCount()).isEqualTo(1);
		assertThat(file).doesNotExist();
		assertThat(absent.unfollowPending(NOW)).isZero();
	}

	/**
	 * GOU-5871: while a batch runs, the offers of the GTINs the registry no longer holds are neither read nor written, and
	 * their file waits. The first call after the batch refreshes the index, where the search then sees what the batch
	 * wrote, and takes the longer validity away.
	 */
	@Test
	void theOffersOfTheGtinsTheRegistryNoLongerHoldsWaitForTheEndOfABatch() throws Exception {
		String group = "absent-batch.example.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		long merged = NOW - HOUR / 2;
		long gone = 3_000_000_000_161L;
		long writtenByTheBatch = 3_000_000_000_162L;
		operations.save(List.of(
				product(gone, LAST_CHANGE, extended(offer("merchant.example", 599.0, NOW - 2 * HOUR, feedKey)))),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		Path folder = Files.createTempDirectory("feed-line-absent-batch");
		Path file = folder.resolve(FeedLineRegistryFiles.safeName(group) + ".1." + merged + FeedLineAbsentOffers.SUFFIX);
		try (FeedLineRegistryFiles.RecordWriter writer = new FeedLineRegistryFiles.RecordWriter(file,
				new FeedLineRegistryFiles.Header(FeedLineRegistryFiles.ABSENT_MAGIC, FeedLineRegistryFiles.CONFIRMED_VERSION,
						merged, 0, group, "merchant.example"))) {
			writer.write(gone, 0, 0);
			writer.finish();
		}
		AtomicInteger reads = new AtomicInteger();
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations) {
			@Override
			public AggregationLookup multiGetForAggregation(Collection<Long> ids) {
				reads.incrementAndGet();
				return super.multiGetForAggregation(ids);
			}
		};
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(Mode.OFF, 0.7, null);
		expiry.follow(new OfferExpiryByFeedRead.FollowedOffers() {
			@Override
			public boolean isAbsent(String datasourceConfigName, long gtin, long seenAt) {
				return false;
			}

			@Override
			public boolean isMerging(String datasourceConfigName) {
				return false;
			}
		});
		AtomicReference<String> batch = new AtomicReference<>("full batch");
		FeedLineAbsentOffers absent = new FeedLineAbsentOffers(folder, repository, client, Product.INDEX_ALIAS, expiry,
				batch::get);

		assertThat(absent.unfollowPending(NOW)).isZero();
		assertThat(reads).hasValue(0);
		assertThat(get(gone).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getExpiresAt()).isEqualTo(NOW + 190 * HOUR));
		assertThat(file).exists();

		// The batch writes its last product, which the search does not show yet, then ends
		operations.save(product(writtenByTheBatch, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null)),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		batch.set(null);

		assertThat(absent.unfollowPending(NOW + HOUR / 60)).isEqualTo(1);
		assertThat(reads).hasValue(1);
		assertThat(client.count(count -> count.index(Product.INDEX_ALIAS)
				.query(query -> query.ids(ids -> ids.values(String.valueOf(writtenByTheBatch))))).count())
				.as("the index was refreshed").isEqualTo(1);
		assertThat(get(gone).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getExpiresAt()).isNull());
		assertThat(file).doesNotExist();
	}

	/** The offer as a skipped line leaves it: valid 8 days after its read. */
	private static AggregatedPrice extended(AggregatedPrice offer) {
		offer.setExpiresAt(offer.getTimeStamp() + 192 * HOUR);
		return offer;
	}

	/**
	 * GOU-5892: a batch started and ended between two checks dropped an offer without moving {@code lastChange}, and the
	 * search does not show it yet. A first refresh fails: the group is neither swept nor recorded, a WARN tells it. The
	 * next check refreshes the index once, reads what the batch wrote and does not put the offer back. No refresh for a
	 * group that is not due.
	 */
	@Test
	void aSweepInModeOnReadsWhatAShortBatchWroteEvenAfterAFailedRefresh() throws Exception {
		long id = 3_000_000_000_131L;
		String group = "short-batch.example.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		AggregatedPrice expired = offer("merchant.example", 599.0, NOW - 20 * HOUR, feedKey);
		operations.save(product(id, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null),
				offer("darty.com", 19.0, NOW - HOUR, null), expired), IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
		FeedReadJournalService journal = journal(group);
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);
		// The batch drops the offer of darty.com
		operations.save(product(id, LAST_CHANGE, offer("fnac.com", 649.0, NOW - HOUR, null), expired),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		AtomicInteger refreshes = new AtomicInteger();
		ElasticsearchClient counting = refreshing(() -> {
			if (refreshes.incrementAndGet() == 1) {
				throw new IOException("Connection closed");
			}
		});
		FeedReadSweepService service = service(repository, counting, journal, Mode.ON);

		// Settled less than the sweep delay ago: not due
		assertThat(service.sweepSettledReads(() -> READ)).isEmpty();
		assertThat(refreshes).hasValue(0);

		Logger sweepLogger = (Logger) LoggerFactory.getLogger(FeedReadSweepService.class);
		ListAppender<ILoggingEvent> logs = new ListAppender<>();
		logs.start();
		sweepLogger.addAppender(logs);
		try {
			assertThat(service.sweepSettledReads(() -> NOW)).isEmpty();
		} finally {
			sweepLogger.detachAppender(logs);
		}
		assertThat(refreshes).hasValue(1);
		assertThat(service.report()).isEmpty();
		assertThat(logs.list).filteredOn(event -> event.getLevel().isGreaterOrEqual(Level.WARN)).singleElement()
				.satisfies(event -> {
					assertThat(event.getLevel()).isEqualTo(Level.WARN);
					assertThat(event.getFormattedMessage()).contains(group, "not refreshed");
				});

		assertThat(service.sweepSettledReads(() -> NOW)).singleElement()
				.satisfies(sweep -> assertThat(List.of(sweep.products(), sweep.expired(), sweep.updated(), sweep.noop()))
						.containsExactly(1L, 1L, 1L, 0L));
		assertThat(refreshes).hasValue(2);
		assertThat(get(id).getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
				.containsExactly("fnac.com");
		// Swept: no refresh at the next check
		assertThat(service.sweepSettledReads(() -> NOW)).isEmpty();
		assertThat(refreshes).hasValue(2);
	}

	/**
	 * GOU-5892: without batch a dry run refreshes nothing, as before. After a pause before the group, the index is
	 * refreshed once in both modes; a batch started during the refresh of mode on is waited for, then the index is
	 * refreshed again.
	 */
	@Test
	void theIndexIsRefreshedOncePerSweepUnlessABatchStartsMeanwhile() throws Exception {
		String group = "refreshed-once.example.yml";
		FeedReadJournalService journal = journalOfExpiredProducts(group, List.of(3_000_000_000_141L));
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);
		AtomicInteger refreshes = new AtomicInteger();

		service(repository, refreshing(refreshes::incrementAndGet), journal, Mode.DRY_RUN).sweep(group, READ, NOW);
		assertThat(refreshes).hasValue(0);

		for (Mode mode : List.of(Mode.DRY_RUN, Mode.ON)) {
			refreshes.set(0);
			AtomicInteger checks = new AtomicInteger();
			BatchPause beforeTheGroup = new BatchPause(() -> checks.incrementAndGet() == 1 ? "batch of tv" : null,
					Duration.ofMillis(5));
			// Its own journal: the measure file next to it tells what was swept
			assertThat(service(repository, refreshing(refreshes::incrementAndGet), journal(group), mode, beforeTheGroup)
					.sweepSettledReads(() -> NOW)).hasSize(1);
			assertThat(refreshes).as("refreshes in %s", mode).hasValue(1);
		}

		refreshes.set(0);
		AtomicReference<String> batch = new AtomicReference<>();
		ElasticsearchClient startsABatch = refreshing(() -> {
			if (refreshes.incrementAndGet() == 1) {
				batch.set("batch of tv");
			}
		});
		// Runs for one check, then ends
		service(repository, startsABatch, journal, Mode.ON, new BatchPause(() -> batch.getAndSet(null), Duration.ofMillis(5)))
				.sweep(group, READ, NOW);
		assertThat(refreshes).hasValue(2);
	}

	/**
	 * GOU-5871: a batch starts after the first of three pages. The sweep waits before the second page, settling the reads,
	 * then goes on from there: same counters as without a batch, the pause left out of its duration. What the batch wrote
	 * during the pause, without moving {@code lastChange} nor being visible to the search yet, is not overwritten.
	 */
	@Test
	void aBatchPausesTheSweepBetweenTwoPages() throws Exception {
		String group = "paused.example.yml";
		String feedKey = FeedKeys.of(group, URL_A);
		List<Long> ids = List.of(3_000_000_000_101L, 3_000_000_000_102L, 3_000_000_000_103L, 3_000_000_000_104L,
				3_000_000_000_105L);
		FeedReadJournalService journal = journalOfExpiredProducts(group, ids);
		GroupSweep withoutBatch = service(new ProductRepository(withoutWorkers(), operations), journal, Mode.DRY_RUN)
				.sweep(group, READ, NOW);

		for (Mode mode : List.of(Mode.DRY_RUN, Mode.ON)) {
			BatchSlot slot = new BatchSlot();
			List<List<Long>> pages = new ArrayList<>();
			ProductRepository repository = new ProductRepository(withoutWorkers(), operations) {
				@Override
				public int applyNewerOfferStates(Collection<Product> products) {
					assertThat(slot.running()).as("no page read during the batch").isNull();
					pages.add(products.stream().map(Product::getId).toList());
					if (pages.size() == 1) {
						slot.claim("full batch");
					}
					return super.applyNewerOfferStates(products);
				}
			};
			String endedMeanwhile = FeedKeys.of("other.example.yml", URL_A);
			AtomicInteger checks = new AtomicInteger();
			long batchMs = 400;
			long started = System.nanoTime();
			BatchPause pause = new BatchPause(() -> {
				// The third check of the pause: the batch wrote its products, then ends
				if (slot.running() != null && checks.incrementAndGet() == 3) {
					assertThat(journal.lastRead(endedMeanwhile).orElseThrow().settledAt()).isNotNull();
					operations.save(product(ids.get(4), LAST_CHANGE,
							offer("fnac.com", mode == Mode.ON ? 639.0 : 649.0, NOW - HOUR, null),
							offer("merchant.example", 599.0, NOW - 20 * HOUR, feedKey),
							// Reaches 48 h during the pause
							offer("darty.com", 629.0, NOW - 48 * HOUR + batchMs / 4, null)),
							IndexCoordinates.of(Product.INDEX_ALIAS));
					slot.release();
				} else if (checks.get() == 1) {
					read(journal, endedMeanwhile, READ, null);
				}
				return slot.running();
			}, Duration.ofMillis(batchMs / 2));

			GroupSweep sweep = service(repository, client, journal, mode, pause).sweep(group, READ, NOW);

			long elapsedMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
			assertThat(checks).hasValue(3);
			assertThat(pages).extracting(List::size).containsExactly(2, 2, 1);
			assertThat(pages.stream().flatMap(List::stream)).containsExactlyInAnyOrderElementsOf(ids);
			assertThat(List.of(sweep.products(), sweep.offers(), sweep.offersShown(), sweep.expired(), sweep.expiredShown()))
					.containsExactly(withoutBatch.products(), withoutBatch.offers(), withoutBatch.offersShown(),
							withoutBatch.expired(), withoutBatch.expiredShown())
					.containsExactly(5L, 5L, 5L, 5L, 5L);
			assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed()))
					.containsExactly(mode == Mode.ON ? 5L : 0L, 0L, 0L);
			assertThat(sweep.durationMs()).isLessThanOrEqualTo(elapsedMs - batchMs + 1);
		}
		assertThat(get(ids.get(4)).getPrice().getOffers()).singleElement().satisfies(offer -> {
			assertThat(offer.getDatasourceName()).isEqualTo("fnac.com");
			assertThat(offer.getPrice()).isEqualTo(639.0);
		});
	}

	/**
	 * GOU-5871: a sweep due during a batch starts at its end, against the pass complete by then. The api stopping during
	 * the wait, before a sweep or between two of its pages, records nothing: the sweep runs after the restart.
	 */
	@Test
	void aSweepDueDuringABatchWaitsForItsEnd() throws Exception {
		String group = "due.example.yml";
		FeedReadJournalService journal = journalOfExpiredProducts(group,
				List.of(3_000_000_000_111L, 3_000_000_000_112L, 3_000_000_000_113L));
		ProductRepository repository = new ProductRepository(withoutWorkers(), operations);

		for (int pausedAt : List.of(1, 3)) {
			// Asked before the group, before its first page, then before its second one
			AtomicReference<FeedReadSweepService> running = new AtomicReference<>();
			AtomicInteger asked = new AtomicInteger();
			running.set(service(repository, client, journal, Mode.DRY_RUN, new BatchPause(() -> {
				if (asked.incrementAndGet() < pausedAt) {
					return null;
				}
				running.get().stop();
				return "full batch";
			}, Duration.ofMillis(5))));
			assertThat(running.get().sweepSettledReads(() -> NOW)).isEmpty();
			assertThat(asked).hasValue(pausedAt);
			assertThat(running.get().report()).isEmpty();
		}

		AtomicInteger checks = new AtomicInteger();
		BatchPause pause = new BatchPause(() -> {
			if (checks.incrementAndGet() == 2) {
				// A newer read of its only feed ends during the batch
				read(journal, FeedKeys.of(group, URL_A), READ + HOUR / 2, null);
			}
			return checks.get() < 4 ? "full batch" : null;
		}, Duration.ofMillis(5));
		assertThat(service(repository, client, journal, Mode.DRY_RUN, pause).sweepSettledReads(() -> NOW)).singleElement()
				.satisfies(sweep -> {
					assertThat(sweep.expiredBefore()).isEqualTo(READ + HOUR / 2);
					assertThat(sweep.expired()).isEqualTo(3);
				});
	}

	/**
	 * GOU-5871: the groups go from the fewest offers at their last sweep to the most, those never swept last, by name when
	 * equal. A group not ready does not hold back the next ones.
	 */
	@Test
	void theSmallestGroupsAreSweptFirst() throws Exception {
		Map<String, List<Long>> products = Map.of(
				"a-large.example.yml", List.of(3_000_000_000_121L, 3_000_000_000_122L, 3_000_000_000_123L),
				"b-never-swept.example.yml", List.of(3_000_000_000_124L),
				"c-small.example.yml", List.of(3_000_000_000_125L),
				"d-small.example.yml", List.of(3_000_000_000_126L));
		for (Map.Entry<String, List<Long>> group : products.entrySet()) {
			journalOfExpiredProducts(group.getKey(), group.getValue());
		}
		long[] clock = { READ };
		FeedReadJournalService journal = journal(clock);
		FeedReadSweepService service = service(new ProductRepository(withoutWorkers(), operations), journal, Mode.DRY_RUN);
		for (String swept : List.of("a-large.example.yml", "c-small.example.yml", "d-small.example.yml")) {
			readByPass(journal, swept);
		}
		assertThat(service.sweepSettledReads(() -> NOW)).hasSize(3);
		readByPass(journal, "b-never-swept.example.yml");
		for (String swept : List.of("a-large.example.yml", "d-small.example.yml")) {
			read(journal, FeedKeys.of(swept, URL_A), READ + HOUR / 2, null);
		}
		journal.settleReads();
		// Settled less than the sweep delay ago
		clock[0] = NOW;
		read(journal, FeedKeys.of("c-small.example.yml", URL_A), READ + HOUR / 2, null);

		assertThat(service.sweepSettledReads(() -> NOW)).extracting(GroupSweep::datasourceConfigName)
				.containsExactly("d-small.example.yml", "a-large.example.yml", "b-never-swept.example.yml");
		clock[0] = NOW - HOUR;
		for (String swept : products.keySet()) {
			read(journal, FeedKeys.of(swept, URL_A), READ + 3 * HOUR / 4, null);
		}
		journal.settleReads();
		assertThat(service.sweepSettledReads(() -> NOW)).extracting(GroupSweep::datasourceConfigName).containsExactly(
				"b-never-swept.example.yml", "c-small.example.yml", "d-small.example.yml", "a-large.example.yml");
	}

	/** The client of the tests, whose bulks fail once the given action has run. */
	private static ElasticsearchClient failingBulk(Runnable before) {
		return new ElasticsearchClient(client._transport()) {
			@Override
			public BulkResponse bulk(BulkRequest request) throws IOException {
				before.run();
				throw new IOException("Connection closed");
			}
		};
	}

	/** What runs before a refresh, which fails with it. */
	private interface BeforeRefresh {
		void run() throws IOException;
	}

	/** The client of the tests, whose refreshes first run the given action. */
	private static ElasticsearchClient refreshing(BeforeRefresh before) {
		return new ElasticsearchClient(client._transport()) {
			@Override
			public ElasticsearchIndicesClient indices() {
				return new ElasticsearchIndicesClient(client._transport()) {
					@Override
					public RefreshResponse refresh(RefreshRequest request) throws IOException {
						before.run();
						return super.refresh(request);
					}
				};
			}
		};
	}

	/** Indexes products with one offer of the group, expired by the pass of the returned journal. */
	private static FeedReadJournalService journalOfExpiredProducts(String group, List<Long> ids) throws Exception {
		String feedKey = FeedKeys.of(group, URL_A);
		operations.save(ids.stream()
				.map(id -> product(id, LAST_CHANGE, offer("merchant.example", 599.0, NOW - 20 * HOUR, feedKey))).toList(),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
		return journal(group);
	}

	/** Indexation queues without workers: what is queued stays there. */
	private static IndexationConfig withoutWorkers() {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(0);
		config.setPartialProductWorkers(0);
		return config;
	}

	/**
	 * A journal where the feed of the group, the only one of its merchant, has three OK reads of 100 offers, then a
	 * valid one started at {@link #READ} by a pass.
	 */
	private static FeedReadJournalService journal(String group) throws Exception {
		FeedReadJournalService journal = journal(new long[] { READ });
		readByPass(journal, group);
		return journal;
	}

	/** The reads of {@link #journal(String)}, settled at the clock of the journal by its next check. */
	private static void readByPass(FeedReadJournalService journal, String group) {
		String feedKey = FeedKeys.of(group, URL_A);
		DataSourceProperties datasource = new DataSourceProperties();
		datasource.setDatasourceConfigName(group);
		datasource.setCsvDatasource(new CsvDataSourceProperties());
		datasource.getCsvDatasource().setDatasourceUrls(Set.of(URL_A));
		for (long start : List.of(NOW - 96 * HOUR, NOW - 72 * HOUR, NOW - 48 * HOUR)) {
			read(journal, feedKey, start, null);
		}
		read(journal, feedKey, READ, journal.startPass(List.of(datasource), List.of(datasource)));
	}

	/** An empty journal at the given time, whose fragments are aggregated as soon as queued. */
	private static FeedReadJournalService journal(long[] clock) throws Exception {
		Path file = Files.createTempDirectory("feed-read-sweep").resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, new Clock() {
			@Override
			public Instant instant() {
				return Instant.ofEpochMilli(clock[0]);
			}

			@Override
			public ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(ZoneId zone) {
				return this;
			}
		});
		journal.setFragmentProgress(new FragmentProgress() {
			@Override
			public boolean lostSince(String feedKey, long since) {
				return false;
			}

			@Override
			public long queuedFragments() {
				return 0;
			}

			@Override
			public long aggregatedThrough() {
				return 0;
			}
		});
		return journal;
	}

	/** An OK read of 100 offers. */
	private static void read(FeedReadJournalService journal, String feedKey, long start, Long pass) {
		journal.readStarted(feedKey, FeedKeys.datasourceConfigName(feedKey), start, pass, null);
		journal.readEnded(feedKey, start, FeedReadOutcome.OK, 100, 100, null);
	}

	private static FeedReadSweepService service(ProductRepository repository, FeedReadJournalService journal, Mode mode) {
		return service(repository, client, journal, mode);
	}

	private static FeedReadSweepService service(ProductRepository repository, ElasticsearchClient writer,
			FeedReadJournalService journal, Mode mode) {
		return service(repository, writer, journal, mode, new BatchPause(() -> null));
	}

	private static FeedReadSweepService service(ProductRepository repository, ElasticsearchClient writer,
			FeedReadJournalService journal, Mode mode, BatchPause pause) {
		return new FeedReadSweepService(repository, writer, Product.INDEX_ALIAS, 2, mode, SWEEP_DELAY, journal,
				new OfferExpiryByFeedRead(mode, 0.7, journal), pause);
	}

	private static Product product(long id, long lastChange, AggregatedPrice... offers) {
		Product product = new Product(id);
		product.setLastChange(lastChange);
		product.getGtinInfos().setNormalizedGtin14(String.format("%014d", id));
		for (AggregatedPrice offer : offers) {
			product.getPrice().getOffers().add(offer);
		}
		product.getPrice().setMinPrice(offers[0]);
		product.getPrice().refreshDatasources();
		product.setOffersCount(offers.length);
		return product;
	}

	/** The product with offers in Austria too, the first one the best. */
	private static Product austrian(Product product, AggregatedPrice... offers) {
		product.setLastChange(LAST_CHANGE);
		product.getGtinInfos().setNormalizedGtin14(String.format("%014d", product.getId()));
		AggregatedPrices prices = product.getPrice().forMarketToUpdate(Market.AT);
		for (AggregatedPrice offer : offers) {
			offer.setMarket(Market.AT);
			prices.getOffers().add(offer);
		}
		prices.setMinPrice(offers[0]);
		product.setOffersCount(Market.AT, offers.length);
		product.getPrice().refreshDatasources();
		return product;
	}

	private static AggregatedPrice offer(String datasource, double price, long seenAt, String feedKey) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setDatasourceName(datasource);
		offer.setUrl("https://" + datasource + "/offer/" + price);
		offer.setOfferName("ACME OLED55");
		offer.setPrice(price);
		offer.setCurrency(Currency.EUR);
		offer.setProductState(ProductCondition.NEW);
		offer.setTimeStamp(seenAt);
		offer.setFeedKey(feedKey);
		return offer;
	}

	private static Product get(long id) {
		return operations.get(String.valueOf(id), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
	}

	private static void refresh() {
		operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
	}
}
