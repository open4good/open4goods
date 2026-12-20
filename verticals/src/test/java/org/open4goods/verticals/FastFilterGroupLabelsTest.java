package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The category page titles each group of quick filters with {@code category.fastFilters.groups.<group>}; without
 * that key it shows the code name, in English (GOU-4604). Every {@code group} of the vertical {@code subsets} must
 * have its label in the frontend locales.
 */
class FastFilterGroupLabelsTest {

    private static final Path LOCALES_DIR = Path.of("..", "frontend", "i18n", "locales");

    private static final List<String> LOCALES = List.of("fr-FR", "en-US");

    private static VerticalsConfigService service;

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    @Test
    void everySubsetGroupHasItsLabelInEachLocale() {
        Set<String> groups = new TreeSet<>();
        for (VerticalConfig config : service.getConfigs().values()) {
            if (config.getSubsets() != null) {
                config.getSubsets().stream().map(VerticalSubset::getGroup)
                        .filter(group -> group != null && !group.isBlank()).forEach(groups::add);
            }
        }
        assertThat(groups).contains("storage", "capacity");

        ObjectMapper mapper = new ObjectMapper();
        for (String locale : LOCALES) {
            JsonNode labels = mapper.readTree(LOCALES_DIR.resolve(locale + ".json").toFile())
                    .path("category").path("fastFilters").path("groups");
            List<String> missing = groups.stream()
                    .filter(group -> labels.path(group).asString("").isBlank()).toList();
            assertThat(missing).as("category.fastFilters.groups.* missing in %s.json", locale).isEmpty();
        }
    }
}
