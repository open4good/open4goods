package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.brand.model.BrandNews;
import org.open4goods.brand.model.Company;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A press article of a company file is kept only when every rule passes; any
 * other is dropped with a warning naming the brand and the reason, and never
 * fails the company load (GOU-4473).
 */
class BrandNewsLoadingTest {

    private static final String VALID = """
            { "brand": "ACME", "title": "Acme ouvre une usine de lave-linge en France",
              "url": "https://www.example.fr/economie/acme-usine", "domain": "example.fr", "language": "fr",
              "seenAt": "2026-12-15T08:30:00Z", "collectedFrom": "GDELT",
              "review": { "by": "goulven", "at": "2026-12-22T10:15:00Z",
                          "ref": "GOU-4481/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21" } }
            """;
    private static final String REFERENTIAL = """
            { "version": 3, "brands": [
                { "canonicalName": "ACME", "company-id": "acme", "synonyms": ["Acme Home"],
                  "newsQuery": "\\"Acme\\" (lave-linge OR four)" },
                { "canonicalName": "ACMETV", "company-id": "acme" },
                { "canonicalName": "OTHER", "company-id": "other" } ] }
            """;

    private final RemoteFileCachingService remoteFileCachingService = mock(RemoteFileCachingService.class);
    private final SerialisationService serialisationService = new SerialisationService();
    private final Logger logger = (Logger) LoggerFactory.getLogger(Company.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    @Test
    void validArticleIsKeptWithEveryField() throws Exception {
        Company company = company("[" + VALID + "]");

        BrandNews article = company.getNews().get(0);
        assertThat(company.getNews()).hasSize(1);
        assertThat(article.getBrand()).isEqualTo("ACME");
        assertThat(article.getTitle()).isEqualTo("Acme ouvre une usine de lave-linge en France");
        assertThat(article.getUrl()).isEqualTo("https://www.example.fr/economie/acme-usine");
        assertThat(article.getDomain()).isEqualTo("example.fr");
        assertThat(article.getLanguage()).isEqualTo("fr");
        assertThat(article.getSeenAt()).isEqualTo("2026-12-15T08:30:00Z");
        assertThat(article.seenAtInstant()).hasValueSatisfying(
                instant -> assertThat(instant).hasToString("2026-12-15T08:30:00Z"));
        assertThat(article.getCollectedFrom()).isEqualTo("GDELT");
        assertThat(article.getReview().getBy()).isEqualTo("goulven");
        assertThat(article.getReview().getAt()).isEqualTo("2026-12-22T10:15:00Z");
        assertThat(article.getReview().getRef()).isEqualTo("GOU-4481/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21");
        assertThat(warnings()).isEmpty();
    }

    static Stream<Arguments> validVariants() {
        return Stream.of(
                Arguments.of("review.at", "2026-12-15T08:30:00Z"),
                Arguments.of("review.at", "2026-12-22T11:15:00.123+01:00"),
                Arguments.of("review.ref", "GOU-1/3F0C2A4E-8B1D-4C6F-9A2E-5D7B1C0E4F21"),
                Arguments.of("url", "https://example.fr/economie/acme-usine?utm=x#top"),
                Arguments.of("url", "HTTPS://WWW.Example.FR/economie/acme-usine"),
                Arguments.of("title", "x".repeat(BrandNews.MAX_TITLE_LENGTH)),
                Arguments.of("title", "Lave-linge à moins de 500 € : Acme < Bosch ? « Non » & l'été"));
    }

    @ParameterizedTest(name = "{0} = {1} is kept")
    @MethodSource("validVariants")
    void validVariantIsKept(String field, Object value) throws Exception {
        Company company = company("[" + with(field, value) + "]");

        assertThat(company.getNews()).hasSize(1);
        assertThat(warnings()).isEmpty();
    }

    static Stream<Arguments> defects() {
        return Stream.of(
                Arguments.of("brand", null, "missing brand"),
                Arguments.of("brand", " ", "missing brand"),
                Arguments.of("review", null, "review.by is not goulven"),
                Arguments.of("review", "goulven", "review.by is not goulven"),
                Arguments.of("review.by", null, "review.by is not goulven"),
                Arguments.of("review.by", "Goulven", "review.by is not goulven"),
                Arguments.of("review.by", "goulven@example.org", "review.by is not goulven"),
                Arguments.of("review.by", "8f1e2d3c-4b5a-4c6d-8e7f-9a0b1c2d3e4f", "review.by is not goulven"),
                Arguments.of("review.by", "qa", "review.by is not goulven"),
                Arguments.of("review.ref", null, "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "https://paperclip.example/GOU/issues/GOU-4481",
                        "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "https://paperclip.example/GOU-4481/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21",
                        "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "GOU-4481", "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "GOU-4481/not-a-uuid", "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "GOU-0/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21",
                        "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "gou-4481/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21",
                        "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.ref", "GOU-4481/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21 ",
                        "review.ref is not GOU-<n>/<interactionId>"),
                Arguments.of("review.at", null, "review.at is not an ISO 8601 date-time"),
                Arguments.of("review.at", "22/12/2026", "review.at is not an ISO 8601 date-time"),
                Arguments.of("review.at", "2026-12-22", "review.at is not an ISO 8601 date-time"),
                Arguments.of("review.at", "2026-12-22T10:15:00", "review.at is not an ISO 8601 date-time"),
                Arguments.of("review.at", "2026-12-15T08:29:59Z", "review.at is before seenAt"),
                Arguments.of("review.at", "2026-12-15T09:29:59+01:00", "review.at is before seenAt"),
                Arguments.of("seenAt", null, "seenAt is not an ISO 8601 date-time"),
                Arguments.of("seenAt", "20261215T083000Z", "seenAt is not an ISO 8601 date-time"),
                Arguments.of("url", null, "url is not an absolute https URL"),
                Arguments.of("url", "http://www.example.fr/economie/acme-usine", "url is not an absolute https URL"),
                Arguments.of("url", "javascript:alert(1)", "url is not an absolute https URL"),
                Arguments.of("url", "data:text/html,<script>alert(1)</script>", "url is not an absolute https URL"),
                Arguments.of("url", "/economie/acme-usine", "url is not an absolute https URL"),
                Arguments.of("url", "//www.example.fr/economie/acme-usine", "url is not an absolute https URL"),
                Arguments.of("url", "https:/economie/acme-usine", "url is not an absolute https URL"),
                Arguments.of("url", "https://www.example.fr/une page", "url is not an absolute https URL"),
                Arguments.of("domain", null, "domain null does not match url host example.fr"),
                Arguments.of("domain", "www.example.fr", "domain www.example.fr does not match url host example.fr"),
                Arguments.of("domain", "Example.fr", "domain Example.fr does not match url host example.fr"),
                Arguments.of("domain", "other.fr", "domain other.fr does not match url host example.fr"),
                Arguments.of("title", null, "title is blank"),
                Arguments.of("title", "  ", "title is blank"),
                Arguments.of("title", 2026, "title is blank"),
                Arguments.of("title", "x".repeat(BrandNews.MAX_TITLE_LENGTH + 1), "title is blank"),
                Arguments.of("title", "Acme <b>ouvre</b> une usine", "title is blank"),
                Arguments.of("title", "Acme ouvre une usine<script>alert(1)</script>", "title is blank"),
                Arguments.of("title", "Acme ouvre une usine <!-- x -->", "title is blank"),
                Arguments.of("title", "Acme ouvre une usine </p>", "title is blank"),
                Arguments.of("title", "<?xml version=\"1.0\"?> Acme", "title is blank"),
                Arguments.of("title", "Acme ouvre\nune usine", "title is blank"),
                Arguments.of("title", "Acme ouvre\u0007une usine", "title is blank"),
                Arguments.of("collectedFrom", null, "collectedFrom is not GDELT"),
                Arguments.of("collectedFrom", "gdelt", "collectedFrom is not GDELT"),
                Arguments.of("collectedFrom", "NewsAPI", "collectedFrom is not GDELT"),
                Arguments.of("language", null, "language is not fr"),
                Arguments.of("language", "en", "language is not fr"),
                Arguments.of("language", "FR", "language is not fr"));
    }

    @ParameterizedTest(name = "{0} = {1} is dropped: {2}")
    @MethodSource("defects")
    void articleBreakingARuleIsDroppedAndLogged(String field, Object value, String reason) throws Exception {
        Company company = company("[" + with(field, value) + "]");

        assertThat(company.getName()).as("company still loaded").isEqualTo("Acme");
        assertThat(company.getNews()).isEmpty();
        assertThat(warnings()).singleElement().satisfies(message -> {
            assertThat(message).contains(" in company acme: " + reason);
            if (!"brand".equals(field)) {
                assertThat(message).contains(" of brand ACME ");
            }
        });
    }

    @Test
    void fileMixingValidAndInvalidArticlesKeepsTheValidOnesInOrder() throws Exception {
        String news = "[" + String.join(",",
                with("url", "https://www.example.fr/a1"),
                with("url", "http://www.example.fr/a2"),
                "\"not an object\"",
                with("review.by", "qa"),
                with("url", "https://example.fr/a3"),
                with("review", "GOU-4481/3f0c2a4e-8b1d-4c6f-9a2e-5d7b1c0e4f21"),
                with("title", "<i>Acme</i>"),
                with("url", "https://www.example.fr/a4")) + "]";
        Company company = company(news);

        assertThat(company.getName()).isEqualTo("Acme");
        assertThat(company.getCommitments()).as("rest of the company loaded").hasSize(1);
        assertThat(company.getNews()).extracting(BrandNews::getUrl).containsExactly(
                "https://www.example.fr/a1", "https://example.fr/a3", "https://www.example.fr/a4");
        assertThat(warnings()).containsExactly(
                "Ignoring news http://www.example.fr/a2 of brand ACME in company acme: url is not an absolute https URL",
                "Ignoring news of company acme: entry is not an object",
                "Ignoring news https://www.example.fr/economie/acme-usine of brand ACME in company acme: "
                        + "review.by is not goulven",
                "Ignoring news https://www.example.fr/economie/acme-usine of brand ACME in company acme: "
                        + "review.by is not goulven",
                "Ignoring news https://www.example.fr/economie/acme-usine of brand ACME in company acme: "
                        + "title is blank, longer than 300 characters or holds markup or control characters");
    }

    @Test
    void newsThatIsNotAnArrayNeverFailsTheCompany() throws Exception {
        Company company = company(VALID);

        assertThat(company.getName()).isEqualTo("Acme");
        assertThat(company.getNews()).isEmpty();
        assertThat(company.getCommitments()).hasSize(1);
        assertThat(warnings()).containsExactly("Ignoring news of company acme: not an array");
    }

    @Test
    void serviceListsTheValidatedArticlesOfTheBrandOnly() throws Exception {
        String news = "[" + String.join(",",
                with("url", "https://www.example.fr/acme"),
                with("brand", "Acme Home").replace("economie/acme-usine", "synonym"),
                with("brand", "ACMETV").replace("economie/acme-usine", "acmetv"),
                with("brand", "UNKNOWN").replace("economie/acme-usine", "unknown"),
                with("brand", "OTHER").replace("economie/acme-usine", "other"),
                with("language", "en")) + "]";
        BrandService service = new BrandService(remoteFileCachingService, serialisationService, () -> REFERENTIAL,
                id -> companyJson(id, news));

        assertThat(service.news("acme")).extracting(BrandNews::getUrl).containsExactly(
                "https://www.example.fr/acme", "https://www.example.fr/synonym");
        assertThat(service.news("Acme Home")).hasSize(2);
        assertThat(service.news("ACMETV")).extracting(BrandNews::getUrl)
                .containsExactly("https://www.example.fr/acmetv");
        assertThat(service.news("OTHER")).as("an article is read from the company of the brand only")
                .extracting(BrandNews::getUrl).containsExactly("https://www.example.fr/other");
        assertThat(service.news("UNKNOWN")).isEmpty();
        assertThat(service.news(null)).isEmpty();
        assertThat(service.getReferential().getBrands().get(0).getNewsQuery())
                .isEqualTo("\"Acme\" (lave-linge OR four)");
        assertThat(service.getReferential().getBrands().get(1).getNewsQuery()).isNull();
    }

    private Company company(String news) throws Exception {
        BrandService service = new BrandService(remoteFileCachingService, serialisationService, () -> """
                { "version": 3, "brands": [ { "canonicalName": "ACME", "company-id": "acme" } ] }
                """, id -> companyJson(id, news));
        return service.getCompany("acme").orElseThrow();
    }

    /** A company file whose {@code news} comes after its id, as the referential writes it. */
    private static String companyJson(String id, String news) {
        return """
                { "schemaVersion": 3, "id": "%s", "name": "%s",
                  "commitments": [ { "type": "bcorp", "value": true, "url": "https://www.bcorporation.net/acme" } ],
                  "news": %s }
                """.formatted(id, "acme".equals(id) ? "Acme" : "Other", news);
    }

    /**
     * @return the valid article with one field replaced ({@code review.x} for a
     *         review field), or removed when {@code value} is {@code null}
     */
    private String with(String field, Object value) {
        ObjectNode article = (ObjectNode) serialisationService.jsonMapper().readTree(VALID);
        ObjectNode target = article;
        String name = field;
        if (field.startsWith("review.")) {
            target = (ObjectNode) article.get("review");
            name = field.substring("review.".length());
        }
        if (value == null) {
            target.remove(name);
        } else {
            JsonNode node = serialisationService.jsonMapper().valueToTree(value);
            target.set(name, node);
        }
        return article.toString();
    }

    private List<String> warnings() {
        return logs.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage).toList();
    }
}
