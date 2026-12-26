package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationClickRefProperties;
import org.open4goods.nudgerfrontapi.service.exception.InvalidAffiliationTokenException;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.services.contribution.service.ContributionService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Unit tests for {@link AffiliationService}.
 */
@ExtendWith(MockitoExtension.class)
class AffiliationServiceTest {

    private static final String AWIN_URL = "https://www.awin1.com/cread.php?awinmid=1&awinaffid=2&clickref=x";

    @Mock
    private ContributionVoteRepository contributionVoteRepository;

    @Mock
    private AffiliationClickRepository affiliationClickRepository;

    private AffiliationService affiliationService;

    @BeforeEach
    void setUp() {
        affiliationService = new AffiliationService(new SerialisationService(), contributionVoteRepository,
                affiliationClickRepository, new AffiliationClickRefService(new AffiliationClickRefProperties()),
                AffiliationTargetTestSupport.shipped("darty.com"));
    }

    private AffiliationService serviceWithAwinClickRef() {
        AffiliationClickRefProperties properties = new AffiliationClickRefProperties();
        properties.setAwinEnabled(true);
        return new AffiliationService(new SerialisationService(), contributionVoteRepository,
                affiliationClickRepository, new AffiliationClickRefService(properties),
                AffiliationTargetTestSupport.shipped("darty.com"));
    }

    /** GOU-4562: the Google CSS input carries this link, so the same offer must always give the same token. */
    @Test
    void sameOfferGivesTheSameToken() {
        String first = affiliationService.encryptAffiliationLink("darty.com", "https://darty.com/p", "4006381333931");
        assertThat(affiliationService.encryptAffiliationLink("darty.com", "https://darty.com/p", "4006381333931"))
                .isEqualTo(first);
        assertThat(affiliationService.encryptAffiliationLink("darty.com", "https://darty.com/q", "4006381333931"))
                .isNotEqualTo(first);
        assertThat(affiliationService.decryptAffiliationLink(first).getUrl()).isEqualTo("https://darty.com/p");
    }

    @Test
    void trackRedirectShouldKeepTheTokenUrlWhenTheClickRefIsSwitchedOff() {
        String token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");

        assertEquals(AWIN_URL, affiliationService.trackRedirect(token, null, null));
    }

    @Test
    void trackRedirectShouldWriteTheClickIdIntoTheAwinClickRef() {
        AffiliationService service = serviceWithAwinClickRef();
        String token = service.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");

        String url = service.trackRedirect(token, null, null);

        ArgumentCaptor<AffiliationClick> clickCaptor = ArgumentCaptor.forClass(AffiliationClick.class);
        verify(affiliationClickRepository).save(clickCaptor.capture());
        String clickId = clickCaptor.getValue().getId();
        assertEquals("https://www.awin1.com/cread.php?awinmid=1&awinaffid=2&clickref=" + clickId, url);
        // The legacy vote keeps the URL of the token.
        ArgumentCaptor<ContributionVote> voteCaptor = ArgumentCaptor.forClass(ContributionVote.class);
        verify(contributionVoteRepository).save(voteCaptor.capture());
        assertEquals(AWIN_URL, voteCaptor.getValue().getUrl());
    }

    @Test
    void trackRedirectShouldWriteTheGeneratedClickIdEvenWhenTheClickIsNotSaved() {
        AffiliationService service = serviceWithAwinClickRef();
        String token = service.encryptAffiliationLink("darty.com", AWIN_URL);
        ArgumentCaptor<AffiliationClick> clickCaptor = ArgumentCaptor.forClass(AffiliationClick.class);
        doThrow(new RuntimeException("Elasticsearch unavailable")).when(affiliationClickRepository)
                .save(clickCaptor.capture());

        String url = service.trackRedirect(token, null, null);

        assertThat(clickCaptor.getValue().getId()).isNotBlank();
        assertEquals("https://www.awin1.com/cread.php?awinmid=1&awinaffid=2&clickref=" + clickCaptor.getValue().getId(),
                url);
    }

    @Test
    void encryptAndDecryptShouldRoundTripContributionVote() {
        String token = affiliationService.encryptAffiliationLink("datasource", "https://example.com");

        ContributionVote vote = affiliationService.decryptAffiliationLink(token);

        assertEquals("datasource", vote.getDatasourceName());
        assertEquals("https://example.com", vote.getUrl());
        assertThat(vote.getGtin()).isNull();
    }

    @Test
    void encryptShouldCarryTheProductGtin() {
        String token = affiliationService.encryptAffiliationLink("datasource", "https://example.com", "0123456789012");

        assertThat(affiliationService.decryptAffiliationLink(token).getGtin()).isEqualTo("0123456789012");
    }

