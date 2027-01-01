package org.open4goods.api.services.store;

import java.util.function.BooleanSupplier;

/**
 * Tells when what the feeds sent is written to the index (GOU-5707), further than {@link FragmentProgress}, which stops
 * at the indexation queues of the products.
 */
@FunctionalInterface
public interface WriteProgress {

	/**
	 * @return a check that turns true, for good, once every fragment queued before this call is aggregated and the write
	 *         of its product has ended, written or not: every confirmation of these writes has then been given
	 */
	BooleanSupplier writesEnded();
}
