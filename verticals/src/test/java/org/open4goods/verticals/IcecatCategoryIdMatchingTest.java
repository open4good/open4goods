package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Icecat categories matched by id, whatever the language of their name (GOU-4372), on the real vertical
 * configuration. Ids and French names read in the prod index on 2026-12-17 ({@code externalIds.icecatCategoryId} and
 * {@code datasourceCategories} of the same products): 1584 "TV", 1324 "LAVE-VAISSELLES". German names: Icecat
 * category names of the {@code de} locale.
 */
class IcecatCategoryIdMatchingTest {

	private static final String ICECAT = VerticalsConfigService.ICECAT_CATEGORIES_DATASOURCE;
	private static final int TELEVISIONS = 1584;
	private static final int DISHWASHERS = 1324;
	/** An Icecat category no vertical declares. */
	private static final int UNDECLARED = 2344;

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() throws Exception {
		service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static String vertical(Map<String, String> categories, Integer icecatCategoryId) {
		VerticalConfig vertical = service.getVerticalForProduct(categories, List.of(), null, null, null,
				icecatCategoryId);
		return vertical == null ? null : vertical.getId();
	}

	@Test
	void aGermanIcecatCategoryMatchesByItsId() {
		assertThat(vertical(Map.of(ICECAT, "FERNSEHER"), TELEVISIONS)).isEqualTo("tv");
		assertThat(vertical(Map.of(ICECAT, "GESCHIRRSPUELER"), DISHWASHERS)).isEqualTo("dishwasher");
	}

	@Test
	void aGermanIcecatCategoryWithoutIdMatchesNothing() {
		assertThat(vertical(Map.of(ICECAT, "FERNSEHER"), null)).isNull();
	}

	@Test
	void theFrenchIcecatNamesStillMatchWithOrWithoutId() {
		assertThat(vertical(Map.of(ICECAT, "TV"), TELEVISIONS)).isEqualTo("tv");
		assertThat(vertical(Map.of(ICECAT, "TV"), null)).isEqualTo("tv");
		assertThat(vertical(Map.of(ICECAT, "TV"), UNDECLARED)).isEqualTo("tv");
	}

	@Test
	void theIdOnlyReplacesTheIcecatCategory() {
		assertThat(vertical(Map.of("Fnac FR", "FERNSEHER"), TELEVISIONS)).isNull();
	}

	@Test
	void eachDeclaredIdMatchesTheVerticalOfItsFrenchIcecatNames() {
		for (VerticalConfig vertical : service.getConfigsWithoutDefault()) {
			Set<String> icecatNames = vertical.getMatchingCategories().getOrDefault(ICECAT, Set.of());
			for (Integer id : vertical.getMatchingIcecatCategoryIds()) {
				assertThat(service.matchingVertical(ICECAT, "UNKNOWN NAME", id).getId()).isEqualTo(vertical.getId());
				for (String name : icecatNames) {
					assertThat(service.matchingVertical(ICECAT, name, null).getId()).isEqualTo(vertical.getId());
				}
			}
		}
	}

	@Test
	void anIdDeclaredByTwoVerticalsIsRefused() {
		VerticalConfig tv = new VerticalConfig();
		tv.setId("tv");
		tv.setMatchingIcecatCategoryIds(List.of(TELEVISIONS));
		VerticalConfig monitor = new VerticalConfig();
		monitor.setId("monitor");
		monitor.setMatchingIcecatCategoryIds(List.of(TELEVISIONS));

		assertThatThrownBy(() -> VerticalsConfigService.icecatCategoryIdToVertical(List.of(tv, monitor)))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("1584");
	}
}
