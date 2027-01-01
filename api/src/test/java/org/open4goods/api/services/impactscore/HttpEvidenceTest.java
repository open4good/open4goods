package org.open4goods.api.services.impactscore;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** Reading the cited pages on a local server: failures of the Publications Office, and redirects (GOU-5819). */
class HttpEvidenceTest {

    private static final String QUOTE = "The annual energy consumption is declared by the supplier.";
    private static final String EU_TEXT = "https://eur-lex.europa.eu/eli/reg_del/2019/2016/oj";

    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String address(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    /** Only the pages of the test server under {@code /open} are allowed besides the public ones. */
    private HttpEvidence evidence() {
        return new HttpEvidence(address("/open/celex/"),
                uri -> uri.toString().startsWith(address("/open")) || HttpEvidence.isPublic(uri));
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    /** The checks of an answer citing the EU text, when the Office gives French and answers {@code english}. */
    private ProposalChecker.Result checkWithEnglish(int english) {
        server.createContext("/open/celex/", exchange -> {
            boolean french = "fra".equals(exchange.getRequestHeaders().getFirst("Accept-Language"));
            answer(exchange, french ? 200 : english, french ? "<p>Le texte en français.</p>" : "");
        });
        HttpEvidence pages = evidence();
        ProposalChecker checker = new ProposalChecker(new ProposalChecker.Evidence() {
            @Override
            public ProposalChecker.Page fetch(String url) {
                return pages.fetch(url);
            }

            @Override
            public Optional<Boolean> inForce(String celex) {
                return Optional.of(true);
            }
        });
        WeightsAnswer.Source source = new WeightsAnswer.Source();
        source.url = EU_TEXT;
        source.title = "Règlement";
        source.quote = QUOTE;
        source.celex = "32019R2016";
        WeightsAnswer.Criterion criterion = new WeightsAnswer.Criterion();
        criterion.criterion = "CLASSE_ENERGY";
        criterion.weight = 1.0;
        criterion.sources.add(source);
        WeightsAnswer answer = new WeightsAnswer();
        answer.criteria.add(criterion);
        return checker.check(JsonMapper.builder().build().writeValueAsString(answer), false, Set.of("CLASSE_ENERGY"));
    }

    @Test
    void euTextWithOneLanguageOutOfServiceIsCheckedLaterNotRejected() {
        ProposalChecker.Result result = checkWithEnglish(503);

        assertThat(result.checkUnavailable()).isTrue();
        assertThat(result.rejections()).extracting(ProposalChecker.Rejection::check)
                .contains(ProposalChecker.Check.CHECK_UNAVAILABLE)
                .doesNotContain(ProposalChecker.Check.QUOTE_NOT_FOUND, ProposalChecker.Check.DEAD_LINK);
        assertThat(result.rejections()).extracting(ProposalChecker.Rejection::toString)
                .anyMatch(r -> r.contains("Office des publications") && r.contains("503"));
    }

    @Test
    void tooManyRequestsToTheOfficeIsUnavailableToo() {
        assertThat(checkWithEnglish(429).checkUnavailable()).isTrue();
    }

    @Test
    void euTextMissingInOneLanguageIsReadInTheOther() {
        ProposalChecker.Result result = checkWithEnglish(404);

        assertThat(result.checkUnavailable()).isFalse();
        assertThat(result.rejections()).extracting(ProposalChecker.Rejection::check)
                .contains(ProposalChecker.Check.QUOTE_NOT_FOUND);
    }

    @Test
    void redirectIsFollowedWithItsLanguageButNotToThePrivateNetwork() {
        AtomicInteger privateCalls = new AtomicInteger();
        server.createContext("/private", exchange -> {
            privateCalls.incrementAndGet();
            answer(exchange, 200, "secret");
        });
        server.createContext("/open/page", exchange -> answer(exchange, 200,
                "<p>" + exchange.getRequestHeaders().getFirst("Accept-Language") + "</p>"));
        redirect("/open/relative", "page");
        redirect("/open/inside", address("/private"));
        redirect("/open/loop", address("/open/loop"));

        assertThat(evidence().fetch(address("/open/relative")).status()).isEqualTo(200);
        assertThat(evidence().fetch(address("/open/relative")).text()).contains("fr,en");
        assertThat(evidence().fetch(address("/open/inside"))).isEqualTo(new ProposalChecker.Page(0, ""));
        assertThat(privateCalls).hasValue(0);
        assertThat(evidence().fetch(address("/open/loop")).status()).isZero();
    }

    private void redirect(String from, String to) {
        server.createContext(from, exchange -> {
            exchange.getResponseHeaders().set("Location", to);
            answer(exchange, 302, "");
        });
    }

    @Test
    void privateIpv6AddressesAreRefused() throws Exception {
        for (String url : List.of("http://[fc00::1]/", "http://[fd12:3456::1]/", "http://[::1]/", "http://[fe80::1]/",
                "http://[::ffff:127.0.0.1]/")) {
            assertThat(HttpEvidence.isPublic(URI.create(url))).as(url).isFalse();
        }
        assertThat(HttpEvidence.isPublic(URI.create("http://[2606:4700:4700::1111]/"))).isTrue();
    }
}
