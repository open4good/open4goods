package org.open4goods.services.referencedatasets.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.services.referencedatasets.provider.FrRepairabilityIndexProvider.MIN_SPARE_PARTS_YEARS;
import static org.open4goods.services.referencedatasets.provider.FrRepairabilityIndexProvider.REPAIRABILITY_INDEX;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;

/**
 * Reads 29 lines taken from the consolidated file of 2026-12-01, plan 02 section 8: duplicates
 * between ASUS and its distributors, codes destroyed by a spreadsheet, Nilfisk and Dell codes,
 * models without GTIN, categories with {@code ŕ}, producers with a tab, empty URLs.
 */
class FrRepairabilityIndexProviderTest {

    private static final Path FIXTURE = Path.of("src/test/resources/fr-indice-reparabilite/indice-reparabilite.csv");

    @TempDir
    Path tmp;

    private final FrRepairabilityIndexProvider provider = new FrRepairabilityIndexProvider(null, new BarcodeValidationService());

    @Test
    void keysLinesByGtinAndCountsRejectedCodesByReason() throws IOException {
        ReferenceImportReport report = report();
        Map<String, ReferenceRecord> records = read(FIXTURE, report);

        assertThat(report.getLinesRead()).isEqualTo(29);
        // 4711387874196 twice, 4711636389686 three times, 4711387812129 twice, 3221616135307 three times
        assertThat(report.getDuplicatesArbitrated()).isEqualTo(6);
        assertThat(records).hasSize(16);
        assertThat(report.getRejected()).containsOnly(
                // Cdiscount 4711640000000 (twice) and Nilfisk 9-digit codes (twice)
                Map.entry(ReferenceImportReport.REJECTED_INVALID_GTIN, 4L),
                // Dell 8471
                Map.entry(FrRepairabilityIndexProvider.REJECTED_CUSTOMS_CODE, 2L),
                // Ribimex PRBAT20_TON33, a lawn mower
                Map.entry(FrRepairabilityIndexProvider.REJECTED_NO_GTIN_OUTSIDE_VERTICALS, 1L));
        assertThat(report.getValidGtins()).isEqualTo(10);
    }

