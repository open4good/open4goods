package org.open4goods.model.attribute;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** GOU-4401: an attribute has the language its sources state, not {@code null}. */
class ProductAttributeLanguageTest {

	@Test
	void theLanguageIsTheOneItsSourcesState() {
		assertThat(attribute("SPEICHERKAPAZITAT", source("icecat.biz", "DE")).getLanguage()).isEqualTo("de");
		assertThat(attribute("MEMOIRE INTERNE", source("icecat.biz", "FR"), source("darty.com", "fr")).getLanguage())
				.isEqualTo("fr");
		assertThat(attribute("POIDS", source("a", "fr-FR"), source("b", null)).getLanguage()).isEqualTo("fr");
	}

	@Test
	void noLanguageWhenNoneIsStatedOrTheyDiffer() {
		assertThat(attribute("HDMI", source("a", null)).getLanguage()).isNull();
		assertThat(attribute("HDMI", source("icecat.biz", "FR"), source("b", "DE")).getLanguage()).isNull();
		assertThat(new ProductAttribute().getLanguage()).isNull();
	}

	private static ProductAttribute attribute(String name, SourcedAttribute... sources) {
		ProductAttribute attribute = new ProductAttribute();
		for (SourcedAttribute source : sources) {
			source.setName(name);
			attribute.addSourceAttribute(source);
		}
		return attribute;
	}

	private static SourcedAttribute source(String datasource, String language) {
		Attribute attr = new Attribute();
		attr.setRawValue("8");
		attr.setLanguage(language);
		return new SourcedAttribute(attr, datasource);
	}
}
