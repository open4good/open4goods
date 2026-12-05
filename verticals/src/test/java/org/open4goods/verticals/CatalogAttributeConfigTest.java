package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3702: the shared attribute definitions label the attributes of a product without vertical.
 */
class CatalogAttributeConfigTest {

    @Test
    void exposesTheSharedDefinitionOfAnAttributeWhateverTheVertical() {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

        assertThat(service.getCatalogAttributeConfig("REPAIRABILITY_INDEX").getName().get("fr"))
                .isEqualTo("Indice de réparabilité");
        assertThat(service.getCatalogAttributeConfig("DURABILITY_INDEX").getName().get("fr"))
                .isEqualTo("Indice de durabilité");
        assertThat(service.getCatalogAttributeConfig("NOT_AN_ATTRIBUTE")).isNull();
        assertThat(service.getCatalogAttributeConfig(null)).isNull();
    }
}
