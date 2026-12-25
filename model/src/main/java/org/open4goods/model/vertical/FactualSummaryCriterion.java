package org.open4goods.model.vertical;

/**
 * Sentences of an ImpactScore criterion in the factual summary, in everyday words (GOU-5108). Each one is a whole
 * sentence that names the product, without its final full stop, with {@code {value}} and {@code {average}}, the
 * vertical average.
 *
 * @param strong when the value is better than the average
 * @param weak   when the value is worse than the average
 * @param zero   instead of {@code strong} when the value is 0 ("uses nothing"), {@code null} when 0 is not a strong
 *               value or never happens
 */
public record FactualSummaryCriterion(String strong, String weak, String zero) {
}
