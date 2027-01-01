package org.open4goods.services.productrepository.workers;

/**
 * Vertical of a product in the global index, as read before its write (GOU-5711). Three states: known, known as none
 * (product absent from the index, or stored without vertical), and {@link #UNKNOWN}.
 *
 * @param known    whether the index was read
 * @param vertical the vertical read, {@code null} for none; always {@code null} when unknown
 */
public record StoredVertical(boolean known, String vertical) {

	/** The index was not read, or its read failed. */
	public static final StoredVertical UNKNOWN = new StoredVertical(false, null);

	/** The product is absent from the index, or stored without vertical. */
	public static final StoredVertical NONE = new StoredVertical(true, null);

	public StoredVertical {
		if (!known && vertical != null) {
			throw new IllegalArgumentException("Unknown vertical with a value: " + vertical);
		}
	}

	/** @param vertical the vertical read in the index, {@code null} for none */
	public static StoredVertical of(String vertical) {
		return vertical == null ? NONE : new StoredVertical(true, vertical);
	}
}
