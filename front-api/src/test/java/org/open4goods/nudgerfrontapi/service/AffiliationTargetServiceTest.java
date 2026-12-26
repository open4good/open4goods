package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.open4goods.model.affiliation.AffiliationPartner;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationClickRefProperties;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationTargetProperties;
import org.open4goods.nudgerfrontapi.service.exception.InvalidAffiliationTokenException;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Control of the {@code /contrib/} target (GOU-5221) through the real {@link AffiliationService}, with the domains and
 * merchants of the shipped {@code application.yml} and mocked repositories.
 */
class AffiliationTargetServiceTest {

    private static final String AWIN = "https://www.awin1.com/cread.php?awinmid=1&ued=";

    private final ContributionVoteRepository votes = mock(ContributionVoteRepository.class);
    private final AffiliationClickRepository clicks = mock(AffiliationClickRepository.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    /** No partner loaded: the api was unreachable at startup. */
    private final AffiliationTargetService withoutPartners = AffiliationTargetTestSupport.shipped();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger().addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger().detachAppender(logs);
    }

    private static Logger logger() {
        return (Logger) LoggerFactory.getLogger(AffiliationTargetService.class);
    }

    private AffiliationService affiliation(AffiliationTargetService targets) {
        return new AffiliationService(new SerialisationService(), votes, clicks,
                new AffiliationClickRefService(new AffiliationClickRefProperties()), targets);
    }

    private String follow(AffiliationTargetService targets, String merchant, String url) {
        AffiliationService service = affiliation(targets);
        return service.trackRedirect(service.encryptAffiliationLink(merchant, url), null, null);
    }

    private void assertRefused(AffiliationTargetService targets, String merchant, String url) {
        AffiliationService service = affiliation(targets);
        String token = service.encryptAffiliationLink(merchant, url);
        assertThatThrownBy(() -> service.trackRedirect(token, null, null))
                .isInstanceOf(InvalidAffiliationTokenException.class);
        assertThatThrownBy(() -> service.resolveCrawlerRedirect(token, "Storebot-Google"))
                .isInstanceOf(InvalidAffiliationTokenException.class);
        verifyNoInteractions(clicks, votes);
    }

    /** Every host measured in the prices and clicks of production passes on the configuration alone. */
    @ParameterizedTest
    @ValueSource(strings = { "www.awin1.com", "action.metaffiliation.com", "track.effiliation.com",
            "tc.tradetracker.net", "lzm.boulanger.com", "www.carrefour.fr", "www.bax-shop.fr",
            "qby.mda-electromenager.com", "partner.conrad.fr", "nvr.villatech.fr", "mqs.centrale-brico.com",
            "partner.aosom.fr", "www.amazon.fr", "www.amazon.com.be", "fr.shopping.rakuten.com", "rua.jequipemamaison.com" })
    void knownHostIsRedirectedAndRecordedOnce(String host) {
        String url = "https://" + host + "/p/1?x=2";

        assertThat(follow(withoutPartners, "Boulanger", url)).isEqualTo(url);

        verify(clicks).save(any(AffiliationClick.class));
        verify(votes).save(any(ContributionVote.class));
    }

