package org.open4goods.testsupport;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

/**
 * Empties the shared Elasticsearch cluster before each top-level test class, before its {@code @BeforeAll} methods
 * (GOU-4811): every class starts on an empty cluster, as it did with its own container. A {@link Nested} class shares
 * the data of its enclosing class and is left alone. Register it with {@link SharedElasticsearch}.
 */
public final class SharedElasticsearchExtension implements BeforeAllCallback {

	@Override
	public void beforeAll(ExtensionContext context) {
		if (!AnnotationSupport.isAnnotated(context.getRequiredTestClass(), Nested.class)) {
			SharedElasticsearchContainer.deleteIndices();
		}
	}
}
