package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;

/**
 * GOU-5708, GOU-5871: the offers of the GTINs the feed line registry no longer holds wait while a batch runs. The batch
 * computes prices again without always moving {@code lastChange}: a product read before it would overwrite them.
 */
class FeedLineAbsentOffersTest {

	private static final String GROUP = "shop.yml";

	private static final long HOUR = Duration.ofHours(1).toMillis();

	private static final long MINUTE = Duration.ofMinutes(1).toMillis();

	/** Merge that left the GTINs. */
	private static final long MERGED = Instant.parse("2026-12-20T05:00:00Z").toEpochMilli();

	@TempDir
	Path folder;

	/** Name of the batch in progress. */
	private final AtomicReference<String> batch = new AtomicReference<>();

	/** What was asked of the index, in order: {@code refresh}, {@code read n}, {@code write n}. */
	private final List<String> index = new ArrayList<>();

	/** Ids of the products of the index: each holds one offer of the group, followed by the registry. */
	private final Set<Long> products = new HashSet<>();

	/** Called at each read of a page. */
	private Runnable onRead = () -> {
	};

	/** Result of each write: {@code updated}, or {@code noop} for a product changed since it was read. */
	private String written = "updated";

	private FeedLineAbsentOffers absent;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() throws IOException {
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.multiGetForAggregation(any())).thenAnswer(call -> {
			Collection<Long> ids = call.getArgument(0);
			assertThat(batch.get()).as("no product read during a batch").isNull();
			index.add("read " + ids.size());
			Map<Long, Product> found = new HashMap<>();
			ids.stream().filter(products::contains).forEach(id -> found.put(id, followed(id)));
			onRead.run();
			return new AggregationLookup(found, Set.of());
		});
		ProductIndexWriter writer = mock(ProductIndexWriter.class);
		when(writer.update(any(), any(), any(), anyInt(), any())).thenAnswer(call -> {
			List<ScriptedUpdate> updates = call.getArgument(2);
			index.add("write " + updates.size());
			return updates.stream().map(update -> BulkResponseItem.of(item -> item.operationType(OperationType.Update)
					.index("products").id(update.id()).status(200).result(written))).toList();
		});
		when(repository.getIndexWriter()).thenReturn(writer);
		ElasticsearchClient client = mock(ElasticsearchClient.class);
		ElasticsearchIndicesClient indices = mock(ElasticsearchIndicesClient.class);
		when(client.indices()).thenReturn(indices);
		when(indices.refresh(any(Function.class))).thenAnswer(call -> {
			assertThat(batch.get()).as("no refresh during a batch").isNull();
			index.add("refresh");
			return null;
		});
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
		absent = new FeedLineAbsentOffers(folder, repository, client, "products", expiry, batch::get);
	}

	/**
	 * A batch runs: the call of each minute reads no product, writes none and leaves the file as it is. The first call
	 * after the batch refreshes the index, once, then goes on.
	 */
	@Test
	void duringABatchNoProductIsReadNorWrittenThenTheIndexIsRefreshedOnce() throws IOException {
		Path file = handOver(1, 2);
		products.addAll(List.of(1L, 2L));
		byte[] before = Files.readAllBytes(file);

		batch.set("scheduled full batch");
		for (int minute = 1; minute <= 3; minute++) {
			assertThat(absent.unfollowPending(MERGED + minute * MINUTE)).isZero();
		}
		assertThat(index).isEmpty();
		assertThat(Files.readAllBytes(file)).isEqualTo(before);
		assertThat(Files.list(folder)).hasSize(1);

		batch.set(null);
		assertThat(absent.unfollowPending(MERGED + 4 * MINUTE)).isEqualTo(2);
		assertThat(index).containsExactly("refresh", "read 2", "write 2");
		assertThat(file).doesNotExist();

		// The files of the next merges are read without any refresh
		handOver(3);
		products.add(3L);
		assertThat(absent.unfollowPending(MERGED + 5 * MINUTE)).isEqualTo(1);
		assertThat(index).containsExactly("refresh", "read 2", "write 2", "read 1", "write 1");
	}

	/** Without a batch, the index is never refreshed. */
	@Test
	void withoutABatchTheIndexIsNotRefreshed() throws IOException {
		handOver(1);
		products.add(1L);

		assertThat(absent.unfollowPending(MERGED + MINUTE)).isEqualTo(1);
		assertThat(index).containsExactly("read 1", "write 1");
	}

	/**
	 * A batch starts during a call, after its first page: the page read is written, the next one is not read. The rest
	 * of the file waits, in its order, for the first call after the batch.
	 */
	@Test
	void aBatchThatStartsDuringACallStopsItBeforeItsNextPage() throws IOException {
		int gtins = 2 * FeedLineAbsentOffers.PAGE + 200;
		Path file = handOver(LongStream.rangeClosed(1, gtins).toArray());
		Path next = handOverAt(MERGED + 1, 5_000);
		products.addAll(List.of(1L, FeedLineAbsentOffers.PAGE + 1L, 5_000L));
		onRead = () -> batch.set("batch of tv");

		assertThat(absent.unfollowPending(MERGED + MINUTE)).isEqualTo(1);
		assertThat(index).containsExactly("read " + FeedLineAbsentOffers.PAGE, "write 1");
		assertThat(gtins(file)).containsExactlyElementsOf(
				LongStream.rangeClosed(FeedLineAbsentOffers.PAGE + 1, gtins).boxed().toList());
		assertThat(gtins(next)).as("the files that follow are not opened").containsExactly(5_000L);

		onRead = () -> {
		};
		assertThat(absent.unfollowPending(MERGED + 2 * MINUTE)).isZero();
		assertThat(index).hasSize(2);

		batch.set(null);
		assertThat(absent.unfollowPending(MERGED + 3 * MINUTE)).isEqualTo(2);
		assertThat(index).containsExactly("read " + FeedLineAbsentOffers.PAGE, "write 1", "refresh",
				"read " + FeedLineAbsentOffers.PAGE, "write 1", "read 200", "read 1", "write 1");
		assertThat(Files.list(folder)).isEmpty();
	}

	/**
	 * A product is given up when it could not be written for 24 h. The time skipped for a batch is left out: after a
	 * batch of 25 h, a product whose write fails is tried again, for 24 h more.
	 */
	@Test
	void theTimeSkippedForABatchDoesNotGiveAProductUp() throws IOException {
		Path file = handOver(1);
		products.add(1L);
		written = "noop";

		assertThat(absent.unfollowPending(MERGED + MINUTE)).isZero();
		assertThat(gtins(file)).containsExactly(1L);

		batch.set("scheduled full batch");
		assertThat(absent.unfollowPending(MERGED + HOUR)).isZero();
		assertThat(absent.unfollowPending(MERGED + 13 * HOUR)).isZero();
		batch.set(null);
		// 26 h after the merge, 25 of them skipped
		assertThat(absent.unfollowPending(MERGED + 26 * HOUR)).isZero();
		assertThat(index).endsWith("refresh", "read 1", "write 1");
		assertThat(gtins(file)).as("tried for 1 h only").containsExactly(1L);

		assertThat(absent.unfollowPending(MERGED + 49 * HOUR)).isZero();
		assertThat(gtins(file)).as("tried for 24 h").containsExactly(1L);
		assertThat(absent.unfollowPending(MERGED + 49 * HOUR + MINUTE)).isZero();
		assertThat(file).as("tried for more than 24 h").doesNotExist();
	}

	/** Without any batch, the 24 h are those of the clock. */
	@Test
	void withoutABatchAProductIsGivenUp24HoursAfterItsMerge() throws IOException {
		Path file = handOver(1);
		products.add(1L);
		written = "noop";

		assertThat(absent.unfollowPending(MERGED + 24 * HOUR)).isZero();
		assertThat(gtins(file)).containsExactly(1L);
		assertThat(absent.unfollowPending(MERGED + 24 * HOUR + MINUTE)).isZero();
		assertThat(file).doesNotExist();
	}

	/** A file of GTINs as a merge at {@link #MERGED} leaves it. */
	private Path handOver(long... gtins) throws IOException {
		return handOverAt(MERGED, gtins);
	}

	private Path handOverAt(long merged, long... gtins) throws IOException {
		Path file = folder.resolve(FeedLineRegistryFiles.safeName(GROUP) + ".1." + merged + FeedLineAbsentOffers.SUFFIX);
		try (FeedLineRegistryFiles.RecordWriter writer = new FeedLineRegistryFiles.RecordWriter(file,
				new FeedLineRegistryFiles.Header(FeedLineRegistryFiles.ABSENT_MAGIC, FeedLineRegistryFiles.CONFIRMED_VERSION,
						merged, 0, GROUP, "shop.example"))) {
			for (long gtin : gtins) {
				writer.write(gtin, 0, 0);
			}
			writer.finish();
		}
		return file;
	}

	/** GTINs a file still holds, in its order. */
	private static List<Long> gtins(Path file) throws IOException {
		List<Long> gtins = new ArrayList<>();
		try (FeedLineRegistryFiles.RecordReader reader = new FeedLineRegistryFiles.RecordReader(file,
				FeedLineRegistryFiles.HEADER, 0)) {
			while (reader.next()) {
				gtins.add(reader.gtin);
			}
		}
		return gtins;
	}

	/** A product whose only offer, of the group, was seen before the merge and is valid 8 days. */
	private static Product followed(long id) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setDatasourceName("shop.example");
		offer.setUrl("https://shop.example/offer/" + id);
		offer.setOfferName("ACME OLED55");
		offer.setPrice(599.0);
		offer.setCurrency(Currency.EUR);
		offer.setProductState(ProductCondition.NEW);
		offer.setTimeStamp(MERGED - HOUR);
		offer.setFeedKey(FeedKeys.of(GROUP, "https://shop.example/feed.csv"));
		offer.setExpiresAt(MERGED + 191 * HOUR);
		Product product = new Product(id);
		product.setLastChange(MERGED - HOUR);
		product.getPrice().getOffers().add(offer);
		product.getPrice().setMinPrice(offer);
		product.getPrice().refreshDatasources();
		product.setOffersCount(1);
		return product;
	}
}
