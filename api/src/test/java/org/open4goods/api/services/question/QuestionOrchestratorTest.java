package org.open4goods.api.services.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.question.QuestionTestSupport.article;
import static org.open4goods.api.services.question.QuestionTestSupport.goodProducts;
import static org.open4goods.api.services.question.QuestionTestSupport.json;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.QuestionsOrchestratorProperties;
import org.open4goods.api.services.question.AgentRunnerClient.RunOutcome;
import org.open4goods.api.services.question.AgentRunnerClient.RunState;
import org.open4goods.api.services.question.QuestionTestSupport.FakeCatalog;
import org.open4goods.api.services.question.QuestionTestSupport.FakeRunner;
import org.open4goods.api.services.question.QuestionTestSupport.InMemoryLedger;
import org.open4goods.api.services.question.QuestionTestSupport.InMemoryStore;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;

class QuestionOrchestratorTest {

    private static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

    private static final String EMAIL = "visitor@example.org";

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final InMemoryStore store = new InMemoryStore();
    private final FakeRunner runner = new FakeRunner();
    private final InMemoryLedger ledger = new InMemoryLedger();
    private final QuestionsOrchestratorProperties properties = new QuestionsOrchestratorProperties();
    private final FakeCatalog catalog = new FakeCatalog();

    private QuestionOrchestrator orchestrator(String instance) {
        return new QuestionOrchestrator(store, runner, ledger, new QuestionPrompts("v1"),
                new ArticleValidator(catalog, properties.getMerchantHosts()), catalog, properties, clock, instance);
    }

    private QuestionRequest request(String id, QuestionStatus status) {
        QuestionRequest r = new QuestionRequest();
        r.setId(id);
        r.setStatus(status);
        r.setQuestion("Quel lave-linge acheter pour une famille de quatre ?");
        r.setEmail(EMAIL);
        r.setCreatedAt(NOW.toEpochMilli() - 60_000);
        r.setUpdatedAt(NOW.toEpochMilli() - 60_000);
        if (status == QuestionStatus.GRILL_ANSWERED) {
            r.setVerticalId("washing-machine");
            r.setReformulation("Quel lave-linge pour une famille ?");
        }
        return store.put(r);
    }

    private static String grillJson(boolean inScope) {
        return inScope
                ? "{\"inScope\":true,\"verticalId\":\"washing-machine\",\"reason\":null,\"reformulation\":\"Quel lave-linge pour une famille ?\","
                        + "\"questions\":[{\"id\":\"q1\",\"text\":\"Budget ?\",\"options\":[\"Moins de 400\",\"Plus de 400\"],\"multiple\":false}]}"
                : "{\"inScope\":false,\"verticalId\":null,\"reason\":\"Ce n'est pas un produit couvert.\",\"reformulation\":\"x\",\"questions\":[]}";
    }

    @Test
    void grillInScopeBecomesGrillReadyWithOtherOption() {
        runner.script.add(FakeRunner.ok(json(grillJson(true))));
        request("a", QuestionStatus.SUBMITTED);
        orchestrator("i1").tick();
        assertThat(store.get("a").getRunId()).isNotNull();
        assertThat(runner.submitted).hasSize(1);
        assertThat(runner.submitted.get(0).model()).isEqualTo("claude-haiku-5-5");
        orchestrator("i1").tick();
        QuestionRequest done = store.get("a");
        assertThat(done.getStatus()).isEqualTo(QuestionStatus.GRILL_READY);
        assertThat(done.getVerticalId()).isEqualTo("washing-machine");
        assertThat(done.getGrill()).hasSize(1);
        assertThat(done.getGrill().get(0).options()).contains("Autre");
        assertThat(done.getRunId()).isNull();
        assertThat(done.getLeaseOwner()).isNull();
        assertThat(ledger.spentSince(0)).isEqualByComparingTo("0.42");
    }

    @Test
    void grillOutOfScopeIsRejectedWithReason() {
        runner.script.add(FakeRunner.ok(json(grillJson(false))));
        request("a", QuestionStatus.SUBMITTED);
        orchestrator("i1").tick();
        orchestrator("i1").tick();
        QuestionRequest done = store.get("a");
        assertThat(done.getStatus()).isEqualTo(QuestionStatus.REJECTED);
        assertThat(done.getRejectionReason()).contains("pas un produit couvert");
        assertThat(done.getEmail()).isNull();
    }

