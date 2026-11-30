package org.open4goods.api.services.metriks.affiliation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.services.feedservice.service.AwinFeedService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/**
 * Tests the programme identifier extraction of {@link DatasourceMerchantResolver}.
 */
class DatasourceMerchantResolverTest {

    private static DataSourceProperties datasource(String name, String prefix, String portal) {
        DataSourceProperties properties = new DataSourceProperties();
        properties.setName(name);
        properties.setAffiliationLinkPrefix(prefix);
        properties.setAffiliatedPortalUrl(portal);
        return properties;
    }

    @Test
    void awinProgrammeOf_readsAwinmidOrMidOfAnAwinLinkOnly() {
        assertThat(DatasourceMerchantResolver.awinProgrammeOf("https://www.awin1.com/cread.php?awinmid=10001&awinaffid=2&ued="))
                .contains("10001");
        assertThat(DatasourceMerchantResolver.awinProgrammeOf("https://www.awin1.com/awclick.php?mid=10002&id=2"))
                .contains("10002");
        assertThat(DatasourceMerchantResolver.awinProgrammeOf("https://example.test/cread.php?awinmid=10001")).isEmpty();
        assertThat(DatasourceMerchantResolver.awinProgrammeOf("https://www.awin1.com/cread.php?awinmid=abc")).isEmpty();
        assertThat(DatasourceMerchantResolver.awinProgrammeOf("not a url %%")).isEmpty();
        assertThat(DatasourceMerchantResolver.awinProgrammeOf(null)).isEmpty();
    }

    @Test
    void index_mapsProgrammesToDatasourcesAndDropsAmbiguousOnes() {
        Map<String, String> index = DatasourceMerchantResolver.index(List.of(
                datasource("marchand-a.fr", "https://www.awin1.com/cread.php?awinmid=10001&awinaffid=2&ued=", null),
                datasource("marchand-b.fr", null, "https://www.awin1.com/awclick.php?mid=10002&id=2"),
                datasource("dup-1.fr", null, "https://www.awin1.com/awclick.php?mid=10009&id=2"),
                datasource("dup-2.fr", "https://www.awin1.com/cread.php?awinmid=10009", null),
                datasource("sans-awin.fr", "https://track.example.test/?x=1", null)));

        assertThat(index).containsOnly(Map.entry("10001", "marchand-a.fr"), Map.entry("10002", "marchand-b.fr"));
    }

    @Test
    void resolver_resolvesAwinProgrammesOnly() {
        DataSourceConfigService configs = org.mockito.Mockito.mock(DataSourceConfigService.class);
        org.mockito.Mockito.when(configs.datasourceConfigs()).thenReturn(Map.of("a.yml",
                datasource("marchand-a.fr", "https://www.awin1.com/cread.php?awinmid=10001&awinaffid=2&ued=", null)));
        DatasourceMerchantResolver resolver = new DatasourceMerchantResolver(configs,
                new StaticListableBeanFactory().getBeanProvider(AwinFeedService.class));

        assertThat(resolver.datasourceOf("awin", "10001")).contains("marchand-a.fr");
        assertThat(resolver.datasourceOf("awin", "99999")).isEmpty();
        assertThat(resolver.datasourceOf("kwanko", "10001")).isEmpty();
        assertThat(resolver.hasProgramme("awin", "marchand-a.fr")).isTrue();
        assertThat(resolver.hasProgramme("awin", "autre.fr")).isFalse();
        assertThat(resolver.hasProgramme("kwanko", "marchand-a.fr")).isFalse();
    }

    private static DataSourceProperties declared(String name, String programId) {
        DataSourceProperties properties = datasource(name, null, null);
        properties.setAffiliationProgramId(programId);
        return properties;
    }

    @Test
    void index_usesTheDeclaredProgrammeIdAndIgnoresANonNumericOne() {
        Map<String, String> index = DatasourceMerchantResolver.index(List.of(
                declared("darty.com", " 7735 "),
                declared("fnac.com", "12665"),
                declared("fnac.com", "12665"),
                declared("bizarre.fr", "abc"),
                declared("dup-1.fr", "500"),
                declared("dup-2.fr", "500")));

        assertThat(index).containsOnly(Map.entry("7735", "darty.com"), Map.entry("12665", "fnac.com"));
    }

    @Test
    void resolver_readsTheAwinFeedDatasourcesAndFollowsTheirReload() {
        DataSourceConfigService configs = org.mockito.Mockito.mock(DataSourceConfigService.class);
        org.mockito.Mockito.when(configs.datasourceConfigs()).thenReturn(Map.of());
        AwinFeedService feed = org.mockito.Mockito.mock(AwinFeedService.class);
        Set<DataSourceProperties> first = new HashSet<>(List.of(declared("darty.com", "7735")));
        org.mockito.Mockito.when(feed.getDatasources()).thenReturn(first);
        org.mockito.Mockito.when(feed.getLoadedDatasources()).thenReturn(first);
        ObjectProvider<AwinFeedService> provider = new StaticListableBeanFactory(Map.of("awinFeedService", feed))
                .getBeanProvider(AwinFeedService.class);
        DatasourceMerchantResolver resolver = new DatasourceMerchantResolver(configs, provider);

        assertThat(resolver.datasourceOf("awin", "7735")).contains("darty.com");
        assertThat(resolver.hasProgramme("awin", "darty.com")).isTrue();

        org.mockito.Mockito.when(feed.getLoadedDatasources()).thenReturn(new HashSet<>(List.of(declared("fnac.com", "12665"))));
        assertThat(resolver.datasourceOf("awin", "12665")).contains("fnac.com");
        assertThat(resolver.datasourceOf("awin", "7735")).isEmpty();
        // The feed is loaded only once from the resolver.
        org.mockito.Mockito.verify(feed, org.mockito.Mockito.times(1)).getDatasources();
    }
}
