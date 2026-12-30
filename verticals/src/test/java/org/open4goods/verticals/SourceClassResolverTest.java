package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;

/**
 * ADR 0024, section 3 (GOU-3833): datasource names to source classes, and back.
 */
class SourceClassResolverTest {

	/** The reference datasets declared in the api {@code application.yml}. */
	private static final SourceClassResolver RESOLVER = new SourceClassResolver(
			List.of("fr-indice-reparabilite", "fr-indice-durabilite"));

	@ParameterizedTest
	@CsvSource({
			"eprel, EPREL",
			"EPREL, EPREL",
			"icecat.biz, ICECAT",
			"wikidata.org, WIKIDATA",
			"offerNames, TITLE_RULES",
			"CATEGORY, COMPUTED",
			"manufacturer, MANUFACTURER",
			"fr-indice-reparabilite, REGISTRY:fr-indice-reparabilite",
			"fr-indice-durabilite, REGISTRY:fr-indice-durabilite",
			"amazon.fr, MERCHANT",
			"rakuten.com, MERCHANT",
			"darty.com, MERCHANT" })
	void resolvesTheClassOfADatasource(String datasource, String expected) {
		assertThat(RESOLVER.resolve(datasource)).hasToString(expected);
	}

	/** GOU-3909: a dataset declared under reference-datasets is a registry, without changing the resolver. */
	@Test
	void aDeclaredReferenceDatasetIsARegistry() {
		assertThat(RESOLVER.resolve("epeat")).isEqualTo(SourceClass.of(SourceKind.MERCHANT));
		SourceClassResolver withEpeat = new SourceClassResolver(
				List.of("fr-indice-reparabilite", "fr-indice-durabilite", "epeat"));
		assertThat(withEpeat.resolve("EPEAT")).isEqualTo(SourceClass.registry("epeat"));
		assertThat(withEpeat.resolve("fr-indice-durabilite")).isEqualTo(SourceClass.registry("fr-indice-durabilite"));
	}

	@Test
	void listsTheMatrixSourcesOfAnUndeclaredDataset() {
		AttributeConfig weight = new AttributeConfig();
		weight.setKey("WEIGHT");
		weight.setGovernance(new AttributeGovernance(MatrixStatus.GOVERNED,
				List.of(SourceClass.registry("fr-indice-durabilite"), SourceClass.registry("fr-poids")), null, null,
				Set.of(), List.of(), null));
		VerticalConfig laptop = new VerticalConfig();
		laptop.setId("laptop");
		laptop.setAttributesConfig(new AttributesConfig(List.of(weight)));
		assertThat(RESOLVER.undeclaredRegistries(List.of(laptop))).containsExactly("laptop.WEIGHT: REGISTRY:fr-poids");
	}

	@Test
	void ranksEachClassByItsOwnKey() {
		assertThat(SourceClassResolver.rankKey(SourceClass.of(SourceKind.MERCHANT))).isEqualTo("*");
		assertThat(SourceClassResolver.rankKey(SourceClass.of(SourceKind.ICECAT))).isEqualTo("icecat.biz");
		assertThat(SourceClassResolver.rankKey(SourceClass.of(SourceKind.TITLE_AI))).isEqualTo("TITLE_AI");
		assertThat(SourceClassResolver.rankKey(SourceClass.of(SourceKind.MANUFACTURER))).isEqualTo("manufacturer");
	}

	@Test
	void aMissingDatasourceIsAMerchant() {
		assertThat(RESOLVER.resolve(null)).isEqualTo(SourceClass.of(SourceKind.MERCHANT));
		assertThat(RESOLVER.resolve(" ")).isEqualTo(SourceClass.of(SourceKind.MERCHANT));
	}

	@Test
	void aClassOfOneDatasourceGivesItsNameBack() {
		for (String datasource : new String[] { "eprel", "icecat.biz", "wikidata.org", "offerNames", "CATEGORY", "manufacturer",
				"fr-indice-reparabilite", "fr-indice-durabilite" }) {
			assertThat(SourceClassResolver.datasourceName(RESOLVER.resolve(datasource)))
					.isEqualTo(datasource);
		}
	}

	@Test
	void aClassOfSeveralDatasourcesHasNoName() {
		for (SourceKind kind : new SourceKind[] { SourceKind.MERCHANT, SourceKind.TITLE_AI, SourceKind.ANY }) {
			assertThat(SourceClassResolver.datasourceName(SourceClass.of(kind))).as(kind.name()).isNull();
		}
	}

	@Test
	void parsesTheMatrixNotation() {
		assertThat(SourceClass.parse("REGISTRY:fr-indice-reparabilite"))
				.isEqualTo(SourceClass.registry("fr-indice-reparabilite"));
		assertThat(SourceClass.parse(" icecat ")).isEqualTo(SourceClass.of(SourceKind.ICECAT));
		assertThatThrownBy(() -> SourceClass.parse("REGISTRY")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> SourceClass.parse("EPREL:x")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> SourceClass.parse("FEED")).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Unknown source class");
	}
}
