package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.brand.model.ManufacturingSite;
import org.open4goods.brand.model.SiteConfidence;
import org.open4goods.brand.model.SourcedReference;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Manufacturing sites displayed for a brand in one vertical: manufacturer, then
 * group, then nothing, and only sites backed by a licensed source, without
 * false precision.
 */
class BrandServiceManufacturingSitesTest {

    private static final String REFERENTIAL = """
            {
              "version": 3,
              "brands": [
                { "canonicalName": "ACME", "company-id": "acme", "synonyms": ["Acme Home"],
                  "manufacturers": [
                    { "categories": ["fridge"], "company-id": "acme-cooling",
                      "sources": [{ "url": "https://example.org/cooling", "license": "CC0-1.0" }] }
                  ] },
                { "canonicalName": "LONE", "company-id": "lone" },
                { "canonicalName": "NAMEONLY", "companyName": "Name Only SA" }
              ]
            }
            """;

    private static final Map<String, String> COMPANIES = Map.of(
            "acme", """
                    { "schemaVersion": 3, "id": "acme", "name": "Acme", "parentCompanyId": "acme-group",
                      "manufacturing": [
                        { "categories": ["tv"], "country": "PL", "city": "Mława", "lat": 53.1, "lon": 20.4,
                          "confidence": "group_factory",
                          "sources": [
                            { "url": "https://example.org/mlawa", "label": "Plant", "license": "CC0-1.0",
                              "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/" },
                            { "url": "https://example.org/press" }
                          ] },
                        { "categories": ["tv"], "country": "CN", "confidence": "group_factory",
                          "sources": [{ "url": "https://example.org/cn" }] },
                        { "categories": ["tv"], "country": "VN",
                          "sources": [{ "url": "https://example.org/vn", "license": "CC0-1.0" }] },
                        { "categories": ["washing-machine"], "country": "TR", "city": "Manisa", "lat": 38.6,
                          "lon": 27.4, "operator": "Acme Turkey", "confidence": "merchant_declared_country",
                          "sources": [{ "url": "https://example.org/offer", "license": "Licence Ouverte 2.0" }] },
                        { "categories": ["washing-machine"], "country": "HU", "confidence": "group_factory",
                          "sources": [{ "license": "CC0-1.0" }] }
                      ] }
                    """,
            "acme-cooling", """
                    { "schemaVersion": 3, "id": "acme-cooling", "name": "Acme Cooling", "parentCompanyId": "acme-group",
                      "manufacturing": [
                        { "categories": ["fridge"], "country": "IT", "confidence": "group_factory",
                          "sources": [{ "url": "https://example.org/it" }] }
                      ] }
                    """,
            "acme-group", """
                    { "schemaVersion": 3, "id": "acme-group", "name": "Acme Group",
                      "manufacturing": [
                        { "country": "KR", "city": "Suwon", "confidence": "group_factory",
                          "sources": [{ "url": "https://example.org/kr", "license": "Données publiées par la société" }] },
                        { "categories": ["oven"], "country": "FR", "confidence": "group_factory",
                          "sources": [{ "url": "https://example.org/fr", "license": "CC0-1.0" }] }
                      ] }
                    """,
            "lone", """
                    { "schemaVersion": 3, "id": "lone", "name": "Lone",
                      "manufacturing": [
                        { "categories": ["tv"], "country": "DE", "confidence": "group_factory",
                          "sources": [{ "url": "https://example.org/de", "license": "CC0-1.0" }] }
                      ] }
                    """);

    private final RemoteFileCachingService remoteFileCachingService = mock(RemoteFileCachingService.class);
    private final SerialisationService serialisationService = new SerialisationService();

    @Test
    void manufacturerSitesWinOverGroup() throws Exception {
        BrandService service = service();

        List<ManufacturingSite> tv = service.displayedManufacturingSites("Acme Home", "tv");

        assertThat(tv).extracting(ManufacturingSite::getCountry).containsExactly("PL");
        ManufacturingSite plant = tv.get(0);
        assertThat(plant.getCity()).isEqualTo("Mława");
        assertThat(plant.hasCoordinates()).isTrue();
        assertThat(plant.getSources()).as("only licensed sources are displayed")
                .extracting(SourcedReference::getUrl).containsExactly("https://example.org/mlawa");
        assertThat(plant.getSources().get(0).getLicenseUrl())
                .isEqualTo("https://creativecommons.org/publicdomain/zero/1.0/");
    }

