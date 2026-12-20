package org.open4goods.api.services.imagetext;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings of the detection of text added to product images (GOU-4567). */
@ConfigurationProperties(prefix = "image-text")
public class ImageTextProperties {

	/**
	 * Detects the text of each new image and allows the {@code image-text} backfill; nothing is downloaded, loaded nor
	 * computed when false.
	 */
	private boolean enabled = false;

	/** Model that finds the lines of text. */
	private ModelFile detection = new ModelFile();

	/** Model that reads a line of text. */
	private ModelFile recognition = new ModelFile();

	/** Threads used by one image. */
	private int threads = 1;

	/** Verticals whose product is a screen: the text it displays is not added text. */
	private List<String> screenVerticals = List.of("tv", "smartphones");

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public ModelFile getDetection() {
		return detection;
	}

	public void setDetection(ModelFile detection) {
		this.detection = detection;
	}

	public ModelFile getRecognition() {
		return recognition;
	}

	public void setRecognition(ModelFile recognition) {
		this.recognition = recognition;
	}

	public int getThreads() {
		return threads;
	}

	public void setThreads(int threads) {
		this.threads = threads;
	}

	public List<String> getScreenVerticals() {
		return screenVerticals;
	}

	public void setScreenVerticals(List<String> screenVerticals) {
		this.screenVerticals = screenVerticals;
	}

	/** A model downloaded once. */
	public static class ModelFile {

		/** Address of a fixed revision of the file. */
		private String url;

		/** Expected SHA-256 of the file, in lower case hexadecimal. */
		private String sha256;

		public String getUrl() {
			return url;
		}

		public void setUrl(String url) {
			this.url = url;
		}

		public String getSha256() {
			return sha256;
		}

		public void setSha256(String sha256) {
			this.sha256 = sha256;
		}
	}
}
