package org.open4goods.model.vertical;

/**
 * Switch of the factual product summary of a vertical (SEO lot I.8, GOU-2802).
 * <p>
 * The summary is a 80 to 150 word text built by rules from the product data, with the sentence templates of
 * {@code i18n.<lang>.factualSummary} ({@link FactualSummaryTemplates}). It is only computed when
 * {@code factualSummary.enabled} is {@code true}; the default ({@code _default.yml}) is {@code false}.
 * </p>
 */
public class FactualSummaryConfig {

	/** Whether the product pages of the vertical expose the factual summary. */
	private boolean enabled = false;

	/**
	 * @return {@code true} when the factual summary is built for the vertical
	 */
	public boolean isEnabled() {
		return enabled;
	}

	/**
	 * @param enabled whether the factual summary is built for the vertical
	 */
	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}
}
