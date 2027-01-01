package org.open4goods.services.opendata.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class OpenDataConfigBindingTest {

    @Test
    void acceptedRowsShouldKeepTheDatasetIdsAsKeys() {
        // GOU-3770: dataset ids hold a dash, as written in application-prod.yml.
        MapConfigurationPropertySource source = new MapConfigurationPropertySource(Map.of(
                "open-data-config.accepted-rows.impact-oven", "8112",
                "open-data-config.accepted-rows.impact-air-conditioner", "1254"));

        OpenDataConfig config = new Binder(source)
                .bind("open-data-config", Bindable.ofInstance(new OpenDataConfig())).get();

        assertThat(config.getAcceptedRows())
                .containsOnly(Map.entry("impact-oven", 8112L), Map.entry("impact-air-conditioner", 1254L));
    }

    @Test
    void acceptedRowsShouldBeEmptyByDefault() {
        assertThat(new OpenDataConfig().getAcceptedRows()).isEmpty();
    }

    /** GOU-5928: laptop is unpublished without any configuration; a configured list replaces it, an empty one included. */
    @Test
    void unpublishedVerticalsShouldHoldLaptopUnlessConfigured() {
        assertThat(new OpenDataConfig().getUnpublishedVerticals()).containsExactly("laptop");
        assertThat(bindUnpublishedVerticals("tv,oven")).containsExactly("tv", "oven");
        assertThat(bindUnpublishedVerticals("")).isEmpty();
    }

    private static List<String> bindUnpublishedVerticals(String value) {
        MapConfigurationPropertySource source = new MapConfigurationPropertySource(
                Map.of("open-data-config.unpublished-verticals", value));
        return new Binder(source).bind("open-data-config", Bindable.ofInstance(new OpenDataConfig())).get()
                .getUnpublishedVerticals();
    }
}
