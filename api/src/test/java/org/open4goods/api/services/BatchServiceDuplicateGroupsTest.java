package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Verifies the duplicate groups step of {@link BatchService} (GOU-2733): the pages of the vertical are grouped,
 * excluded pages lose their group and pages moved to another vertical keep theirs.
 */
class BatchServiceDuplicateGroupsTest {

	@Test
	void pagesOfTheVerticalAreGroupedWhateverTheFlag() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);

		BatchService.assignDuplicateGroups(List.of(master, other), vertical());

		assertThat(other.getDuplicateGroup().getMasterId()).isEqualTo(master.getId());
		assertThat(master.getDuplicateGroup().getGtins()).containsExactly("8000000000001", "8000000000009");
	}

	@Test
	void anExcludedPageLosesItsGroupAndAMovedPageKeepsIt() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", true);
		Product excluded = page(8_000_000_000_005L, "dishwasher", true);
		excluded.setExcluded(true);
		excluded.setDuplicateGroup(new ProductDuplicateGroup());
		Product moved = page(8_000_000_000_007L, "oven", true);
		ProductDuplicateGroup stale = new ProductDuplicateGroup();
		moved.setDuplicateGroup(stale);

		BatchService.assignDuplicateGroups(List.of(master, other, excluded, moved), vertical());

		assertThat(excluded.getDuplicateGroup()).isNull();
		assertThat(moved.getDuplicateGroup()).isSameAs(stale);
		assertThat(master.getDuplicateGroup().getGtins()).containsExactly("8000000000001", "8000000000009");
	}

	@Test
	void theCountsAreLoggedOnTheTimingsLogger() {
		Product master = page(8_000_000_000_001L, "dishwasher", true);
		Product other = page(8_000_000_000_009L, "dishwasher", false);

		Logger timings = (Logger) LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);
		Level level = timings.getLevel();
		timings.setLevel(Level.INFO);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		timings.addAppender(appender);
		try {
			BatchService.assignDuplicateGroups(List.of(master, other), vertical());
		} finally {
			timings.detachAppender(appender);
			timings.setLevel(level);
		}

		assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
				.isEqualTo("Duplicate groups of vertical dishwasher (canonical to the master disabled) : 1 groups, "
						+ "2 pages, 1 pages canonicalised, 0 groups without indexable page, 0 master changes, "
						+ "0 pending challengers, 0 pages left out of a group (bundle, other product)"));
	}

	private static Product page(long id, String vertical, boolean offered) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "VALBERG");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "975370 14 S40 B");
		if (offered) {
			AggregatedPrice offer = new AggregatedPrice();
			offer.setPrice(299.0);
			offer.setDatasourceName("shop");
			offer.setTimeStamp(System.currentTimeMillis());
			product.getPrice().getOffers().add(offer);
		}
		return product;
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("dishwasher");
		return vertical;
	}
}
