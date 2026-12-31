package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-5829: the tables of {@code docs/impactscore/} are those {@link ImpactScoreTables} writes from the configuration.
 * Only the generated blocks are compared, never the text around them. {@link #REGENERATE} rewrites them.
 */
class ImpactScoreTablesTest {

    private static final String WRITE_PROPERTY = "impactscore.tables.write";

    /** Printed by the failure, run from the root of the repository. */
    private static final String REGENERATE = "mvn --offline -pl verticals -am test -Dtest=ImpactScoreTablesTest"
            + " -Dsurefire.failIfNoSpecifiedTests=false -D" + WRITE_PROPERTY + "=true";

    // Maven runs the tests in the module directory
    private static final Path DOCS = Path.of("..", "docs", "impactscore");
    private static final Path API_RESOURCES = Path.of("..", "api", "src", "main", "resources");

    private static VerticalsConfigService service;
    private static ImpactScoreTables tables;

    @BeforeAll
    static void load() {
        service = loadProductionConfiguration();
        tables = new ImpactScoreTables(service.getConfigsWithoutDefault());
    }

    /**
     * The configuration of production, from the repository alone: the brand criteria enter the matrix of the verticals
     * listed by the api for the prod profile. The version override is a rollback of the environment, unknown here.
     */
    private static VerticalsConfigService loadProductionConfiguration() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource(API_RESOURCES.resolve("application.yml")),
                new FileSystemResource(API_RESOURCES.resolve("application-prod.yml")));
        Properties api = yaml.getObject();
        assertThat(api).containsKey(VerticalsConfigService.BRAND_CRITERIA_VERTICALS_PROPERTY);
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(), null, ImpactScoreMethodology.parseBrandCriteriaVerticals(
                        api.getProperty(VerticalsConfigService.BRAND_CRITERIA_VERTICALS_PROPERTY)));
    }

    @Test
    void theDocumentsHoldTheTablesOfTheConfiguration() throws IOException {
        for (Path document : documentsWithTables()) {
            String current = Files.readString(document);
            String generated = tables.fill(current);
            if (Boolean.getBoolean(WRITE_PROPERTY)) {
                Files.writeString(document, generated);
            } else if (!generated.equals(current)) {
                fail("docs/impactscore/%s does not hold the tables of the configuration.%n%s%nRegenerate it: %s",
                        DOCS.relativize(document), firstDifference(current, generated), REGENERATE);
            }
        }
    }

    @Test
    void theReferenceDocumentHoldsEveryTableOfEveryOpenVertical() throws IOException {
        assertThat(tables.openVerticals()).isNotEmpty();
        List<String> markers = tables.openVerticals().stream().flatMap(vertical -> ImpactScoreTables.TABLES.keySet()
                .stream().map(table -> ImpactScoreTables.openingMarker(table, vertical))).toList();
        assertThat(Files.readString(DOCS.resolve("tableaux.md")).lines())
                .as("A vertical was opened? Add its section to docs/impactscore/tableaux.md by hand, with the empty "
                        + "blocks of another one, then regenerate: " + REGENERATE)
                .containsAll(markers);
    }

    @Test
    void onlyTheBlocksAreRewrittenTheSameWayEachTime() {
        String document = "# Titre\n\nAvant.\n\n" + block("poids", "tv", "| à la main |\n") + "\nAprès.\n"
                + block("echelles", "oven", "");
        String generated = tables.fill(document);

        assertThat(generated).startsWith("# Titre\n\nAvant.\n\n<!-- impactscore:poids tv -->\n\n| Critère |")
                .contains("|\n\n<!-- /impactscore -->\n\nAprès.\n").doesNotContain("à la main");
        Locale locale = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"));
            assertThat(new ImpactScoreTables(loadProductionConfiguration().getConfigsWithoutDefault()).fill(generated))
                    .isEqualTo(generated);
        } finally {
            Locale.setDefault(locale);
        }
    }

    @Test
    void aChangedWeightChangesItsTable() {
        String document = block("poids", "oven", "");
        String before = tables.fill(document);
        VerticalConfig oven = loadProductionConfiguration().getConfigById("oven");
        Map<String, Double> weights = oven.getImpactScoreConfig().getV2().getCriteriasPonderation();
        weights.put("WEIGHT", weights.get("WEIGHT") + 0.0000001);

        assertThat(new ImpactScoreTables(List.of(oven)).fill(document)).isNotEqualTo(before);
    }

    /** GOU-5820: version 3 reads the scale file, never the normalization of the attribute. */
    @Test
    void theScalesOfVersion3AreTheFrozenOnes() {
        VerticalConfig dishwasher = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(), "dishwasher:3",
                Set.of(), Set.of(), Set.of(), true).getConfigById("dishwasher");
        ImpactScoreScale scale = dishwasher.getImpactScoreConfig().getScale();
        scale.getCriteria().get("WEIGHT").setMin(12.5);
        scale.getCriteria().get("WEIGHT").setMax(98.0);
        scale.getCriteria().get("WEIGHT").setLowValue(1.25);

        assertThat(new ImpactScoreTables(List.of(dishwasher)).fill(block("echelles", "dishwasher", "")).lines())
                .contains("| Critère | Méthode | Bornes | Unité | Sens | Note | Note si la valeur est inconnue |")
                .anyMatch(row -> row.contains("| bornes fixes | 12,5 à 98 | kg |") && row.endsWith("| 0 à 5 | 1,25 |"))
                .noneMatch(row -> row.contains("de la catégorie"));
        assertThat(tables.fill(block("echelles", "dishwasher", ""))).doesNotContain("inconnue");
    }

    @Test
    void aMarkerThatAsksForNothingKnownIsRefused() {
        assertThatThrownBy(() -> tables.fill(block("poidss", "tv", ""))).hasMessageContaining("poidss");
        assertThatThrownBy(() -> tables.fill(block("poids", "not-a-vertical", ""))).hasMessageContaining("not-a-vertical");
        VerticalConfig closed = loadProductionConfiguration().getConfigById("oven");
        closed.setEnabled(false);
        assertThatThrownBy(() -> new ImpactScoreTables(List.of(closed)).fill(block("poids", "oven", "")))
                .hasMessageContaining("Remove its section by hand, then regenerate");
        assertThatThrownBy(() -> tables.fill("<!-- impactscore:poids tv -->\n" + block("poids", "oven", "")))
                .hasMessageContaining("2 impactscore markers but 1");
    }

    private static String block(String table, String vertical, String content) {
        return ImpactScoreTables.openingMarker(table, vertical) + "\n" + content + "<!-- /impactscore -->\n";
    }

    private static List<Path> documentsWithTables() throws IOException {
        try (Stream<Path> files = Files.walk(DOCS)) {
            List<Path> documents = files.filter(file -> file.toString().endsWith(".md")).sorted().toList();
            List<Path> withTables = new ArrayList<>();
            for (Path document : documents) {
                if (ImpactScoreTables.hasBlock(Files.readString(document))) {
                    withTables.add(document);
                }
            }
            return withTables;
        }
    }

    private static String firstDifference(String current, String generated) {
        List<String> written = current.lines().toList();
        List<String> expected = generated.lines().toList();
        int line = 0;
        while (line < Math.min(written.size(), expected.size()) && written.get(line).equals(expected.get(line))) {
            line++;
        }
        return "Line %d%n  document:      %s%n  configuration: %s".formatted(line + 1,
                line < written.size() ? written.get(line) : "", line < expected.size() ? expected.get(line) : "");
    }
}
