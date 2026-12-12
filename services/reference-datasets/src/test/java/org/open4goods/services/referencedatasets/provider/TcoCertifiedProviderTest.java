package org.open4goods.services.referencedatasets.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.services.referencedatasets.provider.TcoCertifiedProvider.GENERATION;
import static org.open4goods.services.referencedatasets.provider.TcoCertifiedProvider.VALID_UNTIL;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;

/**
 * Reads 12 certificates taken from {@code certificates.json} of 2026-12-12 (plan 17 section 8): HP regulatory models,
 * Lenovo sales names, ASUS codes, the G9 and G10 certificates of one family, archived certificates, a display and a
 * desktop.
 */
class TcoCertifiedProviderTest {

    private static final Path FIXTURE = Path.of("src/test/resources/tco-certified");

    private final TcoCertifiedProvider provider = new TcoCertifiedProvider();

    private Map<String, ReferenceRecord> read(ReferenceImportReport report) throws IOException {
        try (Stream<ReferenceRecord> records = provider.read(FIXTURE, report)) {
            return records.collect(Collectors.toMap(ReferenceRecord::sourceRecordId, Function.identity()));
        }
    }

    @Test
    void keepsTheNotebookCertificatesOnly() throws IOException {
        ReferenceImportReport report = new ReferenceImportReport(provider.id());

        Map<String, ReferenceRecord> records = read(report);

        assertThat(report.getLinesRead()).isEqualTo(12);
        assertThat(report.getRejected()).containsExactly(Map.entry(TcoCertifiedProvider.REJECTED_NOT_NOTEBOOK, 2L));
        assertThat(records).hasSize(10).doesNotContainKeys("D924120742", "C921110005");
        assertThat(records.values()).allSatisfy(record -> {
            assertThat(record.gtins()).isEmpty();
            assertThat(record.category()).isEqualTo("laptop");
            assertThat(record.recordUrl()).isEqualTo(TcoCertifiedProvider.PORTAL);
            assertThat(record.state()).isEqualTo(RecordState.ACTIVE);
        });
    }

    @Test
    void hpCertificateCarriesItsRegulatoryModelGenerationAndDates() throws IOException {
        ReferenceRecord record = read(new ReferenceImportReport(provider.id())).get("N924040470");

        assertThat(record.brand()).isEqualTo("HP");
        assertThat(record.models()).containsExactlyInAnyOrder("HSN-Q38C-4", "HP EliteBook 640 14 inch G11 Notebook PC");
        assertThat(record.attributes()).containsExactlyInAnyOrderEntriesOf(Map.of(GENERATION, "9", VALID_UNTIL, "2026-04-14"));
        assertThat(record.payload()).containsEntry(TcoCertifiedProvider.STATUS, "Archived")
                .containsEntry(TcoCertifiedProvider.CERTIFIED_ON, "2024-04-14");
        assertThat(record.sourceUpdatedAt()).isEqualTo(Instant.parse("2024-04-14T00:00:00Z"));
    }

    @Test
    void lenovoBrandIsTheFirstWordOfTheSalesNameAndAsusCodesStayOneModel() throws IOException {
        Map<String, ReferenceRecord> records = read(new ReferenceImportReport(provider.id()));

        assertThat(records.get("N1024110010").brand()).isEqualTo("ThinkPad");
        assertThat(records.get("N1024110010").models()).containsExactlyInAnyOrder("ThinkPad L16 Gen 1", "21L3, 21L4, 21L7, 21L8");
        assertThat(records.get("N1024110010").attributes()).containsEntry(GENERATION, "10");
        // Split on its commas, the model name would make the certificate ambiguous (GOU-3861).
        assertThat(records.get("N1026110446").models()).containsExactlyInAnyOrder(
                "ASUS ExpertBook CX54 Chromebook Plus(CX5403)",
                "CX5403CMA, CB5403CMA, CX5403CM, CB5403CM, CX9403CMA, CB9403CMA");
        assertThat(records.get("N1026110446").brand()).isEqualTo("ASUS");
    }

    @Test
    void precedencePrefersActiveThenHigherGenerationThenMostRecent() throws IOException {
        Map<String, ReferenceRecord> records = read(new ReferenceImportReport(provider.id()));

        // HP ProBook 445 G11: archived G9, active G10
        assertThat(Stream.of("N924040471", "N1026020221").map(records::get).sorted(provider.familyPrecedence())
                .map(ReferenceRecord::sourceRecordId)).containsExactly("N1026020221", "N924040471");
        // ThinkBook 16 G8 IRL: both archived, G10 first
        assertThat(Stream.of("N924100532", "N1024110005").map(records::get).sorted(provider.familyPrecedence())
                .map(ReferenceRecord::sourceRecordId)).containsExactly("N1024110005", "N924100532");
        // Same status and generation: the most recent certification first
        ReferenceRecord older = records.get("N924040470");
        ReferenceRecord newer = new ReferenceRecord("N924990001", Set.of(), "HP", older.models(), "laptop",
                older.attributes(), Map.of(TcoCertifiedProvider.STATUS, "Archived",
                        TcoCertifiedProvider.CERTIFIED_ON, "2024-05-01"), null, null, null);
        assertThat(Stream.of(older, newer).sorted(provider.familyPrecedence())).containsExactly(newer, older);
    }
}