    @Test
    void restartDuringRunResumesWithoutNewRun() {
        // The previous instance started run r1 and died: its lease has expired.
        QuestionRequest r = request("a", QuestionStatus.GENERATING);
        r.setRunId("r1");
        r.setRunAttempt(1);
        r.setLeaseOwner("dead-instance");
        r.setLeaseExpiresAt(NOW.toEpochMilli() - 1_000);
        store.put(r);
        runner.runs.put("r1", FakeRunner.ok(json(article(goodProducts()))));

        orchestrator("new-instance").tick();

        assertThat(runner.submitted).isEmpty();
        assertThat(ledger.entries).isEmpty();
        QuestionRequest done = store.get("a");
        assertThat(done.getStatus()).isEqualTo(QuestionStatus.AWAITING_REVIEW);
        assertThat(done.getArticleTitle()).contains("lave-linge");
        assertThat(done.getSlug()).isEqualTo("lave-linge-famille");
    }

    @Test
    void lostSaveAfterSubmissionDoesNotSubmitASecondRun() {
        request("a", QuestionStatus.GRILL_ANSWERED);
        store.failSaveWithRun = true;
        orchestrator("i1").tick(); // submit and book, then the save conflicts
        assertThat(runner.submitted).hasSize(1);
        assertThat(store.get("a").getRunId()).isNull();

        orchestrator("i1").tick(); // the booked run is taken back, not submitted again
        assertThat(runner.submitted).hasSize(1);
        assertThat(ledger.entries).hasSize(1);
        assertThat(store.get("a").getRunId()).isEqualTo("r1");
    }

    @Test
    void lostSaveAfterSubmissionResumesEvenWhenTheCapIsReached() {
        properties.setDailyArticleRuns(1);
        request("a", QuestionStatus.GRILL_ANSWERED);
        store.failSaveWithRun = true;
        orchestrator("i1").tick();
        orchestrator("i1").tick();
        assertThat(runner.submitted).hasSize(1);
        assertThat(store.get("a").getRunId()).isEqualTo("r1");
        assertThat(store.get("a").getQueuedReason()).isNull();
    }

    @Test
    void runnerErrorOnTheRetryLeavesTheRequestUntouchedAndTheNextTickRetries() {
        runner.script.add(new RunOutcome(RunState.FAILED, null, null, "boom"));
        request("a", QuestionStatus.GRILL_ANSWERED);
        orchestrator("i1").tick(); // run 1 submitted
        runner.failSubmit = true;
        orchestrator("i1").tick(); // run 1 failed, the retry cannot be submitted
        QuestionRequest after = store.get("a");
        assertThat(after.getRunId()).isEqualTo("r1");
        assertThat(after.getRunAttempt()).isEqualTo(1);
        assertThat(after.getStatus()).isEqualTo(QuestionStatus.GENERATING);
        assertThat(ledger.entries).hasSize(1);

        runner.failSubmit = false;
        orchestrator("i1").tick(); // the old run is read again and the retry goes through
        assertThat(runner.submitted).hasSize(2);
        assertThat(store.get("a").getRunAttempt()).isEqualTo(2);
    }

    @Test
    void liveLeaseOfAnotherInstanceIsRespectedAndRunStillPendingIsKept() {
        QuestionRequest r = request("a", QuestionStatus.GENERATING);
        r.setRunId("r1");
        r.setLeaseOwner("other");
        r.setLeaseExpiresAt(NOW.toEpochMilli() + 60_000);
        store.put(r);
        runner.runs.put("r1", FakeRunner.ok(json(article(goodProducts()))));
        orchestrator("me").tick();
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.GENERATING);

