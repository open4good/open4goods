package org.open4goods.api.services.metriks.affiliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.CLOCK;
import static org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.response;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.dto.metriks.MetriksEvent;
import org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.FakeClickStats;
import org.open4goods.api.services.metriks.affiliation.AffiliationTestSupport.FakeHttp;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.services.contribution.model.AffiliationClickStats.MerchantClicks;
import org.open4goods.services.feedservice.service.AwinFeedService;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

/**
 * Sales of the Awin advertisers attached to their clicks with the production shape of the datasources (GOU-3149):
 * the YAML folder holds no Awin merchant, the Awin merchants are the volatile datasources of the Awin feed, named
 * after their display URL and carrying the catalogue "Advertiser ID", without any {@code awin1.com} link.
 */
class AffiliationMerchantsAwinDatasourceTest {

    private static final String TRANSACTIONS = """
            [
             {"advertiserId":6948,"commissionStatus":"approved","commissionAmount":{"amount":3.1,"currency":"EUR"},
              "transactionDate":"2026-10-20T10:00:00"},
             {"advertiserId":7735,"commissionStatus":"pending","commissionAmount":{"amount":5.0,"currency":"EUR"},
              "transactionDate":"2026-10-19T10:00:00"},
             {"advertiserId":12665,"commissionStatus":"approved","commissionAmount":{"amount":2.4,"currency":"EUR"},
              "transactionDate":"2026-10-18T10:00:00"},
             {"advertiserId":99999,"commissionStatus":"approved","commissionAmount":{"amount":1.0,"currency":"EUR"},
              "transactionDate":"2026-10-18T10:00:00"}
            ]""";
    private static final String PROGRAMMES = "[{\"id\":6948,\"name\":\"Cdiscount FR\"},{\"id\":7735,\"name\":\"Darty FR\"},"
            + "{\"id\":12665,\"name\":\"Fnac FR\"},{\"id\":99999,\"name\":\"Inconnu FR\"}]";

    private static DataSourceProperties feedDatasource(String name, String programId) {
        DataSourceProperties ds = new DataSourceProperties();
        ds.setName(name);
        ds.setFeedKey(name);
        ds.setPortalUrl("https://www." + name);
        ds.setAffiliationProgramId(programId);
        return ds;
    }

    private static DatasourceMerchantResolver resolver() {
        DataSourceConfigService yaml = mock(DataSourceConfigService.class);
        DataSourceProperties amazon = new DataSourceProperties();
        amazon.setName("amazon.fr");
        when(yaml.datasourceConfigs()).thenReturn(Map.of("amazon.fr.yml", amazon));
        AwinFeedService feed = mock(AwinFeedService.class);
        // Two feeds of one programme (same datasource) are not ambiguous.
        Set<DataSourceProperties> datasources = new HashSet<>(List.of(feedDatasource("cdiscount.com", "6948"),
                feedDatasource("darty.com", "7735"), feedDatasource("fnac.com", "12665"),
                feedDatasource("fnac.com", "12665")));
        when(feed.getDatasources()).thenReturn(datasources);
        when(feed.getLoadedDatasources()).thenReturn(datasources);
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("awinFeedService", feed));
        return new DatasourceMerchantResolver(yaml, beans.getBeanProvider(AwinFeedService.class));
    }

    private static FakeClickStats clicks() {
        FakeClickStats stats = AffiliationTestSupport.noClicks();
        stats.merchantClicks = (start, end) -> List.of(new MerchantClicks("cdiscount.com", "awin", 101),
                new MerchantClicks("darty.com", "awin", 147), new MerchantClicks("fnac.com", "awin", 122));
        return stats;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(MetriksEvent event) {
        return (List<Map<String, Object>>) event.getParams().get("rows");
    }

    @Test
    void awinAdvertisers_shareOneRowWithTheClicksOfTheirDatasource() {
        AwinReportClient awin = new AwinReportClient("100000", "awin-token-value", new FakeHttp(request -> response(200,
                request.uri().getPath().endsWith("/programmes") ? PROGRAMMES
                        : request.uri().getQuery().contains("endDate=2026-10-21T21:59:59") ? TRANSACTIONS : "[]")).client);

        MetriksEvent event = new AffiliationMetriksService(List.of(awin), clicks(), CLOCK, resolver()).collectEvents().stream()
                .filter(e -> e.getId().equals(AffiliationMetriksService.MERCHANTS_SALES_ID)).findFirst().orElseThrow();

        for (Map.Entry<String, String> merchant : Map.of("cdiscount.com", "6948", "darty.com", "7735", "fnac.com", "12665").entrySet()) {
            List<Map<String, Object>> merchantRows = rows(event).stream()
                    .filter(row -> merchant.getKey().equals(row.get("merchant"))).toList();
            assertThat(merchantRows).as(merchant.getKey()).singleElement().satisfies(row -> {
                assertThat(row).containsEntry("advertiserId", merchant.getValue()).containsEntry("datasource", true)
                        .containsEntry("salesMeasured", true).containsEntry("clicksMeasured", true);
                @SuppressWarnings("unchecked")
                Map<String, Object> window = (Map<String, Object>) row.get("28d");
                assertThat(window).containsEntry("sales", 1L);
                assertThat(window.get("clicks")).isNotNull();
            });
        }
        assertThat(rows(event).stream().map(row -> row.get("merchant")))
                .doesNotContain("Cdiscount FR", "Darty FR", "Fnac FR");
        // An unknown programme stays on its network name, never guessed.
        assertThat(rows(event)).anySatisfy(row -> assertThat(row).containsEntry("merchant", "Inconnu FR")
                .containsEntry("datasource", false).containsEntry("clicksMeasured", false));
    }
}
