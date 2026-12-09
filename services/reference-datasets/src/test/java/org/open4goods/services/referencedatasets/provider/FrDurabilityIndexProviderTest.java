package org.open4goods.services.referencedatasets.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.open4goods.services.referencedatasets.provider.FrDurabilityIndexProvider.DURABILITY_INDEX;
import static org.open4goods.services.referencedatasets.provider.FrDurabilityIndexProvider.DURABILITY_INDEX_RELIABILITY;
import static org.open4goods.services.referencedatasets.provider.FrDurabilityIndexProvider.DURABILITY_INDEX_REPAIRABILITY;
import static org.open4goods.services.referencedatasets.provider.FrDurabilityIndexProvider.MIN_SPARE_PARTS_YEARS;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.service.ReferenceGtinService;

/**
 * Reads 23 lines taken from the consolidated files of 2026-11-29 (13 TV, 10 washing machines),
 * plan 01 section 8.
 */
class FrDurabilityIndexProviderTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fr-indice-durabilite");

    @TempDir
    Path tmp;

    private final FrDurabilityIndexProvider provider = new FrDurabilityIndexProvider(null, new BarcodeValidationService());

    @Test
    void readsBothFilesKeepsTheLatestLinePerModelAndCountsTheRun() throws IOException {
        ReferenceImportReport report = new ReferenceImportReport(provider.id());
        Map<String, ReferenceRecord> records = readByModelId(FIXTURE, report);

        assertThat(report.getLinesRead()).isEqualTo(23);
        // 2 duplicated TV models, 1 washing machine code published 4 times
        assertThat(report.getDuplicatesArbitrated()).isEqualTo(5);
        assertThat(records).hasSize(18);
        // Sony XR-65X95L and Indesit MTWE71484WFR publish a code with a wrong check digit
        assertThat(report.getRejected()).containsExactly(Map.entry(ReferenceImportReport.REJECTED_INVALID_GTIN, 2L));
        assertThat(report.getValidGtins()).isEqualTo(11);
    }

    @Test
    void validGtinCarriesTheCleanedModelAndAllAttributes() throws IOException {
        ReferenceRecord record = readByModelId(FIXTURE, report()).get("3497670194264");

        assertThat(record.sourceRecordId()).isEqualTo("276b4ff8-c61a-4621-98a0-016f4c653a94:3497670194264");
        assertThat(record.gtins()).containsExactly("3497670194264");
        assertThat(record.models()).containsExactly("HI32T01HD-EL");
        // own-brand retailer: no usable brand
        assertThat(record.brand()).isNull();
        assertThat(record.category()).isEqualTo("tv");
        assertThat(record.attributes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                DURABILITY_INDEX, "6.24981060606061",
                DURABILITY_INDEX_REPAIRABILITY, "6.23712121212121",
                DURABILITY_INDEX_RELIABILITY, "6.2625",
                MIN_SPARE_PARTS_YEARS, "11"));
        assertThat(record.recordUrl()).startsWith("https://file.electrodepot.fr/TV/10019426_HI32T01HD");
        assertThat(record.sourceUpdatedAt()).isEqualTo(Instant.parse("2026-11-20T15:26:33.886Z"));
        assertThat(record.payload()).containsEntry("date_calcul", "2026-11-20")
                .containsEntry("datagouv_dataset_id", "67d84aeda4e9e6cb51e4686b");
    }

    @Test
    void wrongCheckDigitAndCommercialReferencesGiveModelsOnly() throws IOException {
        Map<String, ReferenceRecord> records = readByModelId(FIXTURE, report());

        ReferenceRecord sony = records.get("4548636151246");
        assertThat(sony.gtins()).isEmpty();
        assertThat(sony.models()).containsExactly("XR-65X95L");
        assertThat(sony.brand()).isEqualTo("SONY");

        ReferenceRecord indesit = records.get("869991643680");
        assertThat(indesit.gtins()).isEmpty();
        assertThat(indesit.models()).containsExactly("MTWE71484WFR");

        ReferenceRecord samsung = records.get("TQ75QN80FAUXXC");
        assertThat(samsung.gtins()).isEmpty();
        assertThat(samsung.models()).containsExactly("TQ75QN80FAUXXC");
        assertThat(samsung.sourceRecordId()).isEqualTo("7614f987-e0c7-4af6-82eb-422b1aa8f9e3:TQ75QN80FAUXXC");

        assertThat(records.get("ES_NFA612BWNA_FR").models()).containsExactly("ES_NFA612BWNA");
        assertThat(records.get("40FHD036").brand()).as("own-brand retailer").isNull();
        assertThat(records.get("40FHD036").models()).containsExactly("40FHD036");
    }

    @Test
    void duplicateKeepsTheMostRecentComputation() throws IOException {
        Map<String, ReferenceRecord> records = readByModelId(FIXTURE, report());

        assertThat(records.get("3497670184050").models()).containsExactly("ED40T03FHD-RE");
        // same date_calcul and last_modified order: 2025-03-13 wins over 2025-03-06
        assertThat(records.get("TQ75QN80FAUXXC").attributes())
                .containsEntry(DURABILITY_INDEX_REPAIRABILITY, "8.48371212121212");
        assertThat(records.get("3017600212907").models()).containsExactly("TLL128WA");
    }

    @Test
    void producerNamesResolveToBrandsAndCellsAreCleaned() throws IOException {
        Map<String, ReferenceRecord> records = readByModelId(FIXTURE, report());

        assertThat(records.get("5025232983025").brand()).isEqualTo("PANASONIC");
        assertThat(records.get("3665257668983").brand()).as("tabs trimmed").isEqualTo("Qilive");
        assertThat(records.get("3701542103033").models()).as("tabs trimmed").containsExactly("CELED65SGQLD24B6");

        ReferenceRecord haier = records.get("8059019118901");
        assertThat(haier.brand()).isEqualTo("HAIER");
        assertThat(haier.models()).containsExactly("THASN276TM7-S");
        assertThat(haier.category()).isEqualTo("washing-machine");
        assertThat(haier.attributes()).containsEntry(MIN_SPARE_PARTS_YEARS, "15");

        ReferenceRecord miele = records.get("4002516875048");
        assertThat(miele.brand()).isEqualTo("MIELE");
        assertThat(miele.models()).containsExactly("WEG 885 WCS");
    }

    @Test
    void emptyScoringTableUrlFallsBackToTheProducerDatasetPage() throws IOException {
        Map<String, ReferenceRecord> records = readByModelId(FIXTURE, report());

        assertThat(records.get("3701542103033").recordUrl())
                .isEqualTo("https://www.data.gouv.fr/datasets/682ed2dd71f35f145e1614fc");
        assertThat(records.get("8059019021669").recordUrl())
                .isEqualTo("https://www.data.gouv.fr/datasets/67d44a4bfe528e76730a4916");
    }

    @Test
    void missingProducerDatasetFallsBackToThePageOfTheLineDataset() throws IOException {
        Path file = tmp.resolve("lave-linge.csv");
        String csv = Files.readString(FIXTURE.resolve("lave-linge.csv"), StandardCharsets.UTF_8)
                .replace(",67d44a4bfe528e76730a4916,", ",,");
        Files.writeString(file, csv, StandardCharsets.UTF_8);

        assertThat(readByModelId(file, report()).get("8059019021669").recordUrl())
                .isEqualTo("https://www.data.gouv.fr/datasets/67f62e8693c5c74265692d64");
    }

    @Test
    void sparePartsMinimumIsMissingWhenNoDurationOrAnUpperBoundOnly() throws IOException {
        Map<String, ReferenceRecord> records = readByModelId(FIXTURE, report());

        // Continental Edison publishes no duration, Strong publishes "<7"
        assertThat(records.get("3701542103033").attributes()).doesNotContainKey(MIN_SPARE_PARTS_YEARS);
        assertThat(records.get("9120137872972").attributes()).doesNotContainKey(MIN_SPARE_PARTS_YEARS)
                .containsKey(DURABILITY_INDEX);
        // "7" and ">11": minimum 7
        assertThat(records.get("4548736182875").attributes()).containsEntry(MIN_SPARE_PARTS_YEARS, "7");
        // ">11" everywhere but the external power supply "Non disponible": optional part, minimum 11 (GOU-4078)
        assertThat(records.get("3497670194264").attributes()).containsEntry(MIN_SPARE_PARTS_YEARS, "11");
        // ">11" everywhere but the panel "Non disponible": no duration guaranteed for every part (GOU-4078)
        assertThat(records.get("40FHD036").attributes()).doesNotContainKey(MIN_SPARE_PARTS_YEARS)
                .containsKey(DURABILITY_INDEX);
    }

    @Test
    void sparePartsMinimumRule() {
        String part = "nb_annees_disponibilite_piece_detachee_";

        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(
                Map.of(part + "1_producteur", ">11", part + "5_producteur", "Non disponible"))).isEmpty();
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(
                Map.of(part + "1_producteur", ">11", part + "5_producteur", " non DISPONIBLE "))).isEmpty();
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(
                Map.of(part + "1_producteur", ">11", part + "2_producteur", ""))).contains("11");
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(
                Map.of(part + "1_producteur", "7", part + "2_producteur", ">11"))).contains("7");
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(Map.of(part + "1_producteur", "<7"))).isEmpty();
    }

    @Test
    void sparePartsMinimumIgnoresANonAvailableOptionalPart() {
        String years = "nb_annees_disponibilite_piece_detachee_";
        String name = "nom_piece_detachee_";

        // TV: external power supply, most models have an internal one
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(Map.of(
                name + "1_producteur", "Barre LED", years + "1_producteur", ">11",
                name + "2_producteur", "Sources d'alimentation externes", years + "2_producteur", "Non disponible",
                name + "3_producteur", "Dalle", years + "3_producteur", ">11"))).contains("11");
        // washing machine: software is not a physical part, accents and case folded
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(Map.of(
                name + "1_consommateur", "Tambour", years + "1_consommateur", ">15",
                name + "15_consommateur", "LOGICIELS et micrologiciels, y compris de réinitialisation",
                years + "15_consommateur", "Non disponible"))).contains("15");
        // Proline PRO32M10FR: panel and connectors "Non disponible", external supply blank
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(Map.of(
                name + "1_producteur", "Barre LED", years + "1_producteur", ">11",
                name + "2_producteur", "Sources d'alimentation externes",
                name + "5_producteur", "Dalle", years + "5_producteur", "Non disponible",
                name + "11_producteur", "Connecteurs pour connecter les équipements externes",
                years + "11_producteur", "Non disponible"))).isEmpty();
        // unnamed part: prudent, minimum unknown
        assertThat(AbstractDataGouvConsolidationProvider.minSparePartsYears(Map.of(
                years + "1_producteur", ">11", years + "2_producteur", "Non disponible"))).isEmpty();
    }

    @Test
    void scoresOutsideTheScaleAreCountedAndNotEmitted() throws IOException {
        Path file = tmp.resolve("televiseur.csv");
        String csv = Files.readString(FIXTURE.resolve("televiseur.csv"), StandardCharsets.UTF_8)
                .replace("6.24981060606061", "12.5")
                .replace("6.93116883116883", "n/a");
        Files.writeString(file, csv, StandardCharsets.UTF_8);
        ReferenceImportReport report = report();

        Map<String, ReferenceRecord> records = readByModelId(file, report);

        assertThat(records.get("3497670194264").attributes()).doesNotContainKey(DURABILITY_INDEX)
                .containsKey(DURABILITY_INDEX_RELIABILITY);
        assertThat(records.get("4548736182875").attributes()).doesNotContainKey(DURABILITY_INDEX_REPAIRABILITY)
                .containsKey(DURABILITY_INDEX);
        assertThat(report.getRejected())
                .containsEntry(AbstractDataGouvConsolidationProvider.REJECTED_SCORE_OUT_OF_RANGE, 1L)
                .containsEntry(AbstractDataGouvConsolidationProvider.REJECTED_INVALID_SCORE, 2L);
    }

    @Test
    void unknownCategoryIsRejected() throws IOException {
        Path file = tmp.resolve("televiseur.csv");
        String csv = Files.readString(FIXTURE.resolve("televiseur.csv"), StandardCharsets.UTF_8)
                .replaceFirst("Téléviseur", "Réfrigérateur");
        Files.writeString(file, csv, StandardCharsets.UTF_8);
        ReferenceImportReport report = report();

        assertThat(readByModelId(file, report)).hasSize(10).doesNotContainKey("3497670194264");
        assertThat(report.getRejected()).containsEntry(AbstractDataGouvConsolidationProvider.REJECTED_UNKNOWN_CATEGORY, 1L);
    }

    @Test
    void resolvesTheStableResourceUrl() throws IOException {
        FrDurabilityIndexProvider stub = stubApi(datasetId -> datasetJson(
                datasetId.equals(FrDurabilityIndexProvider.TV.datasetId())
                        ? FrDurabilityIndexProvider.TV
                        : FrDurabilityIndexProvider.WASHING_MACHINE,
                null));

        assertThat(stub.resolveDownloadUrls()).containsExactly(
                URI.create("https://www.data.gouv.fr/api/1/datasets/r/3df7e799-cba8-4f74-b33c-6d9db9b6361e"),
                URI.create("https://www.data.gouv.fr/api/1/datasets/r/53b4d56e-5e23-4e52-9527-9921ef1934d0"));
    }

    @Test
    void fallsBackOnTheLatestConsolidationWhenTheResourceIsGone() throws IOException {
        FrDurabilityIndexProvider stub = stubApi(datasetId -> datasetJson(FrDurabilityIndexProvider.TV, "new-resource"));

        assertThat(stub.resolveDownloadUrl(FrDurabilityIndexProvider.TV))
                .isEqualTo(URI.create("https://www.data.gouv.fr/api/1/datasets/r/new-resource"));
    }

    @Test
    void keepsTheStableUrlWhenTheApiIsUnreachable() throws IOException {
        FrDurabilityIndexProvider stub = stubApi(datasetId -> {
            throw new IllegalStateException("HTTP 503");
        });

        assertThat(stub.resolveDownloadUrl(FrDurabilityIndexProvider.TV)).isEqualTo(FrDurabilityIndexProvider.TV.stableUrl());
    }

    @Test
    void failsWhenTheApiListsNoConsolidation() {
        FrDurabilityIndexProvider stub = stubApi(datasetId -> "{\"resources\":[]}");

        assertThatThrownBy(() -> stub.resolveDownloadUrl(FrDurabilityIndexProvider.TV)).isInstanceOf(IOException.class);
    }

    @Test
    void cleansModelsAndBrandKeys() {
        assertThat(AbstractDataGouvConsolidationProvider.cleanModel("10017726_ED50QT01FHD-RE")).isEqualTo("ED50QT01FHD-RE");
        assertThat(AbstractDataGouvConsolidationProvider.cleanModel("ES_NFA814TWA")).isEqualTo("ES_NFA814TWA");
        assertThat(AbstractDataGouvConsolidationProvider.cleanModel("K-55A65/P")).isEqualTo("K-55A65/P");
        assertThat(AbstractDataGouvConsolidationProvider.cleanModel("LLV44W code 8012095")).isEqualTo("LLV44W");
        assertThat(AbstractDataGouvConsolidationProvider.cleanModel("Lave_Linge_Top_LT610-L2b_code modele 8011220"))
                .isEqualTo("Lave_Linge_Top_LT610-L2b");
        assertThat(AbstractDataGouvConsolidationProvider.cleanCell(" Lave-linge ŕ  hublot\t")).isEqualTo("Lave-linge à hublot");
        assertThat(AbstractDataGouvConsolidationProvider.cleanCell("\t ")).isNull();
        assertThat(AbstractDataGouvConsolidationProvider.brandKey("Miele & Cie. KG"))
                .isEqualTo(AbstractDataGouvConsolidationProvider.brandKey("MIELE CIE KG"));
    }

    @Test
    void tablesMayReadFieldsSetInTheSubclassConstructor() throws IOException {
        FieldBackedProvider subclass = new FieldBackedProvider(Map.of("Lave-linge", "laundry"), "SHARP");
        ReferenceImportReport report = new ReferenceImportReport(subclass.id());

        Map<String, ReferenceRecord> records;
        try (Stream<ReferenceRecord> stream = subclass.read(FIXTURE.resolve("lave-linge.csv"), report)) {
            records = stream.collect(Collectors.toMap(ReferenceRecord::sourceRecordId, Function.identity()));
        }

        assertThat(records).hasSize(7);
        assertThat(records.values()).allSatisfy(r -> assertThat(r.category()).isEqualTo("laundry"));
        // SHARP is a retailer of this subclass only: no usable brand
        assertThat(records.get("ES_NFA814TWA").brand()).isNull();
        assertThat(records.get("869991643680").brand()).isEqualTo("INDESIT");
        assertThat(report.getRejected()).doesNotContainKey(AbstractDataGouvConsolidationProvider.REJECTED_UNKNOWN_CATEGORY);
    }

    /** Subclass whose tables come from its own constructor, as a repairability provider may. */
    private static final class FieldBackedProvider extends AbstractDataGouvConsolidationProvider {

        private final Map<String, String> categories;
        private final Set<String> retailers;

        FieldBackedProvider(Map<String, String> categories, String retailer) {
            super(null, new ReferenceGtinService(new BarcodeValidationService()));
            this.categories = categories;
            this.retailers = Set.of(retailer);
        }

        @Override
        public String id() {
            return "field-backed";
        }

        @Override
        protected List<DataGouvDataset> datasets() {
            return List.of(FrDurabilityIndexProvider.WASHING_MACHINE);
        }

        @Override
        protected Map<String, String> categories() {
            return categories;
        }

        @Override
        protected Set<String> retailers() {
            return retailers;
        }

        @Override
        protected String sourceRecordId(Map<String, String> row, String gtin) {
            return row.get(COL_ID_MODELE);
        }

        @Override
        protected Map<String, String> attributes(Map<String, String> row, ReferenceImportReport report) {
            return Map.of();
        }
    }

    private ReferenceImportReport report() {
        return new ReferenceImportReport(provider.id());
    }

    /** Records by the {@code id_modele} part of their identifier. */
    private Map<String, ReferenceRecord> readByModelId(Path source, ReferenceImportReport report) throws IOException {
        try (Stream<ReferenceRecord> records = provider.read(source, report)) {
            return records.collect(Collectors.toMap(r -> r.sourceRecordId().substring(r.sourceRecordId().indexOf(':') + 1),
                    Function.identity()));
        }
    }

    private static FrDurabilityIndexProvider stubApi(Function<String, String> api) {
        return new FrDurabilityIndexProvider(null, new BarcodeValidationService()) {
            @Override
            protected String fetchDataset(String datasetId) {
                return api.apply(datasetId);
            }
        };
    }

    /** Dataset JSON listing its latest consolidation, under {@code replacedBy} when not null. */
    private static String datasetJson(AbstractDataGouvConsolidationProvider.DataGouvDataset dataset, String replacedBy) {
        String latest = replacedBy == null ? dataset.resourceId() : replacedBy;
        return """
                {"id":"%s","resources":[
                  {"id":"doc","title":"Documentation sur la consolidation - 20261129","schema":{}},
                  {"id":"v011","title":"Consolidation de la v0.1.1 du schéma - 20261129","schema":{"name":"%s"}},
                  {"id":"%s","title":"Consolidation de la dernière version à date du schéma (v0.1.1) - 20261129","schema":{"name":"%s"}}
                ]}
                """.formatted(dataset.datasetId(), dataset.schemaName(), latest, dataset.schemaName());
    }
}
