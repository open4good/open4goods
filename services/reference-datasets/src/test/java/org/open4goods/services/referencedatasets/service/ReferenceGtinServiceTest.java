package org.open4goods.services.referencedatasets.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;

class ReferenceGtinServiceTest {

    private final ReferenceGtinService service = new ReferenceGtinService(new BarcodeValidationService());

    @Test
    void keepsValidCodesInSanitisedFormAndCountsRejections() {
        ReferenceImportReport report = new ReferenceImportReport("fr-indice-reparabilite");

        var gtins = service.normalize(Arrays.asList(
                "4006381333931",   // valid EAN-13
                "036000291452",    // valid UPC-A, padded to 13 digits
                " 4006381333931 ", // duplicate once trimmed
                "4006381333932",   // wrong check digit
                "0",               // degenerate
                "1234567890128",   // known fake code
                "2000000000008",   // in-store prefix: restricted, kept
                "",
                null), report);

        assertThat(gtins).containsExactly("4006381333931", "0036000291452", "2000000000008");
        assertThat(report.getValidGtins()).isEqualTo(3);
        assertThat(report.getRestrictedGtins()).isEqualTo(1);
        assertThat(report.getRejected()).containsEntry(ReferenceImportReport.REJECTED_INVALID_GTIN, 3L);
    }

    @Test
    void acceptedAppliesTheSameFilterWithoutCounting() {
        assertThat(service.accepted(" 036000291452 ")).isEqualTo("0036000291452");
        assertThat(service.accepted("2000000000008")).isEqualTo("2000000000008");
        assertThat(service.accepted("4006381333932")).isNull();
        assertThat(service.accepted("128471251")).as("Nilfisk article number").isNull();
        assertThat(service.accepted("")).isNull();
    }

    @Test
    void nullInputGivesNoCode() {
        assertThat(service.normalize(null, new ReferenceImportReport("x"))).isEmpty();
        assertThat(service.normalize(List.of(), new ReferenceImportReport("x"))).isEmpty();
    }
}
