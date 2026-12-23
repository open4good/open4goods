package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.record;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.service;

import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.ClassPathResource;

/**
 * A Redmi or POCO phone filed under XIAOMI reaches the record EPREL holds under Redmi or POCO (GOU-4694), with the
 * shipped Xiaomi table. Suppliers as in eprel-products (beta, connector, 2026-12-23); titles of products-moustik (prod,
 * 2026-12-20 and 2026-12-23). In beta on 2026-12-23, the 113 sampled phones of this kind had no record.
 */
class EprelXiaomiBrandGroupMatchingTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final List<EprelProduct> RECORDS = List.of(
			phone("2470759", "REDMI", "25080RABDG"),
			phone("2470751", "Redmi", "2510ERA8BG"),
			phone("2305579", "Redmi", "24115RA8EG"),
			phone("900901", "POCO", "25102PCBEG"),
			phone("2277265", "XIAOMI", "24129PN74G"));

	private final VerticalConfig vertical = EprelTitleReferenceMatchingTest.vertical(SMARTPHONES);

	@BeforeEach
	void loadShippedTable() throws Exception {
		try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/xiaomi.yml").getInputStream()) {
			vertical.setEprelModelAliases(
					List.of(new SerialisationService().fromYaml(in, EprelModelAliasTable.class)));
		}
	}

	@Test
	void redmiAndPocoFiledUnderXiaomiReachTheirRecord() {
		assertThat(eprelOf("190997043644", "XIAOMI", "Xiaomi Redmi Note 15 Pro+ 12Go/512Go - Bleu")).isEqualTo("2470751");
		assertThat(eprelOf("6932554483708", "XIAOMI", "Xiaomi POCO F8 Ultra 5G 256 Go")).isEqualTo("900901");
		assertThat(eprelOf("3603402079581", "XIAOMI", "Xiaomi 15 - 12 GO RAM - 512 GO Stockage")).isEqualTo("2277265");
	}

	@Test
	void aBrandOutsideTheGroupStaysWithoutRecord() {
		assertThat(eprelOf("190997043645", "OPPO", "Xiaomi Redmi Note 15 Pro+ 12Go/512Go - Bleu")).isNull();
	}

	/** The five Chinese versions of the table: same name as the European phone, another battery and camera. */
	@Test
	void chineseVersionsUnderTheEuropeanNameStayWithoutRecord() {
		String proPlus = "Redmi Note 15 Pro+ 5G 12Go 256Go Noir Appareil photo 50MP Batterie 7000mAh Charge 90W";
		assertThat(eprelOf("9331522024887", "XIAOMI", proPlus)).isNull();
		assertThat(eprelOf("9331522024917", "XIAOMI", proPlus)).isNull();
		assertThat(eprelOf("9331539350948", "XIAOMI", "Smartphone Xiaomi Redmi Note 15 Pro+ 5G 16+512 Go Brun")).isNull();
		assertThat(eprelOf("9331522024559", "XIAOMI", "Xiaomi Redmi Note 15 Pro 5G 256 Go Bleu")).isNull();
		assertThat(eprelOf("9313448901008", "XIAOMI", "Xiaomi Redmi Note 14 Pro+ 5G - 12 Go / 512 Go - Blanc")).isNull();
	}

	/** A miss is searched again after 7 days: the new group must not wait for it. */
	@Test
	void theBrandGroupMakesAMissSearchedAgainOnce() {
		Product product = phoneProduct("190997043644", "XIAOMI", "Xiaomi Redmi Note 15 Pro+ 12Go/512Go - Bleu");
		FrozenEprelSearchService search = new FrozenEprelSearchService(RECORDS);
		EprelCompletionService before = service(matching(p -> p.setBrandGroups(List.of())), search);
		before.processProduct(vertical, product);
		assertThat(product.getEprelDatas()).isNull();
		// The clock of the service is the system one: the miss has just been recorded.
		assertThat(before.shouldProcess(vertical, product)).isFalse();

		EprelCompletionService after = service(matching(p -> {}), search);
		assertThat(after.shouldProcess(vertical, product)).isTrue();
		after.processProduct(vertical, product);
		assertThat(product.getExternalIds().getEprel()).isEqualTo("2470751");
		assertThat(after.shouldProcess(vertical, product)).isFalse();
	}

	private String eprelOf(String gtin, String brand, String title) {
		Product product = phoneProduct(gtin, brand, title);
		service(matching(p -> {}), new FrozenEprelSearchService(RECORDS)).processProduct(vertical, product);
		return product.getExternalIds().getEprel();
	}

	/** As most of these products: no catalogue model. */
	private static Product phoneProduct(String gtin, String brand, String title) {
		Product product = new Product(Long.valueOf(gtin));
		product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		product.getOfferNames().add(title);
		return product;
	}

	private static EprelProduct phone(String number, String supplier, String model) {
		return record(number, supplier, model, SMARTPHONES, Long.valueOf(number));
	}
}
