package org.open4goods.model.product;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.open4goods.model.localization.Market;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Typed link between the pages of the same product, decided on proof by the last batch (ADR 0027, GOU-5502). Stored on
 * every candidate page, that is every member of a {@link ProductDuplicateGroup}, joined or not.
 *
 * <p>The key of the duplicate group only gives candidates; {@link SameProductGroups} judges each page on its own. The
 * object is written whatever the vertical's {@code sameProduct} flag, so that the proof can be measured before a
 * vertical is turned on, except {@link #getTwins()} and {@link #getTwinAttributes()}. It changes neither {@code duplicateGroup}, nor the offers of the
 * page, nor the scores.</p>
 */
public class ProductModelGroup {

	/** What the page is to the other candidates. */
	public enum Relation {
		/** The page is joined with at least another one: same product under several GTINs. */
		SAME_PRODUCT,
		/** The page stays separate: alone in its case, or not proven. */
		UNCERTAIN
	}

	/** Verdict of the proof on the page. */
	public enum Confidence {
		/** A title cites the base model and nothing contradicts the joined pages, or the corrections table says so. */
		CERTAIN,
		/**
		 * Nothing contradicts the joined pages, and no title cites the base model or the titles of the page disagree:
		 * another model, a bundle for some titles only, measures that differ (GOU-5550).
		 */
		UNPROVEN,
		/**
		 * A measure, a label value, a bundle against an appliance alone or another bundle (GOU-5550), or the
		 * corrections table separates the page from the joined ones.
		 */
		CONTRADICTED
	}

	/** Where a piece of evidence comes from. */
	public enum EvidenceKind {
		/** An offer title that cites the base model, another model of its range, or a bundle. */
		TITLE,
		/** A measure read in the offer titles that differs from a joined page, or between two titles of the page. */
		MEASURE,
		/** An energy label value that differs from a joined page registered under another EPREL number. */
		LABEL,
		/** An entry of the corrections table. */
		CORRECTION
	}

	/**
	 * One piece of evidence behind the verdict.
	 *
	 * @param kind       origin of the evidence
	 * @param name       measure, attribute key or decision of the corrections table; for a title, {@code null} when it
	 *                   cites the base model, {@code OTHER_MODEL} when it cites another model of the range,
	 *                   {@code BUNDLE} when it sells the appliance with another one
	 * @param value      value of this page, title, or proof of the correction
	 * @param otherValue value of the other page, {@code null} for a title or a correction; for a bundle, the bundle or
	 *                   the title of the other page
	 * @param otherGtin  GTIN of the other page, {@code null} for a title of the page alone; the page's own GTIN when two of its titles
	 *                   disagree on a measure
	 */
	public record Evidence(EvidenceKind kind, String name, String value, String otherValue, String otherGtin) {
	}

	/** Key that made the page a candidate: {@link ProductDuplicateGroups#groupKey}. */
	private String candidateKey;

	/** Vertical the link was computed in. A product moved to another vertical ignores its stale link. */
	private String vertical;

	private Relation relation;

	private Confidence confidence;

	private List<Evidence> evidence = new ArrayList<>();

	/** GTINs joined with this page, itself included, by increasing id; only its own when the page stays separate. */
	private List<String> gtins = new ArrayList<>();

	/** Id (GTIN) of the page that answers for the joined pages; the page itself when it stays separate. */
	private Long headId;

	/**
	 * Whether this page is the head. Stored because Elasticsearch cannot compare {@link #headId} with the document id:
	 * a page to leave out of the lists is one whose {@code head} is {@code false}.
	 */
	private boolean head;

	/**
	 * Offers of the other joined pages, by market (GOU-5504, {@link TwinOffers}). {@code null} when there is none and in
	 * a vertical whose joined view is off.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Map<Market, TwinPrices> twins;

	/**
	 * Values of the other joined pages for the attributes this page lacks, by attribute key (GOU-5506,
	 * {@link TwinAttributes}, which also reads them). {@code null} when there is none and in a vertical whose joined
	 * view is off.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Map<String, TwinAttribute> twinAttributes;

	public String getCandidateKey() {
		return candidateKey;
	}

	public void setCandidateKey(String candidateKey) {
		this.candidateKey = candidateKey;
	}

	public String getVertical() {
		return vertical;
	}

	public void setVertical(String vertical) {
		this.vertical = vertical;
	}

	public Relation getRelation() {
		return relation;
	}

	public void setRelation(Relation relation) {
		this.relation = relation;
	}

	public Confidence getConfidence() {
		return confidence;
	}

	public void setConfidence(Confidence confidence) {
		this.confidence = confidence;
	}

	public List<Evidence> getEvidence() {
		return evidence;
	}

	public void setEvidence(List<Evidence> evidence) {
		this.evidence = evidence;
	}

	public List<String> getGtins() {
		return gtins;
	}

	public void setGtins(List<String> gtins) {
		this.gtins = gtins;
	}

	public Long getHeadId() {
		return headId;
	}

	public void setHeadId(Long headId) {
		this.headId = headId;
	}

	public boolean isHead() {
		return head;
	}

	public void setHead(boolean head) {
		this.head = head;
	}

	public Map<Market, TwinPrices> getTwins() {
		return twins;
	}

	public void setTwins(Map<Market, TwinPrices> twins) {
		this.twins = twins;
	}

	public Map<String, TwinAttribute> getTwinAttributes() {
		return twinAttributes;
	}

	public void setTwinAttributes(Map<String, TwinAttribute> twinAttributes) {
		this.twinAttributes = twinAttributes;
	}
}
