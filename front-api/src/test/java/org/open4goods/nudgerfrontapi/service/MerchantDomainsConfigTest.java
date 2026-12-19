package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.nudgerfrontapi.config.properties.MerchantDomainsProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.RestClient;

/**
 * Resolves datasource names with the {@code front.merchant-domains} block of the shipped {@code application.yml}
 * (GOU-4564): the datasources without a partner portal URL get their verified merchant domain.
 */
class MerchantDomainsConfigTest {

    private Function<String, MerchantDomainsService.MerchantDomain> resolver;

    @BeforeEach
    void setUp() throws Exception {
        Binder binder = new Binder(ConfigurationPropertySources.from(
                new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))));
        MerchantDomainsProperties properties = binder
                .bindOrCreate("front.merchant-domains", Bindable.of(MerchantDomainsProperties.class));
        AffiliationPartnerService partnerService = mock(AffiliationPartnerService.class);
        given(partnerService.getPartners()).willReturn(List.of());
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties(), Clock.systemUTC());
        resolver = new MerchantDomainsService(mock(RestClient.class), properties, partnerService, freshness,
                Clock.systemUTC()).domainResolver();
    }

    /**
     * Datasource names as the api reports them, trailing space included ("Sobrico ").
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Boulanger|boulanger.com",
            "'Sobrico '|sobrico.com",
            "Au Forum Du Bâtiment|afdb.fr",
            "Kodak|gtcie.com",
            "Planete Discount|planetediscount.fr",
            "Planete Discount 2|planetediscount.fr",
            "Pneus Online FR|pneus-online.fr"})
    void datasourceIsBoundToItsMerchantDomain(String datasource, String domain) {
        assertThat(resolver.apply(datasource)).isEqualTo(new MerchantDomainsService.MerchantDomain(domain, false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"myshopify.com", "Pneus-Online BEfr"})
    void platformAndBelgianStoreStayWithoutDomain(String datasource) {
        assertThat(resolver.apply(datasource).domain()).isNull();
    }
}
