package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.Mockito.mock;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map.Entry;

import org.junit.jupiter.api.Test;
import org.open4goods.brand.model.CommitmentType;
import org.open4goods.brand.model.Company;
import org.open4goods.brand.model.CompanyCommitment;
import org.open4goods.brand.model.ManufacturingSite;
import org.open4goods.brand.model.SiteConfidence;
import org.open4goods.brand.model.SiteType;
import org.open4goods.brand.model.XMetaType;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;

import tools.jackson.databind.JsonNode;

/**
 * The loader reads the referential shape on {@code main} of
 * open4good/brands-company-mapping unchanged, and the additive shape of the
 * brand lot 2 (site confidence, optional coordinates, commitments). Unknown
 * enum values never fail a company load.
 */
class BrandReferentialCompatibilityTest {

    /** Verbatim copy of {@code main} at 499115cd (2026-12-04), see SOURCE.md. */
    private static final String MAIN_FIXTURE = "/brands-company-mapping/main-2026-12-04-499115cd/";
    private static final List<String> MAIN_COMPANIES = List.of("acer-inc", "arcelik-as", "tp-vision-europe-bv");

    private final RemoteFileCachingService remoteFileCachingService = mock(RemoteFileCachingService.class);
    private final SerialisationService serialisationService = new SerialisationService();

    @Test
    void mainReferentialLoadsWithoutLosingAField() throws Exception {
        String referentialJson = resource("brands-company-mapping.json");
        BrandService service = new BrandService(remoteFileCachingService, serialisationService,
                () -> referentialJson, id -> resource("brands/" + id + ".json"));

        JsonNode rawReferential = serialisationService.jsonMapper().readTree(referentialJson);
        assertThat(service.getReferential().getBrands()).hasSize(rawReferential.get("brands").size());
        assertSameValues("referential", rawReferential,
                serialisationService.jsonMapper().valueToTree(service.getReferential()));

        for (String id : MAIN_COMPANIES) {
            Company company = service.getCompany(id).orElseThrow();
            assertSameValues(id, serialisationService.jsonMapper().readTree(resource("brands/" + id + ".json")),
                    serialisationService.jsonMapper().valueToTree(company));
            assertThat(company.getCommitments()).isEmpty();
        }

        Company acer = service.resolve("ACER").getCompany();
        assertThat(acer.getId()).isEqualTo("acer-inc");
        assertThat(acer.getScores().get("msci").getRating()).isEqualTo("AAA");
        assertThat(acer.getXmetas()).extracting("type").containsExactly(XMetaType.FACT, XMetaType.CERTIFICATION);
        assertThat(acer.getManufacturing()).isEmpty();
        assertThat(service.manufacturer("PHILIPS", "tv").orElseThrow().manufacturer().getName())
                .isEqualTo("TP Vision Europe B.V.");
    }

    @Test
    void newShapeExposesConfidenceOptionalCoordinatesAndCommitments() throws Exception {
        Company company = company("""
                { "schemaVersion": 3, "id": "acme", "name": "Acme",
                  "manufacturing": [
                    { "categories": ["tv"], "country": "PL", "type": "factory", "confidence": "group_factory",
                      "lat": 52.2, "lon": 21.0, "sources": [{ "url": "https://example.org/plant" }] },
                    { "categories": ["washing-machine"], "country": "TR", "confidence": "MERCHANT_DECLARED_COUNTRY",
                      "sources": [{ "url": "https://example.org/offer" }] },
                    { "country": "CN" }
                  ],
                  "commitments": [
                    { "type": "sbti_validated", "value": true, "url": "https://sciencebasedtargets.org/acme",
                      "retrievedAt": "2026-12-05", "validUntil": "2030-12-31" },
                    { "type": "cdp_score", "value": true, "detail": "A-", "url": "https://www.cdp.net/acme",
                      "retrievedAt": "2026-12-05" },
                    { "type": "csrd_report", "value": false, "url": "https://example.org/report",
                      "retrievedAt": "2026-12-05" },
                    { "type": "BCORP", "value": true, "url": "https://www.bcorporation.net/acme",
                      "retrievedAt": "2026-12-05" }
                  ] }
                """);

        ManufacturingSite plant = company.getManufacturing().get(0);
        ManufacturingSite declared = company.getManufacturing().get(1);
        ManufacturingSite bare = company.getManufacturing().get(2);
        assertThat(plant.getConfidence()).isEqualTo(SiteConfidence.GROUP_FACTORY);
        assertThat(plant.hasCoordinates()).isTrue();
        assertThat(plant.getLat()).isEqualTo(52.2);
        assertThat(declared.getConfidence()).isEqualTo(SiteConfidence.MERCHANT_DECLARED_COUNTRY);
        assertThat(declared.hasCoordinates()).isFalse();
        assertThat(declared.getLat()).isNull();
        assertThat(declared.getLon()).isNull();
        assertThat(declared.getType()).isEqualTo(SiteType.FACTORY);
        assertThat(bare.getConfidence()).isEqualTo(SiteConfidence.UNKNOWN);
        assertThat(company.manufacturingFor("washing-machine")).extracting("country").containsExactly("TR", "CN");

        assertThat(company.getCommitments()).extracting(CompanyCommitment::getType).containsExactly(
                CommitmentType.SBTI_VALIDATED, CommitmentType.CDP_SCORE, CommitmentType.CSRD_REPORT,
                CommitmentType.BCORP);
        CompanyCommitment sbti = company.getCommitments().get(0);
        CompanyCommitment cdp = company.getCommitments().get(1);
        assertThat(sbti.getValue()).isTrue();
        assertThat(sbti.getUrl()).isEqualTo("https://sciencebasedtargets.org/acme");
        assertThat(sbti.getRetrievedAt()).isEqualTo("2026-12-05");
        assertThat(sbti.getValidUntil()).isEqualTo("2030-12-31");
        assertThat(sbti.getDetail()).isNull();
        assertThat(cdp.getDetail()).isEqualTo("A-");
        assertThat(cdp.getValidUntil()).isNull();
        assertThat(company.getCommitments().get(2).getValue()).isFalse();
    }

