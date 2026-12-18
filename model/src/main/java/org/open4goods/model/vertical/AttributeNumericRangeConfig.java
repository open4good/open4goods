package org.open4goods.model.vertical;

import java.util.List;

/**
 * Numeric signal of a {@link AttributeValueDerivationConfig} (GOU-4505): the value indexed under another attribute
 * lies in a range ("EPREL width of at least 55 cm: front-loading").
 *
 * <p>The values read are the cleaned values of the listed datasources, in the stored unit of the attribute (cm for
 * {@code WIDTH}); without {@code sources}, the elected value. The signal is found when at least one value is read and
 * every value read lies in the range, bounds included.
 *
 * @param attribute key of the indexed numeric attribute read ({@code WIDTH})
 * @param sources   datasources whose value is read ({@code eprel}), compared without case; empty by default: the
 *                  elected value
 * @param min       lower bound, included; {@code null}: no lower bound
 * @param max       upper bound, included; {@code null}: no upper bound
 */
public record AttributeNumericRangeConfig(String attribute, List<String> sources, Double min, Double max) {

	public AttributeNumericRangeConfig {
		sources = sources == null ? List.of() : sources;
	}

	/** @return whether {@code value} lies in the range, bounds included */
	public boolean contains(double value) {
		return (min == null || value >= min) && (max == null || value <= max);
	}
}
