package org.open4goods.services.productrepository.workers;

import java.util.Objects;

import org.open4goods.model.product.Product;

/**
 * A complete product queued for the index, with the vertical it had there when its producer read it (GOU-5711). The
 * vertical goes with the write, not with the product: it is in no serialised form of the product, and a product written
 * again later does not carry it.
 *
 * @param product the complete product
 * @param stored  its vertical in the global index when it was read
 */
public record ProductWrite(Product product, StoredVertical stored) {

	public ProductWrite {
		Objects.requireNonNull(product, "product");
		Objects.requireNonNull(stored, "stored");
	}

	/** A product whose producer does not know the vertical in the index: the writer reads it. */
	public static ProductWrite of(Product product) {
		return new ProductWrite(product, StoredVertical.UNKNOWN);
	}

	/** @return the id of the product, {@code null} when it has none */
	public Long id() {
		return product.getId();
	}
}
