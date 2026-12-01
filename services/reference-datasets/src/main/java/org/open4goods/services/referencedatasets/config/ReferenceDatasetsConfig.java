package org.open4goods.services.referencedatasets.config;

import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Binds the reference sources settings. An invalid source stops the application start.
 */
@Configuration(proxyBeanMethods = false)
public class ReferenceDatasetsConfig {

    @Bean
    ReferenceDatasetsProperties referenceDatasetsProperties(Environment environment) {
        return ReferenceDatasetsProperties.bind(environment);
    }
}
