package org.open4goods.services.productrepository;

import java.util.List;

import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

/**
 * The Elasticsearch converter as Spring Boot builds it, for the *IT that create their own {@code ElasticsearchTemplate}.
 * The default converter of {@code new ElasticsearchTemplate(client)} has no simple types: it maps
 * {@code java.math.BigDecimal} ({@code EprelProduct.versionNumber}) as an entity and fails on the Java module system
 * (GOU-3082).
 */
public final class ElasticsearchTestConverters {

    private ElasticsearchTestConverters() {
    }

    /**
     * @return a converter with the default {@link ElasticsearchCustomConversions} and their simple types
     */
    public static MappingElasticsearchConverter springBootConverter() {
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        return converter;
    }
}
