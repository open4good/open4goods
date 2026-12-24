package org.open4goods.api.config.yml;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Products indexes (ADR 0026). {@code product-index.vertical-indexes} lists the verticals that have their own index,
 * every configured vertical in application.yml; empty: no vertical index is created or written.
 */
@ConfigurationProperties(prefix = "product-index")
public class ProductIndexProperties {

	/** Ids of the verticals whose products are also indexed in {@code products-v-<id>}. */
	private List<String> verticalIndexes = new ArrayList<>();

	public List<String> getVerticalIndexes() {
		return verticalIndexes;
	}

	public void setVerticalIndexes(List<String> verticalIndexes) {
		this.verticalIndexes = verticalIndexes == null ? new ArrayList<>() : verticalIndexes;
	}
}
