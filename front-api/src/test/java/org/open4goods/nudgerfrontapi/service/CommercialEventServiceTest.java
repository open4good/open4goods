package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.config.properties.PriceRestitutionProperties;
import org.open4goods.nudgerfrontapi.dto.event.CommercialEventDto;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** Sales periods belong to a market, not to a language (ADR 0025, section 3). */
class CommercialEventServiceTest {

    @Test
    void anEditionNeverShowsTheEventsOfAnotherMarketOfItsLanguage() {
        assertThat(labels(Edition.FR_FR, Map.of("price-config.events.fr[0].label", "Soldes")))
                .containsExactly("Soldes");
        assertThat(labels(Edition.FR_BE, Map.of("price-config.events.fr[0].label", "Soldes"))).isEmpty();
        assertThat(labels(Edition.FR_BE, Map.of("price-config.events.fr[0].label", "Soldes",
                "price-config.events.fr-BE[0].label", "Soldes belges"))).containsExactly("Soldes belges");
    }

    private static List<String> labels(Edition edition, Map<String, String> configuration) {
        PriceRestitutionProperties properties = new Binder(new MapConfigurationPropertySource(configuration))
                .bind("price-config", PriceRestitutionProperties.class).get();
        return new CommercialEventService(properties).commercialEvents(edition).stream()
                .map(CommercialEventDto::label).toList();
    }
}
