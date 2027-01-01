package org.open4goods.api.services.aggregation.services.batch.scores;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.api.services.aggregation.services.batch.scores.Attribute2ScoreAggregationService.DerivedValue;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.TwinAttributes;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * The models of a vertical for one scoring run: the pages proven to be the same product, in one colour or several,
 * share one value per criterion, hence one ImpactScore, and count once in the ranks and the statistics (GOU-5878,
 * GOU-5976, ADR 0027, section 5).
 *
 * <p>The value of a criterion is chosen among the pages that have one, read in {@code attributes.indexed} like the
 * scoring reads it, offers or not: the best source of the matrix first, then the value most pages give, then the one
 * with the most sources, then the least favourable to the product. It is used for the score only: no attribute
 * changes. A criterion is unknown when no page has a value.
 *
 * <p>A criterion that combines attributes is read whole on one page. When no page holds all of them, it stays unknown.
 */
public final class ImpactScoreModels {

	/** Every page is scored alone. */
	public static final ImpactScoreModels NONE = new ImpactScoreModels(Map.of());

	private static final Comparator<Product> BY_ID = Comparator.comparing(Product::getId,
			Comparator.nullsLast(Comparator.naturalOrder()));

	/**
	 * The page that counts for its model among those scored together: the head of the group, else the lowest GTIN. A page
	 * in another colour heads its own group: among several heads, the lowest GTIN.
	 */
	private static final Comparator<Product> COUNTED_FIRST = Comparator
			.comparing((Product page) -> !page.getModelGroup().isHead()).thenComparing(BY_ID);

	/** By product instance: the batch holds one instance per page. */
	private final Map<Product, Model> models;

	private ImpactScoreModels(Map<Product, Model> models) {
		this.models = models;
	}

	/**
	 * The pages of one model.
	 *
	 * @param pages  the pages, by GTIN
	 * @param values for each criterion at least one page knows, the retained value on the pages that hold it
	 */
	private record Model(List<Product> pages, Map<String, List<Value>> values) {
	}

	/**
	 * Value of a criterion on one page.
	 *
	 * @param page        the page
	 * @param raw         the value, before the transform of the criterion
	 * @param sourceRank  rank of its source, compared number by number, lowest first
	 * @param datasources the datasources that give this value
	 * @param attributes  keys of the attributes it is read from, comma separated
	 * @param electedFrom the datasources the page keeps these attributes from, comma separated; may be blank
	 * @param attribute   the attribute of the criterion itself, {@code null} when the value is read from others
	 */
	record Value(Product page, double raw, int[] sourceRank, Set<String> datasources, String attributes,
			String electedFrom, IndexedAttribute attribute) {
	}

	/**
	 * Builds the models of a vertical from the proof of the same batch: groups {@link Relation#SAME_PRODUCT} whose pages
	 * are {@link Confidence#CERTAIN}, with the pages that only differ from one of them by their colour
	 * ({@link ProductModelGroup#sameModelInAnotherColor()}). An excluded page, or a page of another vertical, gives
	 * nothing.
	 *
	 * @param pages    the pages of the vertical, with or without offers, with their {@code modelGroup}
	 * @param vertical the vertical, whose active matrix tells the criteria
	 * @return the models of two pages or more
	 */
	public static ImpactScoreModels of(Collection<Product> pages, VerticalConfig vertical) {
		Map<Long, List<Product>> groups = new HashMap<>();
		Map<String, Long> modelByGtin = new HashMap<>();
		List<Product> otherColors = new ArrayList<>();
		for (Product page : pages) {
			ProductModelGroup group = page.getModelGroup();
			if (group == null || page.isExcluded() || !vertical.getId().equals(page.getVertical())
					|| !vertical.getId().equals(group.getVertical())) {
				continue;
			}
			if (group.getConfidence() == Confidence.CERTAIN && group.getRelation() != Relation.VARIANT) {
				// Alone in its colour, a page is not SAME_PRODUCT, and other colours may still join it
				Long model = group.getRelation() == Relation.SAME_PRODUCT ? group.getHeadId() : page.getId();
				groups.computeIfAbsent(model, head -> new ArrayList<>()).add(page);
				modelByGtin.put(page.gtin(), model);
			} else if (group.sameModelInAnotherColor().isPresent()) {
				otherColors.add(page);
			}
		}
		for (Product page : otherColors) {
			Long model = modelByGtin.get(page.getModelGroup().sameModelInAnotherColor().orElseThrow());
			if (model != null) {
				groups.get(model).add(page);
			}
		}
		Map<Product, Model> models = new IdentityHashMap<>();
		for (List<Product> group : groups.values()) {
			if (group.size() > 1) {
				group.sort(BY_ID);
				Model model = new Model(List.copyOf(group), values(group, vertical));
				group.forEach(page -> models.put(page, model));
			}
		}
		return new ImpactScoreModels(models);
	}