    @Test
    void validGtinCarriesTheScoreThePublisherAndTheComputationDate() throws IOException {
        ReferenceRecord record = read(FIXTURE, report()).get("fr-indice-reparabilite:8690842918896");

        assertThat(record.gtins()).containsExactly("8690842918896");
        assertThat(record.brand()).isEqualTo("WHIRLPOOL");
        assertThat(record.category()).isEqualTo("dishwasher");
        // "12" and ">14": minimum 12
        assertThat(record.attributes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                REPAIRABILITY_INDEX, "9.3",
                MIN_SPARE_PARTS_YEARS, "12"));
        assertThat(record.recordUrl()).isEqualTo("https://www.whirlpool.fr/services/telecharger-un-mode-d-emploi");
        assertThat(record.sourceUpdatedAt()).isEqualTo(Instant.parse("2026-11-20T08:18:20.809Z"));
        assertThat(record.payload())
                .containsEntry("datagouv_organization_or_owner", "european-appliances-france-sas")
                .containsEntry("date_calcul", "2026-06-15")
                .containsEntry("id_unique", "8690842918896-FR001088_05WVDO-2026-06-15");
    }

    @Test
    void duplicateKeepsTheLatestComputationThenTheProducerThenTheLatestModification() throws IOException {
        Map<String, ReferenceRecord> records = read(FIXTURE, report());

        // ASUS 9.9 computed on 2026-08-20 wins over TD SYNNEX 9.4 computed on 2025-07-11
        ReferenceRecord scar = records.get("fr-indice-reparabilite:4711387874196");
        assertThat(scar.attributes()).containsEntry(REPAIRABILITY_INDEX, "9.9");
        assertThat(scar.brand()).isEqualTo("ASUS");
        assertThat(scar.payload()).containsEntry("datagouv_organization_or_owner", "asus-global-pte-ltd");

        // same day: ASUS (tab trimmed) wins over BTLEC EST, although BTLEC EST was modified later
        ReferenceRecord vivobook = records.get("fr-indice-reparabilite:4711387812129");
        assertThat(vivobook.brand()).isEqualTo("ASUS");
        assertThat(vivobook.models()).containsExactly("S1704ZA-BX453W");
        assertThat(vivobook.category()).as("laptop: no vertical").isNull();

        // same day, three SEB companies: the latest last_modified
        assertThat(records.get("fr-indice-reparabilite:3221616135307").brand()).isEqualTo("Seb International Services");
    }

    @Test
    void sameDayRetailerLosesEvenWhenModifiedLater() throws IOException {
        Path file = tmp.resolve("indice-reparabilite.csv");
        // ASUS line of 4711636389686 now the oldest modification of the three
        String csv = Files.readString(FIXTURE, StandardCharsets.UTF_8)
                .replace("2026-11-11T05:48:59.010000+00:00", "2026-01-21T00:00:00.000000+00:00");
        Files.writeString(file, csv, StandardCharsets.UTF_8);

        ReferenceRecord proart = read(file, report()).get("fr-indice-reparabilite:4711636389686");

        assertThat(proart.brand()).isEqualTo("ASUS");
        assertThat(proart.sourceUpdatedAt()).isEqualTo(Instant.parse("2026-01-21T00:00:00Z"));
    }

    @Test
    void modelsWithoutGtinAreKeptInTheTargetVerticalsOnly() throws IOException {
        Map<String, ReferenceRecord> records = read(FIXTURE, report());

        ReferenceRecord crosscall = records.get("fr-indice-reparabilite:COREM6");
        assertThat(crosscall.gtins()).isEmpty();
        assertThat(crosscall.models()).containsExactlyInAnyOrder("COREM6", "CORE-M6");
        assertThat(crosscall.brand()).isEqualTo("CROSSCALL");
        assertThat(crosscall.category()).isEqualTo("smartphones");

        ReferenceRecord listo = records.get("fr-indice-reparabilite:LLV44W");
        assertThat(listo.models()).as("suffix 'code 80...' removed").containsExactly("LLV44W");
        assertThat(listo.brand()).isEqualTo("Listo");
        assertThat(listo.category()).isEqualTo("dishwasher");

        assertThat(records.get("fr-indice-reparabilite:ELVC42CW").brand()).isEqualTo("essentielb");
        assertThat(records.get("fr-indice-reparabilite:HS662A90W").category()).isEqualTo("dishwasher");
        assertThat(records.get("fr-indice-reparabilite:ESNFB914EWDAFR").category()).isEqualTo("washing-machine");

        assertThat(records).doesNotContainKeys("fr-indice-reparabilite:8471", "fr-indice-reparabilite:4711640000000",
                "fr-indice-reparabilite:PRBAT20_TON33", "fr-indice-reparabilite:107415316");
    }

    @Test
    void repairsCategoriesAndKeepsOtherCategoriesWithoutVertical() throws IOException {
        Map<String, ReferenceRecord> records = read(FIXTURE, report());

        // "Lave-linge ŕ chargement par le haut"
        ReferenceRecord essentielb = records.get("fr-indice-reparabilite:3497674183424");
        assertThat(essentielb.category()).isEqualTo("washing-machine");
        assertThat(essentielb.models()).containsExactly("Lave linge top ELT712-3b");
        ReferenceRecord whirlpool = records.get("fr-indice-reparabilite:8003437060045");
        assertThat(whirlpool.category()).isEqualTo("washing-machine");
        assertThat(whirlpool.models()).containsExactly("TDLRS6261FR");

        assertThat(records.get("fr-indice-reparabilite:8718819372561").category()).isEqualTo("smartphones");
        // UPC-A 199642183643, in its 13-digit form
        ReferenceRecord hp = records.get("fr-indice-reparabilite:0199642183643");
        assertThat(hp.gtins()).containsExactly("0199642183643");
        assertThat(hp.brand()).as("trailing space trimmed").isEqualTo("HP");
        assertThat(hp.category()).isNull();
        assertThat(records.get("fr-indice-reparabilite:3221616135307").category()).as("robot vacuum").isNull();
    }

    @Test
    void recordUrlFallsBackFromTheScoringTableToTheDocumentationToTheDatasetPages() throws IOException {
        Path file = tmp.resolve("indice-reparabilite.csv");
        String csv = Files.readString(FIXTURE, StandardCharsets.UTF_8)
                // HP: no scoring table
                .replace("https://h20195.www2.hp.com/v2/GetDocument.aspx?docname=c09158622", "")
                // Electrolux: no scoring table, no documentation, no producer dataset
                .replace(",6a6ca39131a98d09e22070f1,", ",,");
        Files.writeString(file, csv, StandardCharsets.UTF_8);

        Map<String, ReferenceRecord> fixture = read(FIXTURE, report());
        Map<String, ReferenceRecord> edited = read(file, report());

        assertThat(fixture.get("fr-indice-reparabilite:0199642183643").recordUrl())
                .isEqualTo("https://h20195.www2.hp.com/v2/GetDocument.aspx?docname=c09158622");
        assertThat(edited.get("fr-indice-reparabilite:0199642183643").recordUrl())
                .startsWith("https://support.hp.com/fr-fr/product/setup-user-guides/");
        assertThat(fixture.get("fr-indice-reparabilite:7333394112343").recordUrl())
                .isEqualTo("https://www.data.gouv.fr/datasets/6a6ca39131a98d09e22070f1");
        assertThat(edited.get("fr-indice-reparabilite:7333394112343").recordUrl())
                .isEqualTo("https://www.data.gouv.fr/datasets/66e93c3609e8e1084058b1b4");
    }

    @Test
    void scoreOutsideTheScaleIsCountedAndNotEmitted() throws IOException {
        Path file = tmp.resolve("indice-reparabilite.csv");
        String id = "7333394112343-911437412-2025-06-25";
        String csv = Files.readAllLines(FIXTURE, StandardCharsets.UTF_8).stream()
                .map(line -> line.startsWith(id) ? line.replace(",8.6,", ",86,") : line)
                .collect(Collectors.joining("\n"));
        Files.writeString(file, csv, StandardCharsets.UTF_8);
        ReferenceImportReport report = report();

        assertThat(read(file, report).get("fr-indice-reparabilite:7333394112343").attributes())
                .doesNotContainKey(REPAIRABILITY_INDEX);
        assertThat(report.getRejected()).containsEntry(AbstractDataGouvConsolidationProvider.REJECTED_SCORE_OUT_OF_RANGE, 1L);
    }

    @Test
    void resolvesTheStableResourceUrl() throws IOException {
        FrRepairabilityIndexProvider stub = new FrRepairabilityIndexProvider(null, new BarcodeValidationService()) {
            @Override
            protected String fetchDataset(String datasetId) {
                return """
                        {"resources":[{"id":"b0fddb1d-7032-4e30-a055-9d923e94ce59",
                          "title":"Consolidation de la dernière version à date du schéma (v0.1.2) - 20261201",
                          "schema":{"name":"etalab/schema-indice-reparabilite"}}]}
                        """;
            }
        };

        assertThat(stub.resolveDownloadUrls()).containsExactly(
                URI.create("https://www.data.gouv.fr/api/1/datasets/r/b0fddb1d-7032-4e30-a055-9d923e94ce59"));
    }

    private ReferenceImportReport report() {
        return new ReferenceImportReport(provider.id());
    }

    private Map<String, ReferenceRecord> read(Path source, ReferenceImportReport report) throws IOException {
        try (Stream<ReferenceRecord> records = provider.read(source, report)) {
            return records.collect(Collectors.toMap(ReferenceRecord::sourceRecordId, Function.identity()));
        }
    }
}
