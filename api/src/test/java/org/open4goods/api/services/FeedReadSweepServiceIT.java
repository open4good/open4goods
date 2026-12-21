package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.FeedReadSweepService.FeedSweep;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.productrepository.services.ProductRepository;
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
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-4803: the sweep of the offers of a feed after a valid read of it, against a real Elasticsearch with the
 * production {@code product-mappings.json}. The products are found by {@code price.offerFeedKeys}, the offers of the
 * feed filtered in memory in {@code price.offers} and {@code price.feedOffers}. A dry run counts and writes nothing; in
 * mode on the expired offers leave the products, whose prices are recomputed and written by the guarded script, which
 * leaves a product changed between the read and the write as it is. The offers of another feed of the same merchant are
 * never touched. Run it with {@code mvn -pl api -am test -Dtest=FeedReadSweepServiceIT
 * -Dsurefire.failIfNoSpecifiedTests=false} (Docker required).
 */
@Testcontainers
class FeedReadSweepServiceIT {

	/** Offer of feed A seen before its read, a fresh offer of fnac.com without feed. */
	private static final long STALE = 3_000_000_000_031L;
	/** Offer of feed A seen during its read. */
	private static final long FRESH = 3_000_000_000_032L;
	/** Offer of feed A seen before its read, but the ingestion aggregates the product between the read and the write. */
	private static final long CHANGED_MEANWHILE = 3_000_000_000_033L;
	/** Offer of feed B of the same merchant, seen before the read of feed A: not selected. */
	private static final long OTHER_FEED = 3_000_000_000_034L;
	/** Offer of feed A seen before its read, kept apart; the fresh offer of feed B shown. */
	private static final long KEPT_APART = 3_000_000_000_035L;

	private static final long HOUR = Duration.ofHours(1).toMillis();
	private static final long NOW = System.currentTimeMillis();
	private static final long READ = NOW - 2 * HOUR;
	private static final long LAST_CHANGE = NOW - HOUR;
	private static final long CONCURRENT_LAST_CHANGE = NOW - HOUR / 60;

	private static final String FEED_A = FeedKeys.of("darty.yml", "https://feeds.example.org/darty.csv?key=secret");
	private static final String FEED_B = FeedKeys.of("darty-awin.yml", "https://productdata.awin.com/fid/1/feed.csv");

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	static ElasticsearchClient client;
	static ElasticsearchOperations operations;