    @Test
    void groupSitesWhenManufacturerHasNoDisplayableSite() throws Exception {
        BrandService service = service();

        assertThat(service.displayedManufacturingSites("ACME", "oven")).extracting(ManufacturingSite::getCountry)
                .containsExactly("KR", "FR");
        assertThat(service.displayedManufacturingSites("ACME", "fridge"))
                .as("category manufacturer acme-cooling has only an unlicensed site, its group acme-group is used")
                .extracting(ManufacturingSite::getCountry).containsExactly("KR");
    }

    @Test
    void siteWithoutCategoriesAppliesToAllVerticals() throws Exception {
        BrandService service = service();

        assertThat(service.displayedManufacturingSites("ACME", "dishwasher")).extracting(ManufacturingSite::getCountry)
                .containsExactly("KR");
        assertThat(service.displayedManufacturingSites("ACME", null)).extracting(ManufacturingSite::getCountry)
                .containsExactly("KR");
    }

    @Test
    void emptyWithoutDisplayableSiteOrGroup() throws Exception {
        BrandService service = service();

        assertThat(service.displayedManufacturingSites("LONE", "oven")).isEmpty();
        assertThat(service.displayedManufacturingSites("NAMEONLY", "tv")).isEmpty();
        assertThat(service.displayedManufacturingSites("NOT A BRAND", "tv")).isEmpty();
        assertThat(service.displayedManufacturingSites(null, "tv")).isEmpty();
        assertThat(service.displayedManufacturingSites("LONE", "tv")).extracting(ManufacturingSite::getCountry)
                .containsExactly("DE");
    }

    @Test
    void merchantDeclaredCountryKeepsCountryAndSourcesOnly() throws Exception {
        BrandService service = service();

        ManufacturingSite declared = service.displayedManufacturingSites("ACME", "washing-machine").get(0);

        assertThat(declared.getCountry()).isEqualTo("TR");
        assertThat(declared.getConfidence()).isEqualTo(SiteConfidence.MERCHANT_DECLARED_COUNTRY);
        assertThat(declared.getCity()).isNull();
        assertThat(declared.getLat()).isNull();
        assertThat(declared.getLon()).isNull();
        assertThat(declared.getOperator()).isNull();
        assertThat(declared.getSources()).extracting(SourcedReference::getLicense)
                .containsExactly("Licence Ouverte 2.0");
        ManufacturingSite referential = service.getCompany("acme").orElseThrow().getManufacturing().get(3);
        assertThat(referential.getCity()).as("the referential site is left unchanged").isEqualTo("Manisa");
        assertThat(referential.hasCoordinates()).isTrue();
    }

    @Test
    void discardedSitesAreLoggedOnceWithAWarning() throws Exception {
        BrandService service = service();
        Logger logger = (Logger) LoggerFactory.getLogger(BrandService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            service.displayedManufacturingSites("ACME", "tv");
            service.displayedManufacturingSites("ACME", "washing-machine");
            service.displayedManufacturingSites("ACME", "tv");

            assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .containsExactly(
                            "Manufacturing site CN of company acme not displayed for vertical tv: no source with url and license",
                            "Manufacturing site VN of company acme not displayed for vertical tv: unknown confidence",
                            "Manufacturing site HU of company acme not displayed for vertical washing-machine: no source with url and license");
        } finally {
            logger.detachAppender(logs);
        }
    }

    private BrandService service() throws Exception {
        CompanyLoader loader = id -> {
            String json = COMPANIES.get(id);
            if (json == null) {
                throw new IllegalArgumentException("Not found: " + id);
            }
            return json;
        };
        return new BrandService(remoteFileCachingService, serialisationService, () -> REFERENTIAL, loader);
    }
}