    @Test
    void unknownEnumValuesAndCommitmentWithoutUrlFallBack() throws Exception {
        Company company = company("""
                { "schemaVersion": 3, "id": "acme", "name": "Acme",
                  "manufacturing": [
                    { "country": "VN", "type": "warehouse", "confidence": "supplier_audit" }
                  ],
                  "xmetas": [
                    { "key": "fact.kept", "type": "fact", "value": "kept", "url": "https://example.org/fact" },
                    { "key": "rumour.dropped", "type": "rumour", "value": "dropped", "url": "https://example.org/rumour" },
                    { "key": "fact.untyped", "value": "kept as fact" }
                  ],
                  "commitments": [
                    { "type": "iso_14001", "value": true, "url": "https://example.org/iso" },
                    { "type": "bcorp", "value": true, "retrievedAt": "2026-12-05" },
                    { "type": "cdp_score", "value": true, "detail": "B", "url": " " },
                    { "value": true, "url": "https://example.org/untyped" },
                    { "type": "cdp_score", "value": true, "detail": "B", "url": "https://www.cdp.net/acme" }
                  ] }
                """);

        ManufacturingSite site = company.getManufacturing().get(0);
        assertThat(site.getCountry()).isEqualTo("VN");
        assertThat(site.getType()).isEqualTo(SiteType.UNKNOWN);
        assertThat(site.getConfidence()).isEqualTo(SiteConfidence.UNKNOWN);
        assertThat(company.getXmetas()).extracting("key").containsExactly("fact.kept", "fact.untyped");
        assertThat(company.getXmetas().get(1).getType()).isEqualTo(XMetaType.FACT);
        assertThat(company.getCommitments()).singleElement()
                .satisfies(commitment -> assertThat(commitment.getDetail()).isEqualTo("B"));
    }

    /**
     * Loads one company through {@link BrandService}, as production does, and
     * fails when it fell back to the id-only company.
     */
    private Company company(String json) throws Exception {
        String referential = """
                { "version": 3, "brands": [ { "canonicalName": "ACME", "company-id": "acme" } ] }
                """;
        BrandService service = new BrandService(remoteFileCachingService, serialisationService, () -> referential,
                id -> json);
        Company company = service.getCompany("acme").orElseThrow();
        assertThat(company.getName()).as("company loaded from its JSON, not the fallback").isEqualTo("Acme");
        return company;
    }

    private static String resource(String path) throws Exception {
        try (InputStream in = BrandReferentialCompatibilityTest.class.getResourceAsStream(MAIN_FIXTURE + path)) {
            if (in == null) {
                throw new IllegalArgumentException("Not in the fixture: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Every value of the source JSON is present, with the same value, once read
     * and serialised again. Nulls and empty containers may be omitted (the
     * mapper writes non-empty values only); numbers compare by value.
     */
    private static void assertSameValues(String path, JsonNode expected, JsonNode actual) {
        if (expected == null || expected.isNull() || (expected.isContainer() && expected.isEmpty())) {
            if (actual != null && !actual.isNull() && !(actual.isContainer() && actual.isEmpty())) {
                fail("%s: expected empty, got %s", path, actual);
            }
            return;
        }
        if (actual == null || actual.isNull()) {
            fail("%s: lost value %s", path, expected);
        }
        if (expected.isObject()) {
            assertThat(actual.isObject()).as(path).isTrue();
            for (Entry<String, JsonNode> field : expected.properties()) {
                assertSameValues(path + "." + field.getKey(), field.getValue(), actual.get(field.getKey()));
            }
        } else if (expected.isArray()) {
            assertThat(actual.size()).as(path).isEqualTo(expected.size());
            for (int i = 0; i < expected.size(); i++) {
                assertSameValues(path + "[" + i + "]", expected.get(i), actual.get(i));
            }
        } else if (expected.isNumber()) {
            assertThat(actual.isNumber()).as(path).isTrue();
            assertThat(actual.doubleValue()).as(path).isEqualTo(expected.doubleValue());
        } else {
            assertThat(actual).as(path).isEqualTo(expected);
        }
    }
}
