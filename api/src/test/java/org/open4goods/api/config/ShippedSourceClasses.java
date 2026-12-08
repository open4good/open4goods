package org.open4goods.api.config;

import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.verticals.SourceClassResolver;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * Test fixture: the {@link SourceClassResolver} of the api, built from the {@code reference-datasets} declared in
 * the shipped {@code application.yml}, as {@link ApiConfig} builds it.
 */
public final class ShippedSourceClasses {

	/** Resolver of the shipped reference datasets. */
	public static final SourceClassResolver RESOLVER = new SourceClassResolver(
			referenceDatasets().getSources().keySet());

	private ShippedSourceClasses() {
	}

	/**
	 * @return the {@code reference-datasets} settings of the shipped {@code application.yml}
	 */
	public static ReferenceDatasetsProperties referenceDatasets() {
		YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
		yaml.setResources(new ClassPathResource("application.yml"));
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new PropertiesPropertySource("application", yaml.getObject()));
		return ReferenceDatasetsProperties.bind(environment);
	}
}
