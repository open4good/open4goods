package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;

class ProductCanonicalUrlTest {

	private static final long GTIN = 8690842771118L;

	@Test
	void productInVerticalUsesVerticalHomeUrlAndSlug() {
		Product product = product("washing-machine", "8690842771118-lave-linge-beko");
		VerticalConfig washingMachines = vertical("washing-machine", "lave-linges", "washing-machines");

		assertThat(ProductCanonicalUrl.fullSlug(product, washingMachines, Edition.FR_FR))
				.isEqualTo("/lave-linges/8690842771118-lave-linge-beko");
	}

	@Test
	void productWithoutVerticalUsesRootSlug() {
		Product product = product(null, "8690842771118-lave-linge-beko");

		assertThat(ProductCanonicalUrl.fullSlug(product, null, Edition.FR_FR))
				.isEqualTo("/8690842771118-lave-linge-beko");
		// A vertical config passed for a product without vertical is ignored.
		assertThat(ProductCanonicalUrl.fullSlug(product, vertical("dishwasher", "lave-vaisselles", null),
				Edition.FR_FR))
				.isEqualTo("/8690842771118-lave-linge-beko");
	}

	@Test
	void productThatChangedVerticalFollowsItsCurrentVertical() {
		Product product = product("washing-machine", "8690842771118-lave-linge-beko");
		VerticalConfig dishwashers = vertical("dishwasher", "lave-vaisselles", "dishwashers");

		product.setVertical("dishwasher");

		assertThat(ProductCanonicalUrl.fullSlug(product, dishwashers, Edition.FR_FR))
				.isEqualTo("/lave-vaisselles/8690842771118-lave-linge-beko");
	}

	@Test
	void renamedSlugFollowsCurrentNamesUrl() {
		Product product = product("tv", "8806094831603-television-samsung-qe32ls03cbu");
		VerticalConfig tvs = vertical("tv", "televiseurs", "tvs");

		product.getNames().getUrl().put("fr", "8806094831603-smart-tv-qe32ls03cbu-32-pouces-full-hd-qledlcd");

		assertThat(ProductCanonicalUrl.fullSlug(product, tvs, Edition.FR_FR))
				.isEqualTo("/televiseurs/8806094831603-smart-tv-qe32ls03cbu-32-pouces-full-hd-qledlcd");
	}

	@Test
	void frenchSlugFallsBackToDefaultOnly() {
		Product product = new Product(GTIN);
		product.setVertical("tv");
		product.getNames().getUrl().put("default", "default-slug");
		product.getNames().getUrl().put("de", "german-slug");

		assertThat(ProductCanonicalUrl.slug(product, Edition.FR_FR)).isEqualTo("default-slug");

		product.getNames().getUrl().remove("default");
		assertThat(ProductCanonicalUrl.slug(product, Edition.FR_FR)).isNull();
	}

	@Test
	void anEditionWithoutTranslationHasNoPage() {
		Product product = product("tv", "123-tv-slug");
		product.getNames().getUrl().put("default", "123-default-slug");
		VerticalConfig frenchOnly = vertical("tv", "televiseurs", "tvs");

		assertThat(ProductCanonicalUrl.slug(product, Edition.DE_AT)).isNull();
		assertThat(ProductCanonicalUrl.verticalHomeUrl(frenchOnly, Edition.DE_AT)).isNull();
		assertThat(ProductCanonicalUrl.fullSlug(product, frenchOnly, Edition.DE_AT)).isNull();

		// A translated slug under an untranslated vertical is not a page either.
		product.getNames().getUrl().put("de", "123-fernseher");
		assertThat(ProductCanonicalUrl.fullSlug(product, frenchOnly, Edition.DE_AT)).isNull();
		assertThat(ProductCanonicalUrl.fullSlugOfSlugs(product.getNames().getUrl(), frenchOnly, Edition.DE_AT)).isNull();

		frenchOnly.getI18n().put("de", i18n("fernseher"));
		assertThat(ProductCanonicalUrl.fullSlug(product, frenchOnly, Edition.DE_AT)).isEqualTo("/fernseher/123-fernseher");
	}

	@Test
	void twoEditionsOfTheCatalogueLanguageHaveTheSamePaths() {
		Product product = product("tv", "123-tv-slug");
		VerticalConfig vertical = vertical("tv", "televiseurs", "tvs");

		assertThat(ProductCanonicalUrl.fullSlug(product, vertical, Edition.FR_BE))
				.isEqualTo(ProductCanonicalUrl.fullSlug(product, vertical, Edition.FR_FR))
				.isEqualTo("/televiseurs/123-tv-slug");
		assertThat(ProductCanonicalUrl.verticalHomeUrl(vertical, Edition.FR_BE))
				.isEqualTo(ProductCanonicalUrl.verticalHomeUrl(vertical, Edition.FR_FR)).isNotNull();
	}

	@Test
	void missingSlugHasNoCanonicalPath() {
		Product product = new Product(GTIN);
		product.setVertical("tv");

		assertThat(ProductCanonicalUrl.fullSlug(product, vertical("tv", "televiseurs", null), Edition.FR_FR))
				.isNull();
		assertThat(ProductCanonicalUrl.fullSlug(null, null, Edition.FR_FR)).isNull();
	}

	@Test
	void slugsAloneGiveTheSameCanonicalPathAsTheProduct() {
		Product product = new Product(GTIN);
		product.setVertical("tv");
		product.getNames().getUrl().put("fr", "123-tv-slug");
		VerticalConfig config = vertical("tv", "televiseurs", null);

		assertThat(ProductCanonicalUrl.fullSlugOfSlugs(product.getNames().getUrl(), config, Edition.FR_FR))
				.isEqualTo(ProductCanonicalUrl.fullSlug(product, config, Edition.FR_FR))
				.isEqualTo("/televiseurs/123-tv-slug");
		assertThat(ProductCanonicalUrl.fullSlugOfSlugs(null, config, Edition.FR_FR)).isNull();
	}

	@Test
	void pathTrimsSlashesAndWhitespace() {
		assertThat(ProductCanonicalUrl.path(" /slug/ ", "/televiseurs/")).isEqualTo("/televiseurs/slug");
		assertThat(ProductCanonicalUrl.path("slug", " ")).isEqualTo("/slug");
		assertThat(ProductCanonicalUrl.path(" ", "televiseurs")).isNull();
	}

	@Test
	void verticalHomeUrlSkipsBlankLocalisedValue() {
		VerticalConfig config = vertical("tv", " ", "tvs");

		assertThat(ProductCanonicalUrl.verticalHomeUrl(config, Edition.FR_FR)).isEqualTo("tvs");
	}

	private static Product product(String vertical, String frSlug) {
		Product product = new Product(GTIN);
		product.setVertical(vertical);
		product.getNames().getUrl().put("fr", frSlug);
		return product;
	}

	private static VerticalConfig vertical(String id, String frHomeUrl, String defaultHomeUrl) {
		VerticalConfig config = new VerticalConfig();
		config.setId(id);
		Map<String, ProductI18nElements> i18n = new HashMap<>();
		i18n.put("fr", i18n(frHomeUrl));
		if (defaultHomeUrl != null) {
			i18n.put("default", i18n(defaultHomeUrl));
		}
		config.setI18n(i18n);
		return config;
	}

	private static ProductI18nElements i18n(String verticalHomeUrl) {
		ProductI18nElements elements = new ProductI18nElements();
		elements.setVerticalHomeUrl(verticalHomeUrl);
		return elements;
	}
}
