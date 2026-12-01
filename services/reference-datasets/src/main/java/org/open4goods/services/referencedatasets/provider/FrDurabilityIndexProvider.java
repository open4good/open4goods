package org.open4goods.services.referencedatasets.provider;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.service.ReferenceGtinService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * French durability index of televisions and washing machines, from the two consolidated files
 * of data.gouv.fr ({@code docs/datasources/integration/01-indice-durabilite.md}). One source, the
 * vertical comes from {@code categorie_produit}.
 * <p>
 * Emits {@code DURABILITY_INDEX}, {@code DURABILITY_INDEX_REPAIRABILITY},
 * {@code DURABILITY_INDEX_RELIABILITY} (scores on 10) and {@code MINAVAILABILITYSPAREPARTSYEARS}
 * (minimum of the published durations). The criteria scores and the part details stay in the
 * cached file.
 */
@Component
public class FrDurabilityIndexProvider extends AbstractDataGouvConsolidationProvider {

    public static final String ID = "fr-indice-durabilite";

    public static final String DURABILITY_INDEX = "DURABILITY_INDEX";
    public static final String DURABILITY_INDEX_REPAIRABILITY = "DURABILITY_INDEX_REPAIRABILITY";
    public static final String DURABILITY_INDEX_RELIABILITY = "DURABILITY_INDEX_RELIABILITY";
    public static final String MIN_SPARE_PARTS_YEARS = "MINAVAILABILITYSPAREPARTSYEARS";

    static final DataGouvDataset TV = new DataGouvDataset("677ce460c58a7cc3d7ea9708",
            "3df7e799-cba8-4f74-b33c-6d9db9b6361e", "etalab/indice-durabilite-televiseur", "tv");
    static final DataGouvDataset WASHING_MACHINE = new DataGouvDataset("67f62e8693c5c74265692d64",
            "53b4d56e-5e23-4e52-9527-9921ef1934d0", "etalab/indice-durabilite-lave-linge", "washing-machine");

    /** Score column to attribute key. */
    private static final Map<String, String> SCORES = Map.of(
            "note_id", DURABILITY_INDEX,
            "note_reparabilite", DURABILITY_INDEX_REPAIRABILITY,
            "note_fiabilite", DURABILITY_INDEX_RELIABILITY);

    /**
     * @param remoteFileCachingService downloads the consolidated files
     * @param barcodeValidationService shared GTIN filter
     */
    @Autowired
    public FrDurabilityIndexProvider(RemoteFileCachingService remoteFileCachingService,
            BarcodeValidationService barcodeValidationService) {
        this(remoteFileCachingService, new ReferenceGtinService(barcodeValidationService));
    }

    FrDurabilityIndexProvider(RemoteFileCachingService remoteFileCachingService, ReferenceGtinService gtinService) {
        super(remoteFileCachingService, gtinService);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    protected List<DataGouvDataset> datasets() {
        return List.of(TV, WASHING_MACHINE);
    }

    @Override
    protected Map<String, String> categories() {
        return Map.of("Téléviseur", "tv", "Lave-linge", "washing-machine");
    }

    /** {@code datagouv_resource_id:id_modele} (plan 01 section 5). */
    @Override
    protected String sourceRecordId(Map<String, String> row, String gtin) {
        String resource = row.get(COL_RESOURCE_ID);
        String model = row.get(COL_ID_MODELE);
        return resource == null ? model : resource + ":" + model;
    }

    @Override
    protected Map<String, String> attributes(Map<String, String> row, ReferenceImportReport report) {
        Map<String, String> attributes = new LinkedHashMap<>();
        SCORES.forEach((column, key) -> score(row, column, report).ifPresent(value -> attributes.put(key, value)));
        minSparePartsYears(row).ifPresent(value -> attributes.put(MIN_SPARE_PARTS_YEARS, value));
        return attributes;
    }
}
