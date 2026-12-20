package org.open4goods.api.config;

import java.nio.file.Path;
import java.time.Clock;

import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.imagetext.AddedTextDetector;
import org.open4goods.api.services.imagetext.ImageTextProperties;
import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the detection of text added to the product images (GOU-4567). Does nothing unless
 * {@code image-text.enabled=true}: merged disabled, then enabled in beta and production by a configuration change.
 */
@Configuration
@EnableConfigurationProperties(ImageTextProperties.class)
public class ImageTextConfig {

	@Bean
	AddedTextDetector addedTextDetector(ImageTextProperties properties, ApiProperties apiProperties,
			ImageMagickService imageMagickService) {
		return new AddedTextDetector(properties, Path.of(apiProperties.getRootFolder(), ".models", "image-text"),
				imageMagickService, Clock.systemUTC());
	}
}
