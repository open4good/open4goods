package org.open4goods.nudgerfrontapi.service;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;

import org.open4goods.model.affiliation.AffiliationPartner;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationTargetProperties;
import org.open4goods.nudgerfrontapi.config.properties.AmazonSearchLinkProperties;
import org.open4goods.nudgerfrontapi.config.properties.MerchantDomainsProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Builds the real {@link AffiliationTargetService} on the shipped {@code application.yml}, with the partners given.
 */
public final class AffiliationTargetTestSupport {

    private AffiliationTargetTestSupport() {
    }

    /** Control as shipped, with partners known by their name only (a domain, as "darty.com"). */
    public static AffiliationTargetService shipped(String... partnerNames) {
        return service(shippedProperties(), Arrays.stream(partnerNames).map(name -> {
            AffiliationPartner partner = new AffiliationPartner();
            partner.setName(name);
            return partner;
        }).toList());
    }

    static AffiliationTargetProperties shippedProperties() {
        return binder().bindOrCreate("front.affiliation-target", AffiliationTargetProperties.class);
    }

    @SuppressWarnings("unchecked")
    static AffiliationTargetService service(AffiliationTargetProperties properties, List<AffiliationPartner> partners) {
        AffiliationPartnerService partnerService = mock(AffiliationPartnerService.class);
        lenient().when(partnerService.getPartners()).thenReturn(partners);
        ObjectProvider<AffiliationPartnerService> provider = mock(ObjectProvider.class);
        lenient().when(provider.getObject()).thenReturn(partnerService);
        Binder binder = binder();
        return new AffiliationTargetService(properties,
                binder.bindOrCreate("front.merchant-domains", MerchantDomainsProperties.class),
                shippedAmazonSearchLink(), provider);
    }

    static AmazonSearchLinkProperties shippedAmazonSearchLink() {
        return binder().bindOrCreate("front.amazon-search-link", AmazonSearchLinkProperties.class);
    }

    private static Binder binder() {
        try {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("application",
                    new ClassPathResource("application.yml"));
            return new Binder(ConfigurationPropertySources.from(sources),
                    new PropertySourcesPlaceholdersResolver(sources));
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
