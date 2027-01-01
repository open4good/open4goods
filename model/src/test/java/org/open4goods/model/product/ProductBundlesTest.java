package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;

/** GOU-5910: a page sells a bundle when strictly more than half of its distinct titles say so. */
class ProductBundlesTest {

	private static final List<String> TERMS = List.of("hotte", "table a induction");
	private static final String ALONE = "Four encastrable EH 6347";
	private static final String WITH_HOB = "Four EH 6347 et table à induction 60 cm";

	@Test
	void needsAStrictMajorityOfTheTitles() {
		assertThat(ProductBundles.isBundle(page("EH 6347", WITH_HOB), TERMS)).isTrue();
		assertThat(ProductBundles.isBundle(page("EH 6347", WITH_HOB, ALONE), TERMS)).isFalse();
		assertThat(ProductBundles.isBundle(page("EH 6347", WITH_HOB, ALONE, "Pack EH 6347 + hotte"), TERMS)).isTrue();
	}

	@Test
	void countsTitlesThatDifferByCaseAccentsOrSpacesOnce() {
		assertThat(ProductBundles.isBundle(
				page("EH 6347", WITH_HOB, "FOUR EH 6347  ET TABLE A INDUCTION 60 CM", ALONE), TERMS)).isFalse();
	}

	@Test
	void readsAnAddedModelAfterTheModelOfTheProductOrOfItsEprelRecord() {
		String title = "Pack encastrable EH 6306 N R + AT 9455 N Eco";
		Product eprel = page(title, title);
		EprelProduct record = new EprelProduct();
		record.setModelIdentifier("EH 6306 N R");
		eprel.setEprelDatas(record);

		assertThat(ProductBundles.isBundle(page("EH 6306 N R", title), TERMS)).isTrue();
		assertThat(ProductBundles.isBundle(page(title, title), TERMS)).isFalse();
		assertThat(ProductBundles.isBundle(eprel, TERMS)).isTrue();
	}

	@Test
	void findsNothingWithoutTermsOrTitles() {
		assertThat(ProductBundles.isBundle(page("EH 6347", WITH_HOB), List.of())).isFalse();
		assertThat(ProductBundles.isBundle(page("EH 6347", WITH_HOB), null)).isFalse();
		assertThat(ProductBundles.isBundle(page("EH 6347", WITH_HOB), List.of(" "))).isFalse();
		assertThat(ProductBundles.isBundle(page("EH 6347"), TERMS)).isFalse();
		assertThat(ProductBundles.isBundle(page("EH 6347", " "), TERMS)).isFalse();
	}

	@Test
	void readsTheTermsWithoutAnyModel() {
		assertThat(ProductBundles.isBundle(page(null, WITH_HOB), TERMS)).isTrue();
	}

	private static Product page(String model, String... titles) {
		Product product = new Product(1L);
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
		return product;
	}
}
