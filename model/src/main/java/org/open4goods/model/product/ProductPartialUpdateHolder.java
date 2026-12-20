package org.open4goods.model.product;

import java.util.HashMap;
import java.util.Map;

/**
 * Holder for partial product document updates. The vertical of the product routes the update to its vertical index
 * too (ADR 0026); without it, the update reaches the global index only.
 */
public class ProductPartialUpdateHolder {

	
	private Long productId;

	private String vertical;

	private Map<String,Object> changes = new HashMap<>();



	public ProductPartialUpdateHolder(Long productId) {
		super();
		this.productId = productId;
	}

	/**
	 * @param productId the product id
	 * @param vertical the product's vertical, null when it has none
	 */
	public ProductPartialUpdateHolder(Long productId, String vertical) {
		this(productId);
		this.vertical = vertical;
	}

	public void addChange(ProductPartialUpdateField field, Object object) {
		addChange(field.path(), object);
	}

	public void addChange(String key, Object object) {
		changes.put(key, object);
	}
	

	public Map<String, Object> getChanges() {
		return changes;
	}

	public void setChanges(Map<String, Object> changes) {
		this.changes = changes;
	}

	public Long getProductId() {
		return productId;
	}

	public void setProductId(Long productId) {
		this.productId = productId;
	}

	public String getVertical() {
		return vertical;
	}

	public void setVertical(String vertical) {
		this.vertical = vertical;
	}
	
	
	
}
