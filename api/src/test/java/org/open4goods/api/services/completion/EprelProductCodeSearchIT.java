package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * GOU-3639: the search of a model followed by a product code on a real Elasticsearch; GOU-3640: the search with a dot
 * and parentheses as separators, or followed by a suffix, with the {@code eprel-products}
 * mapping and settings of {@link EprelProduct} (lowercase keyword {@code modelIdentifier}); GOU-4694: the exact search
 * of a candidate with more than two spaces, of a Google hardware model registered with a trailing space, of an
 * HONOR regulatory code, of OPPO codes that differ by one digit, of a OnePlus record registered under its commercial
 * name, of Fairphone identifiers registered once per operating system and of a realme code also registered with a
 * suffix. Records
 * read from
 * {@code eprel-products} on 05/12/2026; the frozen tests of the rule emulate this search with the same expression.
 * Run by failsafe (profile {@code it}): {@code mvn -Pit verify -pl api -am -Dit.test=EprelProductCodeSearchIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker).
 */
@Testcontainers
class EprelProductCodeSearchIT {

	private static final List<String> WASHING_MACHINES = List.of("washingmachines2019", "washingmachines");

	private static final List<String> SMARTPHONES = List.of("smartphonestablets20231669");

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	static EprelSearchService search;

	@BeforeAll
	static void index() {
		// The converter as Spring Boot builds it.
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		ElasticsearchOperations operations = new ElasticsearchTemplate(ElasticsearchClients.createImperative(
				Rest5Clients.getRest5Client(ClientConfiguration.builder()
						.connectedTo(ELASTICSEARCH.getHttpHostAddress()).build())), converter);
		IndexOperations index = operations.indexOps(EprelProduct.class);
		index.createWithMapping();
		operations.save(List.of(record("2640635", "TW 621 SILENCE FR 859991737740"),
				record("2640648", "TW 621C SILENCE FR 859991737670"), record("225595", "L6TB62K 913123504"),
				record("900701", "L6TB62K"), record("63905", "BTW P D61253 (FR)"), record("2764033", "KG 320.3"),
				record("311997", "KG 320.2"), record("2269494", "CFE12EW80/W-FR"), record("944000", "RVU 10020 GBK "),
				record("900801", "XG 24.5F"), smartphone("2264664", "edge 60 fusion (XT2503-4)"),
				smartphone("2264838", "edge 60 (XT2505-1)"), smartphone("2348185", "g06 power   (XT2535-9)"),
				smartphone("2445066", "g06 power (XT2535-13)"), smartphone("2191509", "GZC4K "),
				smartphone("2191507", "GUR25"), smartphone("2337269", "BRP-NX1M"),
				smartphone("2239818", "CPH2689"), smartphone("2239819", "CPH2699"),
				smartphone("2789621", "OnePlus Nord CE 6"), smartphone("2372958", "The Fairphone (Gen.6) Model: FP6"),
				smartphone("2400231", "The Fairphone (Gen.6) Model: FP6 /e/OS"),
				smartphone("2758511", "The Fairphone (Gen.6+) Model: FP6"), smartphone("2309651", "RMX5061"),
				smartphone("2390948", "RMX5061 Dream Edition")));
		index.refresh();
		search = new EprelSearchService(operations, new EprelServiceProperties());
	}