	private static Map<String, List<Value>> values(List<Product> group, VerticalConfig vertical) {
		Map<Product, Map<String, IndexedAttribute>> attributes = new IdentityHashMap<>();
		group.forEach(page -> attributes.put(page,
				Attribute2ScoreAggregationService.attributesByKey(page, vertical.getAttributesConfig())));
		Map<String, List<Value>> values = new LinkedHashMap<>();
		vertical.getImpactScoreConfig().activeCriteriasPonderation().forEach((criterion, weight) -> {
			if (weight == null || weight <= 0.0) {
				return;
			}
			List<Value> retained = retained(group.stream()
					.map(page -> value(page, criterion, attributes.get(page), vertical)).filter(Objects::nonNull).toList(),
					vertical.getAttributesConfig().getAttributeConfigByKey(criterion));
			if (!retained.isEmpty()) {
				values.put(criterion, retained);
			}
		});
		return values;
	}

	private static Value value(Product page, String criterion, Map<String, IndexedAttribute> attributes,
			VerticalConfig vertical) {
		DerivedValue value = ImpactScoreCoverage.criterionValue(criterion, attributes, vertical);
		if (value == null || Double.isNaN(value.raw()) || Double.isInfinite(value.raw())) {
			return null;
		}
		AttributeConfig config = vertical.getAttributesConfig().getAttributeConfigByKey(criterion);
		List<Integer> rank = new ArrayList<>();
		Set<String> datasources = new HashSet<>();
		List<String> electedFrom = new ArrayList<>();
		for (String key : value.source().split(",")) {
			IndexedAttribute attribute = attributes.get(key);
			// The first source of the criterion the page can read comes before the next ones, whatever their datasource
			rank.add(config.isDerivedScore() ? config.getScoreSources().indexOf(key) : 0);
			List<String> holding = attribute.sourcesOfValue(attribute.getValue());
			datasources.addAll(holding);
			ValueProvenance provenance = attribute.getProvenance();
			List<String> preferred = vertical.getAttributesConfig().getAttributeConfigByKey(key).getPreferredSources();
			String elected = provenance != null && provenance.datasource() != null ? provenance.datasource()
					: holding.stream().min(Comparator.comparingInt(
							datasource -> SourcableAttribute.trustedSourcePriority(datasource, preferred))).orElse(null);
			rank.add(provenance != null && TwinAttributes.isFallback(provenance.sourceClass()) ? 1 : 0);
			rank.add(SourcableAttribute.trustedSourcePriority(elected, preferred));
			if (elected != null && !electedFrom.contains(elected)) {
				electedFrom.add(elected);
			}
		}
		// -0.0 and 0.0 are the same value
		return new Value(page, value.raw() + 0.0, rank.stream().mapToInt(Integer::intValue).toArray(), datasources,
				value.source(), String.join(",", electedFrom),
				value.source().equals(config.getKey()) ? attributes.get(config.getKey()) : null);
	}

	/**
	 * The value of a model among those of its pages.
	 *
	 * @param values    the values of the pages, one at most per page, in the order of their GTIN
	 * @param criterion the attribute of the criterion, which tells the less favourable of two values; {@code null} for a
	 *                  criterion where more is better
	 * @return the retained value on the pages that hold it from the best source; empty without values
	 */
	static List<Value> retained(List<Value> values, AttributeConfig criterion) {
		Comparator<Value> bySource = Comparator.comparing(Value::sourceRank, Arrays::compare);
		Value best = values.stream().min(bySource).orElse(null);
		if (best == null) {
			return List.of();
		}
		Collection<List<Value>> byValue = values.stream().filter(value -> bySource.compare(value, best) == 0)
				.collect(Collectors.groupingBy(Value::raw)).values();
		boolean lowerIsBetter = criterion != null && criterion.getImpactBetterIs() == AttributeComparisonRule.LOWER;
		return byValue.stream().max(Comparator.<List<Value>>comparingInt(List::size)
				.thenComparing(holders -> holders.stream().flatMap(value -> value.datasources().stream()).distinct().count())
				.thenComparingDouble(holders -> lowerIsBetter ? holders.getFirst().raw() : -holders.getFirst().raw()))
				.orElseThrow();
	}

