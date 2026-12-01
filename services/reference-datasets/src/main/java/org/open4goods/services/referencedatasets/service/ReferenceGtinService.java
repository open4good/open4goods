package org.open4goods.services.referencedatasets.service;

import java.util.AbstractMap.SimpleEntry;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.product.BarcodeType;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;

/**
 * Normalises the codes of a reference record with the shared {@link BarcodeValidationService}
 * (ADR 0021 point 5, P0-9): no provider keeps a filter of its own.
 */
public class ReferenceGtinService {

    private final BarcodeValidationService barcodeValidationService;

    /**
     * @param barcodeValidationService shared barcode filter
     */
    public ReferenceGtinService(BarcodeValidationService barcodeValidationService) {
        this.barcodeValidationService = Objects.requireNonNull(barcodeValidationService, "barcodeValidationService");
    }

    /**
     * Keeps the codes {@link BarcodeValidationService#verdict(String) accepted or restricted},
     * in their sanitised 13-digit form, and counts each code in the report. An invalid code is
     * counted as {@link ReferenceImportReport#REJECTED_INVALID_GTIN}; a restricted code is kept,
     * since it may still enrich an existing product, and counted apart.
     *
     * @param rawCodes codes as published by the source, blanks ignored
     * @param report   counters of the run
     * @return the normalised codes, in input order, without duplicates
     */
    public Set<String> normalize(Collection<String> rawCodes, ReferenceImportReport report) {
        Set<String> gtins = new LinkedHashSet<>();
        if (rawCodes == null) {
            return gtins;
        }
        for (String raw : rawCodes) {
            if (StringUtils.isBlank(raw)) {
                continue;
            }
            String code = raw.trim();
            BarcodeValidationService.Verdict verdict = barcodeValidationService.verdict(code);
            String gtin = accepted(code, verdict);
            if (gtin == null) {
                report.reject(ReferenceImportReport.REJECTED_INVALID_GTIN);
                continue;
            }
            if (verdict == BarcodeValidationService.Verdict.RESTRICTED) {
                report.restrictedGtin();
            }
            if (gtins.add(gtin)) {
                report.validGtin();
            }
        }
        return gtins;
    }

    /**
     * Same filter as {@link #normalize}, for one code and without counting: lets a provider key
     * its lines by GTIN while reading, before {@link #normalize} counts the kept record.
     *
     * @param raw code as published by the source
     * @return the sanitised 13-digit code, {@code null} when blank or invalid
     */
    public String accepted(String raw) {
        if (StringUtils.isBlank(raw)) {
            return null;
        }
        String code = raw.trim();
        return accepted(code, barcodeValidationService.verdict(code));
    }

    private String accepted(String code, BarcodeValidationService.Verdict verdict) {
        SimpleEntry<BarcodeType, String> sanitized = barcodeValidationService.sanitize(code);
        if (verdict == BarcodeValidationService.Verdict.INVALID || sanitized == null
                || !StringUtils.isNumeric(sanitized.getValue())) {
            return null;
        }
        return sanitized.getValue();
    }
}