        QuestionRequest mine = request("b", QuestionStatus.GENERATING);
        mine.setRunId("r2");
        store.put(mine);
        runner.runs.put("r2", new RunOutcome(RunState.PENDING, null, null, null));
        orchestrator("me").tick();
        assertThat(store.get("b").getRunId()).isEqualTo("r2");
        assertThat(store.get("b").getLeaseOwner()).isEqualTo("me");
        assertThat(runner.submitted).isEmpty();
    }

    @Test
    void dailyCapKeepsTheRequestQueued() {
        properties.setDailyArticleRuns(1);
        ledger.book("article", "other", "rx", 1, new BigDecimal("1"), NOW.toEpochMilli() - 3_600_000);
        request("a", QuestionStatus.GRILL_ANSWERED);
        orchestrator("i1").tick();
        QuestionRequest queued = store.get("a");
        assertThat(runner.submitted).isEmpty();
        assertThat(queued.getStatus()).isEqualTo(QuestionStatus.GRILL_ANSWERED);
        assertThat(queued.getQueuedReason()).isEqualTo("daily_cap");

        // Once the cap is raised the queued request starts its run.
        properties.setDailyArticleRuns(2);
        orchestrator("i1").tick();
        assertThat(runner.submitted).hasSize(1);
        assertThat(runner.submitted.get(0).model()).isEqualTo("claude-sonnet-5-5");
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.GENERATING);
        assertThat(store.get("a").getQueuedReason()).isNull();
    }

    @Test
    void monthlyBudgetKeepsTheRequestQueued() {
        properties.setMonthlyBudgetUsd(new BigDecimal("2"));
        ledger.book("article", "other", "rx", 1, new BigDecimal("1.20"), NOW.toEpochMilli() - 3_600_000);
        request("a", QuestionStatus.GRILL_ANSWERED);
        orchestrator("i1").tick();
        assertThat(runner.submitted).isEmpty();
        assertThat(store.get("a").getQueuedReason()).isEqualTo("budget");
    }

    @Test
    void invalidOutputIsRetriedOnceWithErrorsThenFails() {
        String bad = article("[{\"gtin\":\"33333333\",\"why\":\"x\"}]");
        runner.script.add(FakeRunner.ok(json(bad)));
        runner.script.add(FakeRunner.ok(json(bad)));
        request("a", QuestionStatus.GRILL_ANSWERED);

        orchestrator("i1").tick(); // starts run 1
        orchestrator("i1").tick(); // run 1 invalid: retry with errors
        assertThat(runner.submitted).hasSize(2);
        assertThat(runner.submitted.get(0).prompt()).doesNotContain("Erreurs de ta version précédente");
        assertThat(runner.submitted.get(1).prompt()).contains("Erreurs de ta version précédente").contains("pas d'offre active");
        assertThat(store.get("a").getRunAttempt()).isEqualTo(2);
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.GENERATING);

        orchestrator("i1").tick(); // run 2 invalid again: failed
        QuestionRequest failed = store.get("a");
        assertThat(runner.submitted).hasSize(2);
        assertThat(failed.getStatus()).isEqualTo(QuestionStatus.FAILED);
        assertThat(failed.getFailureReason()).contains("offre active");
        assertThat(failed.getRunId()).isNull();
        assertThat(failed.getEmail()).as("kept: the editor may still regenerate or refuse").isEqualTo(EMAIL);
    }

    @Test
    void invalidOutputThenValidRetryReachesReview() {
        runner.script.add(FakeRunner.ok(json(article("[{\"gtin\":\"99999999\",\"why\":\"x\"}]"))));
        runner.script.add(FakeRunner.ok(json(article(goodProducts()))));
        request("a", QuestionStatus.GRILL_ANSWERED);
        orchestrator("i1").tick();
        orchestrator("i1").tick();
        orchestrator("i1").tick();
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.AWAITING_REVIEW);
        assertThat(runner.submitted).hasSize(2);
    }

    @Test
    void merchantUrlInArticleIsRefused() {
        String bad = article(goodProducts()).replace("https://www.ademe.fr/guide", "https://www.cdiscount.com/x");
        runner.script.add(FakeRunner.ok(json(bad)));
        runner.script.add(FakeRunner.ok(json(bad)));
        request("a", QuestionStatus.GRILL_ANSWERED);
        orchestrator("i1").tick();
        orchestrator("i1").tick();
        orchestrator("i1").tick();
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.FAILED);
        assertThat(store.get("a").getArticleJson()).isNull();
    }

    @Test
    void runnerFailureIsRetriedOnceThenFails() {
        runner.script.add(new RunOutcome(RunState.FAILED, null, null, "boom"));
        runner.script.add(new RunOutcome(RunState.TIMED_OUT, null, null, null));
        request("a", QuestionStatus.GRILL_ANSWERED);
        for (int i = 0; i < 3; i++) {
            orchestrator("i1").tick();
        }
        assertThat(runner.submitted).hasSize(2);
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.FAILED);
    }

    @Test
    void grillUnansweredForSevenDaysExpires() {
        QuestionRequest r = request("a", QuestionStatus.GRILL_READY);
        r.setUpdatedAt(NOW.minus(Duration.ofDays(7)).toEpochMilli());
        store.put(r);
        QuestionRequest fresh = request("b", QuestionStatus.GRILL_READY);
        fresh.setUpdatedAt(NOW.minus(Duration.ofDays(6)).toEpochMilli());
        store.put(fresh);
        orchestrator("i1").tick();
        assertThat(store.get("a").getStatus()).isEqualTo(QuestionStatus.EXPIRED);
        assertThat(store.get("a").getEmail()).isNull();
        assertThat(store.get("b").getStatus()).isEqualTo(QuestionStatus.GRILL_READY);
        assertThat(store.get("b").getEmail()).isEqualTo(EMAIL);
    }

    @Test
    void regenerationPutsTheEditorNoteInThePrompt() {
        QuestionRequest r = request("a", QuestionStatus.GRILL_ANSWERED);
        r.setRegenerationNote("Parle davantage de la durée de vie.");
        store.put(r);
        orchestrator("i1").tick();
        assertThat(runner.submitted.get(0).prompt()).contains("Parle davantage de la durée de vie.");
        assertThat(List.copyOf(runner.submitted.get(0).mcpServers().keySet())).containsExactly("nudger");
    }
}
