package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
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

	/**
	 * Position of the product in the vertical ImpactScore ranking, one template per {@link RankingSituation}
	 * (GOU-5104): {@code {score}}, {@code {count}} and the placeholders of the situation.
	 */
	private Map<RankingSituation, String> position = new EnumMap<>(RankingSituation.class);

	/** One or two strong ImpactScore criteria, {@code {criteria}}. */
	private String strengths;

	/** One weak ImpactScore criterion, {@code {criteria}}. */
	private String weakness;

	/**
	 * Weak criterion of a badly ranked product, cited before anything else (GOU-5104): {@code {label}},
	 * {@code {value}} and, optional, {@code {average}}.
	 */
	private String mainWeakness;

	/** The strong criterion of a badly ranked product, after its weak point: as {@link #mainWeakness}. */
	private String asset;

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

	/** No consumption at all when switched off; optional {@code {watts}}, the power in use (GOU-5104). */
	private String noOffPower;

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

	/** Best price, new, from 2 merchants: {@code {price}}, {@code {merchants}}. */
	private String price;

	/** Best price, new, of the only merchant: {@code {price}}. */
	private String priceSingle;

	/** Best price of a used or refurbished offer: {@code {price}} and, optional, {@code {newPrice}}. */
	private String priceUsed;

	/** Usage advice of the vertical, one is picked among those that suit the product. Not counted as a fact. */
	private List<FactualSummaryAdvice> advice = new ArrayList<>();

	/**
	 * All templates by name, in a stable order, used to derive the template version.
	 *
	 * @return the templates by name, absent ones included as {@code null}
	 */
	public Map<String, String> asMap() {
		Map<String, String> templates = new LinkedHashMap<>();
		position.forEach((situation, template) -> templates.put("position." + situation, template));
		templates.put("strengths", strengths);
		templates.put("weakness", weakness);
		templates.put("mainWeakness", mainWeakness);
		templates.put("asset", asset);
		templates.put("criterion", criterion);
		templates.put("criterionWithoutAverage", criterionWithoutAverage);
		templates.put("energy", energy);
		templates.put("energyLabel", energyLabel);
		templates.put("noOffPower", noOffPower);
		templates.put("repairability", repairability);
		templates.put("durability", durability);
		templates.put("spareParts", spareParts);
		templates.put("softwareUpdates", softwareUpdates);
		templates.put("warranty", warranty);
		templates.put("price", price);
		templates.put("priceSingle", priceSingle);
		templates.put("priceUsed", priceUsed);
		for (int i = 0; i < advice.size(); i++) {
			templates.put("advice." + i, advice.get(i).toString());
		}
		return templates;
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

	public Map<RankingSituation, String> getPosition() {
		return position;
	}

	public void setPosition(Map<RankingSituation, String> position) {
		this.position = position;
	}

	public String getMainWeakness() {
		return mainWeakness;
	}

	public void setMainWeakness(String mainWeakness) {
		this.mainWeakness = mainWeakness;
	}

	public String getAsset() {
		return asset;
	}

	public void setAsset(String asset) {
		this.asset = asset;
	}

	public String getNoOffPower() {
		return noOffPower;
	}

	public void setNoOffPower(String noOffPower) {
		this.noOffPower = noOffPower;
	}

	public String getPrice() {
		return price;
	}

	public void setPrice(String price) {
		this.price = price;
	}

	public String getPriceSingle() {
		return priceSingle;
	}

	public void setPriceSingle(String priceSingle) {
		this.priceSingle = priceSingle;
	}

	public String getPriceUsed() {
		return priceUsed;
	}

	public void setPriceUsed(String priceUsed) {
		this.priceUsed = priceUsed;
	}

	public List<FactualSummaryAdvice> getAdvice() {
		return advice;
	}

	public void setAdvice(List<FactualSummaryAdvice> advice) {
		this.advice = advice;
	}
}
