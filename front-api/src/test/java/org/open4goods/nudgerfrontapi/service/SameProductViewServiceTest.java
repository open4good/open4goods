package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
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
        assertThat(service.hasLines("smartphones")).isFalse();
        assertThat(service.appliesToCards(true, "smartphones")).as("variants off: the lists of today").isFalse();

        // GOU-5763: the lines only change the cards and the counts of the vertical, when the caller asks for them
        VariantsProperties variants = new VariantsProperties();
        variants.setEnabledVerticals(Set.of("smartphones", "tv"));
        SameProductViewService lines = new SameProductViewService(verticals, properties, variants);
        assertThat(lines.appliesToCards(true, "smartphones")).isTrue();
        assertThat(lines.appliesToCards(false, "smartphones")).isFalse();
        assertThat(lines.applies(true, "smartphones")).as("the full search keeps one product per page").isFalse();
        assertThat(lines.hasLines("tv")).as("no variant axis").isFalse();
        assertThat(lines.hasLines(null)).isFalse();

        // Their exact duplicates join on the page and in the searches with a text, not in the Google CSS feed,
        // which reads the variants turned on by the YAML, never by the environment as here
        assertThat(lines.isEnabled("smartphones")).isFalse();
        assertThat(lines.joinsDuplicates("smartphones")).isTrue();
        assertThat(lines.joinsDuplicates("tv")).isFalse();
        assertThat(lines.joinedVerticals()).containsExactlyInAnyOrder("smartphones", "dishwasher");
        assertThat(lines.lineVerticals()).containsExactly("smartphones");
        assertThat(service.joinsDuplicates("smartphones")).isFalse();
        assertThat(service.joinedVerticals()).containsExactly("dishwasher");

        SameProductViewService onlyLines = new SameProductViewService(verticals, new SameProductProperties(), variants);
        assertThat(onlyLines.applies(true, null)).as("global search").isTrue();
        assertThat(new SameProductViewService(verticals, new SameProductProperties()).applies(true, null)).isFalse();
    }
}