	@BeforeAll
	static void connect() {
		ClientConfiguration configuration = ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress()).build();
		client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(configuration));
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
		operations.indexOps(Product.class).createWithMapping();

		Product keptApart = product(KEPT_APART, offer("darty.com", 489.0, NOW - HOUR, FEED_B));
		keptApart.getPrice().getFeedOffers().add(offer("darty.com", 479.0, NOW - 20 * HOUR, FEED_A));
		keptApart.getPrice().refreshDatasources();
		operations.save(List.of(
				product(STALE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A), offer("fnac.com", 649.0, NOW - HOUR, null)),
				product(FRESH, offer("darty.com", 599.0, NOW - HOUR, FEED_A)),
				product(CHANGED_MEANWHILE, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_A),
						offer("fnac.com", 649.0, NOW - HOUR, null)),
				product(OTHER_FEED, offer("darty.com", 599.0, NOW - 20 * HOUR, FEED_B)), keptApart),
				IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
	}

	@Test
	void aDryRunCountsThenOnExpiresTheOffersOfTheFeedAndKeepsConcurrentChanges() throws Exception {
		FeedReadJournalService journal = journal();

		// Dry run: the counts, nothing written, one INFO line without the feed URL
		Logger sweepLogger = (Logger) LoggerFactory.getLogger(FeedReadSweepService.class);
		ListAppender<ILoggingEvent> logs = new ListAppender<>();
		logs.start();
		sweepLogger.addAppender(logs);
		sweepLogger.setLevel(Level.INFO);
		List<FeedSweep> dryRun;
		try {
			dryRun = service(new ProductRepository(operations), journal, Mode.DRY_RUN).sweepSettledReads(NOW);
		} finally {
			sweepLogger.detachAppender(logs);
			sweepLogger.setLevel(null);
		}
		assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
				.filteredOn(line -> line.startsWith("Sweep of feed "))
				.singleElement().asString()
				.contains(FEED_A, "4 products, 4 offers, 3 expired (2 shown)").doesNotContain("secret");

		assertThat(dryRun).singleElement().satisfies(sweep -> {
			assertThat(sweep.feedKey()).isEqualTo(FEED_A);
			assertThat(sweep.readStartedAt()).isEqualTo(READ);
			assertThat(List.of(sweep.products(), sweep.offers(), sweep.expired(), sweep.expiredShown()))
					.containsExactly(4L, 4L, 3L, 2L);
			assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(0L, 0L, 0L);
		});
		assertThat(get(STALE).getPrice().getOffers()).hasSize(2);
		assertThat(get(KEPT_APART).getPrice().getFeedOffers()).hasSize(1);

		// On: reads like the production repository, then lets the ingestion aggregate CHANGED_MEANWHILE once, right
		// after the page that read it and before its bulk
		AtomicBoolean changed = new AtomicBoolean();
		ProductRepository repository = new ProductRepository(operations) {
			@Override
			public SearchHits<Product> search(Query query, String indexName) {
				SearchHits<Product> hits = super.search(query, indexName);
				boolean readIt = hits.getSearchHits().stream()
						.anyMatch(hit -> hit.getContent().getId() == CHANGED_MEANWHILE);
				if (readIt && changed.compareAndSet(false, true)) {
					try {
						client.update(u -> u.index(indexName).id(String.valueOf(CHANGED_MEANWHILE))
								.doc(Map.of("lastChange", CONCURRENT_LAST_CHANGE, "offersCount", 7)), Map.class);
					} catch (Exception e) {
						throw new IllegalStateException(e);
					}
				}
				return hits;
			}
		};
		FeedReadSweepService on = service(repository, journal, Mode.ON);
		FeedSweep sweep = on.sweep(FEED_A, READ, NOW);

		assertThat(List.of(sweep.products(), sweep.offers(), sweep.expired(), sweep.expiredShown()))
				.containsExactly(4L, 4L, 3L, 2L);
		assertThat(changed).isTrue();
		assertThat(List.of(sweep.updated(), sweep.noop(), sweep.failed())).containsExactly(2L, 1L, 0L);
		Product stale = get(STALE);
		assertThat(stale.getLastChange()).isEqualTo(LAST_CHANGE);
		assertThat(stale.getOffersCount()).isEqualTo(1);
		assertThat(stale.getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
		assertThat(stale.getPrice().getOfferFeedKeys()).isEmpty();
		Product keptApart = get(KEPT_APART);
		assertThat(keptApart.getPrice().getFeedOffers()).isEmpty();
		assertThat(keptApart.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(keptApart.getPrice().getOfferFeedKeys()).containsExactly(FEED_B);
		// The guard saw the new lastChange: the concurrent write is kept
		assertThat(get(CHANGED_MEANWHILE).getOffersCount()).isEqualTo(7);
		assertThat(get(CHANGED_MEANWHILE).getPrice().getOffers()).hasSize(2);
		// Fresh offer of the feed, offer of another feed of the same merchant: untouched
		assertThat(get(FRESH).getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
		assertThat(get(OTHER_FEED).getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(on.lastSweeps()).containsExactly(sweep);

		// The next read gives the offer of STALE again: counted as come back
		Product cameBack = get(STALE);
		cameBack.getPrice().getOffers().add(offer("darty.com", 589.0, NOW - HOUR / 2, FEED_A));
		cameBack.getPrice().refreshDatasources();
		operations.save(cameBack, IndexCoordinates.of(Product.INDEX_ALIAS));
		refresh();
		FeedSweep next = on.sweep(FEED_A, NOW - 3 * HOUR / 2, NOW);
		assertThat(next.previousExpired()).isEqualTo(3);
		assertThat(next.cameBack()).isEqualTo(1);
	}

	/**
	 * A journal where feed A has three OK reads of 100 offers, then a valid one started at {@link #READ}; the
	 * fragments are aggregated as soon as queued.
	 */
	private static FeedReadJournalService journal() throws Exception {
		Path file = Files.createTempDirectory("feed-read-sweep").resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, Clock.fixed(Instant.ofEpochMilli(NOW),
				ZoneOffset.UTC));
		journal.setFragmentProgress(new FragmentProgress() {
			@Override
			public long queuedFragments() {
				return 0;
			}

			@Override
			public long aggregatedThrough() {
				return 0;
			}
		});
		for (long start : List.of(NOW - 96 * HOUR, NOW - 72 * HOUR, NOW - 48 * HOUR, READ)) {
			journal.readStarted(FEED_A, "darty.yml", start);
			journal.readEnded(FEED_A, start, FeedReadOutcome.OK, 100, 100);
		}
		return journal;
	}

	private static FeedReadSweepService service(ProductRepository repository, FeedReadJournalService journal, Mode mode) {
		return new FeedReadSweepService(repository, client, Product.INDEX_ALIAS, 2, mode, journal,
				new OfferExpiryByFeedRead(mode, 0.7, journal));
	}

	private static Product product(long id, AggregatedPrice... offers) {
		Product product = new Product(id);
		product.setLastChange(LAST_CHANGE);
		product.getGtinInfos().setNormalizedGtin14(String.format("%014d", id));
		for (AggregatedPrice offer : offers) {
			product.getPrice().getOffers().add(offer);
		}
		product.getPrice().setMinPrice(offers[0]);
		product.getPrice().refreshDatasources();
		product.setOffersCount(offers.length);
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
