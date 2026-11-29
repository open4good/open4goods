package org.open4goods.model.price;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

/**
 * Reads and writes {@link PriceHistory} through the Spring Data Elasticsearch converter that api and front-api use for
 * every product (GOU-3000): the documents indexed before GOU-3000 have history entries without
 * {@code datasourceName}, read as an unknown merchant without migration.
 */
class PriceHistoryElasticsearchMappingTest {

    private final MappingElasticsearchConverter converter = converter();

    @Test
    void entryIndexedBeforeTheMerchantWasStoredIsReadWithoutMerchant() {
        Document indexed = Document.parse("""
                {"id": 6941764466838, "price": {"newPricehistory": [
                  {"timestamp": 1795045609078, "price": 399.0},
                  {"timestamp": 1795752498143, "price": 1000.0, "datasourceName": "fnac.com"}]}}
                """);

        Product product = converter.read(Product.class, indexed);

        assertThat(product.getPrice().getNewPricehistory()).containsExactly(
                new PriceHistory(1795045609078L, 399.0, null),
                new PriceHistory(1795752498143L, 1000.0, "fnac.com"));
    }

    @Test
    void entryWithItsMerchantSurvivesAWriteAndARead() {
        Product product = new Product(6901101830371L);
        product.getPrice().setNewPricehistory(List.of(new PriceHistory(1795218931412L, 339.99, "e.leclerc")));
        Document written = Document.create();

        converter.write(product, written);

        assertThat(converter.read(Product.class, written).getPrice().getNewPricehistory())
                .containsExactly(new PriceHistory(1795218931412L, 339.99, "e.leclerc"));
    }

    /** The converter as Spring Boot builds it: store types are simple types. */
    private static MappingElasticsearchConverter converter() {
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(new ElasticsearchCustomConversions(List.of()).getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.afterPropertiesSet();
        return converter;
    }
}
