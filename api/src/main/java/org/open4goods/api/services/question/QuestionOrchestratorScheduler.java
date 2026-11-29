package org.open4goods.api.services.question;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link QuestionOrchestrator#tick()} at the configured interval. Calls never overlap ({@code fixedDelay}).
 */
public class QuestionOrchestratorScheduler {

    private final QuestionOrchestrator orchestrator;

    /** @param orchestrator the orchestrator */
    public QuestionOrchestratorScheduler(QuestionOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    /** Polls the queue. */
    @Scheduled(fixedDelayString = "${questions.orchestrator.poll-interval:PT15S}", initialDelayString = "PT30S")
    public void poll() {
        orchestrator.tick();
    }
}
