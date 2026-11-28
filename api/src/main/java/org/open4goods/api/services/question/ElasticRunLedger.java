package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHit;

/**
 * Elasticsearch implementation of {@link RunLedger}. Sums are computed on the booked documents, so the caps survive
 * a restart of {@code api}.
 */
public class ElasticRunLedger implements RunLedger {

    private final ElasticsearchOperations operations;

    /** @param operations Elasticsearch operations */
    public ElasticRunLedger(ElasticsearchOperations operations) {
        this.operations = operations;
    }

    @Override
    public void book(String runType, String requestId, String runId, int attempt, BigDecimal estimatedCost, long atMs) {
        IndexOperations index = operations.indexOps(QuestionRunRecord.class);
        if (!index.exists()) {
            index.createWithMapping();
        }
        QuestionRunRecord record = new QuestionRunRecord();
        record.setRunId(runId);
        record.setRunType(runType);
        record.setRequestId(requestId);
        record.setRunAttempt(attempt);
        record.setCostUsd(estimatedCost.doubleValue());
        record.setBookedAt(atMs);
        operations.save(record);
        index.refresh();
    }

    @Override
    public Optional<String> findRun(String requestId, int attempt) {
        if (!operations.indexOps(QuestionRunRecord.class).exists()) {
            return Optional.empty();
        }
        NativeQuery query = NativeQuery.builder().withQuery(q -> q.bool(b -> b
                .filter(f -> f.term(t -> t.field("requestId").value(requestId)))
                .filter(f -> f.term(t -> t.field("runAttempt").value(attempt))))).withMaxResults(1).build();
        return operations.search(query, QuestionRunRecord.class).stream().findFirst()
                .map(hit -> hit.getContent().getRunId());
    }

    @Override
    public void correctCost(String runId, BigDecimal cost) {
        QuestionRunRecord record = operations.get(runId, QuestionRunRecord.class);
        if (record != null) {
            record.setCostUsd(cost.doubleValue());
            operations.save(record);
            operations.indexOps(QuestionRunRecord.class).refresh();
        }
    }

    @Override
    public long countSince(String runType, long sinceMs) {
        if (!operations.indexOps(QuestionRunRecord.class).exists()) {
            return 0;
        }
        NativeQuery query = NativeQuery.builder().withQuery(q -> q.bool(b -> b
                .filter(f -> f.term(t -> t.field("runType").value(runType)))
                .filter(f -> f.range(r -> r.number(n -> n.field("bookedAt").gte((double) sinceMs)))))).build();
        return operations.count(query, QuestionRunRecord.class);
    }

    @Override
    public BigDecimal spentSince(long sinceMs) {
        if (!operations.indexOps(QuestionRunRecord.class).exists()) {
            return BigDecimal.ZERO;
        }
        NativeQuery query = NativeQuery.builder()
                .withQuery(q -> q.range(r -> r.number(n -> n.field("bookedAt").gte((double) sinceMs))))
                .withMaxResults(10_000).build();
        double total = 0;
        for (SearchHit<QuestionRunRecord> hit : operations.search(query, QuestionRunRecord.class)) {
            Double cost = hit.getContent().getCostUsd();
            total += cost == null ? 0 : cost;
        }
        return BigDecimal.valueOf(total);
    }
}
