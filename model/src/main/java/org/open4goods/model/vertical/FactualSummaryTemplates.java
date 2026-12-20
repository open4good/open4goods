package org.open4goods.model.vertical;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Localised sentence templates of the factual product summary (GOU-2802), read from
 * {@code i18n.<lang>.factualSummary} of a vertical YAML.
 * <p>
 * Each template is one sentence about one fact. It uses the inline alternatives of the vertical templates
 * ({@code ||a | b||} picks one alternative, {@code ||a||} keeps or drops the segment), chosen by a stable hash of
 * the GTIN, and named placeholders such as {@code {position}}. A sentence whose fact is missing, or whose
 * placeholder has no value, is dropped. The placeholders of each template are listed in
 * {@code front-api/README.md} ("Factual product summary").
 * </p>
 */
public class FactualSummaryTemplates {

	/** Position of the product in the vertical ImpactScore ranking. */
	private String position;

	/** One or two strong ImpactScore criteria, {@code {criteria}}. */
	private String strengths;

	/** One weak ImpactScore criterion, {@code {criteria}}. */
	private String weakness;

	/** A criterion with its value and the vertical average: {@code {label}}, {@code {value}}, {@code {average}}. */
	private String criterion;

	/** A criterion with its value only: {@code {label}}, {@code {value}}. */
	private String criterionWithoutAverage;

	/** Yearly energy use and cost: {@code {kwh}}, {@code {cost}}, {@code {watts}}, {@code {hours}}, {@code {kwhPrice}}, {@code {energyClass}}. */
	private String energy;

	/**
	 * Energy label, when the {@link #energy} sentence is not produced: {@code {energyClass}} and, optional,
	 * {@code {consumption}} (GOU-4669).
	 */
	private String energyLabel;

	/** Official repairability index: {@code {index}}. */
	private String repairability;

	/** Official durability index: {@code {index}}. */
	private String durability;

	/** Minimum availability of spare parts: {@code {years}}. */
	private String spareParts;

	/** Minimum availability of software updates: {@code {years}}. */
	private String softwareUpdates;

	/** Warranty duration: {@code {years}}. */
	private String warranty;

	/** Best price below the vertical median: {@code {price}}, {@code {date}}, {@code {median}}, {@code {gap}}. */
	private String priceBelow;

	/** Best price above the vertical median: same placeholders as {@link #priceBelow}. */
	private String priceAbove;

	/** Best price within 5 % of the vertical median: same placeholders as {@link #priceBelow}. */
	private String priceNear;

	/** Usage advice of the vertical, without placeholder. Not counted as a fact. */
	private String advice;

	/**
	 * All templates by name, in a stable order, used to derive the template version.
	 *
	 * @return the templates by name, absent ones included as {@code null} except {@code energyLabel}
	 */
	public Map<String, String> asMap() {
		Map<String, String> templates = new LinkedHashMap<>();
		templates.put("position", position);
		templates.put("strengths", strengths);
		templates.put("weakness", weakness);
		templates.put("criterion", criterion);
		templates.put("criterionWithoutAverage", criterionWithoutAverage);
		templates.put("energy", energy);
		if (energyLabel != null) {
			// Only when set, so the version of the verticals without this template does not change.
			templates.put("energyLabel", energyLabel);
		}
		templates.put("repairability", repairability);
		templates.put("durability", durability);
		templates.put("spareParts", spareParts);
		templates.put("softwareUpdates", softwareUpdates);
		templates.put("warranty", warranty);
		templates.put("priceBelow", priceBelow);
		templates.put("priceAbove", priceAbove);
		templates.put("priceNear", priceNear);
		templates.put("advice", advice);
		return templates;
	}

	public String getPosition() {
		return position;
	}

	public void setPosition(String position) {
		this.position = position;
	}

	public String getStrengths() {
		return strengths;
	}

	public void setStrengths(String strengths) {
		this.strengths = strengths;
	}

	public String getWeakness() {
		return weakness;
	}

	public void setWeakness(String weakness) {
		this.weakness = weakness;
	}

	public String getCriterion() {
		return criterion;
	}

	public void setCriterion(String criterion) {
		this.criterion = criterion;
	}

	public String getCriterionWithoutAverage() {
		return criterionWithoutAverage;
	}

	public void setCriterionWithoutAverage(String criterionWithoutAverage) {
		this.criterionWithoutAverage = criterionWithoutAverage;
	}

	public String getEnergy() {
		return energy;
	}

	public void setEnergy(String energy) {
		this.energy = energy;
	}

	public String getEnergyLabel() {
		return energyLabel;
	}

	public void setEnergyLabel(String energyLabel) {
		this.energyLabel = energyLabel;
	}

	public String getRepairability() {
		return repairability;
	}

	public void setRepairability(String repairability) {
		this.repairability = repairability;
	}

	public String getDurability() {
		return durability;
	}

	public void setDurability(String durability) {
		this.durability = durability;
	}

	public String getSpareParts() {
		return spareParts;
	}

	public void setSpareParts(String spareParts) {
		this.spareParts = spareParts;
	}

	public String getSoftwareUpdates() {
		return softwareUpdates;
	}

	public void setSoftwareUpdates(String softwareUpdates) {
		this.softwareUpdates = softwareUpdates;
	}

	public String getWarranty() {
		return warranty;
	}

	public void setWarranty(String warranty) {
		this.warranty = warranty;
	}

	public String getPriceBelow() {
		return priceBelow;
	}

	public void setPriceBelow(String priceBelow) {
		this.priceBelow = priceBelow;
	}

	public String getPriceAbove() {
		return priceAbove;
	}

	public void setPriceAbove(String priceAbove) {
		this.priceAbove = priceAbove;
	}

	public String getPriceNear() {
		return priceNear;
	}

	public void setPriceNear(String priceNear) {
		this.priceNear = priceNear;
	}

	public String getAdvice() {
		return advice;
	}

	public void setAdvice(String advice) {
		this.advice = advice;
	}
}