	@Test
	void regexpFindsOnlyTheModelFollowedByACode() {
		assertThat(search.searchBySpaceInsensitiveModelWithCode(List.of("TW621SILENCEFR"), WASHING_MACHINES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2640635");
		assertThat(search.searchBySpaceInsensitiveModelWithCode(List.of("l6tb62k"), WASHING_MACHINES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("225595");
		assertThat(search.searchBySpaceInsensitiveModelWithCode(List.of("TW621SILENCE"), WASHING_MACHINES)).isEmpty();
		assertThat(search.searchBySpaceInsensitiveModelWithCode(List.of("TW621SILENCEFR"), List.of("dishwashers2019")))
				.isEmpty();
	}

	@Test
	void regexpTakesDotAndParenthesesAsSeparatorsButNoDecimalPoint() {
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("BTWPD61253FR"), WASHING_MACHINES, true, false))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("63905");
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("KG320-3"), WASHING_MACHINES, true, false))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2764033");
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("XG245F"), WASHING_MACHINES, true, false)).isEmpty();
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("BTWPD61253FR"), WASHING_MACHINES, false, false))
				.isEmpty();
	}

	@Test
	void regexpFindsTheModelFollowedByASuffix() {
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("CFE12EW80W"), WASHING_MACHINES, false, true))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2269494");
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("RVU10020"), WASHING_MACHINES, true, true))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("944000");
		assertThat(search.searchBySeparatorInsensitiveModel(List.of("CFE12EW80W"), WASHING_MACHINES, false, false))
				.isEmpty();
	}

	/**
	 * GOU-4694: a candidate with more than two spaces, given by the Motorola alias table, is searched by exact model
	 * (spaces included), never by prefix or contains.
	 */
	@Test
	void exactSearchTriesACandidateWithManySpaces() {
		assertThat(search.search("0840023295843", List.of("PB3H0000SE", "edge 60 fusion (XT2503-4)"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2264664");
		assertThat(search.search("0840023295843", List.of("g06 power   (XT2535-9)"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2348185");
		assertThat(search.search("0840023295843", List.of("Motorola edge 60 Smartphone 256 Go"), SMARTPHONES))
				.isEmpty();
		assertThat(search.search("0840023295843", List.of("edge 60 fusion (XT2503-4)"), WASHING_MACHINES)).isEmpty();
	}

	/**
	 * GOU-4694: Google registered the Pixel 9 Pro XL as {@code GZC4K } (trailing space); the hardware model given by
	 * the alias table still reaches it, and only it.
	 */
	@Test
	void searchFindsAModelRegisteredWithATrailingSpace() {
		assertThat(search.search("0840353909434", List.of("GZC4K"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2191509");
		assertThat(search.search("0840353909434", List.of("GUR25"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2191507");
	}

	/** GOU-4694: the HONOR code given by the alias table reaches its record, with or without its hyphen. */
	@Test
	void searchFindsAnHonorRegulatoryCode() {
		assertThat(search.search("6936520885817", List.of("BRP-NX1M"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2337269");
		assertThat(search.search("6936520885817", List.of("BRPNX1M"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2337269");
	}

	/**
	 * GOU-4694: an OPPO code given by the alias table reaches its own record, not the one of a code that differs by one
	 * digit; the OnePlus Nord CE 6, registered under its commercial name, is found by exact model.
	 */
	@Test
	void searchFindsOppoCodesAndAOnePlusCommercialName() {
		assertThat(search.search("6932169361235", List.of("CPH2689"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2239818");
		assertThat(search.search("6932169361235", List.of("CPH2699"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2239819");
		assertThat(search.search("6921815631361", List.of("OnePlus Nord CE 6"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2789621");
	}

	/**
	 * GOU-4694: a Fairphone identifier given by the alias table reaches its own record, not the /e/OS one nor the
	 * Gen.6+ one that contain it; a realme code reaches its record, not the Dream Edition registered as a suffix, and
	 * the Dream Edition is found by exact model.
	 */
	@Test
	void searchFindsFairphoneIdentifiersAndRealmeEditions() {
		assertThat(search.search("8718819372561", List.of("The Fairphone (Gen.6) Model: FP6"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2372958");
		assertThat(search.search("8718819372561", List.of("The Fairphone (Gen.6) Model: FP6 /e/OS"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2400231");
		assertThat(search.search("8718819370895", List.of("The Fairphone (Gen.6+) Model: FP6"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2758511");
		assertThat(search.search("6941764400000", List.of("RMX5061"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2309651");
		assertThat(search.search("6941764400000", List.of("RMX5061 Dream Edition"), SMARTPHONES))
				.extracting(EprelProduct::getEprelRegistrationNumber).containsExactly("2390948");
	}

	private static EprelProduct smartphone(String number, String model) {
		EprelProduct record = record(number, model);
		record.setProductGroup(SMARTPHONES.getFirst());
		return record;
	}

	private static EprelProduct record(String number, String model) {
		EprelProduct record = new EprelProduct();
		record.setEprelRegistrationNumber(number);
		record.setModelIdentifier(model);
		record.setProductGroup("washingmachines2019");
		return record;
	}
}
