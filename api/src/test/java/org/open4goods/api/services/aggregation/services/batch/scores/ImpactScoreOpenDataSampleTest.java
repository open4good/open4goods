package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.opendata.config.OpenDataConfig;
import org.open4goods.services.opendata.service.OpenDataPublisher;
import org.open4goods.services.opendata.service.OpenDataService;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * GOU-5828: the sample the public script {@code scripts/opendata/impactscore_recompute.py} is tested on is what the
 * real batch scores and the real open data pass publishes, for two real verticals started in version 3. The script
 * test ({@code scripts/tests/impactscore_recompute_test.py}) computes every score of these files again: a change of
 * the engine or of the export that the script does not follow fails one of the two.
 *
 * <p>The sample is recorded again with {@code -Dimpactscore.opendata.sample.record=true}, for an intended change of
 * the engine, of the shipped scales or of the published columns only.
 */
class ImpactScoreOpenDataSampleTest {

    /** The air conditioners have a criterion that does not apply to every product, the televisions a brand criterion. */
    private static final List<String> VERTICALS = List.of("air-conditioner", "tv");

    private static final String BRAND_VERTICAL = "tv";

    private static final String RECORD = "impactscore.opendata.sample.record";

    private static final long STORED_AT = Instant.parse("2027-01-15T10:00:00Z").toEpochMilli();

    @Test
    void sampleOfTheRecomputeScriptIsWhatTheBatchScoresAndTheExportPublishes(@TempDir Path folder) throws Exception {
        VerticalsConfigService configs = version3(Set.of(BRAND_VERTICAL));
        // The products are those of the engine tests, which give a value per criterion read in an attribute: the brand
        // criterion has none, so they are built from the same verticals without it
        VerticalsConfigService withoutBrand = version3(Set.of());
        AggregationFacadeService scoring = ImpactScoreRealVerticalsTest.aggregationFacadeService(folder.resolve("logs"),
                ImpactScoreRealVerticalsTest.barometerBrandService(BRAND_VERTICAL),
                mock(ProductRepository.class), configs,
                BrandReliabilityFlag.parse(BRAND_VERTICAL, "PROLINE", id -> true));
        List<VerticalConfig> verticals = new ArrayList<>();
        List<Product> stored = new ArrayList<>();
        ProductRepository index = mock(ProductRepository.class);
        for (String id : VERTICALS) {
            VerticalConfig vertical = configs.getConfigById(id);
            assertThat(vertical.getImpactScoreConfig().isV3Active()).as("%s in version 3", id).isTrue();
            List<Product> products = ImpactScoreRealVerticalsTest.v3Products(withoutBrand.getConfigById(id));
            for (int i = 0; i < products.size(); i++) {
                // One product out of three is of a brand the barometer does not rate
                products.get(i).getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND,
                        i % 3 == 2 ? "OTHER" : "ACME");
                products.get(i).setLastChange(STORED_AT);
            }
            ProductRepository repository = mock(ProductRepository.class);
            when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(call -> products.stream());

            ImpactScoreRealVerticalsTest.batchService(vertical, scoring, repository).batch(vertical);

            // The date of the batch is the only thing it stores that changes from one run to the next
            products.stream().filter(product -> product.getImpactScoreMeta() != null)
                    .forEach(product -> product.getImpactScoreMeta().setScoredAt(STORED_AT));
            verticals.add(vertical);
            stored.addAll(products);
            when(index.countItemsByVertical(id)).thenReturn((long) products.size());
        }

        OpenDataConfig openData = new OpenDataConfig();
        openData.setRootFolder(folder.resolve("published").toString());
        openData.setGenerationEnabled(Boolean.TRUE);
        openData.setPagePause(Duration.ZERO);
        openData.setPublicBaseUrl("https://data.nudger.fr/");
        VerticalsConfigService listed = mock(VerticalsConfigService.class);
        when(listed.getConfigsWithoutDefault(true)).thenReturn(verticals);
        when(index.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenReturn(Stream.empty());
        when(index.exportAllInVerticalsAdaptive(anyCollection(), any(String[].class), anyInt(), any(ExportReadReport.class)))
                .thenAnswer(call -> {
                    Collection<String> asked = call.getArgument(0);
                    return stored.stream().filter(product -> asked.contains(product.getVertical()));
                });

        // Built as Spring builds it; the publication to the bucket is off, as in any configuration without its keys
        ObjectProvider<MeterRegistry> meters = provider(new SimpleMeterRegistry());
        OpenDataService service = new OpenDataService(index, openData, meters, new OpenDataPublisher(openData, meters),
                provider(listed));

        assertThat(service.generateOpendata()).isTrue();

        for (String id : VERTICALS) {
            String csv;
            try (ZipFile zip = new ZipFile(openData.impactZipFile(id))) {
                csv = new String(zip.getInputStream(zip.getEntry("impact-" + id + ".csv")).readAllBytes(),
                        StandardCharsets.UTF_8);
            }
            String scale = Files.readString(openData.impactManifestFile(id).toPath().resolveSibling("impact-" + id + "-scale.json"));
            assertHoldsEveryCase(id, csv);
            assertSample("impact-" + id + ".csv", csv);
            assertSample("impact-" + id + "-scale.json", scale);
        }
    }

