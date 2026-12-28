package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.BulkFailureException.FailureDetails;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * The products Elasticsearch refuses to index show in the batch timings (GOU-4535): {@code rejected=N} at the end of
 * the line of a vertical, and a WARN at the end of the batch.
 */
class BatchServiceRejectionsTest {

	private static final BulkFailureException TWO_REFUSED = new BulkFailureException("Bulk operation has failures",
			Map.of("1001", new FailureDetails(400, "Limit of total fields [1500] has been exceeded"),
					"1002", new FailureDetails(400, "Limit of total fields [1500] has been exceeded")));

	private final IndexationRejections rejections = new IndexationRejections();

	private final ProductRepository repository = mock(ProductRepository.class);

	private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

	private final Logger timings = (Logger) LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);

	private Level level;

	@BeforeEach
	void captureTimings() {
		when(repository.getFullIndexationRejections()).thenReturn(rejections);
		level = timings.getLevel();
		timings.setLevel(Level.INFO);
		appender.start();
		timings.addAppender(appender);
	}

	@AfterEach
	void releaseTimings() {
		timings.detachAppender(appender);
		timings.setLevel(level);
	}

	@Test
	void verticalLineEndsWithTheRefusedProducts() {
		// A rejection before the vertical is not its own
		rejections.record(TWO_REFUSED);
		VerticalConfig tv = vertical();
		List<Product> products = List.of(product(1001L), product(1002L));
		when(repository.getProductsMatchingVerticalId(tv)).thenAnswer(i -> products.stream());
		// The indexation workers refuse two products of the vertical while it is queued
		doAnswer(i -> rejections.record(TWO_REFUSED)).when(repository).addToFullindexationQueue(anyCollection());

		service(mock(VerticalsConfigService.class)).batch(tv);

		assertThat(endOfVertical()).endsWith(" s, rejected=2");
	}

	@Test
	void verticalLineWithoutRejectionSaysZero() {
		VerticalConfig tv = vertical();
		List<Product> products = List.of(product(1001L));
		when(repository.getProductsMatchingVerticalId(tv)).thenAnswer(i -> products.stream());

		service(mock(VerticalsConfigService.class)).batch(tv);

		assertThat(endOfVertical()).matches("Batch of vertical tv : end in \\d+ s \\(1 products, 1 completed\\) ; "
				+ "load and classification \\d+ s, completion \\d+ s, aggregation \\d+ s, scoring \\d+ s, "
				+ "indexation queue \\d+ s, rejected=0");
		assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
	}

	/** Those refused while the batch waits for the write of its last products are counted (GOU-5092). */
	@Test
	void endOfBatchWarnsOfTheRefusedProductsByCause() throws Exception {
		rejections.record(TWO_REFUSED);
		BatchService service = spy(service(verticals()));
		doAnswer(i -> rejections.record(TWO_REFUSED)).when(service).runVertical(any(VerticalConfig.class));
		when(repository.awaitQueuedProductsWritten(any())).thenAnswer(i -> {
			rejections.record(TWO_REFUSED);
			return 0L;
		});

		service.batch();

		assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
				.extracting(ILoggingEvent::getFormattedMessage)
				.containsExactly("Batch : 4 products rejected by Elasticsearch since the start of batch, not written : "
						+ "{400 Limit of total fields [1500] has been exceeded=4}");
	}

	@Test
	void endOfBatchWithoutRejectionDoesNotWarn() {
		rejections.record(TWO_REFUSED);
		BatchService service = spy(service(verticals()));
		doAnswer(i -> null).when(service).runVertical(any(VerticalConfig.class));

		service.batch();

		assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
	}

	private String endOfVertical() {
		return appender.list.stream().map(ILoggingEvent::getFormattedMessage)
				.filter(message -> message.startsWith("Batch of vertical tv : end in ")).findFirst().orElseThrow();
	}

	private BatchService service(VerticalsConfigService verticals) {
		return new BatchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class), verticals,
				repository, mock(FeedIndexingService.class), mock(FeedService.class), mock(SerialisationService.class),
				mock(ResourceService.class), new ApiProperties());
	}

	private static VerticalsConfigService verticals() {
		VerticalsConfigService verticals = mock(VerticalsConfigService.class);
		when(verticals.getConfigsWithoutDefault()).thenReturn(new ArrayList<>(List.of(vertical())));
		return verticals;
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("tv");
		return vertical;
	}

	private static Product product(long id) {
		Product product = new Product(id);
		product.setVertical("tv");
		product.setOffersCount(1);
		return product;
	}
}
