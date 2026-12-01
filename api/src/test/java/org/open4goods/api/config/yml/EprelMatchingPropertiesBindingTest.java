package org.open4goods.api.config.yml;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Shows that each EPREL matching rule of GOU-3278 and GOU-3281 is on by default and is turned off by its switch under
 * {@code eprel-matching} in {@code application.yml}, without a revert.
 */
class EprelMatchingPropertiesBindingTest {

    @TempDir
    Path tempDir;

    @Test
    void everyRuleIsOnWithoutConfiguration() throws IOException {
        try (ConfigurableApplicationContext context = start("admin-key: test-admin-key\n")) {
            EprelMatchingProperties matching = context.getBean(ApiProperties.class).getEprelMatching();
            assertThat(matching.isShortWordEvidenceGuard()).isTrue();
            assertThat(matching.isPromoteModelOnStrongEvidenceOnly()).isTrue();
            assertThat(matching.isPreferTitledSibling()).isTrue();
            assertThat(matching.isSameBrandNumericModel()).isTrue();
            assertThat(matching.isEmbeddedReferenceModel()).isTrue();
        }
    }

    @Test
    void eachSwitchTurnsItsRuleOff() throws IOException {
        try (ConfigurableApplicationContext context = start("""
                admin-key: test-admin-key
                eprel-matching:
                  short-word-evidence-guard: false
                  promote-model-on-strong-evidence-only: false
                  prefer-titled-sibling: false
                  same-brand-numeric-model: false
                  embedded-reference-model: false
                """)) {
            EprelMatchingProperties matching = context.getBean(ApiProperties.class).getEprelMatching();
            assertThat(matching.isShortWordEvidenceGuard()).isFalse();
            assertThat(matching.isPromoteModelOnStrongEvidenceOnly()).isFalse();
            assertThat(matching.isPreferTitledSibling()).isFalse();
            assertThat(matching.isSameBrandNumericModel()).isFalse();
            assertThat(matching.isEmbeddedReferenceModel()).isFalse();
        }
    }

    /**
     * Starts a non-web Spring Boot application holding only {@link ApiProperties}, with the given YAML as
     * configuration file.
     */
    private ConfigurableApplicationContext start(String yaml) throws IOException {
        Path config = Files.writeString(tempDir.resolve("application.yml"), yaml);
        SpringApplication application = new SpringApplication(BindingConfig.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        return application.run("--spring.config.location=file:" + config);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties
    @Import(ApiProperties.class)
    static class BindingConfig {
    }
}
