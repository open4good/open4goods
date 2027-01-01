package org.open4goods.nudgerfrontapi.service;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import org.springframework.data.elasticsearch.core.query.RuntimeField;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * What a list reads instead of the offers of each page alone: those of its twins too ({@link JoinedOffersQuery}, ADR
 * 0027), or the summary of its line ({@link LineOffersQuery}, ADR 0031). Without a view, a list keeps one page per GTIN
 * and its request does not change.
 */
sealed interface OffersView permits JoinedOffersQuery, LineOffersQuery {

    /** Bounds of a numeric filter, {@code null} when absent. */
    record Bounds(Double min, Double max, boolean minExclusive, boolean maxExclusive) {
    }

    /** @return the verticals whose joined pages leave the list for the head of their group */
    List<String> verticals();

    /**
     * Products of the list.
     *
     * @param ownListed the rule of a list without view
     */
    Query listed(Query ownListed);

    /** @return whether a field of the index has a value of the view */
    boolean covers(String field);

    /** @return whether a covered field holds words, read by {@link #keyword}, not a number, read by {@link #range} */
    boolean isKeyword(String field);

    /** Filter on a covered keyword field: {@code clause}, {@code null} for none, on the path or paths of its value. */
    Query keyword(String field, Function<String, Query> clause);

    /** Filter on a covered numeric field, on the value of the view. */
    Query range(String field, Bounds bounds);

    /**
     * @param field field of the index to sort or aggregate on
     * @return the runtime field of its value, or the field itself when the view does not cover it
     */
    String computedName(String field);

    /**
     * @param used fields that the request sorts or aggregates on
     * @return the definition of the runtime fields that the request needs
     */
    List<RuntimeField> runtimeFields(Collection<String> used);
}
