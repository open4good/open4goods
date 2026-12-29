package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.open4goods.api.config.yml.QuestionsOrchestratorProperties;
import org.open4goods.api.services.question.AgentRunnerClient.AgentRunnerException;
import org.open4goods.api.services.question.AgentRunnerClient.McpServer;
import org.open4goods.api.services.question.AgentRunnerClient.RunOutcome;
import org.open4goods.api.services.question.AgentRunnerClient.RunSpec;
import org.open4goods.model.question.GrillQuestion;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Orchestrates the visitor question runs (ADR 0023, sections 2 to 4). Each {@link #tick()} is short and never waits
 * for a run:
 *
 * <ul>
 * <li>a request is <b>leased</b> (owner and expiry, written with the optimistic version of the document), so a dead
 * instance releases it when the lease ends;</li>
 * <li>a request that already holds a {@code runId} is <b>resumed</b>: the run is polled, never started again, so a
 * restart of {@code api} does not bill a run twice;</li>
 * <li>a request without run starts one only under the daily caps and the monthly budget, otherwise it stays queued
 * ({@code queuedReason});</li>
 * <li>a run whose output fails the validation is retried once, with the errors in the prompt; a second failure
 * moves the request to {@code failed}, visible to the editor.</li>
 * </ul>
 *
 * <p>The visitor email is deleted, without any send, in the write that sets {@code expired} or {@code rejected}. A
 * {@code failed} request keeps it: the editor may still regenerate or refuse it, which notifies the visitor.
 *
 * <p>Nothing here logs the visitor text, the prompt or the run output.
 */
public class QuestionOrchestrator {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionOrchestrator.class);
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final int MAX_ATTEMPTS = 2;
    private static final int PAGE = 100;
    private static final String GRILL = "grill";
    private static final String ARTICLE = "article";
    private static final String OTHER = "Autre";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final QuestionStore store;
    private final AgentRunnerClient runner;
    private final RunLedger ledger;
    private final QuestionPrompts prompts;
    private final ArticleValidator validator;
    private final CatalogLookup catalog;
    private final QuestionsOrchestratorProperties properties;
    private final Clock clock;
    private final String instanceId;

    /**
     * @param store      request storage
     * @param runner     agent runner
     * @param ledger     booked runs
     * @param prompts    prompts and schemas
     * @param validator  article validator
     * @param catalog    catalog lookup
     * @param properties settings
     * @param clock      clock
     * @param instanceId id of this instance, written in the leases
     */
    public QuestionOrchestrator(QuestionStore store, AgentRunnerClient runner, RunLedger ledger, QuestionPrompts prompts,
            ArticleValidator validator, CatalogLookup catalog, QuestionsOrchestratorProperties properties, Clock clock,
            String instanceId) {
        this.store = store;
        this.runner = runner;
        this.ledger = ledger;
        this.prompts = prompts;
        this.validator = validator;
        this.catalog = catalog;
        this.properties = properties;
        this.clock = clock;
        this.instanceId = instanceId;
    }

    /** One pass over the queue: expiry, runs in flight first, then new runs under the caps. */
    public void tick() {
        expireGrills();
        for (QuestionStatus status : List.of(QuestionStatus.SUBMITTED, QuestionStatus.GENERATING, QuestionStatus.GRILL_ANSWERED)) {
            List<QuestionRequest> requests = new ArrayList<>(store.oldest(status, PAGE));
            requests.sort(Comparator.comparing((QuestionRequest r) -> r.getRunId() == null));
            for (QuestionRequest request : requests) {
                try {
                    process(request);
                } catch (OptimisticLockingFailureException e) {
                    LOGGER.debug("Question {} changed concurrently, skipped", request.getId());
                } catch (AgentRunnerException e) {
                    LOGGER.warn("Question {}: runner unavailable ({})", request.getId(), e.getMessage());
                } catch (RuntimeException e) {
                    LOGGER.error("Question {}: orchestration error", request.getId(), e);
                }
            }
        }
    }

    // ---------------------------------------------------------------- expiry

    private void expireGrills() {
        long limit = now() - properties.getGrillExpiry().toMillis();
        for (QuestionRequest request : store.oldest(QuestionStatus.GRILL_READY, PAGE)) {
            long since = request.getUpdatedAt() != null ? request.getUpdatedAt() : request.getCreatedAt() == null ? now() : request.getCreatedAt();
            if (since <= limit) {
                try {
                    moveTo(request, QuestionStatus.EXPIRED);
                    request.setEmail(null);
                    store.save(request);
                    LOGGER.info("Question {} expired: grill unanswered", request.getId());
                } catch (OptimisticLockingFailureException e) {
                    LOGGER.debug("Question {} changed concurrently, expiry skipped", request.getId());
                }
            }
        }
    }

    // ---------------------------------------------------------------- one request

    private void process(QuestionRequest request) {
        boolean grill = request.getStatus() == QuestionStatus.SUBMITTED;
        if (leasedByAnother(request)) {
            return;
        }
        if (request.getRunId() == null && ledger.findRun(request.getId(), attemptOf(request)).isEmpty()) {
            String reason = capReason(grill);
            if (reason != null) {
                if (!reason.equals(request.getQueuedReason())) {
                    request.setQueuedReason(reason);
                    store.save(request);
                    LOGGER.info("Question {} queued: {}", request.getId(), reason);
                }
                return;
            }
        }
        QuestionRequest leased = lease(request);
        if (leased.getRunId() == null) {
            start(leased, grill, List.of());
        } else {
            resume(leased, grill);
        }
    }

    private boolean leasedByAnother(QuestionRequest request) {
        return request.getLeaseOwner() != null && !request.getLeaseOwner().equals(instanceId)
                && request.getLeaseExpiresAt() != null && request.getLeaseExpiresAt() > now();
    }

    private QuestionRequest lease(QuestionRequest request) {
        request.setLeaseOwner(instanceId);
        request.setLeaseExpiresAt(now() + properties.getLeaseDuration().toMillis());
        return store.save(request);
    }

    private void release(QuestionRequest request) {
        request.setLeaseOwner(null);
        request.setLeaseExpiresAt(null);
        request.setRunId(null);
        request.setRunAttempt(null);
        request.setUpdatedAt(now());
    }

    // ---------------------------------------------------------------- caps

    /** @return the reason why no new run may start (daily cap, budget), {@code null} when there is room */
    private String capReason(boolean grill) {
        String type = grill ? GRILL : ARTICLE;
        int cap = grill ? properties.getDailyGrillRuns() : properties.getDailyArticleRuns();
        if (ledger.countSince(type, startOfDay()) >= cap) {
            return "daily_cap";
        }
        return budgetExhausted(estimated(type)) ? "budget" : null;
    }

    private boolean budgetExhausted(BigDecimal next) {
        BigDecimal budget = properties.getMonthlyBudgetUsd();
        return budget != null && budget.signum() > 0 && ledger.spentSince(startOfMonth()).add(next).compareTo(budget) > 0;
    }

    private BigDecimal estimated(String type) {
        return GRILL.equals(type) ? properties.getEstimatedGrillCostUsd() : properties.getEstimatedArticleCostUsd();
    }

    private long startOfDay() {
        return LocalDate.now(clock.withZone(PARIS)).atStartOfDay(PARIS).toInstant().toEpochMilli();
    }

    private long startOfMonth() {
        return LocalDate.now(clock.withZone(PARIS)).withDayOfMonth(1).atStartOfDay(PARIS).toInstant().toEpochMilli();
    }

    // ---------------------------------------------------------------- start and resume

    private void start(QuestionRequest request, boolean grill, List<String> errors) {
        String type = grill ? GRILL : ARTICLE;
        int attempt = attemptOf(request);
        // A run already booked for this attempt (a save lost after the submission) is resumed, never submitted again.
        String runId = ledger.findRun(request.getId(), attempt).orElseGet(() -> submit(request, type, grill, errors));
        request.setRunId(runId);
        request.setRunAttempt(attempt);
        request.setQueuedReason(null);
        request.setLeaseExpiresAt(now() + properties.getLeaseDuration().toMillis());
        if (!grill) {
            moveTo(request, QuestionStatus.GENERATING);
        }
        request.setUpdatedAt(now());
        store.save(request);
        LOGGER.info("Question {}: {} run {} started (attempt {})", request.getId(), type, runId, attempt);
    }

    private String submit(QuestionRequest request, String type, boolean grill, List<String> errors) {
        RunSpec spec = new RunSpec(type, grill ? properties.getGrillModel() : properties.getArticleModel(),
                grill ? prompts.grill(request, catalog.categories(), errors) : prompts.article(request, errors),
                grill ? prompts.grillSchema() : prompts.articleSchema(), mcpServers(),
                grill ? properties.getGrillMaxBudgetUsd() : properties.getArticleMaxBudgetUsd(),
                (int) (grill ? properties.getGrillTimeout() : properties.getArticleTimeout()).toSeconds());
        String runId = runner.submit(spec);
        ledger.book(type, request.getId(), runId, attemptOf(request), estimated(type), now());
        return runId;
    }

    private static int attemptOf(QuestionRequest request) {
        return request.getRunAttempt() == null ? 1 : request.getRunAttempt();
    }

    private Map<String, McpServer> mcpServers() {
        Map<String, String> headers = properties.getMcpToken() == null || properties.getMcpToken().isBlank() ? Map.of()
                : Map.of("Authorization", "Bearer " + properties.getMcpToken());
        return Map.of("nudger", new McpServer(properties.getMcpUrl(), headers));
    }

    private void resume(QuestionRequest request, boolean grill) {
        RunOutcome outcome = runner.get(request.getRunId());
        switch (outcome.state()) {
            case PENDING -> LOGGER.debug("Question {}: run {} in progress", request.getId(), request.getRunId());
            case SUCCEEDED -> finish(request, grill, outcome);
            case FAILED, TIMED_OUT, UNKNOWN -> {
                LOGGER.warn("Question {}: run {} ended {}", request.getId(), request.getRunId(), outcome.state());
                retryOrFail(request, grill, List.of(), "Le run a échoué (" + outcome.state() + ").");
            }
        }
    }

    private void finish(QuestionRequest request, boolean grill, RunOutcome outcome) {
        if (outcome.costUsd() != null) {
            ledger.correctCost(request.getRunId(), outcome.costUsd());
        }
        List<String> errors = grill ? applyGrill(request, outcome.result()) : applyArticle(request, outcome.result());
        if (errors.isEmpty()) {
            return;
        }
        LOGGER.warn("Question {}: {} output refused by the validator ({} errors)", request.getId(),
                grill ? GRILL : ARTICLE, errors.size());
        retryOrFail(request, grill, errors, "Sortie invalide : " + String.join(" ", errors.stream().limit(5).toList()));
    }

    private void retryOrFail(QuestionRequest request, boolean grill, List<String> errors, String reason) {
        int attempt = attemptOf(request);
        if (attempt < MAX_ATTEMPTS) {
            request.setRunId(null);
            request.setRunAttempt(attempt + 1);
            start(request, grill, errors);
            return;
        }
        moveTo(request, QuestionStatus.FAILED);
        request.setFailureReason(reason.length() > 1_000 ? reason.substring(0, 1_000) : reason);
        release(request);
        store.save(request);
        LOGGER.warn("Question {} failed after {} attempts", request.getId(), attempt);
    }

    // ---------------------------------------------------------------- grill

    /** @return the errors, empty when the grill run output was applied */
    private List<String> applyGrill(QuestionRequest request, JsonNode result) {
        if (result == null || !result.isObject() || !result.path("inScope").isBoolean()) {
            return List.of("inScope : booléen requis.");
        }
        if (!result.get("inScope").asBoolean()) {
            String reason = result.path("reason").isString() && !result.get("reason").asString().isBlank()
                    ? result.get("reason").asString() : "Question hors du périmètre de Nudger.";
            moveTo(request, QuestionStatus.REJECTED);
            request.setEmail(null);
            request.setRejectionReason(reason.length() > 300 ? reason.substring(0, 300) : reason);
            release(request);
            store.save(request);
            LOGGER.info("Question {} refused: out of scope", request.getId());
            return List.of();
        }
        List<String> errors = new ArrayList<>();
        String verticalId = result.path("verticalId").isString() ? result.get("verticalId").asString() : null;
        if (verticalId == null || catalog.categories().stream().noneMatch(c -> c.id().equals(verticalId))) {
            errors.add("verticalId : catégorie couverte requise.");
        }
        String reformulation = result.path("reformulation").isString() ? result.get("reformulation").asString().strip() : "";
        if (reformulation.isEmpty() || reformulation.length() > 300) {
            errors.add("reformulation : 1 à 300 caractères.");
        }
        List<GrillQuestion> grill = new ArrayList<>();
        JsonNode questions = result.path("questions");
        if (!questions.isArray() || questions.size() > 5) {
            errors.add("questions : 5 au plus.");
        } else {
            Set<String> ids = new LinkedHashSet<>();
            for (int i = 0; i < questions.size(); i++) {
                JsonNode q = questions.get(i);
                String id = q.path("id").isString() ? q.get("id").asString() : "";
                String text = q.path("text").isString() ? q.get("text").asString().strip() : "";
                List<String> options = new ArrayList<>();
                if (q.path("options").isArray()) {
                    q.get("options").forEach(o -> {
                        if (o.isString() && !o.asString().isBlank()) {
                            options.add(o.asString().strip());
                        }
                    });
                }
                if (id.isBlank() || !ids.add(id) || text.isEmpty() || options.size() < 2 || options.size() > 8) {
                    errors.add("questions[" + i + "] : id unique, texte et 2 à 8 réponses requis.");
                    continue;
                }
                if (options.stream().noneMatch(o -> o.equalsIgnoreCase(OTHER))) {
                    options.add(OTHER);
                }
                grill.add(new GrillQuestion(id, text, options, q.path("multiple").asBoolean(false)));
            }
        }
        if (!errors.isEmpty()) {
            return errors;
        }
        request.setVerticalId(verticalId);
        request.setReformulation(reformulation);
        request.setGrill(grill);
        moveTo(request, QuestionStatus.GRILL_READY);
        release(request);
        store.save(request);
        LOGGER.info("Question {}: grill ready ({} questions)", request.getId(), grill.size());
        return List.of();
    }

    // ---------------------------------------------------------------- article

    /** @return the errors, empty when the article was applied */
    private List<String> applyArticle(QuestionRequest request, JsonNode result) {
        List<String> errors = validator.validate(result, LocalDate.now(clock.withZone(PARIS)));
        if (!errors.isEmpty()) {
            return errors;
        }
        String slug = result.get("slug").asString();
        if (store.findPublished(request.getVerticalId(), slug).filter(p -> !p.getId().equals(request.getId())).isPresent()) {
            slug = slug + "-" + request.getId().replace("-", "").substring(0, 6);
        }
        request.setSlug(slug);
        request.setArticleTitle(result.get("title").asString());
        request.setArticleJson(MAPPER.writeValueAsString(result));
        request.setFailureReason(null);
        moveTo(request, QuestionStatus.AWAITING_REVIEW);
        release(request);
        store.save(request);
        LOGGER.info("Question {}: article awaiting review", request.getId());
        return List.of();
    }

    // ---------------------------------------------------------------- helpers

    private void moveTo(QuestionRequest request, QuestionStatus target) {
        if (!request.getStatus().canMoveTo(target)) {
            throw new IllegalStateException("Transition " + request.getStatus() + " -> " + target + " not allowed");
        }
        request.setStatus(target);
    }

    private long now() {
        return Instant.now(clock).toEpochMilli();
    }
}
