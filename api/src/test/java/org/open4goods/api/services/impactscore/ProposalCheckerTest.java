package org.open4goods.api.services.impactscore;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.impactscore.ProposalChecker.Check;
import org.open4goods.api.services.impactscore.ProposalChecker.Page;

import tools.jackson.databind.json.JsonMapper;

/**
 * One accepted answer, then one refused case per check of the weights proposal (GOU-5819).
 */
class ProposalCheckerTest {

    private static final Set<String> EXPECTED = Set.of("CLASSE_ENERGY", "NOISE_LEVEL");
    private static final String LABEL = "https://eur-lex.europa.eu/legal-content/FR/TXT/?uri=CELEX:32019R2016";
    private static final String ADEME = "https://www.ademe.fr/froid";
    private static final String STUDY = "https://example.org/study.pdf";

    /** Pages and EU register of the tests. */
    private static final class FakeEvidence implements ProposalChecker.Evidence {

        final Map<String, Page> pages = new HashMap<>(Map.of(
                LABEL, new Page(200, "Les appareils de réfrigération sont classés de A à G selon leur consommation."),
                ADEME, new Page(200, "Le froid représente près d'un quart de la consommation d’électricité du foyer."),
                STUDY, new Page(200, "Un réfrigérateur de classe A consomme environ 100 kWh par an.")));
        final Map<String, Optional<Boolean>> celex = new HashMap<>(Map.of("32019R2016", Optional.of(true),
                "32010R1060", Optional.of(false)));
        boolean registerDown;

        @Override
        public Page fetch(String url) {
            return pages.getOrDefault(url, new Page(404, ""));
        }

        @Override
        public Optional<Boolean> inForce(String number) {
            if (registerDown) {
                throw new IllegalStateException("EU register unreachable");
            }
            return celex.getOrDefault(number, Optional.empty());
        }
    }

    private final FakeEvidence evidence = new FakeEvidence();
    private final ProposalChecker checker = new ProposalChecker(evidence);

    private static WeightsAnswer.Source source(String url, String quote) {
        WeightsAnswer.Source source = new WeightsAnswer.Source();
        source.url = url;
        source.title = "Source";
        source.quote = quote;
        source.celex = "";
        return source;
    }

    private static WeightsAnswer.Criterion criterion(String key, double weight, WeightsAnswer.Source... sources) {
        WeightsAnswer.Criterion criterion = new WeightsAnswer.Criterion();
        criterion.criterion = key;
        criterion.weight = weight;
        criterion.impact = "Électricité consommée sur la durée de vie.";
        criterion.realGap = "De 100 à 300 kWh par an entre classes.";
        criterion.figure = "100 kWh par an";
        criterion.sources = List.of(sources);
        criterion.publicSentenceFr = "La classe énergie dit combien l'appareil consomme.";
        criterion.overlapsWith = List.of();
        return criterion;
    }

    /** A valid answer: energy class at 0.6 with two sources, noise at 0.4 with one. */
    private static WeightsAnswer valid() {
        WeightsAnswer answer = new WeightsAnswer();
        answer.criteria = new java.util.ArrayList<>(List.of(
                criterion("CLASSE_ENERGY", 0.6, source(LABEL, "classés de A à G"),
                        source(ADEME, "près d’un quart de la consommation d'électricité")),
                criterion("NOISE_LEVEL", 0.4, source(STUDY, "consomme environ 100 kWh par an"))));
        answer.searches = List.of("étiquette énergie réfrigérateur règlement");
        return answer;
    }

    private static String json(WeightsAnswer answer) {
        return JsonMapper.builder().build().writeValueAsString(answer);
    }

    private ProposalChecker.Result check(WeightsAnswer answer) {
        return checker.check(json(answer), false, EXPECTED);
    }

    private static List<Check> checks(ProposalChecker.Result result) {
        return result.rejections().stream().map(ProposalChecker.Rejection::check).toList();
    }

