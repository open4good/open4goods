package org.open4goods.model.vertical;

import java.util.Set;

/**
 * Switch of the factual product summary of a vertical (SEO lot I.8, GOU-2802).
 * <p>
 * The summary is a short text in two or three paragraphs, built by rules from the product data with the sentence
 * templates of {@code i18n.<lang>.factualSummary} ({@link FactualSummaryTemplates}). It is only computed when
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
	 * ImpactScore criteria that mostly follow the size of the product (yearly use, weight, watts of a screen): never
	 * cited as a strong or weak point, since the average they are compared with mixes all sizes (GOU-5104).
	 */
	private Set<String> sizeDependentCriteria = Set.of();

	/**
	 * Warranty that most products of the vertical have, in years: 2, the legal one. It says nothing of a product, so
	 * the warranty sentence is left out at this value (GOU-5108).
	 */
	private double usualWarrantyYears = 2;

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

	/**
	 * @return keys of the criteria never cited as a strong or weak point
	 */
	public Set<String> getSizeDependentCriteria() {
		return sizeDependentCriteria;
	}

	/**
	 * @param sizeDependentCriteria keys of the criteria never cited as a strong or weak point
	 */
	public void setSizeDependentCriteria(Set<String> sizeDependentCriteria) {
		this.sizeDependentCriteria = sizeDependentCriteria;
	}

	/**
	 * @return warranty in years at which the warranty sentence is left out
	 */
	public double getUsualWarrantyYears() {
		return usualWarrantyYears;
	}

	/**
	 * @param usualWarrantyYears warranty in years at which the warranty sentence is left out
	 */
	public void setUsualWarrantyYears(double usualWarrantyYears) {
		this.usualWarrantyYears = usualWarrantyYears;
	}
}
