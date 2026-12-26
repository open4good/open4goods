package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonMerge;

public class ProductI18nElements {
	@JsonMerge
	private PrefixedAttrText url = new PrefixedAttrText();

	/**
	 * Singular name of the product as it is shown ({@code Kühlschrank}), with its capitals and accents. The URL prefix
	 * is a slug ({@code kuehlschrank}): only the French texts, whose prefix is also written as shown, may omit this name.
	 */
	@JsonMerge
	private String productType;
	@JsonMerge
	private String displayName;
	@JsonMerge
	private String cardName;
	@JsonMerge
	private String pageTitle;
	@JsonMerge
	private String seoName;
	@JsonMerge
	private List<String> designation = new ArrayList<>();



	/**
	 * The url of the vertical home page
	 */
	@JsonMerge
	private String verticalHomeUrl ;




	@JsonMerge
	private String verticalMetaTitle;
	@JsonMerge
	private String verticalMetaDescription;
	@JsonMerge
	private String verticalMetaOpenGraphTitle;
	@JsonMerge
	private String verticalMetaOpenGraphDescription;

	/**
	 * The title on the vertical home page
	 */
	@JsonMerge
	private String verticalHomeTitle ;

	/**
	 * The description on the category section, on the home page
	 */
	@JsonMerge
	private String verticalHomeDescription ;

	/**
	 * The custom pages names and associated templates for this vertical
	 */
	@JsonMerge
	private List<WikiPageConfig> wikiPages = new ArrayList<>();

	/**
	 * Configuration for ai generation tool
	 */
	@JsonMerge
	private AiPromptsConfig aiConfigs = new AiPromptsConfig();

	/**
	 * Sentence templates of the factual product summary (GOU-2802), used when
	 * {@code factualSummary.enabled} is {@code true} for the vertical
	 */
	private FactualSummaryTemplates factualSummary;


	/**
	 * Return the truncated home description
	 * @param max
	 * @return
	 */
	public String truncatedHomeDescription(int max) {
		return verticalHomeDescription.length() > max ? verticalHomeDescription.substring(0, max)+"..." : verticalHomeDescription;
	}


	public String getProductType() {
		return productType;
	}

	public void setProductType(String productType) {
		this.productType = productType;
	}

	public PrefixedAttrText getUrl() {
		return url;
	}

	public void setUrl(PrefixedAttrText url) {
		this.url = url;
	}

	public String getDisplayName() {
		return displayName;
	}

	public void setDisplayName(String displayName) {
		this.displayName = displayName;
	}

	public String getCardName() {
		return cardName;
	}

	public void setCardName(String cardName) {
		this.cardName = cardName;
	}

	public String getPageTitle() {
		return pageTitle;
	}

	public void setPageTitle(String pageTitle) {
		this.pageTitle = pageTitle;
	}

	public String getSeoName() {
		return seoName;
	}

	public void setSeoName(String seoName) {
		this.seoName = seoName;
	}

	/**
	 * Return the designation variants configured for product naming.
	 */
	public List<String> getDesignation() {
		return designation;
	}

	public void setDesignation(List<String> designation) {
		this.designation = designation;
	}

	public String getVerticalHomeUrl() {
		return verticalHomeUrl;
	}

	public void setVerticalHomeUrl(String verticalHomeUrl) {
		this.verticalHomeUrl = verticalHomeUrl;
	}

	public String getVerticalMetaTitle() {
		return verticalMetaTitle;
	}

	public void setVerticalMetaTitle(String verticalMetaTitle) {
		this.verticalMetaTitle = verticalMetaTitle;
	}

	public String getVerticalMetaDescription() {
		return verticalMetaDescription;
	}

	public void setVerticalMetaDescription(String verticalMetaDescription) {
		this.verticalMetaDescription = verticalMetaDescription;
	}

	public String getVerticalMetaOpenGraphTitle() {
		return verticalMetaOpenGraphTitle;
	}

	public void setVerticalMetaOpenGraphTitle(String verticalMetaOpenGraphTitle) {
		this.verticalMetaOpenGraphTitle = verticalMetaOpenGraphTitle;
	}

	public String getVerticalMetaOpenGraphDescription() {
		return verticalMetaOpenGraphDescription;
	}

	public void setVerticalMetaOpenGraphDescription(String verticalMetaOpenGraphDescription) {
		this.verticalMetaOpenGraphDescription = verticalMetaOpenGraphDescription;
	}


	public String getVerticalHomeTitle() {
		return verticalHomeTitle;
	}

	public void setVerticalHomeTitle(String verticalHomeTitle) {
		this.verticalHomeTitle = verticalHomeTitle;
	}

	public String getVerticalHomeDescription() {
		return verticalHomeDescription;
	}

	public void setVerticalHomeDescription(String verticalHomeDescription) {
		this.verticalHomeDescription = verticalHomeDescription;
	}


	public List<WikiPageConfig> getWikiPages() {
		return wikiPages;
	}

	public void setWikiPages(List<WikiPageConfig> wikiPages) {
		this.wikiPages = wikiPages;
	}

	public AiPromptsConfig getAiConfigs() {
		return aiConfigs;
	}

	public void setAiConfigs(AiPromptsConfig aiConfigs) {
		this.aiConfigs = aiConfigs;
	}

	public FactualSummaryTemplates getFactualSummary() {
		return factualSummary;
	}

	public void setFactualSummary(FactualSummaryTemplates factualSummary) {
		this.factualSummary = factualSummary;
	}

}
