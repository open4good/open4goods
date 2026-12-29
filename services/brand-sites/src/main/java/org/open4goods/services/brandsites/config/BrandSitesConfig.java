package org.open4goods.services.brandsites.config;

import org.open4goods.services.brandsites.config.yml.BrandSitesProperties;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Binds the brand reader settings and loads the brand files. An invalid setting or file stops the application
 * start. The reader itself is created by the application, which knows the root folder of the store.
 */
@Configuration(proxyBeanMethods = false)
public class BrandSitesConfig {

    @Bean
    BrandSitesProperties brandSitesProperties(Environment environment) {
        return BrandSitesProperties.bind(environment);
    }

    @Bean
    BrandSiteCatalog brandSiteCatalog(BrandSitesProperties properties) {
        BrandSiteCatalog catalog = BrandSiteCatalog.load();
        for (String brand : properties.enabledBrands()) {
            catalog.sites(brand);
        }
        return catalog;
    }
}
