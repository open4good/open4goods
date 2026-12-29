package org.open4goods.services.referencedatasets.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.services.referencedatasets.config.yml.EprelModelRule;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ReferenceDatasetsPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ReferenceDatasetsConfig.class);

    @Test
    void bindsEverySettingOfASourceUnderItsIdentifier() {
        runner.withPropertyValues(
                "reference-datasets.fr-indice-durabilite.enabled=true",
                "reference-datasets.fr-indice-durabilite.cron=0 30 4 * * *",
                "reference-datasets.fr-indice-durabilite.projection=enrich-existing",
                "reference-datasets.fr-indice-durabilite.min-rows-ratio=0.9",
                "reference-datasets.fr-indice-durabilite.match=gtin-then-brand-model",
                "reference-datasets.fr-indice-durabilite.project=attributes,labels",
                "reference-datasets.fr-indice-durabilite.max-created-per-run=100")
                .run(context -> {
                    ReferenceDatasetsProperties properties = context.getBean(ReferenceDatasetsProperties.class);
                    assertThat(properties.getSources()).containsOnlyKeys("fr-indice-durabilite");
                    ReferenceSourceProperties source = properties.source("fr-indice-durabilite");
                    assertThat(source.isEnabled()).isTrue();
                    assertThat(source.getCron()).isEqualTo("0 30 4 * * *");
                    assertThat(source.getProjection()).isEqualTo(ProjectionMode.ENRICH_EXISTING);
                    assertThat(source.getMinRowsRatio()).isEqualTo(0.9);
                    assertThat(source.getMatch()).isEqualTo(MatchMode.GTIN_THEN_BRAND_MODEL);
                    assertThat(source.getProject()).containsExactly(ProjectionPart.ATTRIBUTES, ProjectionPart.LABELS);
                    assertThat(source.allows(ProjectionPart.ATTRIBUTES)).isTrue();
                    assertThat(source.allows(ProjectionPart.NAMES)).isFalse();
                    assertThat(source.getMaxCreatedPerRun()).isEqualTo(100);
                    assertThat(properties.enabledSources()).containsExactly("fr-indice-durabilite");
                });
    }

    /** GOU-5621: the monitors of a FAMILY source are matched on their EPREL model. */
    @Test
    void bindsTheEprelModelRuleOfAVertical() {
        runner.withPropertyValues(
                "reference-datasets.tco-certified.projection=enrich-existing",
                "reference-datasets.tco-certified.match=family",
                "reference-datasets.tco-certified.eprel-model.monitor.absent-from-year=2022")
                .run(context -> {
                    ReferenceSourceProperties source = context.getBean(ReferenceDatasetsProperties.class)
                            .source("tco-certified");
                    assertThat(source.getEprelModel()).containsOnlyKeys("monitor");
                    assertThat(source.getEprelModel().get("monitor").getAbsentFromYear()).isEqualTo(2022);
                    assertThat(new EprelModelRule().getAbsentFromYear()).isNull();
                });
    }

    @Test
    void anEprelModelRuleNeedsAFamilySourceAndAYear() {
        runner.withPropertyValues(
                "reference-datasets.tco-certified.projection=enrich-existing",
                "reference-datasets.tco-certified.match=gtin-only",
                "reference-datasets.tco-certified.eprel-model.monitor.absent-from-year=22")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("reference-datasets.tco-certified.eprel-model: only a FAMILY source")
                        .hasMessageContaining("reference-datasets.tco-certified.eprel-model.monitor.absent-from-year:"
                                + " must be a year, got 22"));
    }

    @Test
    void aDeclaredSourceIsDisabledAndWritesNothingByDefault() {
        runner.withPropertyValues("reference-datasets.rappelconso.cron=0 0 5 * * *")
                .run(context -> {
                    ReferenceDatasetsProperties properties = context.getBean(ReferenceDatasetsProperties.class);
                    ReferenceSourceProperties source = properties.source("rappelconso");
                    assertThat(source.isEnabled()).isFalse();
                    assertThat(source.getProjection()).isEqualTo(ProjectionMode.CREATE);
                    assertThat(source.getMinRowsRatio()).isEqualTo(ReferenceSourceProperties.DEFAULT_MIN_ROWS_RATIO);
                    assertThat(source.getMatch()).isEqualTo(MatchMode.GTIN_ONLY);
                    assertThat(source.getProject()).isEmpty();
                    assertThat(source.getMaxCreatedPerRun()).isEqualTo(ReferenceSourceProperties.DEFAULT_MAX_CREATED_PER_RUN);
                    assertThat(properties.enabledSources()).isEmpty();
                });
    }

    @Test
    void noSourceGivesEmptySettingsAndDisabledDefaults() {
        runner.run(context -> {
            ReferenceDatasetsProperties properties = context.getBean(ReferenceDatasetsProperties.class);
            assertThat(properties.getSources()).isEmpty();
            assertThat(properties.source("energy-star").isEnabled()).isFalse();
        });
    }

    @Test
    void anEnabledSourceInCreateModeStopsTheStart() {
        runner.withPropertyValues("reference-datasets.fr-indice-reparabilite.enabled=true")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("reference-datasets.fr-indice-reparabilite.projection: CREATE is refused")
                        .hasMessageContaining("P0-11"));
    }

    @Test
    void invalidSettingsAreAllListed() {
        runner.withPropertyValues(
                "reference-datasets.open-products-facts.min-rows-ratio=1.5",
                "reference-datasets.open-products-facts.cron=every day",
                "reference-datasets.open-products-facts.project=none,attributes",
                "reference-datasets.open-products-facts.max-created-per-run=-1",
                "reference-datasets.my-openfoodfacts.enabled=false")
                .run(context -> assertThat(context).getFailure()
                        .rootCause()
                        .hasMessageContaining("min-rows-ratio: must be between 0 and 1")
                        .hasMessageContaining("cron: invalid cron expression 'every day'")
                        .hasMessageContaining("project: NONE cannot be combined")
                        .hasMessageContaining("max-created-per-run: must not be negative")
                        .hasMessageContaining("reference-datasets.my-openfoodfacts: the identifier must not contain 'openfoodfacts'"));
    }

    /** The part that holds the images is {@code resources} (ADR 0028, section 5): {@code images} is no part. */
    @Test
    void theImagesAreWhitelistedAsResources() {
        runner.withPropertyValues("reference-datasets.brand-smeg.project=attributes,resources")
                .run(context -> assertThat(context.getBean(ReferenceDatasetsProperties.class).source("brand-smeg").getProject())
                        .containsExactly(ProjectionPart.ATTRIBUTES, ProjectionPart.RESOURCES));
        runner.withPropertyValues("reference-datasets.brand-smeg.project=attributes,images")
                .run(context -> assertThat(context).getFailure().hasStackTraceContaining("images"));
    }

    @Test
    void priceAndCategoryCannotBeWhitelisted() {
        runner.withPropertyValues("reference-datasets.open-prices.project=attributes,price")
                .run(context -> assertThat(context).getFailure().hasStackTraceContaining("price"));
        runner.withPropertyValues("reference-datasets.open-prices.project=category")
                .run(context -> assertThat(context).getFailure().hasStackTraceContaining("category"));
    }
}