    @Test
    void merchantNameOfTheTokenNeverAllowsItsOwnDomain() {
        assertRefused(withoutPartners, "example.com", "https://example.com/p");
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://awin1.com.example.com/", "https://exampleawin1.com/",
            "https://awin1.com@example.com/", "https://example.com@www.awin1.com/", "https://example.com\\@www.awin1.com/",
            "https://example.com\\.awin1.com/", "https://192.0.2.1/", "https://[2001:db8::1]/", "https://localhost/",
            "https://com/", "https://com.be/", "https://www.example.com.be/", "javascript:alert(1)//www.awin1.com", "ftp://www.awin1.com/", "//www.awin1.com/", " " })
    void lookalikeOrMalformedTargetIsRefused(String url) {
        assertRefused(withoutPartners, "Boulanger", url);
    }

    @ParameterizedTest
    @ValueSource(strings = { "https%3A%2F%2Fexample.com%2Fp", "https://example.com/p", "HTTPS%3a%2f%2fexample.com",
            "%2F%2Fexample.com", "//example.com", "%5C%5Cexample.com", "%2F%5Cexample.com", "https%3A%5Cexample.com",
            "https%3Aexample.com", "%20https%3A%2F%2Fexample.com", "%09%2F%2Fexample.com", "+//example.com",
            "ht%09tps%3A%2F%2Fexample.com", "https%253A%252F%252Fexample.com", "%25252F%25252Fexample.com",
            "https%3A%2F%2Fwww.carrefour.fr%40example.com", "https%3A%2F%2F192.0.2.1%2Fp",
            "https%3A%2F%2Fwww.carrefour.fr%2Fp&r=https%3A%2F%2Fexample.com",
            "https%3A%2F%2Fwww.carrefour.fr%2Fp%3Fr%3Dhttps%253A%252F%252Fexample.com",
            "https%3A%2F%2Fwww.carrefour.fr%2Fp%3Fr%3D%2F%2Fexample.com",
            "https%253A%252F%252Fexample.com%2Bhttps%3A%2F%2Fwww.carrefour.fr", "x#https://example.com",
            "x;redir=https://example.com", "%252525252525252Fx" })
    void unknownHostNestedInANetworkLinkIsRefused(String nested) {
        assertRefused(withoutPartners, "Boulanger", AWIN + nested);
    }

    @Test
    void unknownHostNestedInThePathIsRefused() {
        assertRefused(withoutPartners, "Boulanger", "https://www.awin1.com/go/https%3A%2F%2Fexample.com");
    }

    @ParameterizedTest
    @ValueSource(strings = { AWIN + "https%3A%2F%2Fwww.carrefour.fr%2Fp%2Fa-1%3Fu%3D1", AWIN + "https://www.boulanger.com/ref/1",
            AWIN + "https%253A%252F%252Fwww.darty.com%252Fp", AWIN + "%2Fnav%2Fp", AWIN + "https%3A%2F%2Fwww.carrefour.fr",
            "https://action.metaffiliation.com/trk.php?mclic=X&redir=https%3A%2F%2Fwww.darty.com%2Fp%3Fa%3D50%25",
            "https://www.carrefour.fr//p//a%20b?q=four|noir&t=12:30&n=50%",
            "https://rua.jequipemamaison.com/?P1" })
    void linkTowardsAKnownMerchantIsRedirected(String url) {
        assertThat(follow(AffiliationTargetTestSupport.shipped("darty.com"), "darty.com", url)).isEqualTo(url);
    }

    /** Portal URL and affiliate link of a partner loaded from the api are part of the reference. */
    @Test
    void partnerPortalAndAffiliateLinkAreAllowed() {
        AffiliationPartner partner = new AffiliationPartner();
        partner.setName("Shop");
        partner.setPortalUrl("https://www.shop-portal.fr/");
        partner.setAffiliationLink("https://go.shop-network.com/c?t={x}");
        AffiliationTargetService targets = AffiliationTargetTestSupport.service(
                AffiliationTargetTestSupport.shippedProperties(), List.of(partner, new AffiliationPartner()));

        targets.check("https://fr.shop-portal.fr/p");
        targets.check("https://go.shop-network.com/c?u=https%3A%2F%2Fwww.shop-portal.fr");
        assertThatThrownBy(() -> withoutPartners.check("https://fr.shop-portal.fr/p"))
                .isInstanceOf(InvalidAffiliationTokenException.class);
    }

    @ParameterizedTest
    @CsvSource({ "' boulanger ', Boulanger", "UBALDI, Ubaldi", "100% maison, 100% Maison", "Amazon.FR, amazon.fr",
            "Carrefour idealo 3p (mkp), Carrefour Idealo 3P (MKP)", "carrefour - lexiweb, Carrefour - Lexiweb",
            "CONRAD.fr, conrad.fr", "DARTY.com, darty.com", "Invented shop, unknown" })
    void merchantIsRecordedUnderItsReferenceName(String tokenName, String recorded) {
        follow(AffiliationTargetTestSupport.shipped("darty.com"), tokenName, AWIN);

        ArgumentCaptor<AffiliationClick> click = ArgumentCaptor.forClass(AffiliationClick.class);
        ArgumentCaptor<ContributionVote> vote = ArgumentCaptor.forClass(ContributionVote.class);
        verify(clicks).save(click.capture());
        verify(votes).save(vote.capture());
        assertThat(click.getValue().getMerchant()).isEqualTo(recorded);
        assertThat(vote.getValue().getDatasourceName()).isEqualTo(recorded);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void missingMerchantIsUnknown(String name) {
        assertThat(withoutPartners.merchantName(name)).isEqualTo(AffiliationTargetService.UNKNOWN_MERCHANT);
    }

    @Test
    void refusalsGiveOneLogLineWithTheirNumberAndASanitisedHost() {
        for (String url : List.of("https://secret.example.com/path?key=1", "https://other.example.com/")) {
            assertThatThrownBy(() -> withoutPartners.check(url)).isInstanceOf(InvalidAffiliationTokenException.class);
        }
        assertThat(logs.list).isEmpty();

        withoutPartners.logUnknownTargets();
        withoutPartners.logUnknownTargets();

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).startsWith("2 ").contains("refused", "'secret.example.com'")
                    .doesNotContain("path", "key=1");
        });
    }

    @Test
    void nestedHostIsLoggedWithoutUserInfoNorControlCharacter() {
        assertThatThrownBy(() -> withoutPartners.check(AWIN + "https%3A%2F%2Fuser%3Apw%40exa%1Bmple.com%2Fp"))
                .isInstanceOf(InvalidAffiliationTokenException.class);

        withoutPartners.logUnknownTargets();

        assertThat(logs.list).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("'exa?mple.com'").doesNotContain("user", "pw");
    }

    @Test
    void switchedOffTheUnknownTargetIsRedirectedAndLogged() {
        AffiliationTargetProperties properties = AffiliationTargetTestSupport.shippedProperties();
        assertThat(properties.isEnabled()).isTrue();
        properties.setEnabled(false);
        AffiliationTargetService targets = AffiliationTargetTestSupport.service(properties, List.of());

        assertThat(follow(targets, "Boulanger", "https://example.com/p")).isEqualTo("https://example.com/p");
        targets.logUnknownTargets();

        verify(clicks).save(any(AffiliationClick.class));
        assertThat(logs.list).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .startsWith("1 ").contains("let through", "'example.com'");
    }
}