    /** The two verticals started in version 3, as a deployment starts them. */
    private static VerticalsConfigService version3(Set<String> brandVerticals) throws Exception {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(),
                String.join(",", VERTICALS.stream().map(id -> id + ":3").toList()), brandVerticals, Set.of(), true);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(bean);
        when(provider.getIfAvailable(any())).thenReturn(bean);
        return provider;
    }

    /** The sample is worth its test only with every case the script handles. */
    private static void assertHoldsEveryCase(String id, String csv) {
        List<String> lines = csv.lines().toList();
        List<String> header = Arrays.asList(lines.get(0).split(",", -1));
        List<List<String>> rows = lines.stream().skip(1).map(line -> Arrays.asList(line.split(",", -1))).toList();
        assertThat(rows).as("no quoted cell in the sample of %s", id).allSatisfy(row -> assertThat(row).hasSameSizeAs(header));
        int score = header.indexOf("impact_score");
        int status = header.indexOf("impact_score_status");
        List<Integer> notes = header.stream().filter(column -> column.endsWith("_score") && header.indexOf(column) > status)
                .map(header::indexOf).toList();
        List<List<String>> rated = rows.stream().filter(row -> !row.get(score).isEmpty()).toList();
        assertThat(rated).as("rated products of %s", id).hasSizeGreaterThan(3);
        assertThat(rated).as("a rated product of %s with every note", id)
                .anyMatch(row -> notes.stream().filter(note -> row.get(note).isEmpty()).count() <= 1);
        assertThat(rated).as("a rated product of %s with an unknown criterion", id)
                .anyMatch(row -> notes.stream().anyMatch(note -> row.get(note).isEmpty()));
        assertThat(rows).as("a product of %s that is not rated", id).anyMatch(row -> "NOT_RATED".equals(row.get(status)));
        assertThat(rows).as("an excluded product of %s", id).anyMatch(row -> row.get(status).isEmpty());
        if (BRAND_VERTICAL.equals(id)) {
            int brand = header.indexOf("brand_reliability_score");
            assertThat(rated).as("a rated product whose brand has a note").anyMatch(row -> !row.get(brand).isEmpty());
            assertThat(rated).as("a rated product whose brand has none").anyMatch(row -> row.get(brand).isEmpty());
        } else {
            int notApplicable = header.indexOf("impact_score_not_applicable");
            assertThat(rated).as("a rated product with a criterion that does not apply")
                    .anyMatch(row -> !row.get(notApplicable).isEmpty());
        }
    }

    private static void assertSample(String name, String produced) throws IOException {
        Path file = sampleFolder().resolve(name);
        if (Boolean.getBoolean(RECORD)) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, produced);
            return;
        }
        assertThat(file).as("sample of the recompute script, recorded with -D%s=true", RECORD).exists();
        assertThat(produced).as("%s: the engine or the export changed. If the change is intended, record the sample again"
                + " with -D%s=true and run scripts/tests/impactscore_recompute_test.py", name, RECORD)
                .isEqualTo(Files.readString(file));
    }

    /** {@code scripts/tests/fixtures/impactscore-recompute} of the repository, from the folder of the module. */
    private static Path sampleFolder() {
        Path folder = Path.of("").toAbsolutePath();
        while (folder != null && !Files.isDirectory(folder.resolve("scripts/tests/fixtures"))) {
            folder = folder.getParent();
        }
        assertThat(folder).as("root of the repository").isNotNull();
        return folder.resolve("scripts/tests/fixtures/impactscore-recompute");
    }
}
