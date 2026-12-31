package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * ADR 0031 (GOU-5759): every list, count and page asks this service whether to read {@code modelGroup}. With the real
 * vertical files, the smartphones, whose batch now stores names and lines there, stay out of the joined view and of the
 * near models, even when an environment list names them: their lists and pages are those of today.
 */
class SameProductViewServiceTest {

    @Test
    void theSmartphonesStayOutOfTheJoinedViewWhateverTheEnvironmentLists() {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        SameProductProperties properties = new SameProductProperties();
        properties.setEnabledVerticals(Set.of("smartphones", "dishwasher"));
        properties.setNearModelVerticals(Set.of("smartphones"));
        SameProductViewService service = new SameProductViewService(verticals, properties);

        assertThat(service.isEnabled("smartphones")).isFalse();
        assertThat(service.applies(true, "smartphones")).isFalse();
        assertThat(service.isNearModelEnabled("smartphones")).isFalse();
        assertThat(service.enabledVerticals()).doesNotContain("smartphones").contains("dishwasher");
    }
}
