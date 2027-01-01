package org.open4goods.model.product;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
 *
 * <p>In a vertical with variants (ADR 0031, {@link VariantLines}), it is stored on every page with a commercial name,
 * and also carries the name, the line and the shade.</p>
 */
public class ProductModelGroup {

	/** What the page is to the other candidates. */
	public enum Relation {
		/** The page is joined with at least another one: same product under several GTINs. */
		SAME_PRODUCT,
		/** The page stays separate: alone in its case, or not proven. */
		UNCERTAIN,
		/**
		 * The page shares its line with other pages of the same model and capacities, under another shade or memory
		 * (ADR 0031, {@link VariantLines}): two products.
		 */
		VARIANT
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
		 * A measure, a label value, a bundle against an appliance alone or another bundle (GOU-5550), a colour
		 * (GOU-5890), or the corrections table separates the page from the joined ones.
		 */
		CONTRADICTED
	}

	/** Where a piece of evidence comes from. */
	public enum EvidenceKind {
		/** An offer title that cites the base model, another model of its range, or a bundle. */
		TITLE,
		/**
		 * A measure read in the offer titles that differs from a joined page, or between two titles of the page; also
		 * the colour, named {@code COLOR}, so that an older reader still knows the kind (GOU-5890).
		 */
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
	 * @param name       measure, {@code COLOR}, attribute key or decision of the corrections table; for a title,
	 *                   {@code null} when it cites the base model, {@code OTHER_MODEL} when it cites another model of the range,
	 *                   {@code BUNDLE} when it sells the appliance with another one,
	 *                   {@code OTHER_PRODUCT} when a word of it names another product
	 * @param value      value of this page, title, or proof of the correction; for a colour, its family in the vertical
	 *                   ({@code WHITE}). A page whose only contradiction is {@code COLOR} is the same model in
	 *                   another colour: one of its titles cites the model.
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

	/** Page that won the last batch without being the head yet (stability rule); variants only. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Long challengerId;

	/** Commercial name read in the titles (ADR 0031 section 1); variants only. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private String name;

	/**
	 * Line of the page: vertical, brand, name, storage and, when the model and storage come with several memories,
	 * memory; the GTIN alone for a page that is not {@link Confidence#CERTAIN}. Variants only.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private String lineKey;

	/** Id (GTIN) of the page that heads the line; variants only. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Long lineHeadId;

	/** Page that won the line in the last batch without being its head yet; variants only. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Long lineChallengerId;

	/** Whether this page heads its line. Stored for the same reason as {@link #head}; variants only. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Boolean lineHead;

	/** Colour phrase of the titles, normalised; {@code null} when unknown or two on the page. Not indexed. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private String shade;

	/**
	 * Google clicks of this page over the Search Console window, read by the batch that elected the heads (ADR 0031
	 * section 4); {@code null} when the batch could not read them (no key, error). Not indexed.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private Long clicks;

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

	/**
	 * Summary of the line on its head (ADR 0031 section 4, GOU-5760, {@link VariantSummaries}): lowest fresh price by
	 * market and condition bucket over every page of the line, and its colours. Searchable. {@code null} on the other
	 * pages, and on a line head without offer nor colour. Variants only.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private LineSummary line;

	/**
	 * The products of the same brand and name (ADR 0031 section 5, GOU-5760, {@link VariantSummaries}), for the swatches
	 * and the grid of the page. Not searchable. Variants only.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	private VariantList variants;

	/**
	 * The page this one is the same model of, in another colour (GOU-5976): a {@link Confidence#CONTRADICTED} page whose
	 * first evidence against another page is its colour. {@link SameProductGroups} gives the colour last, so nothing
	 * else separates the two pages, and one title of this page cites the model. They stay two articles: neither their
	 * offers nor their place in the lists are shared.
	 *
	 * @return the GTIN of the other page, itself {@link Confidence#CERTAIN}; empty for any other page
	 */
	public Optional<String> sameModelInAnotherColor() {
		if (confidence != Confidence.CONTRADICTED || evidence == null) {
			return Optional.empty();
		}
		return evidence.stream().filter(item -> item.otherGtin() != null).findFirst()
				.filter(item -> item.kind() == EvidenceKind.MEASURE && SameProductColors.COLOR.equals(item.name()))
				.map(Evidence::otherGtin);
	}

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

	public Long getChallengerId() {
		return challengerId;
	}

	public void setChallengerId(Long challengerId) {
		this.challengerId = challengerId;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
	}

	public String getLineKey() {
		return lineKey;
	}

	public void setLineKey(String lineKey) {
		this.lineKey = lineKey;
	}

	public Long getLineHeadId() {
		return lineHeadId;
	}

	public void setLineHeadId(Long lineHeadId) {
		this.lineHeadId = lineHeadId;
	}

	public Long getLineChallengerId() {
		return lineChallengerId;
	}

	public void setLineChallengerId(Long lineChallengerId) {
		this.lineChallengerId = lineChallengerId;
	}

	public Boolean getLineHead() {
		return lineHead;
	}

	public void setLineHead(Boolean lineHead) {
		this.lineHead = lineHead;
	}

	public String getShade() {
		return shade;
	}

	public void setShade(String shade) {
		this.shade = shade;
	}

	public LineSummary getLine() {
		return line;
	}

	public void setLine(LineSummary line) {
		this.line = line;
	}

	public VariantList getVariants() {
		return variants;
	}

	public void setVariants(VariantList variants) {
		this.variants = variants;
	}

	public Long getClicks() {
		return clicks;
	}

	public void setClicks(Long clicks) {
		this.clicks = clicks;
	}
}
