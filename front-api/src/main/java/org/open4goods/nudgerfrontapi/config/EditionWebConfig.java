package org.open4goods.nudgerfrontapi.config;

import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.interceptor.LegacyDomainLanguageInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Reads the {@code edition} request parameter from its tag ({@code fr-FR}). An unknown tag is a 400.
 */
@Configuration
public class EditionWebConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(String.class, Edition.class, tag -> Edition.fromTag(tag.trim())
                .orElseThrow(() -> new IllegalArgumentException("Unknown edition")));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new LegacyDomainLanguageInterceptor());
    }
}
