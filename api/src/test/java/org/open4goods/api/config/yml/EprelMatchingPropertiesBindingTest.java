package org.open4goods.api.config.yml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Shows that each EPREL matching rule of GOU-3278, GOU-3279, GOU-3281 and GOU-3282 is on by default and is turned off by its switch under
 * {@code eprel-matching} in {@code application.yml}, without a revert. Same proof for the switch of the Wikidata brand
 * and model fallback (GOU-4862).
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
            assertThat(matching.isBrandEquivalenceOnEqualModel()).isTrue();
            assertThat(matching.getBrandGroups()).contains(List.of("AEG", "Electrolux"));
            assertThat(matching.getPlaceholderBrands()).contains("SUPERMERCHANT*", "OEM");
            assertThat(matching.isSplitSystemReferences()).isTrue();
            assertThat(matching.getSplitSystemGroups()).containsExactly("airconditioners");
            assertThat(matching.isSameBrandNumericModel()).isTrue();
            assertThat(matching.isEmbeddedReferenceModel()).isTrue();
            assertThat(matching.isReferenceSuffixes()).isTrue();
            assertThat(matching.isMarketSuffixPreference()).isTrue();
            assertThat(matching.isTitleReferences()).isTrue();
            assertThat(matching.isPlusSignGuard()).isTrue();
            assertThat(matching.getTitleReferenceShortModelLength()).isEqualTo(4);
            assertThat(matching.getTitleReferenceBrandModelLimit()).isEqualTo(9_999);
            assertThat(matching.getTitleReferenceCacheHours()).isEqualTo(12);
            assertThat(matching.isCuratedMatches()).as("off until its prod PR (GOU-4063)").isFalse();
            assertThat(matching.isGtinReferences()).as("off by default, on in application.yml (GOU-5134)").isFalse();
            assertThat(matching.getGtinReferencePrefixes()).containsExactly(entry("Cecotec", List.of("8435484")));
            assertThat(matching.getBrandReferenceSuffixes())
                    .anySatisfy(entry -> {
                        assertThat(entry.getBrands()).containsExactly("Sharp");
                        assertThat(entry.getEprel()).startsWith("-FR");
                    });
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
                  brand-equivalence-on-equal-model: false
                  brand-groups:
                    - [Miele, Imperial]
                  placeholder-brands: []
                  split-system-references: false
                  same-brand-numeric-model: false
                  embedded-reference-model: false
                  reference-suffixes: false
                  market-suffix-preference: false
                  product-code-suffixes: false
                  dot-and-parenthesis-separators: false
                  suffixed-record-search: false
                  title-references: false
                  plus-sign-guard: false
                  title-reference-short-model-length: 3
                  title-reference-brand-model-limit: 500
                  title-reference-cache-hours: 1
                  brand-reference-suffixes:
                    - brands: [De Dietrich]
                      catalogue: ["[- ]?BLANC"]
                      eprel: ["-FR", "-IT"]
                      product-codes: ['\\s9\\d{8}']
                """)) {
            EprelMatchingProperties matching = context.getBean(ApiProperties.class).getEprelMatching();
            assertThat(matching.isShortWordEvidenceGuard()).isFalse();
            assertThat(matching.isPromoteModelOnStrongEvidenceOnly()).isFalse();
            assertThat(matching.isPreferTitledSibling()).isFalse();
            assertThat(matching.isBrandEquivalenceOnEqualModel()).isFalse();
            assertThat(matching.getBrandGroups()).containsExactly(List.of("Miele", "Imperial"));
            assertThat(matching.getPlaceholderBrands()).isEmpty();
            assertThat(matching.isSplitSystemReferences()).isFalse();
            assertThat(matching.isSameBrandNumericModel()).isFalse();
            assertThat(matching.isEmbeddedReferenceModel()).isFalse();
            assertThat(matching.isReferenceSuffixes()).isFalse();
            assertThat(matching.isMarketSuffixPreference()).isFalse();
            assertThat(matching.isProductCodeSuffixes()).isFalse();
            assertThat(matching.isDotAndParenthesisSeparators()).isFalse();
            assertThat(matching.isSuffixedRecordSearch()).isFalse();
            assertThat(matching.isTitleReferences()).isFalse();
            assertThat(matching.isPlusSignGuard()).isFalse();
            assertThat(matching.getTitleReferenceShortModelLength()).isEqualTo(3);
            assertThat(matching.getTitleReferenceBrandModelLimit()).isEqualTo(500);
            assertThat(matching.getTitleReferenceCacheHours()).isEqualTo(1);
            assertThat(matching.getBrandReferenceSuffixes()).singleElement().satisfies(entry -> {
                assertThat(entry.getBrands()).containsExactly("De Dietrich");
                assertThat(entry.getCatalogue()).containsExactly("[- ]?BLANC");
                assertThat(entry.getEprel()).containsExactly("-FR", "-IT");
                assertThat(entry.getProductCodes()).containsExactly("\\s9\\d{8}");
            });
        }
    }

    @Test
    void gtinReferencePrefixesAreShippedAndReplacedPerBrand() throws IOException {
        List<PropertySource<?>> shipped = new YamlPropertySourceLoader().load("app",
                new ClassPathResource("application.yml"));
        assertThat(shipped.getFirst().getProperty("eprel-matching.gtin-reference-prefixes.Cecotec[0]"))
                .isEqualTo("8435484");
        try (ConfigurableApplicationContext context = start("""
                admin-key: test-admin-key
                eprel-matching:
                  gtin-references: true
                  gtin-reference-prefixes:
                    Cecotec: ["8435484", "8435743"]
                """)) {
            EprelMatchingProperties matching = context.getBean(ApiProperties.class).getEprelMatching();
            assertThat(matching.isGtinReferences()).isTrue();
            assertThat(matching.getGtinReferencePrefixes())
                    .containsExactly(entry("Cecotec", List.of("8435484", "8435743")));
        }
    }

    @Test
    void gtinReferencesAreOnInTheShippedConfigurationWithoutProfileOverride() throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        assertThat(loader.load("app", new ClassPathResource("application.yml")).getFirst()
                .getProperty("eprel-matching.gtin-references")).as("on after the beta proof, GOU-5134").isEqualTo(true);
        assertThat(loader.load("beta", new ClassPathResource("application-beta.yml")).getFirst()
                .getProperty("eprel-matching.gtin-references")).as("beta keeps the application.yml value").isNull();
        assertThat(loader.load("prod", new ClassPathResource("application-prod.yml")).getFirst()
                .getProperty("eprel-matching.gtin-references")).as("prod keeps the application.yml value").isNull();
    }

    @Test
    void plusSignGuardIsOnInBetaAndOffInProd() throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        assertThat(loader.load("app", new ClassPathResource("application.yml")).getFirst()
                .getProperty("eprel-matching.plus-sign-guard")).isEqualTo(true);
        assertThat(loader.load("beta", new ClassPathResource("application-beta.yml")).getFirst()
                .getProperty("eprel-matching.plus-sign-guard")).as("beta keeps the application.yml value").isNull();
        assertThat(loader.load("prod", new ClassPathResource("application-prod.yml")).getFirst()
                .getProperty("eprel-matching.plus-sign-guard")).as("off until the beta proof, GOU-5914")
                .isEqualTo(false);
    }

    @Test
    void erasingABrandFromThePrefixesDoesNotRemoveIt() throws IOException {
        try (ConfigurableApplicationContext context = start("""
                admin-key: test-admin-key
                eprel-matching:
                  gtin-reference-prefixes:
                    Other: ["1234567"]
                """)) {
            assertThat(context.getBean(ApiProperties.class).getEprelMatching().getGtinReferencePrefixes())
                    .as("the Java default holds Cecotec too: turn the switch off, or remove it there")
                    .containsOnlyKeys("Cecotec", "Other");
        }
    }

    @Test
    void curatedTableIsOnInTheShippedConfigurationAndInBeta() throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        Object prod = loader.load("app", new ClassPathResource("application.yml")).getFirst()
                .getProperty("eprel-matching.curated-matches");
        Object beta = loader.load("beta", new ClassPathResource("application-beta.yml")).getFirst()
                .getProperty("eprel-matching.curated-matches");
        assertThat(prod).as("on in prod after the beta proof, GOU-4439").isEqualTo(true);
        assertThat(beta).as("beta proof first, GOU-4063").isEqualTo(true);
    }

    @Test
    void wikidataFallbackIsOffAndTurnedOnByItsSwitch() throws IOException {
        try (ConfigurableApplicationContext context = start("admin-key: test-admin-key\n")) {
            assertThat(context.getBean(ApiProperties.class).getWikidata().isBrandModelFallbackEnabled()).isFalse();
        }
        try (ConfigurableApplicationContext context = start("""
                admin-key: test-admin-key
                wikidata:
                  brand-model-fallback-enabled: true
                """)) {
            assertThat(context.getBean(ApiProperties.class).getWikidata().isBrandModelFallbackEnabled()).isTrue();
        }
    }

    @Test
    void invalidSuffixStopsTheStartup() {
        assertThatThrownBy(() -> start("""
                admin-key: test-admin-key
                eprel-matching:
                  brand-reference-suffixes:
                    - brands: [Sharp]
                      eprel: ["-FR", "a)|(b"]
                """)).hasStackTraceContaining("Invalid EPREL reference suffix");
    }

    @Test
    void brandModelLimitBeyondTheResultWindowStopsTheStartup() {
        assertThatThrownBy(() -> start("""
                admin-key: test-admin-key
                eprel-matching:
                  title-reference-brand-model-limit: 10000
                """)).hasStackTraceContaining("title-reference-brand-model-limit must be between 1 and 9999");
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
