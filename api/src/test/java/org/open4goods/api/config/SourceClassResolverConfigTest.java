package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.SourceClassResolver;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3909: the reference datasets of the source classes are those declared under {@code reference-datasets}.
 */
class SourceClassResolverConfigTest {

	private static VerticalsConfigService verticals;

	@BeforeAll
	static void load() {
		verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	@Test
	void theShippedMatricesOnlyListDeclaredReferenceDatasets() {
		SourceClassResolver resolver = ApiConfig.sourceClassResolver(
				ShippedSourceClasses.referenceDatasets().getSources().keySet(), verticals);

		assertThat(resolver.registryDatasets()).contains("fr-indice-reparabilite", "fr-indice-durabilite");
		assertThat(resolver.resolve("fr-indice-reparabilite")).isEqualTo(SourceClass.registry("fr-indice-reparabilite"));
	}

	@Test
	void aMatrixSourceOfAnUndeclaredDatasetStopsTheStart() {
		assertThatThrownBy(() -> ApiConfig.sourceClassResolver(List.of("fr-indice-durabilite"), verticals))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("REGISTRY:fr-indice-reparabilite");
	}
}