    @Test
    void trackRedirectShouldRecordAClickWithoutPersonalData() {
        String token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");
        long before = System.currentTimeMillis();

        String url = affiliationService.trackRedirect(token, "/fours/four-encastrable", null);

        assertEquals(AWIN_URL, url);
        ArgumentCaptor<AffiliationClick> clickCaptor = ArgumentCaptor.forClass(AffiliationClick.class);
        verify(affiliationClickRepository).save(clickCaptor.capture());
        AffiliationClick click = clickCaptor.getValue();
        assertThat(click.getId()).isNotBlank();
        assertThat(click.getTs()).isBetween(before, System.currentTimeMillis());
        assertThat(click.getNetwork()).isEqualTo("awin");
        assertThat(click.getMerchant()).isEqualTo("darty.com");
        assertThat(click.getGtin()).isEqualTo("0123456789012");
        assertThat(click.getOriginPath()).isEqualTo("/fours/four-encastrable");
        assertThat(click.getTargetHost()).isEqualTo("www.awin1.com");

        // The serialised document holds no IP, no user agent and not the full target URL.
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(click);
        assertThat(mapper.readValue(json, java.util.Map.class).keySet())
                .containsExactlyInAnyOrder("id", "ts", "network", "merchant", "gtin", "originPath", "contentPath",
                        "targetHost");
        assertThat(json).doesNotContain("cread.php", "clickref");
    }

    @Test
    void trackRedirectShouldAcceptLegacyTokensWithoutGtinNorOrigin() {
        String token = affiliationService.encryptAffiliationLink("darty.com", "https://www.darty.com/p/1");

        affiliationService.trackRedirect(token, null, null);

        ArgumentCaptor<AffiliationClick> clickCaptor = ArgumentCaptor.forClass(AffiliationClick.class);
        verify(affiliationClickRepository).save(clickCaptor.capture());
        assertThat(clickCaptor.getValue().getGtin()).isNull();
        assertThat(clickCaptor.getValue().getOriginPath()).isNull();
        assertThat(clickCaptor.getValue().getContentPath()).isNull();
        assertThat(clickCaptor.getValue().getNetwork()).isEqualTo("other");
    }

    @Test
    void trackRedirectShouldKeepWritingTheVoteWithoutIpNorUserAgent() {
        // A token of the former format (id, ts) still redirects; the ip/ua it may carry must never be stored.
        ContributionVote former = new ContributionVote("darty.com", AWIN_URL);
        former.setIp("203.0.113.5");
        former.setUa("Mozilla/5.0");
        String token = encode(former);
        ContributionVote original = affiliationService.decryptAffiliationLink(token);

        String url = affiliationService.trackRedirect(token, null, null);

        ArgumentCaptor<ContributionVote> voteCaptor = ArgumentCaptor.forClass(ContributionVote.class);
        verify(contributionVoteRepository).save(voteCaptor.capture());
        ContributionVote saved = voteCaptor.getValue();
        assertThat(saved.getIp()).isNull();
        assertThat(saved.getUa()).isNull();
        assertEquals(ContributionService.DEFAULT_VOTE, saved.getVote());
        assertNotEquals(original.getId(), saved.getId());
        assertEquals(original.getUrl(), url);
    }

    @Test
    void trackRedirectShouldRefuseAForgedTokenAndRecordNothing() {
        String token = encode(new ContributionVote("example.com", "https://example.com"));

        assertThrows(InvalidAffiliationTokenException.class, () -> affiliationService.trackRedirect(token, null, null));

        org.mockito.Mockito.verifyNoInteractions(affiliationClickRepository, contributionVoteRepository);
    }

    @Test
    void decryptShouldThrowWhenTokenIsInvalid() {
        assertThrows(InvalidAffiliationTokenException.class,
                () -> affiliationService.decryptAffiliationLink("not-a-valid-token"));
    }

    @Test
    void trackRedirectShouldFailOpenWhenPersistenceThrows() {
        String token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL);
        doThrow(new RuntimeException("Elasticsearch unavailable")).when(affiliationClickRepository).save(any());
        doThrow(new RuntimeException("Elasticsearch unavailable")).when(contributionVoteRepository).save(any());

        String url = affiliationService.trackRedirect(token, "/fours/foo", null);