	/**
	 * Where a page takes the value of its model from.
	 *
	 * @param page     a page of the model
	 * @param retained what {@link #retained} gave, not empty
	 * @return the value of the page itself when it is the retained one, else the one of the page with the lowest GTIN
	 */
	static Value giver(Product page, List<Value> retained) {
		return retained.stream().filter(value -> value.page() == page).findFirst().orElse(retained.getFirst());
	}

	/**
	 * The criteria that a page takes from another page of its model.
	 *
	 * @param page the page being scored
	 * @return the values by criterion, in the order of the matrix; empty for a page alone
	 */
	Map<String, Value> taken(Product page) {
		Model model = models.get(page);
		if (model == null) {
			return Map.of();
		}
		Map<String, Value> taken = new LinkedHashMap<>();
		model.values().forEach((criterion, retained) -> {
			Value value = giver(page, retained);
			if (value.page() != page) {
				taken.put(criterion, value);
			}
		});
		return taken;
	}

	/**
	 * @param page a page
	 * @return the pages of its model by GTIN, itself included, the same list for each of them; the page for a page alone
	 */
	List<Product> pages(Product page) {
		Model model = models.get(page);
		return model == null ? List.of(page) : model.pages();
	}

	/**
	 * @param page a page
	 * @return the lowest GTIN of its model, the same for all its pages; {@code null} for a page alone
	 */
	public String id(Product page) {
		Model model = models.get(page);
		return model == null ? null : model.pages().getFirst().gtin();
	}

	/**
	 * Writes on a score where its value comes from, when it is another page.
	 *
	 * @param score       a score of a page
	 * @param twin        the page that gives the value
	 * @param electedFrom the datasource the twin keeps it from, may be blank
	 */
	static void writeProvenance(Score score, Product twin, String electedFrom) {
		score.getMetadatas().put(Score.TWIN_GTIN_METADATA, twin.gtin());
		if (!electedFrom.isBlank()) {
			score.getMetadatas().put(Score.TWIN_SOURCE_METADATA, electedFrom);
		}
	}

	/**
	 * The products that enter the statistics and the ranks: a page alone, and one page per model.
	 *
	 * @param products the products scored together
	 * @return the products to count, {@code products} itself when no model has two pages among them
	 */
	public Collection<Product> counted(Collection<Product> products) {
		List<Product> counted = new ArrayList<>();
		Map<Model, Product> byModel = new IdentityHashMap<>();
		for (Product product : products) {
			Model model = models.get(product);
			if (model == null) {
				counted.add(product);
			} else {
				byModel.merge(model, product, (a, b) -> COUNTED_FIRST.compare(a, b) <= 0 ? a : b);
			}
		}
		counted.addAll(byModel.values());
		return counted.size() == products.size() ? products : counted;
	}

	/**
	 * Gives the pages that were not counted the position of their model, and the rank of each score whose value is the
	 * one of the counted page. A score out of the matrix may differ: it then has no rank.
	 *
	 * @param counted    what {@link #counted} gave, ranked
	 * @param notCounted the other products scored with them
	 */
	public void shareRanks(Collection<Product> counted, Collection<Product> notCounted) {
		Map<Model, Product> byModel = new IdentityHashMap<>();
		counted.stream().filter(models::containsKey).forEach(page -> byModel.put(models.get(page), page));
		for (Product page : notCounted) {
			Product ranked = byModel.get(models.get(page));
			page.setRanking(ranked.getRanking().copy());
			page.getScores().forEach((name, score) -> {
				Score reference = ranked.getScores().get(name);
				if (reference != null && Objects.equals(reference.getValue(), score.getValue())) {
					score.setRanking(reference.getRanking());
					score.setLowestScoreId(reference.getLowestScoreId());
					score.setHighestScoreId(reference.getHighestScoreId());
				}
			});
		}
	}

	/** @return the number of models of two pages or more */
	public long size() {
		return models.entrySet().stream().filter(entry -> entry.getValue().pages().getFirst() == entry.getKey()).count();
	}

	/** @return the number of pages of these models */
	public int pageCount() {
		return models.size();
	}
}
