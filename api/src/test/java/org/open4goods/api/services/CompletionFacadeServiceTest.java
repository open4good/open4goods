package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.api.services.completion.IcecatCompletionService;
import org.open4goods.api.services.completion.ResourceCompletionService;
import org.open4goods.api.services.completion.WikidataCompletionService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Durations and counters of the completion pass (GOU-2099).
 */
class CompletionFacadeServiceTest {

	private final ResourceCompletionService resource = mock(ResourceCompletionService.class);
	private final IcecatCompletionService icecat = mock(IcecatCompletionService.class);
	private final EprelCompletionService eprel = mock(EprelCompletionService.class);
	private final WikidataCompletionService wikidata = mock(WikidataCompletionService.class);

	@ParameterizedTest
	@ValueSource(ints = { 1, 4 })
	void countsProcessedAndSkippedProductsPerCompletionService(int concurrency) {
		Set<Product> products = products(3);
		Product processed = products.iterator().next();
		when(eprel.process(any(), any())).thenAnswer(invocation -> invocation.getArgument(1) == processed);

		CompletionTimings timings = facade(concurrency).processAll(products, vertical());

		String eprelName = eprel.getClass().getSimpleName();
		assertThat(timings.products()).isEqualTo(3);
		assertThat(timings.processed(eprelName)).isEqualTo(1);
		assertThat(timings.skipped(eprelName)).isEqualTo(2);
		assertThat(timings.skipped(wikidata.getClass().getSimpleName())).isEqualTo(3);
		assertThat(timings.summary()).contains(eprelName + ": processed 1 (failed 0");
	}

	/**
	 * GOU-2273: an Icecat failure used to skip EPREL and Wikidata for the product.
	 */
	@ParameterizedTest
	@ValueSource(ints = { 1, 4 })
	void aFailingCompletionDoesNotStopTheFollowingOnesOfTheProduct(int concurrency) {
		Set<Product> products = products(1);
		Product product = products.iterator().next();
		when(icecat.process(any(), any())).thenThrow(new IllegalStateException("boom"));
		when(eprel.process(any(), any())).thenReturn(true);

		CompletionTimings timings = facade(concurrency).processAll(products, vertical());

		String icecatName = icecat.getClass().getSimpleName();
		String eprelName = eprel.getClass().getSimpleName();
		assertThat(timings.products()).isEqualTo(1);
		assertThat(timings.processed(icecatName)).isEqualTo(1);
		assertThat(timings.summary()).contains(icecatName + ": processed 1 (failed 1")
				.contains(eprelName + ": processed 1 (failed 0");
		verify(eprel).process(any(), eq(product));
		verify(wikidata).process(any(), eq(product));
	}

	/** GOU-5526: the duration line of the vertical gives the image analysis of the pass only. */
	@Test
	void theDurationLineGivesTheImageOutcomesOfThePass() {
		when(resource.imageOutcomes()).thenReturn(new ResourceCompletionService.ImageOutcomes(10, 1, 3, 2),
				new ResourceCompletionService.ImageOutcomes(14, 3, 10, 3));
		Logger timingsLogger = (Logger) LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		Level level = timingsLogger.getLevel();
		timingsLogger.setLevel(Level.INFO);
		timingsLogger.addAppender(appender);
		try {
			facade(4).processAll(products(2), vertical());
		} finally {
			timingsLogger.detachAppender(appender);
			timingsLogger.setLevel(level);
		}

		assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
				.anySatisfy(line -> assertThat(line).startsWith("Completion of vertical")
						.endsWith(" ; Image outcomes: analysed 4, analysis copied 2, duplicates left out 7, "
								+ "too small left out 1"));
	}

	/** GOU-5867: every product is searched, without asking shouldProcess, by EPREL alone. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 4 })
	void theEprelReplaySearchesEveryProduct(int concurrency) {
		Set<Product> products = products(5);

		facade(concurrency).replayEprel(products, vertical());

		products.forEach(product -> verify(eprel).processProduct(any(), eq(product)));
		verify(eprel, never()).process(any(), any());
		verifyNoInteractions(resource, icecat, wikidata);
	}

	/** A failed search, or a failed read of the models of a brand that the service only logs, fails the replay. */
	@Test
	void theEprelReplayFailsWithItsSearches() {
		doThrow(new IllegalStateException("EPREL down")).when(eprel).processProduct(any(), any());
		assertThatThrownBy(() -> facade(4).replayEprel(products(3), vertical())).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("EPREL down");

		doNothing().when(eprel).processProduct(any(), any());
		when(eprel.failedBrandModelReads()).thenReturn(3L, 5L);
		assertThatThrownBy(() -> facade(4).replayEprel(products(3), vertical())).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("2 times");
	}

	private CompletionFacadeService facade(int concurrency) {
		ApiProperties properties = new ApiProperties();
		properties.setCompletionConcurrency(concurrency);
		return new CompletionFacadeService(resource, icecat, eprel, wikidata, properties);
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("oven");
		return vertical;
	}

	private static Set<Product> products(int count) {
		Set<Product> products = new HashSet<>();
		for (int i = 1; i <= count; i++) {
			products.add(new Product(3_760_000_000_000L + i));
		}
		return products;
	}
}
