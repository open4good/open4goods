package org.open4goods.model.product;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.SameProductProof.Page;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Judges, page by page, which pages of a duplicate group are the same product (ADR 0027, GOU-5502), and stores the
 * verdict on each of them ({@link ProductModelGroup}).
 *
 * <p>The candidates are the pages that {@link ProductDuplicateGroups#assign} left in a group, after
 * {@link DuplicateGroupOutsiders}. Pages are compared in a stable order: the master page first when it cites the base
 * model, then by GTIN. A page that cites the base model and that nothing contradicts is joined to the pages already
 * joined; the others stay separate without breaking the group. {@link SameProductCorrections} override the rule for a
 * pair of GTINs, and {@code SEPARATE} wins over {@code SAME}.</p>
 *
 * <p>{@code duplicateGroup}, the offers and the scores are only read.</p>
 */
public final class SameProductGroups {

	/**
	 * Comma-separated vertical ids enabled in one environment whatever their YAML flag. Read by the api and front-api,
	 * which must receive the same value.
	 */
	public static final String ENABLED_VERTICALS_PROPERTY = "same-product.enabled-verticals";

	/**
	 * Verticals never concerned by the joined view, beyond {@link ProductDuplicateGroups#EXCLUDED_VERTICALS}. Laptops:
	 * one model name covers several configurations (processor, memory, storage), which are not the same product. Their
	 * duplicate groups, canonical included, do not change.
	 */
	public static final Set<String> EXCLUDED_VERTICALS = Set.of("laptop");

	private static final Comparator<Product> BY_ID = Comparator.comparing(Product::getId,
			Comparator.nullsLast(Comparator.naturalOrder()));

	private SameProductGroups() {
	}

	/**
	 * Figures of one vertical computation, logged by the batch.
	 *
	 * @param certain      pages proven, joined or alone in their case
	 * @param unproven     pages that no title proves
	 * @param contradicted pages that a measure, a label value or a correction separates
	 * @param corrected    pages whose verdict comes from the corrections table, also counted in their confidence
	 * @param groups       joined groups, of at least two pages
	 * @param joinedPages  pages in those groups
	 * @param ambiguous    candidate groups where the page judged first decides which pages are joined: a page that the
	 *                     rule could join stays out because of one joined page, while nothing separates it from
	 *                     another one (8 kg, 9 kg and a page without capacity)
	 */
	public record Report(int certain, int unproven, int contradicted, int corrected, int groups, int joinedPages,
			int ambiguous) {

		/** Report of a vertical that is not concerned. */
		public static final Report EMPTY = new Report(0, 0, 0, 0, 0, 0);

		/** Figures without any ambiguous group. */
		public Report(int certain, int unproven, int contradicted, int corrected, int groups, int joinedPages) {
			this(certain, unproven, contradicted, corrected, groups, joinedPages, 0);
		}
	}

	/** Verdict on one page, before the joined pages are known. */
	private record Verdict(Page page, Confidence confidence, List<Evidence> evidence) {
	}

	/**
	 * Whether the joined pages of a vertical are used by the readers (offers, lists). The proof itself is computed
	 * whatever the flag.
	 *
	 * @param vertical              vertical, may be {@code null}
	 * @param extraEnabledVerticals vertical ids enabled in one environment whatever their YAML flag (beta check), may
	 *                              be {@code null}
	 * @return {@code true} when the vertical is concerned and enabled by its flag or by the environment
	 */
	public static boolean isEnabled(VerticalConfig vertical, Set<String> extraEnabledVerticals) {
		if (!isConcerned(vertical)) {
			return false;
		}
		SameProductConfig config = vertical.getSameProduct();
		return (config != null && config.isEnabled())
				|| (extraEnabledVerticals != null && extraEnabledVerticals.contains(vertical.getId()));
	}

	/**
	 * Whether the pages of a vertical that stay separate link their near model (GOU-5753). Independent from
	 * {@link #isEnabled}: the link changes neither offers nor lists.
	 *
	 * @param vertical              vertical, may be {@code null}
	 * @param extraEnabledVerticals vertical ids enabled in one environment whatever their YAML flag (beta check), may
	 *                              be {@code null}
	 * @return {@code true} when the vertical is concerned and enabled by its flag or by the environment
	 */
	public static boolean isNearModelEnabled(VerticalConfig vertical, Set<String> extraEnabledVerticals) {
		if (!isConcerned(vertical)) {
			return false;
		}
		SameProductConfig config = vertical.getSameProduct();
		return (config != null && config.isNearModel())
				|| (extraEnabledVerticals != null && extraEnabledVerticals.contains(vertical.getId()));
	}

	/**
	 * Whether the rule may join pages of a vertical, whatever its flag.
	 *
	 * @param vertical vertical, may be {@code null}
	 * @return {@code false} for a vertical without duplicate groups and for the {@link #EXCLUDED_VERTICALS}
	 */
	public static boolean isConcerned(VerticalConfig vertical) {
		return ProductDuplicateGroups.isConcerned(vertical) && !EXCLUDED_VERTICALS.contains(vertical.getId());
	}

	/**
	 * Judge the candidate pages of a vertical and store the verdict on them. A page that is not a candidate, and every
	 * page of a vertical that is not concerned, loses its link.
	 *
	 * @param cohort      the pages of the vertical, not excluded, with their duplicate group of this batch
	 * @param vertical    the vertical
	 * @param corrections human corrections
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return the figures of the computation
	 */
	public static Report assign(Collection<Product> cohort, VerticalConfig vertical,
			SameProductCorrections corrections, long nowMillis, Duration maxOfferAge) {
		boolean concerned = isConcerned(vertical);
		Map<String, List<Product>> candidates = new TreeMap<>();
		for (Product product : cohort) {
			product.setModelGroup(null);
			ProductDuplicateGroup group = product.getDuplicateGroup();
			if (concerned && group != null && vertical.getId().equals(group.getVertical())) {
				candidates.computeIfAbsent(group.getKey(), key -> new ArrayList<>()).add(product);
			}
		}
		Report report = Report.EMPTY;
		for (Map.Entry<String, List<Product>> entry : candidates.entrySet()) {
			if (entry.getValue().size() > 1) {
				report = sum(report, judge(entry.getKey(), entry.getValue(), vertical, corrections, nowMillis,
						maxOfferAge));
			}
		}
		return report;
	}

	private static Report judge(String key, List<Product> members, VerticalConfig vertical,
			SameProductCorrections corrections, long nowMillis, Duration maxOfferAge) {
		String baseModel = StringUtils.substringAfterLast(key, ProductDuplicateGroups.KEY_SEPARATOR);
		// The titles cite the model without its product number, which stays in the key (GOU-5881)
		String citedModel = members.stream().map(member -> DuplicateGroupOutsiders.citedModel(member.model()))
				.min(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder())).orElse(baseModel);
		Long masterId = members.getFirst().getDuplicateGroup().getMasterId();
		SameProductConfig config = vertical.getSameProduct();
		List<String> labelAttributes = config == null ? List.of() : config.getLabelAttributes();
		List<String> rescaledAttributes = config == null ? List.of() : config.getRescaledLabelAttributes();
		List<String> bundleTerms = config == null ? List.of() : config.getBundleTerms();
		SameProductColors colors = SameProductColors.of(config == null ? Map.of() : config.getColors());
		List<Page> pages = new ArrayList<>(members.stream().sorted(BY_ID)
				.map(product -> SameProductProof.read(product, baseModel, citedModel, labelAttributes, bundleTerms,
						colors))
				.toList());
		// Next to a page that cites the model whole, a shortened one is another appliance: BM34WFU48411 is white,
		// BM34WFU48411A anthracite. Without a product number, the end left out is a country or version code (GOU-5887)
		if (!citedModel.equals(baseModel) && pages.stream().anyMatch(page -> page.wholeTitle() != null)) {
			pages.replaceAll(Page::citedWholeOnly);
		}
		// An appliance alone before a lot, then the master page when it may be proven
		pages.sort(Comparator.comparing((Page page) -> page.lot() != null)
				.thenComparing(page -> !isProvable(page) || !isMaster(page, masterId)));

		// The rule: only the pages it joins are witnesses against the next ones
		List<Page> proven = new ArrayList<>();
		for (Page page : pages) {
			if (isProvable(page) && correction(page, proven, corrections, Decision.SEPARATE) == null
					&& contradictions(page, proven, rescaledAttributes).isEmpty()) {
				proven.add(page);
			}
		}

		List<List<Verdict>> joined = new ArrayList<>();
		List<Page> others = new ArrayList<>(pages);
		others.removeAll(proven);
		boolean ambiguous = others.stream().filter(page -> isProvable(page)
				&& correction(page, proven, corrections, Decision.SEPARATE) == null)
				.anyMatch(page -> proven.stream().anyMatch(
						witness -> SameProductProof.contradictions(page, witness, rescaledAttributes).isEmpty()));
		if (!proven.isEmpty()) {
			List<Verdict> group = new ArrayList<>(proven.stream()
					.map(page -> new Verdict(page, Confidence.CERTAIN, titleEvidence(page))).toList());
			addCorrected(group, others, corrections);
			joined.add(group);
		}
		// Pages that the table links together, away from the pages that the rule joined
		for (Page seed : List.copyOf(others)) {
			if (!others.contains(seed)) {
				continue;
			}
			List<Verdict> group = new ArrayList<>(List.of(new Verdict(seed, Confidence.CERTAIN, List.of())));
			List<Page> rest = new ArrayList<>(others);
			rest.remove(seed);
			addCorrected(group, rest, corrections);
			if (group.size() > 1) {
				Evidence link = correction(seed, pagesOf(group), corrections, Decision.SAME);
				group.set(0, new Verdict(seed, Confidence.CERTAIN, with(titleEvidence(seed), link)));
				joined.add(group);
				others = rest;
			}
		}

		Report report = new Report(0, 0, 0, 0, 0, 0, ambiguous ? 1 : 0);
		for (List<Verdict> group : joined) {
			Product head = head(pagesOf(group), masterId, baseModel, vertical, nowMillis, maxOfferAge);
			List<String> gtins = group.stream().map(verdict -> verdict.page().product()).sorted(BY_ID)
					.map(Product::gtin).toList();
			for (Verdict verdict : group) {
				report = sum(report, store(verdict, key, vertical, gtins, head));
			}
			if (group.size() > 1) {
				report = sum(report, new Report(0, 0, 0, 0, 1, group.size()));
			}
		}
		List<Page> joinedToProven = proven.isEmpty() ? List.of() : pagesOf(joined.getFirst());
		for (Page page : others) {
			Product product = page.product();
			report = sum(report, store(separate(page, proven, joinedToProven, corrections, rescaledAttributes), key,
					vertical, List.of(product.gtin()), product));
		}
		return report;
	}

	/** Add to a joined group the pages that the table says are the same as one of its pages, until none is left. */
	private static void addCorrected(List<Verdict> group, List<Page> others, SameProductCorrections corrections) {
		boolean added = true;
		while (added) {
			added = false;
			for (Page page : List.copyOf(others)) {
				List<Page> joined = pagesOf(group);
				Evidence same = correction(page, joined, corrections, Decision.SAME);
				if (same != null && correction(page, joined, corrections, Decision.SEPARATE) == null) {
					group.add(new Verdict(page, Confidence.CERTAIN, with(titleEvidence(page), same)));
					others.remove(page);
					added = true;
				}
			}
		}
	}

	/** Verdict of a page that stays separate. */
	private static Verdict separate(Page page, List<Page> proven, List<Page> joined,
			SameProductCorrections corrections, List<String> rescaledAttributes) {
		Evidence correction = correction(page, joined, corrections, Decision.SEPARATE);
		if (correction != null) {
			return new Verdict(page, Confidence.CONTRADICTED, with(titleEvidence(page), correction));
		}
		List<Evidence> contradictions = contradictions(page, proven, rescaledAttributes);
		if (isColorOnly(contradictions) && !isProvable(page)) {
			// "Same model, another colour" needs the proof of the model
			contradictions = List.of();
		}
		List<Evidence> evidence = new ArrayList<>(titleEvidence(page));
		evidence.addAll(page.doubts());
		evidence.addAll(contradictions);
		if (contradictions.isEmpty()) {
			// Titles that disagree with each other leave the page unproven, with what they say
			return new Verdict(page, Confidence.UNPROVEN, page.doubts().isEmpty() ? List.of() : evidence);
		}
		return new Verdict(page, Confidence.CONTRADICTED, evidence);
	}

	/**
	 * Whether the rule may join a page: a title cites the base model and its titles agree (no other model, no lot for
	 * some titles only, no measures that differ, GOU-5550).
	 */
	private static boolean isProvable(Page page) {
		return page.citingTitle() != null && page.doubts().isEmpty();
	}

	/** The master page of the duplicate group when it is joined, else the first joined page by the master order. */
	private static Product head(List<Page> joined, Long masterId, String baseModel, VerticalConfig vertical,
			long nowMillis, Duration maxOfferAge) {
		return joined.stream().filter(page -> isMaster(page, masterId)).map(Page::product).findFirst()
				.orElseGet(() -> ProductDuplicateGroups.electWinner(joined.stream().map(Page::product).toList(),
						baseModel, vertical, nowMillis, maxOfferAge));
	}

	private static Report store(Verdict verdict, String key, VerticalConfig vertical, List<String> gtins,
			Product head) {
		Product product = verdict.page().product();
		ProductModelGroup group = new ProductModelGroup();
		group.setCandidateKey(key);
		group.setVertical(vertical.getId());
		group.setRelation(gtins.size() > 1 ? Relation.SAME_PRODUCT : Relation.UNCERTAIN);
		group.setConfidence(verdict.confidence());
		group.setEvidence(new ArrayList<>(verdict.evidence()));
		group.setGtins(new ArrayList<>(gtins));
		group.setHeadId(head.getId());
		group.setHead(head == product);
		product.setModelGroup(group);
		boolean corrected = verdict.evidence().stream().anyMatch(item -> item.kind() == EvidenceKind.CORRECTION);
		return new Report(verdict.confidence() == Confidence.CERTAIN ? 1 : 0,
				verdict.confidence() == Confidence.UNPROVEN ? 1 : 0,
				verdict.confidence() == Confidence.CONTRADICTED ? 1 : 0, corrected ? 1 : 0, 0, 0);
	}

	private static boolean isMaster(Page page, Long masterId) {
		return masterId != null && masterId.equals(page.product().getId());
	}

	private static List<Page> pagesOf(List<Verdict> group) {
		return group.stream().map(Verdict::page).toList();
	}

	/**
	 * Contradictions with the first witness that has more than a colour, else with the first that has one: "same model,
	 * another colour" is only said of a page that nothing else separates (GOU-5890).
	 */
	private static List<Evidence> contradictions(Page page, List<Page> witnesses, List<String> rescaledAttributes) {
		List<List<Evidence>> contradictions = witnesses.stream()
				.map(witness -> SameProductProof.contradictions(page, witness, rescaledAttributes))
				.filter(evidence -> !evidence.isEmpty()).toList();
		return contradictions.stream()
				.filter(evidence -> !isColorOnly(evidence)).findFirst()
				.orElseGet(() -> contradictions.isEmpty() ? List.of() : contradictions.getFirst());
	}

	/** Whether the pages differ by their colour and by nothing else: the colour is the last contradiction read. */
	private static boolean isColorOnly(List<Evidence> contradictions) {
		return !contradictions.isEmpty() && SameProductColors.COLOR.equals(contradictions.getFirst().name());
	}

	/** First correction with the given decision between a page and others, as evidence; {@code null} without one. */
	private static Evidence correction(Page page, List<Page> others, SameProductCorrections corrections,
			Decision decision) {
		Long id = page.product().getId();
		for (Page other : others) {
			Long otherId = other.product().getId();
			if (id == null || otherId == null || id.equals(otherId)) {
				continue;
			}
			Optional<Correction> correction = corrections.find(id, otherId)
					.filter(found -> found.decision() == decision);
			if (correction.isPresent()) {
				return new Evidence(EvidenceKind.CORRECTION, decision.name(), correction.get().proof(), null,
						other.product().gtin());
			}
		}
		return null;
	}

	private static List<Evidence> titleEvidence(Page page) {
		return page.citingTitle() == null ? List.of()
				: List.of(new Evidence(EvidenceKind.TITLE, null, page.citingTitle(), null, null));
	}

	private static List<Evidence> with(List<Evidence> evidence, Evidence added) {
		List<Evidence> all = new ArrayList<>(evidence);
		all.add(added);
		return all;
	}

	private static Report sum(Report a, Report b) {
		return new Report(a.certain() + b.certain(), a.unproven() + b.unproven(), a.contradicted() + b.contradicted(),
				a.corrected() + b.corrected(), a.groups() + b.groups(), a.joinedPages() + b.joinedPages(),
				a.ambiguous() + b.ambiguous());
	}
}
