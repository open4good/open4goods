package org.open4goods.api.services.impactscore;

import java.util.List;
import java.util.Map;

import org.open4goods.services.prompt.service.provider.ProviderUsage;

/**
 * One run of the weights generator, written as {@code proposals/<vertical>/<date>-<model>-<n>.json} (GOU-5819).
 * It sits beside the method in force and never replaces it.
 *
 * @param vertical           the vertical
 * @param date               the vote date, ISO
 * @param run                the run number of this model, from 1
 * @param status             accepted, rejected with reasons, or incomplete (provider failure or a check that
 *                           could not run: retried on resume)
 * @param modelSpec          the {@code PROVIDER:model} asked for
 * @param responseModel      the model the provider says really answered
 * @param promptKey          the prompt
 * @param promptFingerprint  16 hex characters of the SHA-256 of the resolved prompt and its JSON schema
 * @param methodologyVersion the effective ImpactScore version the active matrix comes from
 * @param activeWeights      the active matrix (product criteria) the vote is compared with: without the excluded
 *                           criteria, rescaled to a sum of 1
 * @param candidates         the candidate criteria given to the model
 * @param excluded           the active criteria taken out of the vote, empty in the files older than GOU-5862
 * @param weights            the proposed weights, empty when the answer cannot be read
 * @param rejections         the reasoned rejections, empty when accepted
 * @param evidence           the queries and pages of the run
 * @param costUsd            the cost reported by the provider, or null
 * @param usage              the tokens and searches reported by the provider, or null
 * @param durationMs         the duration of the call
 * @param error              the provider error of an incomplete run, or null
 * @param answer             the parsed answer, or null
 * @param rawContent         the answer as received
 */
public record WeightsProposal(String vertical, String date, int run, Status status, String modelSpec,
        String responseModel, String promptKey, String promptFingerprint, int methodologyVersion,
        Map<String, Double> activeWeights, List<String> candidates, List<String> excluded,
        Map<String, Double> weights, List<ProposalChecker.Rejection> rejections, Evidence evidence, Double costUsd,
        ProviderUsage usage, long durationMs, String error, WeightsAnswer answer, String rawContent) {

    public WeightsProposal {
        excluded = excluded == null ? List.of() : excluded;
    }

    /** The outcome of a run. */
    public enum Status {
        ACCEPTED, REJECTED, INCOMPLETE
    }

    /**
     * The search evidence of a run, kept at every log level.
     *
     * @param searchQueries    the queries the provider reports it ran
     * @param declaredSearches the queries the model declares in its answer
     * @param pagesConsulted   the pages the provider reports or the answer cites
     * @param checkedPages     the HTTP status of every cited page, as checked
     * @param providerMetadata the provider metadata, as received
     */
    public record Evidence(List<String> searchQueries, List<String> declaredSearches, List<String> pagesConsulted,
            Map<String, Integer> checkedPages, Map<String, Object> providerMetadata) {
    }
}