        assertEquals(AWIN_URL, url);
    }

    @Test
    void trackRedirectShouldStillWriteTheVoteWhenTheClickFails() {
        String token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL);
        doThrow(new RuntimeException("Elasticsearch unavailable")).when(affiliationClickRepository).save(any());

        affiliationService.trackRedirect(token, null, null);

        verify(contributionVoteRepository).save(any(ContributionVote.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/fours/four-encastrable", "/fr-FR/fours/foo-0123456789012", "/a%20b"})
    void sanitiseOriginPathShouldKeepBarePaths(String path) {
        assertThat(AffiliationService.sanitiseOriginPath(path)).isEqualTo(path);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"fours/foo", "https://nudger.fr/fours/foo", "//evil.example/x", "/fours/foo?utm=1",
            "/fours/foo#offers", "/fours foo", "/fours/\tfoo", "/fours/\u0000foo"})
    void sanitiseOriginPathShouldIgnoreAnythingElse(String path) {
        assertThat(AffiliationService.sanitiseOriginPath(path)).isNull();
    }

    @Test
    void sanitiseOriginPathShouldCapTheLength() {
        String max = "/" + "a".repeat(AffiliationService.MAX_ORIGIN_PATH_LENGTH - 1);

        assertThat(AffiliationService.sanitiseOriginPath(max)).isEqualTo(max);
        assertThat(AffiliationService.sanitiseOriginPath(max + "a")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/blog/x", "/guides/x", "/blog/choisir-un-four", "/guides/lave-linge/bien-choisir",
            "/mcp/claude", "/mcp/autre"})
    void trackRedirectShouldStoreAValidContentPath(String contentPath) {
        String token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");

        String url = affiliationService.trackRedirect(token, "/fours/four-encastrable", contentPath);

        assertEquals(AWIN_URL, url);
        ArgumentCaptor<AffiliationClick> clickCaptor = ArgumentCaptor.forClass(AffiliationClick.class);
        verify(affiliationClickRepository).save(clickCaptor.capture());
        assertThat(clickCaptor.getValue().getContentPath()).isEqualTo(contentPath);
        assertThat(clickCaptor.getValue().getOriginPath()).isEqualTo("/fours/four-encastrable");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"/fours/x", "https://nudger.fr/blog/x", "//nudger.fr/blog/x", "/blog/x?y", "/blog/x#y",
            "/blog/x y", "/guides/\u0000x", "blog/x", "/blog", "/guides", "/blogs/x", "/fr-FR/blog/x", "/mcp",
            "/mcp/claude?x"})
    void trackRedirectShouldIgnoreAnInvalidContentPathAndStillRedirect(String contentPath) {
        String token = affiliationService.encryptAffiliationLink("darty.com", AWIN_URL);

        String url = affiliationService.trackRedirect(token, "/fours/four-encastrable", contentPath);

        assertEquals(AWIN_URL, url);
        ArgumentCaptor<AffiliationClick> clickCaptor = ArgumentCaptor.forClass(AffiliationClick.class);
        verify(affiliationClickRepository).save(clickCaptor.capture());
        assertThat(clickCaptor.getValue().getContentPath()).isNull();
        assertThat(clickCaptor.getValue().getOriginPath()).isEqualTo("/fours/four-encastrable");
    }

    @Test
    void sanitiseContentPathShouldAcceptQuestionPages() {
        assertThat(AffiliationService.sanitiseContentPath("/questions/quel-lave-linge"))
                .isEqualTo("/questions/quel-lave-linge");
        assertThat(AffiliationService.sanitiseContentPath("/question/x")).isNull();
    }

    @Test
    void sanitiseContentPathShouldCapTheLength() {
        String max = "/blog/" + "a".repeat(AffiliationService.MAX_ORIGIN_PATH_LENGTH - "/blog/".length());

        assertThat(max).hasSize(200);
        assertThat(AffiliationService.sanitiseContentPath(max)).isEqualTo(max);
        assertThat(AffiliationService.sanitiseContentPath(max + "a")).isNull();
    }

    private static String encode(ContributionVote vote) {
        try {
            SerialisationService serialisation = new SerialisationService();
            return java.net.URLEncoder.encode(serialisation.compressString(serialisation.toJson(vote)),
                    java.nio.charset.Charset.defaultCharset());
        }
        catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Test
    void resolveCrawlerRedirectShouldKeepTheTokenUrlAndRecordNothing() {
        AffiliationService service = serviceWithAwinClickRef();
        String token = service.encryptAffiliationLink("darty.com", AWIN_URL, "0123456789012");

        assertEquals(AWIN_URL, service.resolveCrawlerRedirect(token, "Storebot-Google"));

        org.mockito.Mockito.verifyNoInteractions(affiliationClickRepository, contributionVoteRepository);
    }

    @Test
    void resolveCrawlerRedirectShouldRejectAnInvalidToken() {
        assertThrows(InvalidAffiliationTokenException.class,
                () -> affiliationService.resolveCrawlerRedirect("broken", "Storebot-Google"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "a b", "a/b", "é",
            "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"})
    void sanitiseCrawlerTokenShouldIgnoreAbsentBlankOrMalformedValues(String value) {
        assertEquals(null, AffiliationService.sanitiseCrawlerToken(value));
    }

    @Test
    void malformedCrawlerTokenShouldBeLoggedInPrintableAsciiOnly() {
        Logger logger = (Logger) LoggerFactory.getLogger(AffiliationService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // U+0085 (NEL) is a C1 control character: it can reach the header through Tomcat's ISO-8859-1 decoding.
            assertEquals(null, AffiliationService.sanitiseCrawlerToken("a\u0085b"));
            assertThat(logs.list).singleElement().extracting(ILoggingEvent::getFormattedMessage, STRING)
                    .contains("starts with 'a?b'").doesNotContain("\u0085");
        }
        finally {
            logger.detachAppender(logs);
        }
    }

    @Test
    void sanitiseCrawlerTokenShouldKeepTheTrimmedToken() {
        assertEquals("Storebot-Google", AffiliationService.sanitiseCrawlerToken("  Storebot-Google "));
        assertEquals("a.b_c-9", AffiliationService.sanitiseCrawlerToken("a.b_c-9"));
        assertEquals("x".repeat(64), AffiliationService.sanitiseCrawlerToken("x".repeat(64)));
    }
}
