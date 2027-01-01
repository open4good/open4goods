package org.open4goods.api.config.yml;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class VerticalsGenerationConfig {

	/**
	 * Max number of items to process
	 */
	private Integer limit;

	/**
	 * Used to fast load mappings
	 */
	private String mappingFilePath = "/opt/open4goods/config/categories-comappings.json";

	/**
	 * Only products for which those attributes are not empty will be processed
	 */
	private Set<String> mustExistsFields = new HashSet<>();

	/**
	 * The minimum percent of product covrage an associated category must have to be conservated
	 */
	private Double associatedCategoriesEvictionPercent = 0.05;

	/**
	 * The minimum total hits a category must have
	 */
	private Integer minimumTotalHits = 1;

	/**
	 * ISO 639-1 code of the language the generation prompts write in (GOU-4397). Exposed to the prompts as
	 * {@code LANGUAGE_CODE}, and as {@code LANGUAGE} (its English name in capitals, {@code FRENCH}).
	 */
	private String language = "fr";

	/**
	 * ISO 3166-1 alpha-2 code of the market the generation runs for (ADR 0025), exposed to the prompts as
	 * {@code MARKET}.
	 */
	private String market = "FR";

	/**
	 * Folder of the ImpactScore weights proposals (GOU-5819): one sub-folder per vertical, never the
	 * {@code impactscores} folder of the method in force.
	 */
	private String proposalsFolder = "/opt/open4goods/proposals";

	/**
	 * Models of the weights vote, as {@code PROVIDER:model}, used when a request names none.
	 */
	private List<String> voteModels = new ArrayList<>(List.of("GEMINI:gemini-3.1-pro-preview", "OPEN_AI:gpt-5.2",
			"CLAUDE_CLI:claude-opus-5-6"));

	/**
	 * Runs per model of the weights vote, used when a request names none.
	 */
	private int voteRuns = 5;


	public String getMappingFilePath() {
		return mappingFilePath;
	}

	public void setMappingFilePath(String mappingFilePath) {
		this.mappingFilePath = mappingFilePath;
	}

	public Set<String> getMustExistsFields() {
		return mustExistsFields;
	}

	public void setMustExistsFields(Set<String> attributesFilters) {
		this.mustExistsFields = attributesFilters;
	}

	public Integer getLimit() {
		return limit;
	}

	public void setLimit(Integer limit) {
		this.limit = limit;
	}

	public Double getAssociatedCategoriesEvictionPercent() {
		return associatedCategoriesEvictionPercent;
	}

	public void setAssociatedCategoriesEvictionPercent(Double associatedCatgoriesEvictionPercent) {
		this.associatedCategoriesEvictionPercent = associatedCatgoriesEvictionPercent;
	}

	public Integer getMinimumTotalHits() {
		return minimumTotalHits;
	}

	public void setMinimumTotalHits(Integer minimumTotalHits) {
		this.minimumTotalHits = minimumTotalHits;
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	public String getMarket() {
		return market;
	}

	public void setMarket(String market) {
		this.market = market;
	}

	public String getProposalsFolder() {
		return proposalsFolder;
	}

	public void setProposalsFolder(String proposalsFolder) {
		this.proposalsFolder = proposalsFolder;
	}

	public List<String> getVoteModels() {
		return voteModels;
	}

	public void setVoteModels(List<String> voteModels) {
		this.voteModels = voteModels;
	}

	public int getVoteRuns() {
		return voteRuns;
	}

	public void setVoteRuns(int voteRuns) {
		this.voteRuns = voteRuns;
	}
}
