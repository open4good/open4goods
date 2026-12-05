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
 * GOU-3639: the search of a model followed by a product code on a real Elasticsearch, with the {@code eprel-products}
 * mapping and settings of {@link EprelProduct} (lowercase keyword {@code modelIdentifier}). Records read from
 * {@code eprel-products} on 05/12/2026; the frozen tests of the rule emulate this search with the same expression.
 * Run by failsafe (profile {@code it}): {@code mvn -Pit verify -pl api -am -Dit.test=EprelProductCodeSearchIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker).
 */
@Testcontainers
class EprelProductCodeSearchIT {

	private static final List<String> WASHING_MACHINES = List.of("washingmachines2019", "washingmachines");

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
				record("900701", "L6TB62K")));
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

	private static EprelProduct record(String number, String model) {
		EprelProduct record = new EprelProduct();
		record.setEprelRegistrationNumber(number);
		record.setModelIdentifier(model);
		record.setProductGroup("washingmachines2019");
		return record;
	}
}
