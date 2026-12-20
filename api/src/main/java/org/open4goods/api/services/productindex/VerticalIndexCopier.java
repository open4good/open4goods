package org.open4goods.api.services.productindex;

import java.time.Instant;

/**
 * Copies the products of a vertical from the global index into a rebuilt vertical index (ADR 0026, section 3).
 * <p>
 * Called twice by {@link VerticalIndexManager} on a rebuild: before the alias switch with {@code since = null} (every
 * product of the vertical), then after it with the copy start (the products whose {@code lastChange} is later).
 */
@FunctionalInterface
public interface VerticalIndexCopier {

	/**
	 * @param verticalId  id of the vertical
	 * @param targetIndex concrete index to fill
	 * @param since       copy only the products changed after this instant, or {@code null} for all of them
	 */
	void copy(String verticalId, String targetIndex, Instant since);
}
