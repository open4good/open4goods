package org.open4goods.model.vertical;

import java.util.List;

/**
 * Usage advice of the factual summary (GOU-5104). Without {@code attribute}, it must be true for every product of
 * the vertical; with one, it is only given to the products whose indexed attribute has one of the {@code values}.
 *
 * @param text      the advice, one sentence
 * @param attribute key of the indexed attribute the advice depends on, {@code null} for an advice valid for all
 * @param values    accepted values of the attribute
 */
public record FactualSummaryAdvice(String text, String attribute, List<String> values) {

	public FactualSummaryAdvice {
		values = values == null ? List.of() : List.copyOf(values);
	}
}
