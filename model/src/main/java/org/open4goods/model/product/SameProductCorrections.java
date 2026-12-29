package org.open4goods.model.product;

import java.util.Optional;

/**
 * Human corrections of the same product rule, for a pair of GTINs (ADR 0027, GOU-5502). A correction overrides
 * {@link SameProductGroups} between two pages that share a candidate key; it never makes candidates of two pages whose
 * brand or base model differ.
 */
@FunctionalInterface
public interface SameProductCorrections {

	/** No correction at all. */
	SameProductCorrections NONE = (id, otherId) -> Optional.empty();

	/** Decision on a pair. */
	enum Decision {
		/** Both GTINs are the same product. */
		SAME,
		/** The GTINs are two products. */
		SEPARATE
	}

	/**
	 * A verified decision.
	 *
	 * @param decision the decision
	 * @param proof    where it was verified
	 */
	record Correction(Decision decision, String proof) {
	}

	/**
	 * Find the correction of a pair, whatever the order of its GTINs.
	 *
	 * @param id      a GTIN, as a number
	 * @param otherId the other GTIN, as a number
	 * @return the correction, or empty
	 */
	Optional<Correction> find(long id, long otherId);
}
