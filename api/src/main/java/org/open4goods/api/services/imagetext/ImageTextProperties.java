package org.open4goods.api.services.imagetext;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the detection of text added to product images (GOU-4567).
 *
 * @param enabled         detects the text of each new image and allows the {@code image-text} backfill; nothing is
 *                        downloaded, loaded nor computed when false
 * @param detection       model that finds the lines of text
 * @param recognition     model that reads a line of text
 * @param threads         threads used by one image
 * @param screenVerticals verticals whose product is a screen: the text it displays is not added text
 */
@ConfigurationProperties(prefix = "image-text")
public record ImageTextProperties(@DefaultValue("false") boolean enabled, ModelFile detection, ModelFile recognition,
		@DefaultValue("1") int threads,
		@DefaultValue({ "tv", "smartphones" }) List<String> screenVerticals) {

	/**
	 * A model downloaded once.
	 *
	 * @param url    address of a fixed revision of the file
	 * @param sha256 expected SHA-256 of the file, in lower case hexadecimal
	 */
	public record ModelFile(String url, String sha256) {
	}
}
