package org.open4goods.api.services;

/**
 * A batch was asked for while another one runs: the api runs a single batch at a time (GOU-5091).
 */
public class BatchAlreadyRunningException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	/**
	 * @param running name of the batch in progress
	 */
	public BatchAlreadyRunningException(String running) {
		super("A batch is already running: " + running);
	}
}
