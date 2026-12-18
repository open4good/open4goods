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
import org.open4goods.brand.model.ServiceBarometerEdition;
import org.open4goods.brand.model.ServiceBarometerFamily;
import org.open4goods.brand.model.ServiceBarometerRating;
import org.open4goods.brand.model.SiteConfidence;
import org.open4goods.brand.model.SiteType;
import org.open4goods.brand.model.SourcedReference;
import org.open4goods.brand.model.XMetaType;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;

import tools.jackson.databind.JsonNode;

/**
 * The loader reads the referential shape on {@code main} of
 * open4good/brands-company-mapping unchanged, and the additive shape of the
 * brand lot 2 (site confidence, optional coordinates, commitments, Baromètre
 * SAV notes). Unknown enum values and incomplete barometer entries never fail a
 * load. The lot 4 fields ({@code newsQuery}, {@code news}) read as absent on
 * these copies; their rules are tested in {@link BrandNewsLoadingTest}.
 */
class BrandReferentialCompatibilityTest {

    /** Verbatim copy of {@code main} at f7ab406d (2026-12-08, lot 2 schema), see SOURCE.md. */
    private static final String MAIN_FIXTURE = "/brands-company-mapping/main-2026-12-08-f7ab406d/";
    private static final List<String> MAIN_COMPANIES = List.of("acer-inc", "arcelik-as", "electrolux-ab",
            "samsung-electronics-co-ltd", "tp-vision-europe-bv");
    /**
     * Verbatim copy of {@code main} at 806b8ff8 (2026-12-16, lot 2 schema with the Baromètre SAV, sources without
     * licence), see SOURCE.md.
     */
    private static final String CURRENT_MAIN_FIXTURE = "/brands-company-mapping/main-2026-12-16-806b8ff8/";
    private static final List<String> CURRENT_MAIN_COMPANIES = List.of("apple-inc", "bsh-hausgerate-gmbh",
            "haier-smart-home-co-ltd", "hisense-home-appliances-group-co-ltd", "whirlpool-corp");

    private final RemoteFileCachingService remoteFileCachingService = mock(RemoteFileCachingService.class);
    private final SerialisationService serialisationService = new SerialisationService();

    @Test
    void mainReferentialLoadsWithoutLosingAField() throws Exception {
        BrandService service = loadWithoutLosingAField(MAIN_FIXTURE, MAIN_COMPANIES);

        assertThat(service.getCompany("arcelik-as").orElseThrow().getCommitments())
                .extracting(CompanyCommitment::getType)
                .containsExactly(CommitmentType.SBTI_VALIDATED, CommitmentType.CDP_SCORE);
        assertThat(service.getReferential().getServiceBarometerEditions()).isEmpty();
        assertThat(service.getReferential().getBrands()).allSatisfy(
                entry -> assertThat(entry.getServiceBarometer()).isEmpty());
        assertThat(service.serviceBarometer("SAMSUNG")).isEmpty();

        Company acer = service.resolve("ACER").getCompany();
        assertThat(acer.getId()).isEqualTo("acer-inc");
        assertThat(acer.getScores().get("msci").getRating()).isEqualTo("AAA");
        assertThat(acer.getXmetas()).extracting("type").containsExactly(XMetaType.FACT, XMetaType.CERTIFICATION);
        assertThat(acer.getManufacturing()).isEmpty();
        assertThat(service.manufacturer("PHILIPS", "tv").orElseThrow().manufacturer().getName())
                .isEqualTo("TP Vision Europe B.V.");
    }

    @Test
    void currentMainReferentialWithoutLicenseLoadsWithoutLosingAField() throws Exception {
        BrandService service = loadWithoutLosingAField(CURRENT_MAIN_FIXTURE, CURRENT_MAIN_COMPANIES);

        assertThat(service.getReferential().getServiceBarometerEditions().get(0).getFamilies().get(0).getLabel())
                .isEqualTo("TV LED");
        assertThat(service.getCompany("bsh-hausgerate-gmbh").orElseThrow().getParentCompanyId())
                .isEqualTo("robert-bosch-gmbh");
        assertThat(service.manufacturer("SHARP", "tv").orElseThrow().sources())
                .isNotEmpty()
                .allSatisfy(source -> {
                    assertThat(source.getLicense()).isNull();
                    assertThat(source.getLicenseUrl()).isNull();
                    assertThat(source.isLicensed()).isFalse();
                });
        assertThat(service.displayedManufacturingSites("BOSCH", "washing-machine")).isEmpty();
        assertThat(service.displayedManufacturingSites("PHILIPS", "tv")).isEmpty();
    }

