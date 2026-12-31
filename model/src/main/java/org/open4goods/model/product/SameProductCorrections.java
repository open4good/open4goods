package org.open4goods.model.product;

import java.util.Optional;

/**
 * Human corrections of the same product rule, for a pair of GTINs (ADR 0027, GOU-5502). A correction overrides
 * {@link SameProductGroups} between two pages that share a candidate key; it never makes candidates of two pages whose
 * brand or base model differ. In a vertical with variants (ADR 0031), a correction may also set the commercial name of
 * one GTIN.
 */
@FunctionalInterface
public interface SameProductCorrections {

	/** No correction at all. */
	SameProductCorrections NONE = (id, otherId) -> Optional.empty();

	/** Decision on a pair, or on one GTIN for {@link #NAME}. */
	enum Decision {
		/** Both GTINs are the same product. */
		SAME,
		/** The GTINs are two products. */
		SEPARATE,
		/** The commercial name of one GTIN, never returned for a pair ({@link #findName}). */
		NAME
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
	 * A verified commercial name.
	 *
	 * @param name  the commercial name, without the brand
	 * @param proof where it was verified
	 */
	record NameCorrection(String name, String proof) {
	}

	/**
	 * Find the correction of a pair, whatever the order of its GTINs.
	 *
	 * @param id      a GTIN, as a number
	 * @param otherId the other GTIN, as a number
	 * @return the correction, or empty
	 */
	Optional<Correction> find(long id, long otherId);

	/**
	 * Find the commercial name set for a GTIN.
	 *
	 * @param verticalId vertical of the page; a name set for another vertical is not returned
	 * @param id         the GTIN, as a number
	 * @return the name, or empty
	 */
	default Optional<NameCorrection> findName(String verticalId, long id) {
		return Optional.empty();
	}
}
