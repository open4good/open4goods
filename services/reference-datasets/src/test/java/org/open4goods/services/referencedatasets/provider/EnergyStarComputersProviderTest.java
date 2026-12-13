package org.open4goods.services.referencedatasets.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.services.referencedatasets.provider.EnergyStarComputersProvider.TEC;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;

import tools.jackson.databind.json.JsonMapper;

/**
 * Reads 15 rows taken from {@code rxdj-2c88} of 2026-12-12 (plan 14 section 11): ASUS codes with variants
 * ({@code X1605V} and {@code X1605VAP}), Dell regulatory models, HP commercial names, Lenovo, the other laptop types,
 * a desktop and a tablet. Only the fields the provider reads are kept.
 */
class EnergyStarComputersProviderTest {

    private static final Path FIXTURE = Path.of("src/test/resources/energy-star-computers");

    private final EnergyStarComputersProvider provider = new EnergyStarComputersProvider();

    private Map<String, ReferenceRecord> read(ReferenceImportReport report) throws IOException {
        try (Stream<ReferenceRecord> records = provider.read(FIXTURE, report)) {
            return records.collect(Collectors.toMap(ReferenceRecord::sourceRecordId, Function.identity()));
        }
    }

    @Test
    void keepsTheFourLaptopTypesOnly() throws IOException {
        ReferenceImportReport report = new ReferenceImportReport(provider.id());

        Map<String, ReferenceRecord> records = read(report);

        assertThat(report.getLinesRead()).isEqualTo(15);
        assertThat(report.getRejected()).containsExactly(Map.entry(EnergyStarComputersProvider.REJECTED_NOT_LAPTOP, 2L));
        // A Casper desktop and a Durabook tablet
        assertThat(records).hasSize(13).doesNotContainKeys("4726714", "4741774");
        assertThat(records.get("4519625").payload()).containsEntry(EnergyStarComputersProvider.TYPE, "Mobile Workstation");
        assertThat(records.get("4700834").payload()).containsEntry(EnergyStarComputersProvider.TYPE, "Two-In-One Notebook");
        assertThat(records.values()).allSatisfy(record -> {
            assertThat(record.gtins()).isEmpty();
            assertThat(record.category()).isEqualTo("laptop");
            assertThat(record.recordUrl()).isEqualTo(EnergyStarComputersProvider.PORTAL);
            assertThat(record.state()).isEqualTo(RecordState.ACTIVE);
            assertThat(record.attributes()).containsOnlyKeys(TEC, EnergyStarComputersProvider.SPEC_VERSION)
                    .containsEntry(EnergyStarComputersProvider.SPEC_VERSION, "9");
        });
    }

    /** The two rows of one family stay two models, each with its TEC; the other families they cite are not read. */
    @Test
    void asusVariantsKeepTheirCodeAndProcessorWithoutTheAdditionalModels() throws IOException {
        Map<String, ReferenceRecord> records = read(new ReferenceImportReport(provider.id()));

        ReferenceRecord family = records.get("4439213");
        assertThat(family.brand()).isEqualTo("ASUS");
        assertThat(family.models()).containsExactlyInAnyOrder("X1605V", "Intel");
        assertThat(family.attributes()).containsEntry(TEC, "15.4");
        assertThat(family.sourceUpdatedAt()).isEqualTo(Instant.parse("2025-06-24T00:00:00Z"));
        assertThat(records.get("4517949").models()).containsExactlyInAnyOrder("X1605VAP", "Intel");
        assertThat(records.get("4517949").attributes()).containsEntry(TEC, "13.4");
        assertThat(records.get("4725034").models()).containsExactlyInAnyOrder("S5608U", "AMD");
        assertThat(records.get("4725034").attributes()).containsEntry(TEC, "14.0");
    }

    @Test
    void dellRegulatoryModelHpCommercialNameAndLenovoSeriesAreModels() throws IOException {
        Map<String, ReferenceRecord> records = read(new ReferenceImportReport(provider.id()));

        assertThat(records.get("4690294").brand()).isEqualTo("DELL");
        assertThat(records.get("4690294").models())
                .containsExactlyInAnyOrder("P211G", "Dell Pro Rugged 14 PR514260", "Intel");
        // additional_model_information names an XPS Googlebook: not a model of this row
        assertThat(records.get("4689114").models()).containsExactlyInAnyOrder("P212G", "Qualcomm");
        assertThat(records.get("4696274").models())
                .containsExactlyInAnyOrder("HP OmniBook 5 14 inch Laptop AI PC ENERGY STAR", "14-mh", "Intel");
        assertThat(records.get("4689094").models())
                .containsExactlyInAnyOrder("HP EliteBook 8 G2iW 14 inch Notebook AI PC(ENERGY STAR)", "HSN-W02C", "Intel");
        assertThat(records.get("4713494").brand()).isEqualTo("Lenovo");
        assertThat(records.get("4713494").models()).containsExactlyInAnyOrder("(1) ThinkBook 16 G10 IWC", "Intel");
        assertThat(records.get("4713494").attributes()).containsEntry(TEC, "16.4");
    }

    /** Absence is not zero: a laptop row without a positive TEC gives no record. */
    @Test
    void aLaptopRowWithoutTecIsRejected() throws IOException {
        JsonMapper mapper = JsonMapper.builder().build();

        assertThat(EnergyStarComputersProvider.record(mapper.readTree("""
                {"pd_id": "1", "brand_name": "ASUS", "model_name": "X1605V", "type": "Notebook"}"""))).isNull();
        assertThat(EnergyStarComputersProvider.record(mapper.readTree("""
                {"pd_id": "2", "brand_name": "ASUS", "model_name": "X1605V", "type": "Notebook", "tec_of_model_kwh": "0"}""")))
                .isNull();
        assertThat(EnergyStarComputersProvider.record(mapper.readTree("""
                {"pd_id": "3", "brand_name": "ASUS", "model_name": "X1605V", "type": "Notebook", "tec_of_model_kwh": "n/a"}""")))
                .isNull();
        assertThat(provider.familyPrecedence()).isNull();
    }
}