    @Test
    void newShapeReadsSourceLicense() throws Exception {
        Company company = company("""
                { "schemaVersion": 3, "id": "acme", "name": "Acme",
                  "manufacturing": [
                    { "country": "PL", "confidence": "group_factory",
                      "sources": [
                        { "url": "https://example.org/plant", "label": "Plant", "retrievedAt": "2026-12-18",
                          "license": "CC0-1.0", "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/" },
                        { "url": "https://example.org/report", "license": "Données publiées par la société" },
                        { "url": "https://example.org/press" }
                      ] }
                  ] }
                """);

        List<SourcedReference> sources = company.getManufacturing().get(0).getSources();
        assertThat(sources).extracting(SourcedReference::getLicense)
                .containsExactly("CC0-1.0", "Données publiées par la société", null);
        assertThat(sources.get(0).getLicenseUrl()).isEqualTo("https://creativecommons.org/publicdomain/zero/1.0/");
        assertThat(sources.get(1).getLicenseUrl()).isNull();
        assertThat(sources).extracting(SourcedReference::isLicensed).containsExactly(true, true, false);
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

    @Test
    void newShapeExposesServiceBarometerNotesEditionsAndPublisherBrands() throws Exception {
        BrandService service = referential("""
                { "version": 3,
                  "serviceBarometerEditions": [
                    { "edition": "2026", "number": 9, "period": "2024-2025", "publishedAt": "2026-03-12",
                      "url": "https://example.org/barometre-2026", "methodologyUrl": "https://example.org/methodo",
                      "publisherBrands": ["Proline"],
                      "families": [
                        { "family": "lave-linge-hublot", "verticalIds": ["washing-machine"],
                          "routing": { "attribute": "LOADING_TYPE", "values": ["FRONT"] } },
                        { "family": "televiseur", "verticalIds": ["tv"] }
                      ] }
                  ],
                  "brands": [
                    { "canonicalName": "ACME", "company-id": "acme",
                      "serviceBarometer": [
                        { "edition": "2026", "family": "lave-linge-hublot", "reliability": 160, "repairability": 0,
                          "durability": 200, "url": "https://example.org/acme-ll", "retrievedAt": "2026-12-07" },
                        { "edition": "2026", "family": "televiseur", "reliability": 151, "durability": 148,
                          "url": "https://example.org/acme-tv", "retrievedAt": "2026-12-07" }
                      ] },
                    { "canonicalName": "PROLINE", "company-id": "acme", "synonyms": ["Proline Darty"] }
                  ] }
                """);

        List<ServiceBarometerRating> notes = service.serviceBarometer("acme");
        assertThat(notes).extracting(ServiceBarometerRating::getFamily)
                .containsExactly("lave-linge-hublot", "televiseur");
        ServiceBarometerRating washing = notes.get(0);
        assertThat(washing.getEdition()).isEqualTo("2026");
        assertThat(washing.getReliability()).isEqualTo(160);
        assertThat(washing.getRepairability()).isZero();
        assertThat(washing.getDurability()).isEqualTo(200);
        assertThat(washing.getUrl()).isEqualTo("https://example.org/acme-ll");
        assertThat(washing.getRetrievedAt()).isEqualTo("2026-12-07");
        ServiceBarometerRating tv = notes.get(1);
        assertThat(tv.getReliability()).isEqualTo(151);
        assertThat(tv.getRepairability()).as("absent note stays absent, never 0").isNull();
        assertThat(tv.getDurability()).isEqualTo(148);

        ServiceBarometerEdition edition = service.getReferential().serviceBarometerEdition("2026").orElseThrow();
        assertThat(edition.getNumber()).isEqualTo(9);
        assertThat(edition.getPeriod()).isEqualTo("2024-2025");
        assertThat(edition.getPublishedAt()).isEqualTo("2026-03-12");
        assertThat(edition.getUrl()).isEqualTo("https://example.org/barometre-2026");
        assertThat(edition.getMethodologyUrl()).isEqualTo("https://example.org/methodo");
        assertThat(edition.getPublisherBrands()).containsExactly("Proline");
        ServiceBarometerFamily family = edition.family("LAVE-LINGE-HUBLOT").orElseThrow();
        assertThat(family.getVerticalIds()).containsExactly("washing-machine");
        assertThat(family.getRouting().getAttribute()).isEqualTo("LOADING_TYPE");
        assertThat(family.getRouting().getValues()).containsExactly("FRONT");
        assertThat(edition.family("televiseur").orElseThrow().getRouting()).isNull();

        assertThat(service.isServiceBarometerPublisherBrand("Proline")).isTrue();
        assertThat(service.isServiceBarometerPublisherBrand("proline darty")).as("through its synonym").isTrue();
        assertThat(service.isServiceBarometerPublisherBrand("ACME")).isFalse();
        assertThat(service.isServiceBarometerPublisherBrand(null)).isFalse();
    }

    /** GOU-4405: a publisher brand written as a synonym in the edition still matches its canonical brand. */
    @Test
    void publisherBrandWrittenAsASynonymMatchesTheCanonicalBrand() throws Exception {
        BrandService service = referential("""
                { "version": 3,
                  "serviceBarometerEditions": [ { "edition": "2026", "publisherBrands": ["Proline Darty"] } ],
                  "brands": [ { "canonicalName": "PROLINE", "company-id": "acme", "synonyms": ["Proline Darty"] },
                              { "canonicalName": "ACME", "company-id": "acme" } ] }
                """);

        assertThat(service.isServiceBarometerPublisherBrand("PROLINE")).isTrue();
        assertThat(service.isServiceBarometerPublisherBrand("proline")).isTrue();
        assertThat(service.isServiceBarometerPublisherBrand("ACME")).isFalse();
    }

    @Test
    void incompleteServiceBarometerEntriesFallBackWithoutFailingTheBrand() throws Exception {
        BrandService service = referential("""
                { "version": 3,
                  "serviceBarometerEditions": [
                    { "edition": "2026", "families": [ { "family": "televiseur", "verticalIds": ["tv"] },
                                                       { "verticalIds": ["oven"] } ] },
                    { "number": 8 }
                  ],
                  "brands": [
                    { "canonicalName": "ACME", "company-id": "acme",
                      "serviceBarometer": [
                        { "edition": "2026", "family": "televiseur", "reliability": 201, "repairability": -1,
                          "durability": 150.5, "url": "https://example.org/acme-tv" },
                        { "edition": "2026", "family": "televiseur", "reliability": "n/a", "durability": 120,
                          "url": "https://example.org/acme-tv-bis" },
                        { "edition": "2026", "family": "televiseur", "reliability": 150 },
                        { "family": "televiseur", "reliability": 150, "url": "https://example.org/no-edition" },
                        { "edition": "2026", "reliability": 150, "url": "https://example.org/no-family" },
                        { "edition": "2026", "family": "aspirateur", "reliability": 90,
                          "url": "https://example.org/unknown-family" },
                        { "edition": "2019", "family": "televiseur", "reliability": 80,
                          "url": "https://example.org/unknown-edition" }
                      ] }
                  ] }
                """);

        assertThat(service.getCompany("acme").orElseThrow().getName()).isEqualTo("Acme");
        assertThat(service.resolve("acme").getCompany().getName()).isEqualTo("Acme");

        List<ServiceBarometerRating> notes = service.serviceBarometer("ACME");
        assertThat(notes).extracting(ServiceBarometerRating::getUrl).containsExactly(
                "https://example.org/acme-tv", "https://example.org/acme-tv-bis",
                "https://example.org/unknown-family", "https://example.org/unknown-edition");
        ServiceBarometerRating outOfBounds = notes.get(0);
        assertThat(outOfBounds.getReliability()).isNull();
        assertThat(outOfBounds.getRepairability()).isNull();
        assertThat(outOfBounds.getDurability()).isNull();
        ServiceBarometerRating notANumber = notes.get(1);
        assertThat(notANumber.getReliability()).isNull();
        assertThat(notANumber.getDurability()).as("other notes of the entry are kept").isEqualTo(120);
        assertThat(notes.get(2).getReliability()).isEqualTo(90);

        assertThat(service.getReferential().getServiceBarometerEditions())
                .extracting(ServiceBarometerEdition::getEdition).containsExactly("2026");
        ServiceBarometerEdition edition = service.getReferential().serviceBarometerEdition("2026").orElseThrow();
        assertThat(edition.getFamilies()).extracting(ServiceBarometerFamily::getFamily).containsExactly("televiseur");
        assertThat(edition.family("aspirateur")).isEmpty();
        assertThat(service.getReferential().serviceBarometerEdition("2019")).isEmpty();
        assertThat(service.serviceBarometer("UNKNOWN BRAND")).isEmpty();
    }

    /**
     * Loads a verbatim fixture of {@code main} and checks that the referential and
     * the given companies keep every value once read and serialised again.
     */
    private BrandService loadWithoutLosingAField(String fixture, List<String> companies) throws Exception {
        String referentialJson = resource(fixture, "brands-company-mapping.json");
        BrandService service = new BrandService(remoteFileCachingService, serialisationService,
                () -> referentialJson, id -> resource(fixture, "brands/" + id + ".json"));

        JsonNode rawReferential = serialisationService.jsonMapper().readTree(referentialJson);
        assertThat(service.getReferential().getBrands()).hasSize(rawReferential.get("brands").size());
        assertSameValues("referential", rawReferential,
                serialisationService.jsonMapper().valueToTree(service.getReferential()));

        // GOU-4473: no news on main yet, the additive fields read as absent
        assertThat(service.getReferential().getBrands()).allSatisfy(
                entry -> assertThat(entry.getNewsQuery()).isNull());
        assertThat(service.getReferential().getBrands()).allSatisfy(
                entry -> assertThat(service.news(entry.getCanonicalName())).isEmpty());

        for (String id : companies) {
            Company company = service.getCompany(id).orElseThrow();
            assertThat(company.getNews()).as(id).isEmpty();
            assertSameValues(id, serialisationService.jsonMapper().readTree(resource(fixture, "brands/" + id + ".json")),
                    serialisationService.jsonMapper().valueToTree(company));
        }
        return service;
    }

    /**
     * Loads a referential through {@link BrandService}, every company being
     * {@code Acme}.
     */
    private BrandService referential(String json) throws Exception {
        return new BrandService(remoteFileCachingService, serialisationService, () -> json,
                id -> """
                        { "schemaVersion": 3, "id": "acme", "name": "Acme" }
                        """);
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

    private static String resource(String fixture, String path) throws Exception {
        try (InputStream in = BrandReferentialCompatibilityTest.class.getResourceAsStream(fixture + path)) {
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