    @Test
    void validAnswerIsAccepted() {
        ProposalChecker.Result result = check(valid());

        assertThat(result.rejections()).isEmpty();
        assertThat(result.accepted()).isTrue();
        assertThat(result.pages()).containsEntry(LABEL, 200).containsEntry(ADEME, 200);
    }

    @Test
    void fencedAnswerIsRead() {
        assertThat(checker.check("```json\n" + json(valid()) + "\n```", false, EXPECTED).accepted()).isTrue();
    }

    @Test
    void truncatedAnswerIsRejectedNotRepaired() {
        ProposalChecker.Result result = checker.check(json(valid()), true, EXPECTED);

        assertThat(checks(result)).containsExactly(Check.TRUNCATED);
        assertThat(result.answer()).isNull();
    }

    @Test
    void invalidJsonIsRejected() {
        String cut = json(valid());
        ProposalChecker.Result result = checker.check(cut.substring(0, cut.length() / 2), false, EXPECTED);

        assertThat(checks(result)).containsExactly(Check.INVALID_JSON);
        assertThat(result.rejections().get(0).reason()).startsWith("JSON invalide");
    }

    @Test
    void missingCriterionIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.remove(1);
        answer.criteria.get(0).weight = 1.0;

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.MISSING_CRITERION);
        assertThat(result.rejections().get(0).criterion()).isEqualTo("NOISE_LEVEL");
    }

    @Test
    void unknownCriterionIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.get(1).criterion = "DATA_QUALITY";

        assertThat(checks(check(answer))).containsExactlyInAnyOrder(Check.UNKNOWN_CRITERION,
                Check.MISSING_CRITERION);
    }

    @Test
    void weightOutsideUnitIntervalIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.get(0).weight = 1.2;
        answer.criteria.get(1).weight = -0.2;

        assertThat(checks(check(answer))).contains(Check.INVALID_WEIGHT).doesNotContain(Check.WEIGHT_SUM);
    }

    @Test
    void sumOtherThanOneIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.get(1).weight = 0.3;

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.WEIGHT_SUM);
        assertThat(result.rejections().get(0).reason()).contains("0.9000");
    }

    @Test
    void heavyWeightNeedsTwoDistinctSources() {
        WeightsAnswer answer = valid();
        // The same page twice, one with a trailing slash, is one source
        answer.criteria.get(0).sources = List.of(source(LABEL, "classés de A à G"),
                source(LABEL + "/", "classés de A à G"));
        evidence.pages.put(LABEL + "/", evidence.pages.get(LABEL));

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.HEAVY_WEIGHT_SOURCES);
        assertThat(result.rejections().get(0).criterion()).isEqualTo("CLASSE_ENERGY");
    }

    @Test
    void weightAtThresholdNeedsOneSource() {
        WeightsAnswer answer = valid();
        answer.criteria.get(0).weight = 0.45;
        answer.criteria.get(0).sources = List.of(source(LABEL, "classés de A à G"));
        answer.criteria.get(1).weight = 0.55;
        answer.criteria.get(1).sources = List.of(source(STUDY, "consomme environ 100 kWh par an"),
                source(ADEME, "près d'un quart"));

        assertThat(check(answer).accepted()).isTrue();
    }

    @Test
    void repealedEuTextIsRejected() {
        WeightsAnswer answer = valid();
        WeightsAnswer.Source repealed = source(STUDY, "consomme environ 100 kWh par an");
        repealed.celex = "32010r1060";
        answer.criteria.get(1).sources = List.of(repealed);

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.REPEALED_EU_TEXT);
        assertThat(result.rejections().get(0).reason()).contains("abrogé").contains("32010R1060");
    }

    @Test
    void unknownCelexNumberInAnEurLexAddressIsRejected() {
        WeightsAnswer answer = valid();
        String url = "https://eur-lex.europa.eu/legal-content/FR/TXT/?uri=CELEX%3A39999R9999";
        evidence.pages.put(url, new Page(200, "Texte classés de A à G"));
        answer.criteria.get(0).sources = List.of(source(url, "classés de A à G"),
                source(ADEME, "près d'un quart"));

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.REPEALED_EU_TEXT);
        assertThat(result.rejections().get(0).reason()).contains("introuvable").contains("39999R9999");
    }

    @Test
    void unreadableEuRegisterLeavesTheRunIncomplete() {
        evidence.registerDown = true;

        ProposalChecker.Result result = check(valid());

        assertThat(checks(result)).containsExactly(Check.CHECK_UNAVAILABLE);
        assertThat(result.checkUnavailable()).isTrue();
    }

    @Test
    void deadLinkIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.get(1).sources = List.of(source("https://example.org/gone", "consomme"));
        evidence.pages.put("https://example.org/gone", new Page(410, ""));

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.DEAD_LINK);
        assertThat(result.pages()).containsEntry("https://example.org/gone", 410);
    }

    @Test
    void sourceWithoutAddressIsADeadLink() {
        WeightsAnswer answer = valid();
        answer.criteria.get(1).sources = List.of(source(" ", "consomme"));

        assertThat(checks(check(answer))).containsExactly(Check.DEAD_LINK);
    }

    @Test
    void quoteAbsentFromThePageIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.get(1).sources = List.of(source(STUDY, "consomme environ 300 kWh par an"));

        ProposalChecker.Result result = check(answer);

        assertThat(checks(result)).containsExactly(Check.QUOTE_NOT_FOUND);
        assertThat(result.rejections().get(0).reason()).contains("300 kWh");
    }

    @Test
    void quoteOfAnUnreadablePageIsRejected() {
        WeightsAnswer answer = valid();
        answer.criteria.get(1).sources = List.of(source("https://example.org/blocked", "consomme"));
        evidence.pages.put("https://example.org/blocked", new Page(403, ""));

        assertThat(checks(check(answer))).containsExactly(Check.QUOTE_NOT_FOUND);
    }

    @Test
    void celexIsReadFromTheFieldOrTheEurLexAddress() {
        assertThat(ProposalChecker.celexOf(source(LABEL, ""))).isEqualTo("32019R2016");
        assertThat(ProposalChecker.celexOf(source("https://eur-lex.europa.eu/eli/reg/2019/2016/oj", ""))).isNull();
        WeightsAnswer.Source declared = source(ADEME, "");
        declared.celex = " 32021h2279 ";
        assertThat(ProposalChecker.celexOf(declared)).isEqualTo("32021H2279");
    }

    @Test
    void euRegisterAnswerIsRead() {
        JsonMapper mapper = JsonMapper.builder().build();

        assertThat(HttpEvidence.parseInForce(mapper.readTree("{\"results\":{\"bindings\":[]}}"))).isEmpty();
        assertThat(HttpEvidence.parseInForce(mapper.readTree(
                "{\"results\":{\"bindings\":[{\"inForce\":{\"value\":\"1\"}}]}}"))).contains(true);
        // A regulation no longer in force
        assertThat(HttpEvidence.parseInForce(mapper.readTree(
                "{\"results\":{\"bindings\":[{\"inForce\":{\"value\":\"0\"}}]}}"))).contains(false);
        // A recommendation has no flag: a repealing act makes it repealed, none keeps it in force
        assertThat(HttpEvidence.parseInForce(mapper.readTree(
                "{\"results\":{\"bindings\":[{\"repealedBy\":{\"value\":\"http://publications.europa.eu/resource/cellar/x\"}}]}}")))
                .contains(false);
        assertThat(HttpEvidence.parseInForce(mapper.readTree("{\"results\":{\"bindings\":[{}]}}"))).contains(true);
    }

    @Test
    void pageTextIsExtractedFromHtml() {
        String html = "<html><head><style>p{}</style><script>var x=1;</script></head>"
                + "<body><p>Classe&nbsp;A &amp; <b>moins</b> de 100&#160;kWh</p></body></html>";

        assertThat(ProposalChecker.normalize(HttpEvidence.text(html.getBytes(java.nio.charset.StandardCharsets.UTF_8))))
                .isEqualTo("classe a & moins de 100 kwh");
    }
}
