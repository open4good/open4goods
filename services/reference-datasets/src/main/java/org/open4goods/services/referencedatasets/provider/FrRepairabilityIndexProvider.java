package org.open4goods.services.referencedatasets.provider;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.service.ReferenceGtinService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * French repairability index, from the consolidated file of data.gouv.fr
 * ({@code docs/datasources/integration/02-indice-reparabilite.md}). One file, every category.
 * <p>
 * Lines are keyed by GTIN, whatever their category: a laptop or a vacuum cleaner keeps its record
 * without a vertical, to enrich an existing product. Among the lines of a GTIN, the most recent
 * {@code date_calcul} wins, then a producer over a retailer, then the latest {@code last_modified}
 * (section 3.2). A line without a valid GTIN is kept only in the target verticals
 * ({@code dishwasher}, {@code washing-machine}, {@code smartphones}), for the brand and model
 * pass; elsewhere it is counted by reason and dropped.
 * <p>
 * Emits {@code REPAIRABILITY_INDEX} ({@code note_ir}, on 10) and
 * {@code MINAVAILABILITYSPAREPARTSYEARS} (minimum of the published durations). The criteria
 * scores and the part details stay in the cached file.
 */
@Component
public class FrRepairabilityIndexProvider extends AbstractDataGouvConsolidationProvider {

    public static final String ID = "fr-indice-reparabilite";

    public static final String REPAIRABILITY_INDEX = "REPAIRABILITY_INDEX";
    public static final String MIN_SPARE_PARTS_YEARS = "MINAVAILABILITYSPAREPARTSYEARS";

    /** Line whose {@code id_modele} is a customs code (SH4, e.g. Dell {@code 8471}): no model. */
    public static final String REJECTED_CUSTOMS_CODE = "CUSTOMS_CODE";

    /** Line without a valid GTIN, outside the target verticals: no brand and model pass there. */
    public static final String REJECTED_NO_GTIN_OUTSIDE_VERTICALS = "NO_GTIN_OUTSIDE_VERTICALS";

    /** Consolidated file of the schema {@code etalab/schema-indice-reparabilite}, every category. */
    static final DataGouvDataset CONSOLIDATION = new DataGouvDataset("66e93c3609e8e1084058b1b4",
            "b0fddb1d-7032-4e30-a055-9d923e94ce59", "etalab/schema-indice-reparabilite", null);

    static final String COL_NOTE_IR = "note_ir";
    static final String COL_REFERENTIEL_ID_MODELE = "referentiel_id_modele";
    static final String COL_LIEN_DOCUMENTATION = "lien_documentation";

    private static final String CUSTOMS_CODE_REFERENTIAL = "SH4";

    /**
     * @param remoteFileCachingService downloads the consolidated file
     * @param barcodeValidationService shared GTIN filter
     */
    @Autowired
    public FrRepairabilityIndexProvider(RemoteFileCachingService remoteFileCachingService,
            BarcodeValidationService barcodeValidationService) {
        this(remoteFileCachingService, new ReferenceGtinService(barcodeValidationService));
    }

    FrRepairabilityIndexProvider(RemoteFileCachingService remoteFileCachingService, ReferenceGtinService gtinService) {
        super(remoteFileCachingService, gtinService);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    protected List<DataGouvDataset> datasets() {
        return List.of(CONSOLIDATION);
    }

    /** Target verticals only; the other categories (laptops, vacuum cleaners...) map to none. */
    @Override
    protected Map<String, String> categories() {
        return Map.of(
                "Lave-vaisselle", "dishwasher",
                "Lave-linge à chargement par le haut (ou Lave-linge top)", "washing-machine",
                "Lave-linge à chargement frontal (ou Lave-linge hublot)", "washing-machine",
                "Smartphone", "smartphones");
    }

    /** Distributors that republish their suppliers' scores (section 3.1): no brand, lower priority. */
    @Override
    protected Set<String> retailers() {
        return Set.of(
                "TD SYNNEX",
                "BOULANGER",
                "FNAC DARTY",
                "FNAC DARTY PARTICIPATIONS ET SERVICES",
                "Cdiscount",
                "BTLEC EST",
                "INGRAM MICRO");
    }

    @Override
    protected Map<String, String> brandAliases() {
        return Map.of("ESSENTIUELB", "ESSENTIELB");
    }

    /**
     * Section 3.2, rules 1 and 3: {@code gtin|<GTIN>} across categories; without a valid GTIN,
     * {@code <vertical>|<id_modele>} in a target vertical, rejected elsewhere.
     */
    @Override
    protected String retainKey(Map<String, String> row, String vertical, ReferenceImportReport report) {
        String modelId = row.get(COL_ID_MODELE);
        if (modelId == null) {
            report.reject(REJECTED_MISSING_MODEL_ID);
            return null;
        }
        if (CUSTOMS_CODE_REFERENTIAL.equalsIgnoreCase(row.get(COL_REFERENTIEL_ID_MODELE))) {
            report.reject(REJECTED_CUSTOMS_CODE);
            return null;
        }
        String gtin = StringUtils.isNumeric(modelId) ? acceptedGtin(modelId) : null;
        if (gtin != null) {
            return "gtin|" + gtin;
        }
        if (vertical != null) {
            return vertical + '|' + modelId;
        }
        report.reject(StringUtils.isNumeric(modelId)
                ? ReferenceImportReport.REJECTED_INVALID_GTIN
                : REJECTED_NO_GTIN_OUTSIDE_VERTICALS);
        return null;
    }

    /** Most recent {@code date_calcul}, then a producer over a retailer, then {@code last_modified}. */
    @Override
    protected boolean isMoreRecent(Map<String, String> candidate, Map<String, String> current) {
        int byComputation = compareComputationDates(candidate, current);
        if (byComputation != 0) {
            return byComputation > 0;
        }
        boolean candidateRetailer = isRetailer(candidate.get(COL_METTEUR));
        if (candidateRetailer != isRetailer(current.get(COL_METTEUR))) {
            return !candidateRetailer;
        }
        return compareLastModified(candidate, current) > 0;
    }

    /** {@code fr-indice-reparabilite:} followed by the GTIN, or by the cleaned {@code id_modele}. */
    @Override
    protected String sourceRecordId(Map<String, String> row, String gtin) {
        if (gtin != null) {
            return ID + ":" + gtin;
        }
        String model = cleanModel(row.get(COL_ID_MODELE));
        return ID + ":" + (model == null ? row.get(COL_ID_MODELE) : model);
    }

    @Override
    protected Map<String, String> attributes(Map<String, String> row, ReferenceImportReport report) {
        Map<String, String> attributes = new LinkedHashMap<>();
        score(row, COL_NOTE_IR, report).ifPresent(value -> attributes.put(REPAIRABILITY_INDEX, value));
        minSparePartsYears(row).ifPresent(value -> attributes.put(MIN_SPARE_PARTS_YEARS, value));
        return attributes;
    }

    /**
     * Section 5.2: {@code url_tableau_detail_notation}, else {@code lien_documentation}, else the
     * page of the producer's dataset, else the page of the consolidated dataset.
     */
    @Override
    protected String recordUrl(Map<String, String> row) {
        String url = httpUrl(row.get(COL_URL_NOTATION));
        if (url == null) {
            url = httpUrl(row.get(COL_LIEN_DOCUMENTATION));
        }
        if (url == null) {
            url = producerDatasetPage(row);
        }
        return url == null ? CONSOLIDATION.pageUrl() : url;
    }
}
