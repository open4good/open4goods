package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;

/**
 * ADR 0024, section 3 (GOU-3833): datasource names to source classes, and back.
 */
class SourceClassResolverTest {

	@ParameterizedTest
	@CsvSource({
			"eprel, EPREL",
			"EPREL, EPREL",
			"icecat.biz, ICECAT",
			"wikidata.org, WIKIDATA",
			"offerNames, TITLE_RULES",
			"CATEGORY, COMPUTED",
			"fr-indice-reparabilite, REGISTRY:fr-indice-reparabilite",
			"fr-indice-durabilite, REGISTRY:fr-indice-durabilite",
			"amazon.fr, MERCHANT",
			"rakuten.com, MERCHANT",
			"darty.com, MERCHANT" })
	void resolvesTheClassOfADatasource(String datasource, String expected) {
		assertThat(SourceClassResolver.resolve(datasource)).hasToString(expected);
	}

	@Test
	void aMissingDatasourceIsAMerchant() {
		assertThat(SourceClassResolver.resolve(null)).isEqualTo(SourceClass.of(SourceKind.MERCHANT));
		assertThat(SourceClassResolver.resolve(" ")).isEqualTo(SourceClass.of(SourceKind.MERCHANT));
	}

	@Test
	void aClassOfOneDatasourceGivesItsNameBack() {
		for (String datasource : new String[] { "eprel", "icecat.biz", "wikidata.org", "offerNames", "CATEGORY",
				"fr-indice-reparabilite", "fr-indice-durabilite" }) {
			assertThat(SourceClassResolver.datasourceName(SourceClassResolver.resolve(datasource)))
					.isEqualTo(datasource);
		}
	}

	@Test
	void aClassOfSeveralDatasourcesHasNoName() {
		for (SourceKind kind : new SourceKind[] { SourceKind.MERCHANT, SourceKind.TITLE_AI, SourceKind.MANUFACTURER,
				SourceKind.ANY }) {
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
