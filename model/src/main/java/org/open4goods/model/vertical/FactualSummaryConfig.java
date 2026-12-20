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
	 * Numeric attribute of the energy consumption cited by the {@code energyLabel} sentence, with the unit of its
	 * attribute config (for instance {@code ENERGY_CONSUMPTION_ANNUAL}, kWh/an), for the verticals without
	 * {@code usagePowerAttribute} (GOU-4669). Optional: without it, the sentence cites the energy class alone.
	 */
	private String energyConsumptionAttribute;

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

	/**
	 * @return key of the energy consumption attribute cited by the {@code energyLabel} sentence, or {@code null}
	 */
	public String getEnergyConsumptionAttribute() {
		return energyConsumptionAttribute;
	}

	/**
	 * @param energyConsumptionAttribute key of the energy consumption attribute cited by the {@code energyLabel}
	 *                                   sentence
	 */
	public void setEnergyConsumptionAttribute(String energyConsumptionAttribute) {
		this.energyConsumptionAttribute = energyConsumptionAttribute;
	}
}
