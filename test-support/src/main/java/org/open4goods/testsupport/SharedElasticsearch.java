package org.open4goods.testsupport;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * An integration test class on the Elasticsearch container shared by the JVM (GOU-4811), instead of a
 * {@code @Container} of its own. The cluster is emptied before the class ({@link SharedElasticsearchExtension});
 * connect to {@link SharedElasticsearchContainer#httpHostAddress()} in a {@code @BeforeAll} method. Do not keep
 * {@code @Testcontainers} on the class with a {@code @Container} pointing at the shared container: the extension would
 * stop it after the class.
 * <p>
 * The resource lock keeps two such classes from running at the same time if JUnit parallel execution is ever enabled:
 * emptying the cluster for one would delete the indices of the other.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ExtendWith(SharedElasticsearchExtension.class)
@ResourceLock(SharedElasticsearch.RESOURCE)
public @interface SharedElasticsearch {

	/** Key of the JUnit resource lock held by every class on the shared cluster */
	String RESOURCE = "org.open4goods.testsupport.SharedElasticsearch";
}
