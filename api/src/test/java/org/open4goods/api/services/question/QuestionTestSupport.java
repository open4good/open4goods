package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.open4goods.api.services.question.CatalogLookup.Category;
import org.open4goods.api.services.question.CatalogLookup.ProductFacts;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.springframework.dao.OptimisticLockingFailureException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** In-memory fakes and fixtures of the question orchestrator tests. */
final class QuestionTestSupport {

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    private QuestionTestSupport() {
    }

    static JsonNode json(String text) {
        return MAPPER.readTree(text);
    }

    /** Valid article JSON for the fake catalog. */
    static String article(String products) {
        return """
                {"title":"Quel lave-linge choisir pour une famille ?","slug":"lave-linge-famille",
                 "situation":"Une famille de quatre personnes cherche un lave-linge sobre.",
                 "leadAnswer":"Visez une capacité de 9 kg et une bonne note ImpactScore.",
                 "sections":[{"heading":"Capacité","body":"Pour quatre personnes, 8 à 9 kg suffisent."}],
                 "figures":[{"label":"ImpactScore médian de la catégorie","value":"12,4/20","asOf":"2026-11-27","tool":"get_category_stats"}],
                 "rankingCriterion":"impact_score",
                 "recommendedProducts":%s,
                 "categoryLinks":[{"categoryId":"washing-machine","subcategoryId":"front-loading"}],
                 "sources":[{"title":"Guide de l'ADEME","url":"https://www.ademe.fr/guide"}]}
                """.formatted(products);
    }

    static String goodProducts() {
        return "[{\"gtin\":\"11111111\",\"why\":\"Meilleure note.\"},{\"gtin\":\"22222222\",\"why\":\"Bon compromis.\"}]";
    }

    /** Fake catalog: 11111111 (score 15) and 22222222 (score 12) are fine, 33333333 has no offer, 44444444 is unrated. */
    static class FakeCatalog implements CatalogLookup {
        @Override
        public Optional<ProductFacts> product(String gtin) {
            return switch (gtin) {
                case "11111111" -> Optional.of(new ProductFacts(gtin, "washing-machine", true, 15.0, new BigDecimal("500")));
                case "22222222" -> Optional.of(new ProductFacts(gtin, "washing-machine", true, 12.0, new BigDecimal("400")));
                case "33333333" -> Optional.of(new ProductFacts(gtin, "washing-machine", false, 14.0, new BigDecimal("300")));
                case "44444444" -> Optional.of(new ProductFacts(gtin, "washing-machine", true, null, new BigDecimal("200")));
                default -> Optional.empty();
            };
        }

        @Override
        public List<Category> categories() {
            return List.of(new Category("washing-machine", "Lave-linge", List.of("front-loading", "top-loading")));
        }
    }

    /** Scripted runner: each submission takes the next scripted outcome, pending when none is left. */
    static class FakeRunner implements AgentRunnerClient {
        final List<RunSpec> submitted = new ArrayList<>();
        final Map<String, RunOutcome> runs = new HashMap<>();
        final Deque<RunOutcome> script = new ArrayDeque<>();
        boolean failSubmit;
        private final AtomicLong ids = new AtomicLong();

        @Override
        public String submit(RunSpec spec) {
            if (failSubmit) {
                throw new AgentRunnerException("runner down");
            }
            String id = "r" + ids.incrementAndGet();
            submitted.add(spec);
            runs.put(id, script.isEmpty() ? new RunOutcome(RunState.PENDING, null, null, null) : script.poll());
            return id;
        }

        @Override
        public RunOutcome get(String runId) {
            return runs.getOrDefault(runId, new RunOutcome(RunState.UNKNOWN, null, null, null));
        }

        static RunOutcome ok(JsonNode result) {
            return new RunOutcome(RunState.SUCCEEDED, result, new BigDecimal("0.42"), null);
        }
    }

    /** In-memory store with the optimistic version check of the real repository. */
    static class InMemoryStore implements QuestionStore {
        final Map<String, QuestionRequest> docs = new HashMap<>();
        final Map<String, Long> versions = new HashMap<>();
        /** When set, the save of a request holding a runId throws once. */
        boolean failSaveWithRun;

        QuestionRequest put(QuestionRequest request) {
            versions.put(request.getId(), 0L);
            request.setSeqNoPrimaryTerm(new org.springframework.data.elasticsearch.core.query.SeqNoPrimaryTerm(0, 1));
            docs.put(request.getId(), copy(request));
            return request;
        }

        QuestionRequest get(String id) {
            return copy(docs.get(id));
        }

        @Override
        public List<QuestionRequest> oldest(QuestionStatus status, int limit) {
            return docs.values().stream().filter(r -> r.getStatus() == status)
                    .sorted(Comparator.comparing(r -> r.getCreatedAt() == null ? 0L : r.getCreatedAt())).limit(limit)
                    .map(this::copy).toList();
        }

        @Override
        public QuestionRequest save(QuestionRequest request) {
            if (failSaveWithRun && request.getRunId() != null) {
                failSaveWithRun = false;
                throw new OptimisticLockingFailureException("conflict");
            }
            long stored = versions.getOrDefault(request.getId(), 0L);
            long seen = request.getSeqNoPrimaryTerm() == null ? stored : request.getSeqNoPrimaryTerm().sequenceNumber();
            if (seen != stored) {
                throw new OptimisticLockingFailureException("conflict");
            }
            versions.put(request.getId(), stored + 1);
            QuestionRequest saved = copy(request);
            saved.setSeqNoPrimaryTerm(new org.springframework.data.elasticsearch.core.query.SeqNoPrimaryTerm(stored + 1, 1));
            docs.put(request.getId(), saved);
            return copy(saved);
        }

        @Override
        public Optional<QuestionRequest> findPublished(String verticalId, String slug) {
            return docs.values().stream().filter(r -> r.getStatus() == QuestionStatus.PUBLISHED
                    && verticalId.equals(r.getVerticalId()) && slug.equals(r.getSlug())).findFirst();
        }

        private QuestionRequest copy(QuestionRequest r) {
            QuestionRequest c = MAPPER.readValue(MAPPER.writeValueAsString(r), QuestionRequest.class);
            c.setSeqNoPrimaryTerm(r.getSeqNoPrimaryTerm());
            return c;
        }
    }

    /** In-memory ledger. */
    static class InMemoryLedger implements RunLedger {
        record Entry(String type, String requestId, int attempt, String runId, BigDecimal cost, long at) {
        }

        final List<Entry> entries = new ArrayList<>();

        @Override
        public void book(String runType, String requestId, String runId, int attempt, BigDecimal estimatedCost, long atMs) {
            entries.add(new Entry(runType, requestId, attempt, runId, estimatedCost, atMs));
        }

        @Override
        public Optional<String> findRun(String requestId, int attempt) {
            return entries.stream().filter(e -> e.requestId().equals(requestId) && e.attempt() == attempt)
                    .map(Entry::runId).findFirst();
        }

        @Override
        public void correctCost(String runId, BigDecimal cost) {
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e.runId().equals(runId)) {
                    entries.set(i, new Entry(e.type(), e.requestId(), e.attempt(), runId, cost, e.at()));
                }
            }
        }

        @Override
        public long countSince(String runType, long sinceMs) {
            return entries.stream().filter(e -> e.type().equals(runType) && e.at() >= sinceMs).count();
        }

        @Override
        public BigDecimal spentSince(long sinceMs) {
            return entries.stream().filter(e -> e.at() >= sinceMs).map(Entry::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }
}
