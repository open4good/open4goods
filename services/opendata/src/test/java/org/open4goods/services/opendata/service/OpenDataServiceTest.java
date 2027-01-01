package org.open4goods.services.opendata.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ProductAttributes;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.BarcodeType;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.GtinInfo;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.TwinPrices;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.services.opendata.config.OpenDataConfig;
import org.open4goods.services.opendata.model.ColumnManifest;
import org.open4goods.services.opendata.model.DatasetManifest;
import org.open4goods.services.opendata.model.ImpactScoreManifest;
import org.open4goods.services.opendata.model.OpenDataGenerationStatus.State;
import org.open4goods.services.opendata.model.OpenDataManifest;
import org.open4goods.services.opendata.model.OpenDataPublicationStatus;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.product.TwinAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreLowValueRule;
import org.open4goods.model.vertical.ImpactScoreNotApplicableRule;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.springframework.boot.health.contributor.Status;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class OpenDataServiceTest {

    private static final String GTIN_CSV = "open4goods-gtin-dataset.csv";
    private static final String ISBN_CSV = "open4goods-isbn-dataset.csv";

    @Mock
    private ProductRepository productRepository;

    @Mock
    private VerticalsConfigService verticalsConfigService;

    @TempDir
    Path tempDir;

    private OpenDataConfig openDataConfig;
    private SimpleMeterRegistry meterRegistry;
    private OpenDataService service;
    private final OpenDataManifestStore manifestStore = new OpenDataManifestStore();

    /**
     * Writes a product and reads it back as the index does. Jackson 3 detects parameter names and builds
     * {@code IndexedAttribute} through its copy constructor, which fails; without that detection it uses the
     * no-argument one.
     */
    private static final JsonMapper PRODUCT_JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(MapperFeature.DETECT_PARAMETER_NAMES).build();

    @BeforeEach
    void setUp() {
        openDataConfig = new OpenDataConfig();
        openDataConfig.setRootFolder(tempDir.toString());
        openDataConfig.setGenerationEnabled(Boolean.TRUE);
        openDataConfig.setPagePause(Duration.ZERO);
        openDataConfig.setExportPageSize(2);
        openDataConfig.setPublicBaseUrl("https://data.nudger.fr/");

        lenient().when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(1L);
        lenient().when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of());

        meterRegistry = new SimpleMeterRegistry();
        service = new OpenDataService(productRepository, openDataConfig, meterRegistry, verticalsConfigService);
    }

    @Test
    void generationShouldPublishZipsThenManifests() throws Exception {
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));

        assertThat(service.generateOpendata()).isTrue();

        List<String> gtinLines = readZipLines(openDataConfig.gtinZipFile(), GTIN_CSV);
        List<String> isbnLines = readZipLines(openDataConfig.isbnZipFile(), ISBN_CSV);
        // Row conversion (GOU-2616): no url nor categories, UTC date, a cell quoted only when it needs to be.
        assertThat(gtinLines).containsExactly(
                "gtin,brand,model,name,last_updated,gs1_country,gtinType,offers_count,min_price,currency,sources,vertical",
                "1234567890123,TestBrand,ModelX,short name,2024-01-01,FR,GTIN_13,3,42.42,EUR,eprel|rakuten.com,");
        assertThat(isbnLines).containsExactly(
                "isbn,title,last_updated,offers_count,min_price,currency,editeur,format,nb_page,souscategorie,"
                        + "souscategorie2,sources",
                "9781234567890,short name,2024-01-01,3,42.42,EUR,Test Editor,Broché,320,SousCat1,SousCat2,eprel|rakuten.com");

        DatasetManifest gtin = manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow();
        assertThat(gtin.schemaVersion()).isEqualTo(OpenDataManifest.SCHEMA_VERSION).isEqualTo(1);
        assertThat(gtin.datasetVersion()).isEqualTo(2);
        assertThat(gtin.id()).isEqualTo("gtin");
        assertThat(gtin.file()).isEqualTo("gtin-open-data.zip");
        assertThat(gtin.url()).isEqualTo("https://data.nudger.fr/gtin-open-data.zip");
        assertThat(gtin.format()).isEqualTo("text/csv+zip");
        assertThat(gtin.license()).isEqualTo("ODbL-1.0");
        assertThat(gtin.rows()).isEqualTo(1);
        assertThat(gtin.indexCount()).isEqualTo(1);
        assertThat(gtin.bytes()).isEqualTo(openDataConfig.gtinZipFile().length());
        assertThat(gtin.sha256()).isEqualTo(sha256(openDataConfig.gtinZipFile()));
        assertThat(Instant.parse(gtin.generatedAt())).isNotNull();
        assertThat(gtin.columns()).extracting(column -> column.name()).containsExactly(OpenDataService.GTIN_HEADER);
        assertThat(gtin.columns()).filteredOn(column -> !column.name().equals("vertical"))
                .allSatisfy(column -> assertThat(column.fillRate()).isEqualTo(1.0));
        assertThat(gtin.sample()).isEqualTo("gtin-open-data-sample.csv");
        List<String> sample = java.nio.file.Files.readAllLines(
                openDataConfig.gtinManifestFile().toPath().resolveSibling("gtin-open-data-sample.csv"));
        assertThat(sample).isEqualTo(gtinLines);

        DatasetManifest isbn = manifestStore.readDataset(openDataConfig.isbnManifestFile()).orElseThrow();
        assertThat(isbn.datasetVersion()).isEqualTo(1);
        assertThat(isbn.sha256()).isEqualTo(sha256(openDataConfig.isbnZipFile()));

        OpenDataManifest all = manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow();
        assertThat(all.license()).isEqualTo("ODbL-1.0");
        assertThat(all.datasets()).containsExactly(gtin, isbn);

        assertThat(openDataConfig.tmpDirectory()).doesNotExist();
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
        assertThat(service.status().rows()).containsEntry("gtin", 1L).containsEntry("isbn", 1L);
        assertThat(service.health().getStatus()).isEqualTo(Status.UP);
        assertThat(meterRegistry.get("opendata.generation.runs").tag("outcome", "success").counter().count()).isEqualTo(1);
        assertThat(meterRegistry.get("opendata.dataset.rows").tag("dataset", "gtin").gauge().value()).isEqualTo(1);
        assertThat(meterRegistry.get("opendata.generation.failed").gauge().value()).isZero();
    }

    @Test
    void gtinDatasetShouldEndWithTheVerticalColumn() throws Exception {
        assertThat(OpenDataService.GTIN_HEADER).hasSize(12).endsWith("sources", "vertical");
        Product inVertical = buildProduct("1234567890123", BarcodeType.GTIN_13);
        inVertical.setVertical("tv");
        // GOU-5504: the offers of a joined page, cheaper, are not the offers of this GTIN; the export does not read them
        AggregatedPrice twinOffer = new AggregatedPrice(10.0, Currency.EUR).forTwin("1234567890128");
        ProductModelGroup joined = new ProductModelGroup();
        joined.setTwins(Map.of(Market.FR, new TwinPrices(new TwinPrices.MinPrice(10.0, 1L, null, null), 1, List.of(),
                List.of(twinOffer))));
        // GOU-5506: nor are their attributes
        joined.setTwinAttributes(Map.of("WEIGHT", new TwinAttribute("1234567890128", "72", 72.0, null)));
        inVertical.setModelGroup(joined);
        assertThat(OpenDataService.EXPORT_SOURCE_FIELDS).noneMatch(field -> field.startsWith("modelGroup"));
        exportReturns(inVertical, buildProduct("1234567890128", BarcodeType.GTIN_13));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);

        assertThat(service.generateOpendata()).isTrue();

        assertThat(readZipLines(openDataConfig.gtinZipFile(), GTIN_CSV)).containsExactly(
                "gtin,brand,model,name,last_updated,gs1_country,gtinType,offers_count,min_price,currency,sources,vertical",
                "1234567890123,TestBrand,ModelX,short name,2024-01-01,FR,GTIN_13,3,42.42,EUR,eprel|rakuten.com,tv",
                "1234567890128,TestBrand,ModelX,short name,2024-01-01,FR,GTIN_13,3,42.42,EUR,eprel|rakuten.com,");
        DatasetManifest gtin = manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow();
        assertThat(gtin.columns()).filteredOn(column -> column.name().equals("vertical"))
                .singleElement().satisfies(column -> assertThat(column.fillRate()).isEqualTo(0.5));
    }

    @Test
    void fillRateShouldCountEmptyCells() throws Exception {
        Product withoutPrice = buildProduct("1234567890128", BarcodeType.GTIN_13);
        withoutPrice.setPrice(new AggregatedPrices());
        exportReturns(buildProduct("1234567890123", BarcodeType.GTIN_13), withoutPrice);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);

        assertThat(service.generateOpendata()).isTrue();

        DatasetManifest gtin = manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow();
        assertThat(gtin.rows()).isEqualTo(2);
        assertThat(gtin.columns()).filteredOn(column -> column.name().equals("min_price"))
                .singleElement().satisfies(column -> assertThat(column.fillRate()).isEqualTo(0.5));
        assertThat(gtin.columns()).filteredOn(column -> column.name().equals("gtin"))
                .singleElement().satisfies(column -> assertThat(column.fillRate()).isEqualTo(1.0));
    }

    @Test
    void noFileShouldContainDecitre() throws Exception {
        // GOU-2262: a product carrying the purged Decitre keys must not leak them into any produced file.
        Product book = buildProduct("9781234567890", BarcodeType.ISBN_13);
        Product gtinProduct = buildProduct("1234567890123", BarcodeType.GTIN_13);
        for (Product product : List.of(book, gtinProduct)) {
            for (String key : List.of("CLASSIFICATION DECITRE 1", "CLASSIFICATION DECITRE 2", "CLASSIFICATION DECITRE 3",
                    "ATTRIBUTS", "LIVRES ORIGINE", "PROPRIETAIRE")) {
                addIndexedAttribute(product.getAttributes(), key, "Decitre " + key);
                ProductAttribute attribute = new ProductAttribute();
                attribute.setName(key);
                attribute.setValue("decitre.fr");
                product.getAttributes().getAll().put(key, attribute);
            }
        }
        exportReturns(book, gtinProduct);

        assertThat(service.generateOpendata()).isTrue();

        List<String> produced = new ArrayList<>();
        produced.addAll(readZipLines(openDataConfig.gtinZipFile(), GTIN_CSV));
        produced.addAll(readZipLines(openDataConfig.isbnZipFile(), ISBN_CSV));
        for (File manifest : List.of(openDataConfig.manifestFile(), openDataConfig.gtinManifestFile(),
                openDataConfig.isbnManifestFile())) {
            produced.add(Files.readString(manifest.toPath()));
        }
        assertThat(produced).hasSize(7)
                .allSatisfy(content -> assertThat(content.toLowerCase(Locale.ROOT)).doesNotContain("decitre"));
        assertThat(OpenDataService.EXPORT_SOURCE_FIELDS)
                .noneMatch(field -> field.toLowerCase(Locale.ROOT).contains("decitre"))
                .noneMatch(field -> field.contains("ATTRIBUTS") || field.contains("LIVRES ORIGINE") || field.contains("PROPRIETAIRE"));
    }

    @Test
    void generationShouldPublishAndCountTheProductsSkippedByTheRead() throws Exception {
        // GOU-2956: a product alone above the response buffer is left out by the read, the pass still publishes
        Product gtin = buildProduct("1234567890123", BarcodeType.GTIN_13);
        Product isbn = buildProduct("9781234567890", BarcodeType.ISBN_13);
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class)))
                .thenAnswer(invocation -> {
                    ExportReadReport report = invocation.getArgument(2);
                    report.pageReduced();
                    report.productSkipped("3000000000000");
                    return Stream.of(gtin, isbn);
                });

        assertThat(service.generateOpendata()).isTrue();

        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
        assertThat(service.status().rows()).containsEntry("gtin", 1L).containsEntry("isbn", 1L);
        assertThat(meterRegistry.get("opendata.export.products.skipped").tag("pass", "main").counter().count())
                .isEqualTo(1);
    }

    @Test
    void exportShouldReadAMinimalProjectionWithBoundedPages() throws Exception {
        openDataConfig.setExportPageSize(1500);
        exportReturns();
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);

        service.generateOpendata();

        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllAdaptive(fields.capture(), Mockito.eq(1500), any(ExportReadReport.class));
        assertThat(fields.getValue())
                .contains("id", "offerNames", "attributes.referentielAttributes", "price.minPrice.price",
                        "attributes.indexed.EDITEUR", "attributes.all.NB DE PAGES")
                .doesNotContain("attributes", "price", "offers");
    }

    @Test
    void mainPassShouldReadNoImpactFieldWithTheMainPage() throws Exception {
        // GOU-2556: the criteria sources weigh tens of KB per product; the scroll of the whole catalogue never reads them.
        openDataConfig.setExportPageSize(2000);
        openDataConfig.setImpactExportPageSize(500);
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("oven", "CLASSE_ENERGY", "WARRANTY")));
        when(productRepository.countItemsByVertical("oven")).thenReturn(0L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturns();

        assertThat(service.generateOpendata()).isTrue();

        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllAdaptive(fields.capture(), Mockito.eq(2000), any(ExportReadReport.class));
        assertThat(fields.getValue()).containsExactly(OpenDataService.EXPORT_SOURCE_FIELDS)
                .noneMatch(field -> field.startsWith("attributes.indexed.") && field.contains(".source"))
                .noneMatch(field -> field.contains("WARRANTY") || field.contains("CLASSE_ENERGY"));
    }

    @Test
    void impactPassShouldReadOnlyTheImpactVerticalsWithTheImpactPage() throws Exception {
        openDataConfig.setExportPageSize(2000);
        openDataConfig.setImpactExportPageSize(500);
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("oven", "WARRANTY"), verticalConfig("tv", "REPAIRABILITY_INDEX")));
        when(productRepository.countItemsByVertical("oven")).thenReturn(1L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        Product oven = impactProduct("1234567890123", "oven", "WARRANTY", "2", "eprel");
        Product tv = impactProduct("1234567890135", "tv", "REPAIRABILITY_INDEX", "7.1", "icecat.biz");
        Product book = buildProduct("9781234567890", BarcodeType.ISBN_13);
        exportReturns(oven, tv, book);

        assertThat(service.generateOpendata()).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> verticals = ArgumentCaptor.forClass(Collection.class);
        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllInVerticalsAdaptive(verticals.capture(), fields.capture(), Mockito.eq(500), any(ExportReadReport.class));
        assertThat(verticals.getValue()).containsExactly("oven", "tv");
        assertThat(fields.getValue())
                .contains("id", "vertical", "names.url", "offerNames", "attributes.referentielAttributes",
                        "attributes.indexed.WARRANTY.value", "attributes.indexed.REPAIRABILITY_INDEX.source.cleanedValue")
                .doesNotContain("attributes.indexed.WARRANTY", "attributes", "offers", "price.minPrice.price",
                        "attributes.indexed.EDITEUR");
        assertThat(readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv")).hasSize(2);
        assertThat(readZipLines(openDataConfig.impactZipFile("tv"), "impact-tv.csv")).hasSize(2);
        assertThat(readZipLines(openDataConfig.isbnZipFile(), ISBN_CSV)).hasSize(2);
    }

    @Test
    void withoutImpactDatasetThereShouldBeNoImpactPass() throws Exception {
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturns(buildProduct("1234567890123", BarcodeType.GTIN_13));

        assertThat(service.generateOpendata()).isTrue();

        verify(productRepository, never()).exportAllInVerticalsAdaptive(anyCollection(), any(String[].class), anyInt(), any(ExportReadReport.class));
    }

    @Test
    void elasticsearchFailureShouldKeepPublishedFilesAndBeVisible() throws Exception {
        exportReturns(buildProduct("1234567890123", BarcodeType.GTIN_13), buildProduct("9781234567890", BarcodeType.ISBN_13));
        assertThat(service.generateOpendata()).isTrue();
        Snapshot published = snapshot();

        AtomicBoolean closed = new AtomicBoolean();
        Stream<Product> failing = Stream.concat(Stream.of(buildProduct("1234567890128", BarcodeType.GTIN_13)),
                Stream.<Product>generate(() -> {
                    throw new IllegalStateException("entity content is too long [104859155]");
                })).onClose(() -> closed.set(true));
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenReturn(failing);

        assertThat(service.generateOpendata()).isFalse();

        assertThat(snapshot()).isEqualTo(published);
        assertThat(closed).isTrue();
        assertThat(openDataConfig.tmpDirectory()).doesNotExist();
        assertFailureVisible("entity content is too long");
        assertThat(service.status().lastSuccessAt()).isNotNull();
    }

    @Test
    void lowDiskSpaceShouldRefuseThePassBeforeReading() throws Exception {
        Files.createDirectories(openDataConfig.openDataDirectory());
        Files.writeString(openDataConfig.gtinZipFile().toPath(), "x".repeat(100));
        Files.writeString(openDataConfig.isbnZipFile().toPath(), "existing");
        Snapshot published = snapshot();

        OpenDataService fullDisk = new OpenDataService(productRepository, openDataConfig, meterRegistry, verticalsConfigService) {
            @Override
            long usableSpace(Path directory) {
                return 161;
            }
        };

        assertThat(fullDisk.generateOpendata()).isFalse();

        verify(productRepository, never()).exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class));
        assertThat(snapshot()).isEqualTo(published);
        assertThat(openDataConfig.tmpDirectory()).doesNotExist();
        assertThat(fullDisk.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(fullDisk.status().error()).contains("Not enough free disk space", "162 required");
    }

    @Test
    void rowGuardShouldRefuseADatasetThatLostRowsComparedWithTheManifest() throws Exception {
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturns(IntStream.range(0, 10).mapToObj(i -> buildProduct("123456789012" + i, BarcodeType.GTIN_13))
                .toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        Snapshot published = snapshot();

        exportReturns(IntStream.range(0, 8).mapToObj(i -> buildProduct("123456789012" + i, BarcodeType.GTIN_13))
                .toArray(Product[]::new));

        assertThat(service.generateOpendata()).isFalse();

        assertThat(snapshot()).isEqualTo(published);
        assertThat(manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow().rows()).isEqualTo(10);
        assertFailureVisible("the published manifest has 10");
        // GOU-3770: the refusal says how to accept a wanted drop.
        assertThat(service.status().error()).contains("set open-data-config.accepted-rows.gtin: 8");
    }

    @Test
    void acceptedRowsShouldPublishAWantedDropOfAnImpactDataset() throws Exception {
        firstOvenPassThenFiveRows();
        openDataConfig.getAcceptedRows().put("impact-oven", 5L);

        assertThat(service.generateOpendata()).isTrue();

        // 5 rows: under 0.9 x 10 (published manifest) but not under 0.9 x 5 (accepted value).
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow().rows()).isEqualTo(5);
        assertThat(manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow().datasets())
                .filteredOn(d -> d.id().equals("impact-oven")).extracting(DatasetManifest::rows).containsExactly(5L);
        assertThat(readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv")).hasSize(6);
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
        assertThat(service.status().error()).isNull();
    }

    @Test
    void acceptedRowsShouldStillRefuseADatasetUnderTheRatioOfTheAcceptedValue() throws Exception {
        firstOvenPassThenFiveRows();
        openDataConfig.getAcceptedRows().put("impact-oven", 7L);
        DatasetManifest ovenBefore = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();

        assertThat(service.generateOpendata()).isTrue();

        // 5 rows < 0.9 x 7: refused, the published version stays.
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(ovenBefore);
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains(
                "Dataset impact-oven refused: 5 rows, the published manifest has 10 (minimum ratio 0.90); accepted rows 7");
    }

    @Test
    void acceptedRowsOfAnotherDatasetShouldNotLowerTheGuard() throws Exception {
        firstOvenPassThenFiveRows();
        openDataConfig.getAcceptedRows().put("impact-tv", 1L);
        DatasetManifest ovenBefore = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();

        assertThat(service.generateOpendata()).isTrue();

        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(ovenBefore);
        assertThat(service.status().error()).contains(
                "Dataset impact-oven refused: 5 rows, the published manifest has 10 (minimum ratio 0.90)",
                "set open-data-config.accepted-rows.impact-oven: 5");
    }

    @Test
    void acceptedRowsShouldApplyToGtinAsToImpactDatasets() throws Exception {
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturns(IntStream.range(0, 10).mapToObj(i -> buildProduct("123456789012" + i, BarcodeType.GTIN_13))
                .toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        openDataConfig.getAcceptedRows().put("gtin", 8L);
        exportReturns(IntStream.range(0, 8).mapToObj(i -> buildProduct("123456789012" + i, BarcodeType.GTIN_13))
                .toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        assertThat(manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow().rows()).isEqualTo(8);
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
    }

    @Test
    void rowGuardShouldRefuseAnExportThatStoppedEarly() throws Exception {
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(100L);
        exportReturns(buildProduct("1234567890123", BarcodeType.GTIN_13));

        assertThat(service.generateOpendata()).isFalse();

        assertThat(openDataConfig.gtinZipFile()).doesNotExist();
        assertThat(openDataConfig.manifestFile()).doesNotExist();
        assertFailureVisible("the index counted 100 products");
    }

    @Test
    void disabledGenerationShouldNotReadTheIndex() {
        openDataConfig.setGenerationEnabled(Boolean.FALSE);
        OpenDataService disabled = new OpenDataService(productRepository, openDataConfig, meterRegistry, verticalsConfigService);

        assertThat(disabled.generateOpendata()).isFalse();
        assertThat(disabled.launchGeneration()).isFalse();

        verify(productRepository, never()).exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class));
        assertThat(disabled.status().state()).isEqualTo(State.IDLE);
    }

    @Test
    void publicationShouldReceiveTheLocalFilesOfASuccessfulPass() throws Exception {
        OpenDataPublisher publisher = Mockito.mock(OpenDataPublisher.class);
        when(publisher.isEnabled()).thenReturn(true);
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher, verticalsConfigService);
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));

        assertThat(publishing.generateOpendata()).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OpenDataPublisher.Dataset>> datasets = ArgumentCaptor.forClass(List.class);
        verify(publisher).publish(datasets.capture(), Mockito.eq(List.of()),
                Mockito.eq(openDataConfig.manifestFile().toPath()));
        assertThat(datasets.getValue()).extracting(OpenDataPublisher.Dataset::zipFile)
                .containsExactly(openDataConfig.gtinZipFile().toPath(), openDataConfig.isbnZipFile().toPath());
        assertThat(datasets.getValue()).extracting(OpenDataPublisher.Dataset::manifestFile)
                .containsExactly(openDataConfig.gtinManifestFile().toPath(), openDataConfig.isbnManifestFile().toPath());
        assertThat(datasets.getValue().get(0).manifest())
                .isEqualTo(manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow());
    }

    @Test
    void endOfPassSummaryShouldListEveryStep() throws Exception {
        OpenDataPublisher publisher = Mockito.mock(OpenDataPublisher.class);
        when(publisher.isEnabled()).thenReturn(true);
        when(publisher.publish(any(), any(), any())).thenReturn(true);
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher, verticalsConfigService);
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));

        assertThat(publishing.generateOpendata()).isTrue();

        assertThat(publishing.durationWatch().summary())
                .matches("Open data generation succeeded in \\S+ \\(main pass \\S+, publication \\S+\\)");
    }

    @Test
    void passHooksShouldWrapASuccessfulPassAndAFailedOne() {
        java.util.List<String> events = new java.util.ArrayList<>();
        service.setPassHooks(() -> events.add("start"), () -> events.add("end"));
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));
        assertThat(service.generateOpendata()).isTrue();
        assertThat(events).containsExactly("start", "end");

        events.clear();
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenThrow(new IllegalStateException("ES down"));
        assertThat(service.generateOpendata()).isFalse();
        assertThat(events).containsExactly("start", "end");
    }

    /** GOU-5818: the api copies the ImpactScore files after a published pass, never after a failed one. */
    @Test
    void publishedHookRunsAfterAPublishedPassOnlyAndItsFailureChangesNothing() {
        java.util.List<String> events = new java.util.ArrayList<>();
        service.setPublishedHook(() -> {
            events.add("published");
            throw new IllegalStateException("disk full");
        });
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));
        assertThat(service.generateOpendata()).isTrue();
        assertThat(events).containsExactly("published");

        events.clear();
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenThrow(new IllegalStateException("ES down"));
        assertThat(service.generateOpendata()).isFalse();
        assertThat(events).isEmpty();
    }

    @Test
    void failedPassShouldNotPublish() {
        OpenDataPublisher publisher = Mockito.mock(OpenDataPublisher.class);
        lenient().when(publisher.isEnabled()).thenReturn(true);
        lenient().when(publisher.status()).thenReturn(OpenDataPublicationStatus.idle());
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher, verticalsConfigService);
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenThrow(new IllegalStateException("ES down"));

        assertThat(publishing.generateOpendata()).isFalse();

        verify(publisher, never()).publish(any(), any(), any());
    }

    @Test
    void failedPublicationShouldTurnHealthDownAndKeepTheGenerationSucceeded() {
        openDataConfig.getPublication().setEnabled(true);
        OpenDataPublisher publisher = new OpenDataPublisher(openDataConfig, meterRegistry, publication -> {
            throw new IllegalStateException("R2 unreachable");
        });
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher, verticalsConfigService);
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));

        assertThat(publishing.generateOpendata()).isTrue();

        assertThat(publishing.status().state()).isEqualTo(State.SUCCEEDED);
        assertThat(publisher.status().state()).isEqualTo(State.FAILED);
        assertThat(publishing.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(publishing.health().getDetails()).containsEntry("publication", "FAILED")
                .containsEntry("publicationError", "IllegalStateException: R2 unreachable");
        assertThat(meterRegistry.get("opendata.publication.runs").tag("outcome", "failure").counter().count()).isEqualTo(1);
    }

    @Test
    void healthShouldBeUnknownWhenNoFileWasPublished() {
        assertThat(service.health().getStatus()).isEqualTo(Status.UNKNOWN);
    }

    @Test
    void humanReadableByteCountShouldFormatValues() {
        assertThat(OpenDataService.humanReadableByteCountBin(999)).isEqualTo("999 B");
        assertThat(OpenDataService.humanReadableByteCountBin(1_500).replace("," , ".")) .isEqualTo("1.5 kB");
    }

    @Test
    void corruptedOfferNamesShouldBeSkippedInExports() throws Exception {
        Product product = buildProduct("1234567890123", BarcodeType.GTIN_13);
        product.setOfferNames(new HashSet<>(Set.of("P\u00BF\u00BAcheur", "bad \uFFFD", "Chapeau de p\u00EAcheur")));
        assertThat(invokeMapper("toGtinEntry", product)[3]).isEqualTo("Chapeau de p\u00EAcheur");
        assertThat(invokeMapper("toIsbnEntry", product)[1]).isEqualTo("Chapeau de p\u00EAcheur");

        product.setOfferNames(new HashSet<>(Set.of("V\u00BF\u00BFlo")));
        assertThat(invokeMapper("toGtinEntry", product)[3]).isEmpty();
    }

    @Test
    void csvMappersShouldHandleMissingData() throws Exception {
        Product product = Mockito.mock(Product.class);
        when(product.getAttributes()).thenReturn(null);

        String[] gtinEntry = invokeMapper("toGtinEntry", product);
        String[] isbnEntry = invokeMapper("toIsbnEntry", product);

        assertThat(gtinEntry).doesNotContainNull();
        assertThat(isbnEntry).doesNotContainNull();
        // Absence is not zero: an unknown last change is no 1970-01-01.
        assertThat(gtinEntry[4]).isEmpty();
        assertThat(isbnEntry[2]).isEmpty();
    }

    @Test
    void cellsShouldBeQuotedOnlyWhenNeededAndReadBackUnchanged() throws Exception {
        Product product = buildProduct("1234567890123", BarcodeType.GTIN_13);
        product.setOfferNames(new HashSet<>(Set.of("Lampe, \"LED\" 7W")));
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), product);

        assertThat(service.generateOpendata()).isTrue();

        List<String> lines = readZipLines(openDataConfig.gtinZipFile(), GTIN_CSV);
        assertThat(lines.get(1)).startsWith("1234567890123,TestBrand,ModelX,\"Lampe, \"\"LED\"\" 7W\",2024-01-01,");
        try (com.opencsv.CSVReader reader = new com.opencsv.CSVReader(new java.io.StringReader(lines.get(1)))) {
            assertThat(reader.readNext()[3]).isEqualTo("Lampe, \"LED\" 7W");
        }
    }

    @Test
    void exportDateShouldBeTheUtcDay() {
        assertThat(OpenDataService.exportDate(Instant.parse("2026-11-22T23:59:59Z").toEpochMilli())).isEqualTo("2026-11-22");
        assertThat(OpenDataService.exportDate(0)).isEmpty();
    }

    @Test
    void impactDatasetsShouldPublishRawCriteriaWithoutAnyScore() throws Exception {
        VerticalConfig oven = verticalConfig("oven", "CLASSE_ENERGY", "WARRANTY", "DATA_QUALITY");
        VerticalConfig tv = verticalConfig("tv", "REPAIRABILITY_INDEX", "DATA_QUALITY");
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven, tv));
        when(productRepository.countItemsByVertical("oven")).thenReturn(2L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L);

        Product withWarranty = impactProduct("1234567890123", "oven", "WARRANTY", "2", "eprel");
        Product withoutValue = impactProduct("1234567890128", "oven", null, null, null);
        Product television = impactProduct("1234567890135", "tv", "REPAIRABILITY_INDEX", "7.1", "icecat.biz");
        exportReturns(withWarranty, withoutValue, television);

        assertThat(service.generateOpendata()).isTrue();

        List<String> oven_lines = readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv");
        assertThat(oven_lines).hasSize(3);
        assertThat(oven_lines.get(0)).isEqualTo("gtin,brand,model,name,vertical,nudger_url,eprel_registration_number,"
                + "offers_count,last_updated,classe_energy,classe_energy_source,warranty_year,warranty_source");
        assertThat(oven_lines.get(1)).isEqualTo("1234567890123,TestBrand,ModelX,short name,oven,"
                + "https://nudger.fr/slug-1234567890123,,3,2024-01-01T00:00:00Z,,,2,eprel");
        // Absence is not zero: no value, no source, no default.
        assertThat(oven_lines.get(2)).endsWith(",,,,");

        DatasetManifest ovenManifest = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(ovenManifest.id()).isEqualTo("impact-oven");
        assertThat(ovenManifest.file()).isEqualTo("impact-oven.zip");
        assertThat(ovenManifest.rows()).isEqualTo(2).isEqualTo(ovenManifest.indexCount());
        assertThat(ovenManifest.sha256()).isEqualTo(sha256(openDataConfig.impactZipFile("oven")));
        assertThat(ovenManifest.columns()).filteredOn(column -> column.name().equals("warranty_year"))
                .singleElement().satisfies(column -> {
                    assertThat(column.fillRate()).isEqualTo(0.5);
                    assertThat(column.unit()).isEqualTo("Year(s)");
                    assertThat(column.description()).isEqualTo("Durée de garantie");
                });
        // Definitions of the common and source columns (GOU-3369)
        assertThat(ovenManifest.columns()).filteredOn(column -> column.name().equals("warranty_source"))
                .singleElement().satisfies(column -> assertThat(column.description())
                        .startsWith("Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique")
                        .endsWith("la fiche produit liste aussi les sources contraires"));
        assertThat(ovenManifest.columns()).filteredOn(column -> column.name().equals("offers_count"))
                .singleElement().satisfies(column -> assertThat(column.description())
                        .contains("instantané du samedi", "0 pour un produit connu sans offre en cours"));
        assertThat(ovenManifest.columns()).filteredOn(column -> column.name().equals("last_updated"))
                .singleElement().satisfies(column -> assertThat(column.description())
                        .contains("lastChange", "pas de date par source"));
        assertThat(ovenManifest.columns()).filteredOn(column -> column.name().equals("gtin"))
                .singleElement().satisfies(column -> assertThat(column.description()).isNull());

        OpenDataManifest all = manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow();
        assertThat(all.datasets()).extracting(DatasetManifest::id)
                .containsExactly("gtin", "isbn", "impact-oven", "impact-tv", "impact-all");
        assertThat(all.datasets().get(3).rows()).isEqualTo(1);

        // Global zip (GOU-2240): the CSV of every impact dataset, rows and sha256 in its own manifest entry.
        DatasetManifest global = all.datasets().get(4);
        assertThat(global.file()).isEqualTo("impact-all.zip");
        assertThat(global.rows()).isEqualTo(3);
        assertThat(global.sha256()).isEqualTo(sha256(openDataConfig.impactZipFile("all")));
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("all"))).isPresent();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(openDataConfig.impactZipFile("all"))) {
            assertThat(java.util.Collections.list(zip.entries())).extracting(java.util.zip.ZipEntry::getName)
                    .containsExactly("impact-oven.csv", "impact-tv.csv");
        }

        // No aggregated score, no sub-score, no percentile, no rank, no DATA_QUALITY in any impact file.
        for (String vertical : List.of("oven", "tv")) {
            String header = readZipLines(openDataConfig.impactZipFile(vertical), "impact-" + vertical + ".csv").get(0)
                    .toLowerCase(Locale.ROOT);
            assertThat(header).doesNotContain("data_quality", "score", "ecoscore", "rank", "percentile", "ranking");
        }
    }

    /** GOU-5928: an open vertical of the unpublished list gives no file, no manifest entry and no impact read. */
    @Test
    void unpublishedVerticalShouldHaveNoImpactDatasetAndStayInTheGtinDataset() throws Exception {
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("laptop", "WARRANTY"), verticalConfig("oven", "WARRANTY")));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(1L);
        exportReturns(impactProduct("1234567890123", "laptop", "WARRANTY", "2", "icecat.biz"),
                impactProduct("1234567890135", "oven", "WARRANTY", "3", "eprel"));

        assertThat(service.generateOpendata()).isTrue();

        assertThat(manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow().datasets())
                .extracting(DatasetManifest::id).containsExactly("gtin", "isbn", "impact-oven", "impact-all");
        assertThat(impactAllEntries()).containsExactly("impact-oven.csv");
        assertThat(openDataConfig.impactZipFile("laptop")).doesNotExist();
        assertThat(openDataConfig.impactManifestFile("laptop")).doesNotExist();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> verticals = ArgumentCaptor.forClass(Collection.class);
        verify(productRepository).exportAllInVerticalsAdaptive(verticals.capture(), any(String[].class), anyInt(),
                any(ExportReadReport.class));
        assertThat(verticals.getValue()).containsExactly("oven");
        assertThat(readZipLines(openDataConfig.gtinZipFile(), GTIN_CSV)).hasSize(3)
                .anyMatch(line -> line.startsWith("1234567890123,") && line.endsWith(",laptop"));
    }

    /**
     * GOU-5828: a vertical in version 3 publishes the ImpactScore its products store, after every column it published
     * before. A rated product gets its score, its rank, its coverage, the revisions of the computation and one note per
     * known criterion; a product that is not rated its status and its reason; an excluded product and one assessed in
     * another version nothing. A stored score the published scale does not give is left out and counted in the
     * manifest. The pass reads the products through its own projection, as Elasticsearch returns them.
     */
    @Test
    void version3ShouldPublishTheStoredImpactScoreAfterThePublishedColumns() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(7L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturnsAsRead(storedOvens(config));
        // Three of the five rated ovens store a score the file does not explain: the guard, tested apart, is lowered
        openDataConfig.setMinRowsRatio(0.4);

        assertThat(service.generateOpendata()).isTrue();

        String revisions = "3," + config.getMethodologyRevision() + ",";
        String scored = revisions + config.getScaleRevision() + ",2027-01-02T03:04:05Z,";
        List<String> lines = readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv");
        assertThat(lines.get(0)).isEqualTo("gtin,brand,model,name,vertical,nudger_url,eprel_registration_number,"
                + "offers_count,last_updated,warranty_year,warranty_source,classe_energy,classe_energy_source,"
                + "power_consumption_off,power_consumption_off_source,annual_energy,annual_energy_source,"
                + "impact_score,impact_score_position,impact_score_rated_count,impact_score_coverage,impact_score_status,"
                + "impact_score_reason,impact_score_not_applicable,methodology_version,methodology_revision,"
                + "scale_revision,scored_at,annual_energy_score,brand_reliability_score,classe_energy_score,"
                + "warranty_score");
        assertThat(lines.subList(1, lines.size())).containsExactly(
                // Rated: the yearly consumption does not apply though the product holds one, the warranty is unknown
                published("1234567890001", ",,A,eprel,,,,,") + "10.2469,1,3,0.6667,RATED,,ANNUAL_ENERGY," + scored + ",3,3.123457,",
                // Not rated: neither score, rank, scale nor note
                published("1234567890002", "2,eprel,,,,,,,") + ",,,0.25,NOT_RATED,FEW_CRITERIA,," + revisions + ",2027-01-02T03:04:05Z,,,,",
                // Excluded: the batch cleared its assessment
                published("1234567890003", "2,eprel,,,,,,,") + ",,,,,,,,,,,,,,",
                // Still rated in version 2: the next batch scores it again
                published("1234567890004", "2,eprel,,,,,,,") + ",,,,,,,,,,,,,,",
                // Rated on another scale: the next batch scores it again
                published("1234567890005", "2,eprel,,,,,,,") + ",,,,,,,,,,,,,,",
                // Rated before its type changed: its stored score is not the one of its attributes of today
                published("1234567890006", "2,eprel,,,,,,,") + ",,,,,,,,,,,,,,",
                // Rated without rank
                published("1234567890007", "2,eprel,,,,,,,") + "20,,,1,RATED,,," + scored + "5,,5,5");

        DatasetManifest manifest = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(manifest.impactScore()).isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(),
                config.getScaleRevision(), 2, 3, "impact-oven-scale.json"));
        assertThat(manifest.datasetVersion()).isEqualTo(OpenDataService.DEFAULT_DATASET_VERSION + 1);
        assertThat(manifest.columns()).extracting(ColumnManifest::name).containsExactly(lines.get(0).split(","));
        assertThat(manifest.columns()).filteredOn(column -> column.name().equals("impact_score")).singleElement()
                .satisfies(column -> {
                    assertThat(column.fillRate()).isEqualTo(0.2857);
                    assertThat(column.description()).startsWith("ImpactScore du produit, de 0 à 20");
                });
        assertThat(manifest.columns()).filteredOn(column -> column.name().equals("warranty_score")).singleElement()
                .satisfies(column -> assertThat(column.description())
                        .startsWith("Note de 0 à 5 du critère Durée de garantie dans l'ImpactScore"));
        assertThat(manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow().datasets().get(2).impactScore())
                .isEqualTo(manifest.impactScore());

        // The scale file: what the rows above need to give each score again, read in the configuration
        // (the direction of a criterion comes from its attribute: this vertical only declares the warranty)
        assertThat(PRODUCT_JSON.readTree(scaleFile("oven"))).isEqualTo(PRODUCT_JSON.readTree("""
                { "vertical": "oven", "methodologyVersion": 3, "methodologyRevision": "%s", "scaleRevision": "%s",
                  "lowValueRule": "P25", "thresholds": { "minRealCriteriaCount": 2 },
                  "criteria": {
                    "ANNUAL_ENERGY": { "weight": %s, "scoreColumn": "annual_energy_score", "unknown": "LOW_VALUE",
                      "lowValue": 1.5, "min": 0.0, "max": 10.0 },
                    "BRAND_RELIABILITY": { "weight": 0.2, "scoreColumn": "brand_reliability_score", "unknown": "OUT_OF_TOTAL" },
                    "CLASSE_ENERGY": { "weight": %s, "scoreColumn": "classe_energy_score", "unknown": "LOW_VALUE",
                      "lowValue": 2.0, "min": 0.0, "max": 10.0 },
                    "WARRANTY": { "weight": %s, "scoreColumn": "warranty_score", "unknown": "LOW_VALUE",
                      "lowValue": 1.0, "betterIs": "GREATER", "min": 0.0, "max": 10.0 } },
                  "notApplicable": [ { "criterion": "ANNUAL_ENERGY", "attribute": "TYPE", "values": ["OTHER"] } ] }
                """.formatted(config.getMethodologyRevision(), config.getScaleRevision(),
                        config.activeCriteriasPonderation().get("ANNUAL_ENERGY"),
                        config.activeCriteriasPonderation().get("CLASSE_ENERGY"),
                        config.activeCriteriasPonderation().get("WARRANTY"))));
        assertThat(config.activeCriteriasPonderation().get("CLASSE_ENERGY")).isCloseTo(0.4, within(1e-12));

        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllInVerticalsAdaptive(anyCollection(), fields.capture(), anyInt(), any(ExportReadReport.class));
        assertThat(fields.getValue())
                .contains("impactScoreMeta", "ranking.globalPosition", "ranking.globalCount", "scores.ECOSCORE",
                        "scores.ANNUAL_ENERGY", "scores.BRAND_RELIABILITY", "scores.CLASSE_ENERGY", "scores.WARRANTY",
                        "attributes.all.TYPE.value")
                .doesNotContain("scores", "attributes", "attributes.all", "ranking", "scores.POWER_CONSUMPTION_OFF");
    }

    /**
     * GOU-5828: between the start of version 3 and the batch that follows, the products keep the score of version 2.
     * A pass run then would publish the columns of the score empty: the row guard refuses the impact dataset alone,
     * and publishes it once the batch has scored the products again.
     */
    @Test
    void version3ShouldRefuseTheImpactDatasetUntilTheBatchHasScoredItsProducts() throws Exception {
        VerticalConfig tv = verticalConfig("tv", "WARRANTY");
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(ovenWithVersion3Block(2), tv));
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L, 2L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        List<Product> stored = new ArrayList<>(IntStream.range(0, 10)
                .mapToObj(i -> version2Oven("123456789012" + i, config)).toList());
        stored.add(impactProduct("2234567890120", "tv", "WARRANTY", "3", "eprel"));
        exportReturnsAsRead(stored.toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        DatasetManifest before = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        String zipBefore = sha256(openDataConfig.impactZipFile("oven"));
        assertThat(before.impactScore()).isNull();
        assertThat(before.datasetVersion()).isEqualTo(OpenDataService.DEFAULT_DATASET_VERSION);

        // Version 3 starts: every oven still stores its score of version 2
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven, tv));
        stored.add(impactProduct("2234567890121", "tv", "WARRANTY", "3", "eprel"));
        exportReturnsAsRead(stored.toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        assertThat(sha256(openDataConfig.impactZipFile("oven"))).isEqualTo(zipBefore);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(before);
        assertThat(manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow().datasets())
                .filteredOn(dataset -> dataset.id().equals("impact-oven")).containsExactly(before);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("tv")).orElseThrow().rows()).isEqualTo(2);
        assertThat(manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow().rows()).isEqualTo(12);
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains("impact-oven refused: 0 ImpactScores published, 10 rated products"
                + " with offers store a score of another version").contains("after the next score batch");

        // The batch: nine ovens scored again. The tenth lost its offers and keeps its score of version 2 for good
        List<Product> scored = new ArrayList<>(IntStream.range(0, 9)
                .mapToObj(i -> ratedOven("123456789012" + i, config)).toList());
        Product withoutOffers = version2Oven("1234567890129", config);
        withoutOffers.setOffersCount(0);
        scored.add(withoutOffers);
        scored.addAll(stored.subList(10, 12));
        exportReturnsAsRead(scored.toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        DatasetManifest after = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(after.impactScore()).isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(),
                config.getScaleRevision(), 9, 0, "impact-oven-scale.json"));
        assertThat(after.datasetVersion()).isEqualTo(OpenDataService.DEFAULT_DATASET_VERSION + 1);
        assertThat(sha256(openDataConfig.impactZipFile("oven"))).isNotEqualTo(zipBefore).isEqualTo(after.sha256());
        List<String> lines = readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv");
        assertThat(lines).hasSize(11);
        assertThat(lines.subList(1, 10)).allSatisfy(line -> assertThat(line).contains(",11,1,3,1,RATED,,,3,"));
        assertThat(lines.get(10)).startsWith("1234567890129,").endsWith(",,,,,,,,,,,,,,");
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
    }

    /**
     * GOU-5828: the guard weighs the scores the file does not explain against the rated products the next batch scores
     * again, not against the rows. The products that are not rated never hold a score, and a rated product without
     * offers keeps the score of its last batch: counted, either of them would refuse a sound dataset. A product
     * offered on another market of the cohort only is scored again, so it is counted.
     */
    @Test
    void version3ShouldWeighTheMissingScoresAgainstTheRatedProductsWithOffersOnly() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        config.setCohortMarkets(EnumSet.of(Market.FR, Market.BE));
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(22L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        List<Product> stored = new ArrayList<>(IntStream.range(0, 9)
                .mapToObj(i -> ratedOven("123456789010" + i, config)).toList());
        IntStream.range(0, 10).forEach(i -> stored.add(notRatedOven("123456789020" + i, config)));
        IntStream.range(0, 2).forEach(i -> {
            Product withoutOffers = version2Oven("123456789030" + i, config);
            withoutOffers.setOffersCount(0);
            stored.add(withoutOffers);
        });
        Product offeredInBelgium = version2Oven("1234567890400", config);
        offeredInBelgium.setOffersCount(0);
        offeredInBelgium.setOffersCount(Market.BE, 2);
        stored.add(offeredInBelgium);
        exportReturnsAsRead(stored.toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        // 9 scores for 10 rated products with offers: at the minimum ratio, published with a warning
        DatasetManifest manifest = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(manifest.rows()).isEqualTo(22);
        assertThat(manifest.impactScore()).isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(),
                config.getScaleRevision(), 9, 1, "impact-oven-scale.json"));
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllInVerticalsAdaptive(anyCollection(), fields.capture(), anyInt(), any(ExportReadReport.class));
        assertThat(fields.getValue()).contains("offersCount", "price.markets.BE.offersCount").doesNotContain("price");
    }

    /**
     * GOU-5828: in a vertical whose batch scores the products without offers too
     * ({@code impactscore.score-without-offers-verticals}), a rated product without offers is scored again as any
     * other: its score is counted when the file does not explain it. With the setting off, nothing changes: such a
     * product keeps its score for good and is not counted.
     */
    @Test
    void version3ScoringWithoutOffersShouldCountTheMissingScoresOfTheProductsWithoutOffers() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(13L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        List<Product> stored = new ArrayList<>(IntStream.range(0, 9)
                .mapToObj(i -> ratedOven("123456789010" + i, config)).toList());
        IntStream.range(0, 3).forEach(i -> stored.add(ratedOvenWithoutOffers("123456789020" + i, config)));
        Product formerScore = version2Oven("1234567890300", config);
        formerScore.setOffersCount(0);
        stored.add(formerScore);
        exportReturnsAsRead(stored.toArray(Product[]::new));

        // Setting off: the score of version 2 without offers is not counted, as before the setting
        assertThat(service.generateOpendata()).isTrue();
        DatasetManifest before = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(before.impactScore()).isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(),
                config.getScaleRevision(), 12, 0, "impact-oven-scale.json"));
        assertThat(read(openDataConfig.impactManifestFile("oven"))).doesNotContain("withoutOffers");
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
        String zipBefore = sha256(openDataConfig.impactZipFile("oven"));

        // Setting on, before the batch: one score out of four is missing among the products without offers
        config.setScoredWithoutOffers(true);
        exportReturnsAsRead(stored.toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        assertThat(sha256(openDataConfig.impactZipFile("oven"))).isEqualTo(zipBefore);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(before);
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains("impact-oven refused: 9 ImpactScores published, 0 rated products"
                + " with offers store a score of another version")
                .contains("without offers, which the batch of this vertical scores too, 3 more published and 1 not");

        // The batch scores the fourth one: published, with the scores without offers counted apart
        stored.set(12, ratedOvenWithoutOffers("1234567890300", config));
        exportReturnsAsRead(stored.toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow().impactScore())
                .isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(), config.getScaleRevision(), 13, 0,
                        "impact-oven-scale.json", new ImpactScoreManifest.WithoutOffers(4, 0)));
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
        // A score without offers: neither rank nor number of ranked products
        List<String> lines = readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv");
        assertThat(lines.get(1)).startsWith("1234567890100,").contains(",11,1,3,1,RATED,,,3,");
        assertThat(lines.get(13)).startsWith("1234567890300,").contains(",11,,,1,RATED,,,3,");
    }

    /**
     * GOU-5828: the scores without offers do not hide those missing with offers. 850 products with offers have their
     * score and 150 do not; 2 000 products without offers all have theirs. Counted together, 2 850 scores out of 3 000
     * (0.95) would publish a file where 15 % of the ranked products have no score. The two populations are weighed
     * apart: 850 out of 1 000 (0.85) is under the minimum ratio, the dataset is refused. With 900 out of 1 000 it is
     * published.
     */
    @Test
    void version3ScoringWithoutOffersShouldWeighTheProductsWithOffersApart() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        config.setScoredWithoutOffers(true);
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(3000L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        List<Product> stored = new ArrayList<>();
        IntStream.range(0, 850).forEach(i -> stored.add(ratedOven(String.format("10000000%05d", i), config)));
        IntStream.range(850, 1000).forEach(i -> stored.add(version2Oven(String.format("10000000%05d", i), config)));
        IntStream.range(1000, 3000)
                .forEach(i -> stored.add(ratedOvenWithoutOffers(String.format("10000000%05d", i), config)));
        exportReturnsAsRead(stored.toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        assertThat(openDataConfig.impactManifestFile("oven")).doesNotExist();
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains("impact-oven refused: 850 ImpactScores published, 150 rated products"
                + " with offers store a score of another version")
                .contains("without offers, which the batch of this vertical scores too, 2000 more published and 0 not");

        // 50 more products with offers scored again: 900 out of 1 000, at the minimum ratio
        IntStream.range(850, 900).forEach(i -> stored.set(i, ratedOven(String.format("10000000%05d", i), config)));
        exportReturnsAsRead(stored.toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow().impactScore())
                .isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(), config.getScaleRevision(), 2900,
                        100, "impact-oven-scale.json", new ImpactScoreManifest.WithoutOffers(2000, 0)));
        assertThat(service.status().state()).isEqualTo(State.SUCCEEDED);
    }

    /**
     * GOU-5828: a dataset in version 3 without any score is refused too, though no share can be computed: no product
     * stores a rated assessment yet.
     */
    @Test
    void version3ShouldRefuseAnImpactDatasetWithoutAnyScore() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(ovenWithVersion3Block(2)));
        when(productRepository.countItemsByVertical("oven")).thenReturn(4L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        Product[] stored = {storedOven("1234567890001", "BUILT_IN"), storedOven("1234567890002", "BUILT_IN"),
                notRatedOven("1234567890003", config), notRatedOven("1234567890004", config)};
        exportReturnsAsRead(stored);
        assertThat(service.generateOpendata()).isTrue();
        DatasetManifest before = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        String zipBefore = sha256(openDataConfig.impactZipFile("oven"));

        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        exportReturnsAsRead(stored);

        assertThat(service.generateOpendata()).isTrue();

        assertThat(sha256(openDataConfig.impactZipFile("oven"))).isEqualTo(zipBefore);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(before);
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains("impact-oven refused: 0 ImpactScores published, 0 rated products");
    }

    /**
     * GOU-5828: the scale file goes with its zip. A refused dataset keeps the scale file of the zip still published,
     * and a vertical back in version 2 has none.
     */
    @Test
    void version3ScaleFileShouldFollowItsZip() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(3L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        Product[] stored = IntStream.range(0, 3).mapToObj(i -> ratedOven("123456789012" + i, config)).toArray(Product[]::new);
        exportReturnsAsRead(stored);
        assertThat(service.generateOpendata()).isTrue();
        DatasetManifest published = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(scaleFile("oven")).hasName(published.impactScore().scaleFile());
        String scale = Files.readString(scaleFile("oven").toPath());
        assertThat(scale).contains("\"scaleRevision\" : \"" + config.getScaleRevision() + "\"");

        // Another low value: another scale revision, which the stored scores are not computed with
        VerticalConfig rescaled = ovenWithVersion3Block(3);
        rescaled.getImpactScoreConfig().getScale().getCriteria().get("WARRANTY").setLowValue(1.75);
        rescaled.getImpactScoreConfig().refreshScaleRevision(null);
        assertThat(rescaled.getImpactScoreConfig().getScaleRevision()).isNotEqualTo(config.getScaleRevision());
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(rescaled));
        exportReturnsAsRead(stored);

        assertThat(service.generateOpendata()).isTrue();

        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(published);
        assertThat(Files.readString(scaleFile("oven").toPath())).isEqualTo(scale);

        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(ovenWithVersion3Block(2)));
        exportReturnsAsRead(stored);

        assertThat(service.generateOpendata()).isTrue();

        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow().impactScore()).isNull();
        assertThat(scaleFile("oven")).doesNotExist();
    }

    /**
     * GOU-5828: the columns of the ImpactScore say nothing of an assessment that is not of the methodology revision of
     * the vertical, rated or not: a product without offers keeps the one of its last batch, whatever its version, and
     * a product moved from another vertical keeps the one of that vertical. Nor of a product excluded since its last
     * batch, whose score the next batch clears.
     */
    @Test
    void version3ShouldLeaveEmptyAnAssessmentOfAnotherRevisionAndAnExcludedProduct() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(3);
        ImpactScoreConfig config = oven.getImpactScoreConfig();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(4L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        Product notRatedInVersion2 = notRatedOven("1234567890001", config);
        notRatedInVersion2.setOffersCount(0);
        notRatedInVersion2.getImpactScoreMeta().setMethodologyVersion(2);
        notRatedInVersion2.getImpactScoreMeta().setMethodologyRevision("0a0a0a0a");
        Product notRatedOnOtherWeights = notRatedOven("1234567890002", config);
        notRatedOnOtherWeights.getImpactScoreMeta().setMethodologyRevision("0b0b0b0b");
        Product excludedSince = ratedOven("1234567890003", config);
        excludedSince.setExcluded(true);
        exportReturnsAsRead(notRatedInVersion2, notRatedOnOtherWeights, excludedSince, ratedOven("1234567890004", config));

        assertThat(service.generateOpendata()).isTrue();

        List<String> lines = readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv");
        String empty = ",,,,,,,,,,,,,,";
        assertThat(lines.subList(1, lines.size())).extracting(line -> line.substring(line.indexOf(",eprel,") + 13))
                .containsExactly(empty, empty, empty, "11,1,3,1,RATED,,,3," + config.getMethodologyRevision() + ","
                        + config.getScaleRevision() + ",2027-01-02T03:04:05Z,1,,4,2");
        assertThat(lines.get(1)).startsWith("1234567890001,");
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow().impactScore())
                .isEqualTo(new ImpactScoreManifest(3, config.getMethodologyRevision(), config.getScaleRevision(), 1, 0,
                        "impact-oven-scale.json"));
        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllInVerticalsAdaptive(anyCollection(), fields.capture(), anyInt(), any(ExportReadReport.class));
        assertThat(fields.getValue()).contains("excluded");
    }

    /**
     * GOU-5828: with version 3 off, a {@code v3} block and its scale change no published file, whatever the products
     * store. The files of the pass are those of the code before the ImpactScore columns, kept in
     * {@code reference-without-impact-score}: the CSV, the manifests (date, size and digest of the zips apart) and the
     * fields read in the index.
     */
    @Test
    void version3OffShouldPublishTheFilesOfBeforeTheImpactScoreColumns() throws Exception {
        VerticalConfig oven = ovenWithVersion3Block(2);
        assertThat(oven.getImpactScoreConfig().getV3()).isNotNull();
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven));
        when(productRepository.countItemsByVertical("oven")).thenReturn(7L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturnsAsRead(storedOvens(ovenWithVersion3Block(3).getImpactScoreConfig()));

        assertThat(service.generateOpendata()).isTrue();

        assertThat(String.join("\n", readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv")) + "\n")
                .isEqualTo(reference("impact-oven.csv"));
        assertThat(withoutZipFacts(Files.readString(openDataConfig.impactManifestFile("oven").toPath())))
                .isEqualTo(reference("impact-oven-manifest.json")).doesNotContain("impactScore");
        assertThat(scaleFile("oven")).doesNotExist();
        assertThat(withoutZipFacts(Files.readString(openDataConfig.manifestFile().toPath()))).isEqualTo(reference("manifest.json"));
        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllInVerticalsAdaptive(anyCollection(), fields.capture(), anyInt(), any(ExportReadReport.class));
        assertThat(String.join("\n", fields.getValue()) + "\n").isEqualTo(reference("impact-fields.txt"));
    }

    /**
     * GOU-5583: the consumption of the energy label closes the file of a vertical that declares it without scoring it, with
     * version 2 of that dataset only; an attribute out of the score never makes a dataset on its own.
     */
    @Test
    void labelConsumptionOutOfTheScoreShouldBePublishedAsInformation() throws Exception {
        VerticalConfig refrigerator = withAttribute(verticalConfig("refrigerator", "WARRANTY"),
                "ENERGY_CONSUMPTION_ANNUAL", "kWh/year", "Consommation d'énergie annuelle");
        VerticalConfig freezer = withAttribute(verticalConfig("freezer", "ENERGY_CONSUMPTION_ANNUAL", "WARRANTY"),
                "ENERGY_CONSUMPTION_ANNUAL", "kWh/year", "Consommation d'énergie annuelle");
        VerticalConfig withoutCriterion = withAttribute(verticalConfig("unscored", "DATA_QUALITY"),
                "ENERGY_CONSUMPTION_ANNUAL", "kWh/year", "Consommation d'énergie annuelle");
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(refrigerator, freezer, withoutCriterion));
        when(productRepository.countItemsByVertical("refrigerator")).thenReturn(2L);
        when(productRepository.countItemsByVertical("freezer")).thenReturn(1L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        exportReturns(impactProduct("1234567890123", "refrigerator", "ENERGY_CONSUMPTION_ANNUAL", "172", "eprel"),
                impactProduct("1234567890128", "refrigerator", null, null, null),
                impactProduct("1234567890135", "freezer", "ENERGY_CONSUMPTION_ANNUAL", "201", "eprel"));

        assertThat(service.generateOpendata()).isTrue();

        List<String> lines = readZipLines(openDataConfig.impactZipFile("refrigerator"), "impact-refrigerator.csv");
        assertThat(lines.get(0)).endsWith(",last_updated,warranty_year,warranty_source,"
                + "energy_consumption_annual_kwh_year,energy_consumption_annual_source");
        assertThat(lines.get(1)).endsWith(",2024-01-01T00:00:00Z,,,172,eprel");
        // Absence is not zero, and nothing is computed
        assertThat(lines.get(2)).endsWith(",2024-01-01T00:00:00Z,,,,");
        // A criterion keeps its place and its description
        assertThat(readZipLines(openDataConfig.impactZipFile("freezer"), "impact-freezer.csv").get(0))
                .endsWith(",last_updated,energy_consumption_annual_kwh_year,energy_consumption_annual_source,"
                        + "warranty_year,warranty_source");

        OpenDataManifest all = manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow();
        assertThat(all.datasets()).extracting(DatasetManifest::id, DatasetManifest::datasetVersion).containsExactly(
                tuple("gtin", 2), tuple("isbn", 1), tuple("impact-refrigerator", 2), tuple("impact-freezer", 1),
                tuple("impact-all", 1));
        String label = "Consommation d'énergie annuelle";
        String note = " ; colonne d'information, n'entre pas dans l'ImpactScore";
        assertThat(all.datasets().get(2).columns()).filteredOn(column -> column.name().startsWith("energy_consumption_annual"))
                .extracting(ColumnManifest::description, ColumnManifest::unit, ColumnManifest::fillRate).containsExactly(
                        tuple(label + note, "kWh/year", 0.5),
                        tuple(ImpactDataset.sourceDescription(label) + note, null, 0.5));
        assertThat(all.datasets().get(3).columns()).filteredOn(column -> column.name().startsWith("energy_consumption_annual"))
                .extracting(ColumnManifest::description).containsExactly(label, ImpactDataset.sourceDescription(label));
        // Same version for the washing machines, whose real columns ImpactDictionaryRealVerticalsTest checks
        assertThat(OpenDataService.DATASET_VERSIONS)
                .containsOnlyKeys("gtin", "impact-refrigerator", "impact-washing-machine")
                .containsEntry("impact-washing-machine", 2);
    }

    @Test
    void impactDatasetsShouldNotContainDecitre() throws Exception {
        // GOU-2262: the impact files, their manifests and the pass projection never carry a Decitre key.
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("oven", "CLASSE_ENERGY", "WARRANTY")));
        when(productRepository.countItemsByVertical("oven")).thenReturn(1L);
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        Product oven = impactProduct("1234567890123", "oven", "WARRANTY", "2", "eprel");
        for (String key : List.of("CLASSIFICATION DECITRE 1", "CLASSIFICATION DECITRE 2", "CLASSIFICATION DECITRE 3",
                "ATTRIBUTS", "LIVRES ORIGINE", "PROPRIETAIRE")) {
            addIndexedAttribute(oven.getAttributes(), key, "Decitre " + key);
            ProductAttribute attribute = new ProductAttribute();
            attribute.setName(key);
            attribute.setValue("decitre.fr");
            oven.getAttributes().getAll().put(key, attribute);
        }
        exportReturns(oven);

        assertThat(service.generateOpendata()).isTrue();

        List<String> produced = new ArrayList<>(readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv"));
        produced.add(Files.readString(openDataConfig.impactManifestFile("oven").toPath()));
        produced.add(Files.readString(openDataConfig.manifestFile().toPath()));
        produced.add(Files.readString(openDataConfig.impactManifestFile("all").toPath()));
        assertThat(produced).allSatisfy(content -> assertThat(content.toLowerCase(Locale.ROOT)).doesNotContain("decitre"));
        ArgumentCaptor<String[]> fields = ArgumentCaptor.forClass(String[].class);
        verify(productRepository).exportAllInVerticalsAdaptive(anyCollection(), fields.capture(), anyInt(), any(ExportReadReport.class));
        assertThat(fields.getValue()).contains("attributes.indexed.WARRANTY.value", "attributes.indexed.WARRANTY.source.dataSourcename")
                .doesNotContain("attributes.indexed.WARRANTY")
                .noneMatch(field -> field.toLowerCase(Locale.ROOT).contains("decitre"))
                .noneMatch(field -> field.contains("ATTRIBUTS") || field.contains("LIVRES ORIGINE") || field.contains("PROPRIETAIRE"));
    }

    @Test
    void impactColumnNamesShouldCarryTheUnitAndStayUnique() {
        assertThat(ImpactDataset.slug("Year(s)")).isEqualTo("year");
        assertThat(ImpactDataset.slug("kWh/cycle")).isEqualTo("kwh_cycle");
        assertThat(ImpactDataset.slug("%")).isEqualTo("percent");
        assertThat(ImpactDataset.slug("°")).isEmpty();
    }

    @Test
    void impactDatasetBelowTheRowThresholdShouldNotBlockGtinIsbnAndOtherImpactDatasets() throws Exception {
        VerticalConfig oven = verticalConfig("oven", "WARRANTY");
        VerticalConfig tv = verticalConfig("tv", "WARRANTY");
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven, tv));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L, 5L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L, 7L);
        List<Product> first = new ArrayList<>(IntStream.range(0, 10)
                .mapToObj(i -> impactProduct("123456789012" + i, "oven", "WARRANTY", "2", "eprel")).toList());
        first.add(impactProduct("2234567890120", "tv", "WARRANTY", "3", "eprel"));
        exportReturns(first.toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        DatasetManifest ovenBefore = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        String ovenZipSha = sha256(openDataConfig.impactZipFile("oven"));

        List<Product> second = new ArrayList<>(IntStream.range(0, 5)
                .mapToObj(i -> impactProduct("123456789012" + i, "oven", "WARRANTY", "2", "eprel")).toList());
        IntStream.range(0, 7).forEach(i -> second.add(impactProduct("223456789012" + i, "tv", "WARRANTY", "3", "eprel")));
        exportReturns(second.toArray(Product[]::new));

        assertThat(service.generateOpendata()).isTrue();

        // The refused impact dataset keeps its published version and stays listed, the others are refreshed.
        assertThat(sha256(openDataConfig.impactZipFile("oven"))).isEqualTo(ovenZipSha);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow()).isEqualTo(ovenBefore);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("tv")).orElseThrow().rows()).isEqualTo(7);
        // 11 GTIN rows in the first pass, 12 in the second: the GTIN file is really refreshed.
        assertThat(manifestStore.readDataset(openDataConfig.gtinManifestFile()).orElseThrow().rows()).isEqualTo(12);
        OpenDataManifest all = manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow();
        assertThat(all.datasets()).extracting(DatasetManifest::id)
                .containsExactlyInAnyOrder("gtin", "isbn", "impact-tv", "impact-all", "impact-oven");
        assertThat(all.datasets()).filteredOn(d -> d.id().equals("impact-oven")).containsExactly(ovenBefore);
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains("impact-oven").contains("Datasets not published");
        assertThat(service.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(meterRegistry.get("opendata.generation.runs").tag("outcome", "partial").counter().count()).isEqualTo(1);

        // GOU-2314: impact-all keeps the CSV still published for the refused dataset, and counts its carried rows.
        assertThat(impactAllEntries()).containsExactly("impact-oven.csv", "impact-tv.csv");
        assertThat(readZipLines(openDataConfig.impactZipFile("all"), "impact-oven.csv"))
                .hasSize(11).isEqualTo(readZipLines(openDataConfig.impactZipFile("oven"), "impact-oven.csv"));
        assertThat(readZipLines(openDataConfig.impactZipFile("all"), "impact-tv.csv")).hasSize(8);
        DatasetManifest global = manifestStore.readDataset(openDataConfig.impactManifestFile("all")).orElseThrow();
        assertThat(global.rows()).isEqualTo(17);
        assertThat(global.indexCount()).isEqualTo(17);
        assertThat(global.sha256()).isEqualTo(sha256(openDataConfig.impactZipFile("all")));
        assertThat(all.datasets()).filteredOn(d -> d.id().equals("impact-all")).containsExactly(global);
    }

    @Test
    void severalRefusedImpactDatasetsShouldAllStayInImpactAll() throws Exception {
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(verticalConfig("oven", "WARRANTY"),
                verticalConfig("tv", "WARRANTY"), verticalConfig("washer", "WARRANTY")));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L, 5L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(10L, 5L);
        when(productRepository.countItemsByVertical("washer")).thenReturn(1L, 2L);
        exportReturns(pass(10, 10, 1, 0));
        assertThat(service.generateOpendata()).isTrue();
        String tvZipSha = sha256(openDataConfig.impactZipFile("tv"));

        exportReturns(pass(5, 5, 2, 10));
        assertThat(service.generateOpendata()).isTrue();

        assertThat(service.status().error()).contains("impact-oven").contains("impact-tv").doesNotContain("impact-washer");
        assertThat(sha256(openDataConfig.impactZipFile("tv"))).isEqualTo(tvZipSha);
        assertThat(impactAllEntries()).containsExactly("impact-oven.csv", "impact-tv.csv", "impact-washer.csv");
        assertThat(readZipLines(openDataConfig.impactZipFile("all"), "impact-oven.csv")).hasSize(11);
        assertThat(readZipLines(openDataConfig.impactZipFile("all"), "impact-tv.csv")).hasSize(11);
        assertThat(readZipLines(openDataConfig.impactZipFile("all"), "impact-washer.csv")).hasSize(3);
        OpenDataManifest all = manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow();
        assertThat(all.datasets()).extracting(DatasetManifest::id).containsExactlyInAnyOrder("gtin", "isbn",
                "impact-oven", "impact-tv", "impact-washer", "impact-all");
        assertThat(all.datasets()).filteredOn(d -> d.id().equals("impact-all")).singleElement()
                .satisfies(global -> assertThat(global.rows()).isEqualTo(22));
        assertThat(meterRegistry.get("opendata.generation.runs").tag("outcome", "partial").counter().count()).isEqualTo(1);
    }

    @Test
    void everyImpactDatasetRefusedShouldKeepImpactAllListed() throws Exception {
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("oven", "WARRANTY"), verticalConfig("tv", "WARRANTY")));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L, 5L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(10L, 5L);
        exportReturns(pass(10, 10, 0, 0));
        assertThat(service.generateOpendata()).isTrue();
        DatasetManifest globalBefore = manifestStore.readDataset(openDataConfig.impactManifestFile("all")).orElseThrow();
        String globalZipSha = sha256(openDataConfig.impactZipFile("all"));

        exportReturns(pass(5, 5, 0, 10));
        assertThat(service.generateOpendata()).isTrue();

        assertThat(sha256(openDataConfig.impactZipFile("all"))).isEqualTo(globalZipSha);
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("all")).orElseThrow()).isEqualTo(globalBefore);
        OpenDataManifest all = manifestStore.readAll(openDataConfig.manifestFile()).orElseThrow();
        assertThat(all.datasets()).extracting(DatasetManifest::id)
                .containsExactlyInAnyOrder("gtin", "isbn", "impact-oven", "impact-tv", "impact-all");
        assertThat(all.datasets()).filteredOn(d -> d.id().equals("impact-all")).containsExactly(globalBefore);
        assertThat(service.status().error()).contains("impact-oven").contains("impact-tv");
    }

    @Test
    void refusedDatasetAfterAFailedPublicationShouldMatchWhatR2Serves() throws Exception {
        // Pass N-2 published on R2, pass N-1 refreshes oven locally but its publication fails, pass N refuses oven.
        openDataConfig.getPublication().setEnabled(true);
        InMemoryOpenDataStorage storage = new InMemoryOpenDataStorage();
        OpenDataPublisher publisher = new OpenDataPublisher(openDataConfig, meterRegistry, publication -> storage);
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher,
                verticalsConfigService);
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("oven", "WARRANTY"), verticalConfig("tv", "WARRANTY")));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L, 11L, 5L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L);

        exportReturns(pass(10, 1, 0, 0));
        assertThat(publishing.generateOpendata()).isTrue();
        assertThat(publisher.status().state()).isEqualTo(State.SUCCEEDED);

        storage.failUploadOf = ".staging/impact-tv.zip";
        exportReturns(pass(11, 1, 0, 0));
        assertThat(publishing.generateOpendata()).isTrue();
        assertThat(publisher.status().state()).isEqualTo(State.FAILED);
        DatasetManifest ovenLocal = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();
        assertThat(ovenLocal.rows()).isEqualTo(11);
        assertThat(sha256(storage.objects.get("impact-oven.zip").content())).isNotEqualTo(ovenLocal.sha256());

        storage.failUploadOf = null;
        exportReturns(pass(5, 1, 0, 7));
        assertThat(publishing.generateOpendata()).isTrue();

        assertThat(publishing.status().error()).contains("impact-oven");
        assertThat(publisher.status().state()).isEqualTo(State.SUCCEEDED);
        Path onlineFile = tempDir.resolve("online-manifest.json");
        Files.write(onlineFile, storage.objects.get("manifest.json").content());
        OpenDataManifest online = manifestStore.readAll(onlineFile.toFile()).orElseThrow();
        for (DatasetManifest dataset : online.datasets()) {
            assertThat(sha256(storage.objects.get(dataset.file()).content())).as(dataset.id()).isEqualTo(dataset.sha256());
        }
        assertThat(online.datasets()).filteredOn(d -> d.id().equals("impact-oven")).containsExactly(ovenLocal);
    }

    @Test
    void failedGenerationShouldNotHideAFailedPublication() {
        openDataConfig.getPublication().setEnabled(true);
        OpenDataPublisher publisher = new OpenDataPublisher(openDataConfig, meterRegistry, publication -> {
            throw new IllegalStateException("R2 unreachable");
        });
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher,
                verticalsConfigService);
        exportReturns(buildProduct("9781234567890", BarcodeType.ISBN_13), buildProduct("1234567890123", BarcodeType.GTIN_13));
        assertThat(publishing.generateOpendata()).isTrue();

        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenThrow(new IllegalStateException("ES down"));
        assertThat(publishing.generateOpendata()).isFalse();

        assertThat(publishing.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(publishing.health().getDetails())
                .containsEntry("error", "IllegalStateException: ES down")
                .containsEntry("publicationError", "IllegalStateException: R2 unreachable");
    }

    @Test
    void carriedDatasetsShouldBeHandedToThePublisher() throws Exception {
        OpenDataPublisher publisher = Mockito.mock(OpenDataPublisher.class);
        when(publisher.isEnabled()).thenReturn(true);
        lenient().when(publisher.status()).thenReturn(OpenDataPublicationStatus.idle());
        OpenDataService publishing = new OpenDataService(productRepository, openDataConfig, meterRegistry, publisher,
                verticalsConfigService);
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(List.of(verticalConfig("oven", "WARRANTY"), verticalConfig("tv", "WARRANTY")));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L, 5L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L);
        exportReturns(pass(10, 1, 0, 0));
        assertThat(publishing.generateOpendata()).isTrue();
        DatasetManifest ovenBefore = manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow();

        exportReturns(pass(5, 1, 0, 5));
        assertThat(publishing.generateOpendata()).isTrue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OpenDataPublisher.Dataset>> carried = ArgumentCaptor.forClass(List.class);
        verify(publisher, Mockito.times(2)).publish(any(), carried.capture(), any());
        assertThat(carried.getAllValues().get(0)).isEmpty();
        assertThat(carried.getValue()).singleElement().satisfies(dataset -> {
            assertThat(dataset.manifest()).isEqualTo(ovenBefore);
            assertThat(dataset.zipFile()).isEqualTo(openDataConfig.impactZipFile("oven").toPath());
            assertThat(dataset.manifestFile()).isEqualTo(openDataConfig.impactManifestFile("oven").toPath());
        });
    }

    /** Products of a pass: {@code oven}, {@code tv} and {@code washer} impact products, plus GTIN-only fillers. */
    private Product[] pass(int oven, int tv, int washer, int fillers) {
        List<Product> products = new ArrayList<>();
        IntStream.range(0, oven).forEach(i -> products.add(impactProduct(gtin(2, i), "oven", "WARRANTY", "2", "eprel")));
        IntStream.range(0, tv).forEach(i -> products.add(impactProduct(gtin(3, i), "tv", "WARRANTY", "3", "eprel")));
        IntStream.range(0, washer).forEach(i -> products.add(impactProduct(gtin(4, i), "washer", "WARRANTY", "1", "eprel")));
        IntStream.range(0, fillers).forEach(i -> products.add(buildProduct(gtin(5, i), BarcodeType.GTIN_13)));
        return products.toArray(Product[]::new);
    }

    private static String gtin(int prefix, int index) {
        return String.format(Locale.ROOT, "%d%012d", prefix, index);
    }

    private List<String> impactAllEntries() throws Exception {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(openDataConfig.impactZipFile("all"))) {
            return java.util.Collections.list(zip.entries()).stream().map(ZipEntry::getName).toList();
        }
    }

    @Test
    void impactNameShouldSkipCorruptedOfferNames() {
        Product product = impactProduct("1234567890123", "oven", "WARRANTY", "2", "eprel");
        product.setOfferNames(new HashSet<>(Set.of("P\u00BF\u00BAcheur", "bad \uFFFD", "Chapeau de p\u00EAcheur")));
        ImpactDataset impact = new ImpactDataset(verticalConfig("oven", "WARRANTY"), "https://nudger.fr");
        assertThat(impact.toRow(product)[3]).isEqualTo("Chapeau de p\u00EAcheur");

        product.setOfferNames(new HashSet<>(Set.of("V\u00BF\u00BFlo")));
        assertThat(impact.toRow(product)[3]).isEmpty();
    }

    @Test
    void impactSourceShouldBeEmptyWhenNoSourceCarriesThePublishedValue() {
        Product product = impactProduct("1234567890123", "oven", "WARRANTY", "2", "eprel");
        SourcedAttribute other = new SourcedAttribute();
        other.setDataSourcename("icecat.biz");
        other.setValue("5");
        product.getAttributes().getIndexed().get("WARRANTY").getSource().add(other);
        ImpactDataset impact = new ImpactDataset(verticalConfig("oven", "WARRANTY"), "https://nudger.fr");
        // Only the source with the published value is listed, never all the contributors.
        assertThat(impact.toRow(product)[10]).isEqualTo("eprel");

        product.getAttributes().getIndexed().get("WARRANTY").setValue("9");
        String[] row = impact.toRow(product);
        assertThat(row[9]).isEqualTo("9");
        assertThat(row[10]).isEmpty();
    }

    private VerticalConfig verticalConfig(String id, String... criteria) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setAvailableImpactScoreCriterias(new ArrayList<>(List.of(criteria)));
        List<AttributeConfig> attributes = new ArrayList<>();
        AttributeConfig warranty = new AttributeConfig();
        warranty.setKey("WARRANTY");
        Localisable<String, String> suffix = new Localisable<>();
        suffix.put("default", "Year(s)");
        warranty.setSuffix(suffix);
        Localisable<String, String> name = new Localisable<>();
        name.put("fr", "Durée de garantie");
        warranty.setName(name);
        attributes.add(warranty);
        config.setAttributesConfig(new AttributesConfig(attributes));
        return config;
    }

    /**
     * An oven vertical with a {@code v3} block and its frozen scale, built by hand so that its figures do not follow the
     * shipped scales. V2 rates the energy class, the warranty and the standby consumption. V3 leaves the standby
     * consumption and adds the yearly consumption, which sorts before the others; the yearly consumption does not apply
     * to a product whose raw attribute TYPE is OTHER. The brand counts for 0.2: the three criteria share 0.8, that is
     * 0.4 for the energy class, 0.2 for the warranty and 0.2 for the yearly consumption.
     *
     * @param methodologyVersion 3, or 2 for the same vertical with its {@code v3} block dormant
     */
    private VerticalConfig ovenWithVersion3Block(int methodologyVersion) {
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("CLASSE_ENERGY", 0.5, "WARRANTY", 0.3, "POWER_CONSUMPTION_OFF", 0.2)));
        v2.setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.2)));
        v2.setMinRealCriteriaCount(2);
        ImpactScoreV3Config v3 = new ImpactScoreV3Config();
        v3.setCriteriasPonderation(new HashMap<>(Map.of("ANNUAL_ENERGY", 0.25, "CLASSE_ENERGY", 0.5, "WARRANTY", 0.25)));
        v3.setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.2)));
        ImpactScoreNotApplicableRule rule = new ImpactScoreNotApplicableRule();
        rule.setCriterion("ANNUAL_ENERGY");
        rule.setAttribute("TYPE");
        rule.setValues(List.of("OTHER"));
        v3.setNotApplicable(List.of(rule));
        ImpactScoreScale scale = new ImpactScoreScale();
        scale.setLowValueRule(ImpactScoreLowValueRule.P25);
        Map.of("ANNUAL_ENERGY", 1.5, "CLASSE_ENERGY", 2.0, "WARRANTY", 1.0).forEach((key, lowValue) -> {
            ImpactScoreScale.Criterion bounds = new ImpactScoreScale.Criterion();
            bounds.setMin(0.0);
            bounds.setMax(10.0);
            bounds.setLowValue(lowValue);
            scale.getCriteria().put(key, bounds);
        });
        ImpactScoreConfig impactScore = new ImpactScoreConfig();
        impactScore.setMethodologyVersion(methodologyVersion);
        impactScore.setV2(v2);
        impactScore.setV3(v3);
        impactScore.setBrandCriteriaEnabled(true);
        impactScore.setScale(scale);
        impactScore.refreshScaleRevision(null);
        VerticalConfig config = verticalConfig("oven", "WARRANTY");
        config.setImpactScoreConfig(impactScore);
        return config;
    }

    /**
     * Seven ovens as a batch in version 3 leaves them, in the order of their GTIN: rated with a criterion that does not
     * apply and an unknown one, not rated, excluded, still assessed in version 2, rated on another scale, rated before
     * its type changed, rated without rank. Each stored score is the published formula, written out.
     *
     * @param config the configuration of {@link #ovenWithVersion3Block(int)} in version 3
     */
    private Product[] storedOvens(ImpactScoreConfig config) {
        Product rated = impactProduct("1234567890001", "oven", "CLASSE_ENERGY", "A", "eprel");
        rawAttribute(rated, "TYPE", "OTHER");
        relative(rated, "CLASSE_ENERGY", 3.123456789);
        relative(rated, "BRAND_RELIABILITY", 3.0);
        relative(rated, "ANNUAL_ENERGY", 1.0);
        // Energy class, warranty at its low value, brand; the yearly consumption does not apply
        rate(rated, config, 4 * (0.4 * 3.123456789 + 0.2 * 1.0 + 0.2 * 3.0) / 0.8, 0.4 / 0.6, 1, "CLASSE_ENERGY");

        Product notRated = storedOven("1234567890002", "BUILT_IN");
        relative(notRated, "WARRANTY", 2.0);
        ImpactScoreMeta few = assessment(config);
        few.setStatus(ImpactScoreMeta.Status.NOT_RATED.name());
        few.setNotRatedReason(ImpactScoreMeta.NotRatedReason.FEW_CRITERIA.name());
        few.setRealWeightCoverage(0.25);
        few.setRealCriteria(List.of("WARRANTY"));
        notRated.setImpactScoreMeta(few);
        notRated.setRanking(new EcoScoreRanking());

        Product excluded = storedOven("1234567890003", "BUILT_IN");

        Product version2 = storedOven("1234567890004", "BUILT_IN");
        relative(version2, "CLASSE_ENERGY", 4.0);
        relative(version2, "WARRANTY", 2.0);
        rate(version2, config, 11.0, 1.0, 2, "CLASSE_ENERGY", "WARRANTY");
        version2.ecoscore().getMetadatas().clear();
        version2.getImpactScoreMeta().setMethodologyVersion(2);
        version2.getImpactScoreMeta().setMethodologyRevision("0a0a0a0a");

        Product otherScale = storedOven("1234567890005", "BUILT_IN");
        relative(otherScale, "CLASSE_ENERGY", 4.0);
        relative(otherScale, "WARRANTY", 2.0);
        rate(otherScale, config, 4 * (0.4 * 4.0 + 0.2 * 2.0 + 0.2 * 1.5) / 0.8, 0.6 / 0.8, 2, "CLASSE_ENERGY", "WARRANTY");
        otherScale.ecoscore().getMetadatas().put(ImpactScoreScale.REVISION_METADATA, "0123abcd");

        Product changed = storedOven("1234567890006", "BUILT_IN");
        relative(changed, "CLASSE_ENERGY", 4.0);
        relative(changed, "WARRANTY", 2.0);
        relative(changed, "ANNUAL_ENERGY", 1.0);
        // Scored when its type was OTHER: without the yearly consumption
        rate(changed, config, 4 * (0.4 * 4.0 + 0.2 * 2.0) / 0.6, 1.0, 2, "CLASSE_ENERGY", "WARRANTY");

        Product unranked = storedOven("1234567890007", "BUILT_IN");
        relative(unranked, "CLASSE_ENERGY", 5.0);
        relative(unranked, "WARRANTY", 5.0);
        relative(unranked, "ANNUAL_ENERGY", 5.0);
        rate(unranked, config, 4 * (0.4 * 5.0 + 0.2 * 5.0 + 0.2 * 5.0) / 0.8, 1.0, 0, "ANNUAL_ENERGY", "CLASSE_ENERGY", "WARRANTY");
        return new Product[] {rated, notRated, excluded, version2, otherScale, changed, unranked};
    }

    private File scaleFile(String vertical) {
        return new File(openDataConfig.impactManifestFile(vertical).getParentFile(), "impact-" + vertical + "-scale.json");
    }

    /** An oven with offers as a batch in version 3 leaves it: rated 11, its three criteria known, no brand note. */
    private Product ratedOven(String gtin, ImpactScoreConfig config) {
        Product product = storedOven(gtin, "BUILT_IN");
        relative(product, "CLASSE_ENERGY", 4.0);
        relative(product, "WARRANTY", 2.0);
        relative(product, "ANNUAL_ENERGY", 1.0);
        rate(product, config, 4 * (0.4 * 4.0 + 0.2 * 2.0 + 0.2 * 1.0) / 0.8, 1.0, 1, "ANNUAL_ENERGY", "CLASSE_ENERGY", "WARRANTY");
        return product;
    }

    /** The same oven as a batch that scores the products without offers leaves one: rated, without a rank. */
    private Product ratedOvenWithoutOffers(String gtin, ImpactScoreConfig config) {
        Product product = ratedOven(gtin, config);
        product.setOffersCount(0);
        product.setRanking(new EcoScoreRanking());
        return product;
    }

    /** The same oven as a batch in version 2 left it: rated, by another methodology and without scale. */
    private Product version2Oven(String gtin, ImpactScoreConfig config) {
        Product product = ratedOven(gtin, config);
        product.ecoscore().getMetadatas().clear();
        product.getImpactScoreMeta().setMethodologyVersion(2);
        product.getImpactScoreMeta().setMethodologyRevision("0a0a0a0a");
        return product;
    }

    /** An oven a batch in version 3 did not rate: one known criterion. */
    private Product notRatedOven(String gtin, ImpactScoreConfig config) {
        Product product = storedOven(gtin, "BUILT_IN");
        relative(product, "WARRANTY", 2.0);
        ImpactScoreMeta few = assessment(config);
        few.setStatus(ImpactScoreMeta.Status.NOT_RATED.name());
        few.setNotRatedReason(ImpactScoreMeta.NotRatedReason.FEW_CRITERIA.name());
        few.setRealWeightCoverage(0.25);
        few.setRealCriteria(List.of("WARRANTY"));
        product.setImpactScoreMeta(few);
        product.setRanking(new EcoScoreRanking());
        return product;
    }

    private Product storedOven(String gtin, String type) {
        Product product = impactProduct(gtin, "oven", "WARRANTY", "2", "eprel");
        rawAttribute(product, "TYPE", type);
        return product;
    }

    private static void rawAttribute(Product product, String name, String value) {
        ProductAttribute attribute = new ProductAttribute();
        attribute.setName(name);
        attribute.setValue(value);
        product.getAttributes().getAll().put(name, attribute);
    }

    private static void relative(Product product, String criterion, double note) {
        Score score = new Score(criterion, note);
        score.setRelativ(new Cardinality());
        score.getRelativ().setValue(note);
        product.getScores().put(criterion, score);
    }

    private static ImpactScoreMeta assessment(ImpactScoreConfig config) {
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(3);
        meta.setMethodologyRevision(config.getMethodologyRevision());
        meta.setScoredAt(Instant.parse("2027-01-02T03:04:05Z").toEpochMilli());
        return meta;
    }

    /**
     * Stores a score as the batch does: the score with the revision of its scale, the assessment with its known
     * criteria, the rank.
     */
    private static void rate(Product product, ImpactScoreConfig config, double score, double coverage, int position,
            String... known) {
        Score impactScore = new Score(Product.ECOSCORE_NAME, score);
        impactScore.getMetadatas().put(ImpactScoreScale.REVISION_METADATA, config.getScaleRevision());
        product.getScores().put(Product.ECOSCORE_NAME, impactScore);
        ImpactScoreMeta meta = assessment(config);
        meta.setStatus(ImpactScoreMeta.Status.RATED.name());
        meta.setRealWeightCoverage(coverage);
        meta.setRealCriteria(List.of(known));
        meta.setRealCriteriaCount(known.length);
        product.setImpactScoreMeta(meta);
        EcoScoreRanking ranking = new EcoScoreRanking();
        if (position > 0) {
            ranking.setGlobalPosition(position);
            ranking.setGlobalCount(3);
        }
        product.setRanking(ranking);
    }

    /** The columns an oven of {@link #storedOvens} published before version 3, with the given criteria cells. */
    private static String published(String gtin, String criteria) {
        return gtin + ",TestBrand,ModelX,short name,oven,https://nudger.fr/slug-" + gtin + ",,3,2024-01-01T00:00:00Z,"
                + criteria;
    }

    /**
     * The impact pass returns each product as Elasticsearch does for the fields it asked for: what the pass does not
     * project is not there to be read.
     */
    private void exportReturnsAsRead(Product... products) {
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenReturn(Stream.of(products));
        when(productRepository.exportAllInVerticalsAdaptive(anyCollection(), any(String[].class), anyInt(), any(ExportReadReport.class)))
                .thenAnswer(invocation -> {
                    List<String> fields = List.of(invocation.<String[]>getArgument(1));
                    return Stream.of(products).map(product -> PRODUCT_JSON.treeToValue(ImpactDatasetProjectionTest
                            .project(PRODUCT_JSON.valueToTree(product), fields), Product.class));
                });
    }

    private static String reference(String name) throws Exception {
        try (InputStream input = OpenDataServiceTest.class.getResourceAsStream("/reference-without-impact-score/" + name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** A manifest without what changes at each pass: the date, and the size and the digest of the zips. */
    private static String withoutZipFacts(String manifest) {
        return manifest.replaceAll("\"generatedAt\"\\s*:\\s*\"[^\"]*\"", "\"generatedAt\":\"-\"")
                .replaceAll("\"sha256\"\\s*:\\s*\"[0-9a-f]{64}\"", "\"sha256\":\"-\"")
                .replaceAll("\"bytes\"\\s*:\\s*\\d+", "\"bytes\":0");
    }

    private VerticalConfig withAttribute(VerticalConfig config, String key, String unit, String label) {
        AttributeConfig attribute = new AttributeConfig();
        attribute.setKey(key);
        Localisable<String, String> suffix = new Localisable<>();
        suffix.put("default", unit);
        attribute.setSuffix(suffix);
        Localisable<String, String> name = new Localisable<>();
        name.put("fr", label);
        attribute.setName(name);
        List<AttributeConfig> attributes = new ArrayList<>(config.getAttributesConfig().getConfigs());
        attributes.add(attribute);
        config.setAttributesConfig(new AttributesConfig(attributes));
        return config;
    }

    /**
     * A first pass publishes impact-oven with 10 rows and impact-tv with 1; the export then returns 5 oven products and
     * 6 tv products, so that only impact-oven drops (GTIN stays at 11 rows).
     */
    private void firstOvenPassThenFiveRows() throws Exception {
        VerticalConfig oven = verticalConfig("oven", "WARRANTY");
        VerticalConfig tv = verticalConfig("tv", "WARRANTY");
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(oven, tv));
        when(productRepository.countItemsByBarcodeType(any(BarcodeType[].class))).thenReturn(0L);
        when(productRepository.countItemsByVertical("oven")).thenReturn(10L, 5L);
        when(productRepository.countItemsByVertical("tv")).thenReturn(1L, 6L);
        List<Product> first = new ArrayList<>(IntStream.range(0, 10)
                .mapToObj(i -> impactProduct("123456789012" + i, "oven", "WARRANTY", "2", "eprel")).toList());
        first.add(impactProduct("2234567890120", "tv", "WARRANTY", "3", "eprel"));
        exportReturns(first.toArray(Product[]::new));
        assertThat(service.generateOpendata()).isTrue();
        assertThat(manifestStore.readDataset(openDataConfig.impactManifestFile("oven")).orElseThrow().rows()).isEqualTo(10);

        List<Product> second = new ArrayList<>(IntStream.range(0, 5)
                .mapToObj(i -> impactProduct("123456789012" + i, "oven", "WARRANTY", "2", "eprel")).toList());
        IntStream.range(0, 6).forEach(i -> second.add(impactProduct("223456789012" + i, "tv", "WARRANTY", "3", "eprel")));
        exportReturns(second.toArray(Product[]::new));
    }

    private Product impactProduct(String gtin, String vertical, String key, String value, String datasource) {
        Product product = buildProduct(gtin, BarcodeType.GTIN_13);
        product.setVertical(vertical);
        Localisable<String, String> url = new Localisable<>();
        url.put("fr", "slug-" + gtin);
        product.getNames().setUrl(url);
        if (key != null) {
            IndexedAttribute attribute = new IndexedAttribute(key, value);
            SourcedAttribute source = new SourcedAttribute();
            source.setDataSourcename(datasource);
            source.setValue(value);
            attribute.getSource().add(source);
            product.getAttributes().getIndexed().put(key, attribute);
        }
        return product;
    }

    private void assertFailureVisible(String error) {
        assertThat(service.status().state()).isEqualTo(State.FAILED);
        assertThat(service.status().error()).contains(error);
        assertThat(service.health().getStatus()).isEqualTo(Status.DOWN);
        assertThat(service.health().getDetails()).containsEntry("state", "FAILED");
        assertThat(meterRegistry.get("opendata.generation.runs").tag("outcome", "failure").counter().count()).isEqualTo(1);
        assertThat(meterRegistry.get("opendata.generation.failed").gauge().value()).isEqualTo(1);
    }

    /**
     * Main pass: every product. Impact pass: the products of the requested verticals, as the {@code terms} query does.
     */
    private void exportReturns(Product... products) {
        when(productRepository.exportAllAdaptive(any(String[].class), anyInt(), any(ExportReadReport.class))).thenReturn(Stream.of(products));
        lenient().when(productRepository.exportAllInVerticalsAdaptive(anyCollection(), any(String[].class), anyInt(), any(ExportReadReport.class)))
                .thenAnswer(invocation -> {
                    Collection<String> verticals = invocation.getArgument(0);
                    return Stream.of(products).filter(product -> verticals.contains(product.getVertical()));
                });
    }

    private Snapshot snapshot() throws Exception {
        return new Snapshot(read(openDataConfig.gtinZipFile()), read(openDataConfig.isbnZipFile()),
                read(openDataConfig.gtinManifestFile()), read(openDataConfig.isbnManifestFile()),
                read(openDataConfig.manifestFile()));
    }

    private static String read(File file) throws Exception {
        return file.exists() ? HexFormat.of().formatHex(Files.readAllBytes(file.toPath())) : null;
    }

    private record Snapshot(String gtinZip, String isbnZip, String gtinManifest, String isbnManifest, String manifest) {
    }

    private static String sha256(File file) throws Exception {
        return sha256(Files.readAllBytes(file.toPath()));
    }

    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private String[] invokeMapper(String methodName, Product product) throws Exception {
        Method method = OpenDataService.class.getDeclaredMethod(methodName, Product.class);
        method.setAccessible(true);
        return (String[]) method.invoke(service, product);
    }

    private Product buildProduct(String gtin, BarcodeType barcodeType) {
        Product product = new Product();
        product.setId(Long.parseLong(gtin));
        product.setOffersCount(3);
        product.setLastChange(Instant.parse("2024-01-01T00:00:00Z").toEpochMilli());
        product.setOfferNames(new HashSet<>(Set.of("short name", "a longer offer name")));
        product.setDatasourceCategories(new HashSet<>(Set.of("electronics", "gaming")));
        product.setSources(new java.util.TreeSet<>(Set.of("rakuten.com", "eprel")));

        ProductAttributes attributes = new ProductAttributes();
        attributes.addReferentielAttribute(ReferentielKey.BRAND, "TestBrand");
        attributes.addReferentielAttribute(ReferentielKey.MODEL, "ModelX");
        addIndexedAttribute(attributes, "EDITEUR", "Test Editor");
        addIndexedAttribute(attributes, "FORMAT", "Broché");
        addIndexedAttribute(attributes, "NB DE PAGES", "320");
        addIndexedAttribute(attributes, "SOUSCATEGORIE", "SousCat1");
        addIndexedAttribute(attributes, "SOUSCATEGORIE2", "SousCat2");
        product.setAttributes(attributes);

        AggregatedPrice aggregatedPrice = new AggregatedPrice();
        aggregatedPrice.setPrice(42.42d);
        aggregatedPrice.setCompensation(0.5d);
        aggregatedPrice.setCurrency(Currency.EUR);

        AggregatedPrices aggregatedPrices = new AggregatedPrices();
        aggregatedPrices.setMinPrice(aggregatedPrice);
        product.setPrice(aggregatedPrices);

        GtinInfo gtinInfo = new GtinInfo();
        gtinInfo.setCountry("FR");
        gtinInfo.setUpcType(barcodeType);
        product.setGtinInfos(gtinInfo);

        return product;
    }

    private void addIndexedAttribute(ProductAttributes attributes, String key, String value) {
        attributes.getIndexed().put(key, new IndexedAttribute(key, value));
    }

    private List<String> readZipLines(File file, String entryName) throws Exception {
        try (ZipInputStream inputStream = new ZipInputStream(new FileInputStream(file))) {
            ZipEntry entry;
            while ((entry = inputStream.getNextEntry()) != null) {
                if (entryName.equals(entry.getName())) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
                        List<String> lines = new ArrayList<>();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            lines.add(line);
                        }
                        return lines;
                    }
                }
            }
        }
        throw new IllegalStateException("Unable to locate entry " + entryName + " in " + file);
    }
}
