package org.open4goods.model.vertical;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Why a criterion has its weight ({@code v3.criteriaRationales.<criterion>}, GOU-5825): one sentence ready to publish
 * and the pages that support it. The keys of a source are those of the evidence of a weights proposal
 * ({@code sources} of a criterion in {@code docs/ai_impact_score_generation.md}), so that an accepted proposal is
 * copied as it is; its {@code public_sentence_fr} goes under {@code sentence.fr}.
 *
 * <p>Read by the pages and the API only: no score depends on it, and it is part of neither
 * {@link ImpactScoreConfig#getMethodologyRevision()} nor {@link ImpactScoreConfig#getScaleRevision()}.
 */
public class ImpactScoreCriterionRationale {

	/** The sentence, by language ({@code fr}), read as the other localised texts of a vertical. */
	private Map<String, String> sentence = new HashMap<>();

	/** The pages that support the weight, in the order to show them. */
	private List<Source> sources = List.of();

	/** A page that supports a weight. */
	public static class Source {

		/** Address of the page. */
		private String url;

		/** Title of the page. */
		private String title;

		/** A sentence copied word for word from the page, if any. */
		private String quote;

		/** CELEX number of an EU text ({@code 32019R2016}), if any. */
		private String celex;

		public String getUrl() {
			return url;
		}

		public void setUrl(String url) {
			this.url = url;
		}

		public String getTitle() {
			return title;
		}

		public void setTitle(String title) {
			this.title = title;
		}

		public String getQuote() {
			return quote;
		}

		public void setQuote(String quote) {
			this.quote = quote;
		}

		public String getCelex() {
			return celex;
		}

		public void setCelex(String celex) {
			this.celex = celex;
		}
	}

	public Map<String, String> getSentence() {
		return sentence;
	}

	public void setSentence(Map<String, String> sentence) {
		this.sentence = sentence == null ? new HashMap<>() : sentence;
	}

	public List<Source> getSources() {
		return sources;
	}

	public void setSources(List<Source> sources) {
		this.sources = sources == null ? List.of() : sources;
	}
}
