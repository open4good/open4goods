package org.open4goods.api.services.reference;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.reference.ModelFamilyResolution.Outcome;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Attaches source records to catalogue products, conservatively: a wrong attachment puts the data of another product
 * on a page, so an ambiguous case is rejected rather than guessed (P0-5,
 * {@code docs/datasources/integration/README.md} section 3.2).
 *
 * <ul>
 * <li>{@link #matchGtin}: the product found under a GTIN of the record, refused when the category of the source
 * contradicts the vertical of the product ({@code 8698902064415} is a Finlux washing machine at ENERGY STAR and a
 * Daewoo TV here). Outside a vertical, the GTIN alone attaches the record.</li>
 * <li>{@link #matchBrandModel}: reverse search for a record without GTIN, among the products of its vertical
 * ({@link #catalogue}). The brands of both sides go through the same resolution; one product only must carry the
 * best model evidence.</li>
 * <li>{@link #matchFamily}: every product of a population whose brand and family key match a registry record that
 * names a family (P0-12); {@link #matchFamilies} keeps the value of the records for each product, none on a
 * conflict that the full code of the product does not settle ({@link #decidingRecords}).</li>
 * <li>{@link #selectUnique}: choice among the candidates of a search made for one product: GTIN, then brand, then
 * model label contained in a whole catalogue label. It is the selection of {@code EprelCompletionService}, extracted
 * unchanged (GOU-3303). What is specific to a source (brand equivalences, preferences between records, rule
 * switches) comes with its {@link CandidateView}.</li>
 * </ul>
 */
public class ReferenceMatcher {

	private static final Logger LOGGER = LoggerFactory.getLogger(ReferenceMatcher.class);

	/** Shortest compact model accepted as contained in a longer label without word boundaries. */
	public static final int MIN_COMPACT_MODEL_CONTAINMENT_LENGTH = 7;

	/** Evidence score of an equal model (normalized or compact), see {@link #modelEvidenceScore}. */
	public static final int EQUAL_MODEL_SCORE = 3;

	private final ModelFamilyResolver familyResolver = new ModelFamilyResolver();

	/**
	 * Checks whether a catalogue brand is compatible with a candidate.
	 *
	 * @param <T> candidate type
	 */
	@FunctionalInterface
	public interface BrandCompatibility<T> {

		/**
		 * @param brand           catalogue brand, {@code null} when the product has none
		 * @param candidate       the candidate
		 * @param modelCandidates product model labels, for an equivalence accepted on an equal model only
		 * @return {@code true} when the brand is compatible with the candidate
		 */
		boolean test(String brand, T candidate, List<String> modelCandidates);
	}

	/**
	 * Narrows the candidates of a product with a rule of the source, before the brand and model steps.
	 *
	 * @param <T> candidate type
	 */
	@FunctionalInterface
	public interface CandidateNarrowing<T> {

		/**
		 * @param product         product being completed
		 * @param candidates      candidates left after the GTIN step
		 * @param modelCandidates product model labels
		 * @return the candidates kept, empty when none can be the product
		 */
		List<T> narrow(Product product, List<T> candidates, List<String> modelCandidates);
	}

	/**
	 * How {@link #selectUnique} reads a candidate type. Build it for the vertical of the selection: the brand
	 * compatibility and the preference can depend on it.
	 *
	 * @param <T>                    candidate type
	 * @param source                 source name, prefixed to the log messages ({@code EPREL})
	 * @param id                     identifier of a candidate in the log messages (EPREL registration number)
	 * @param gtins                  GTINs published by a candidate, raw, {@code null} elements allowed
	 * @param model                  model identifier of a candidate
	 * @param brandFilter            narrows candidates by the catalogue brand
	 * @param compatibleBrand        whether the catalogue brand is compatible with a candidate
	 * @param preference             orders candidates of equal model evidence, the preferred one greatest
	 * @param shortWordEvidenceGuard requires {@value #MIN_COMPACT_MODEL_CONTAINMENT_LENGTH} compact characters for
	 *                               a catalogue label found as a whole word in a candidate model (score 1)
	 * @param narrowing              narrows the candidates without GTIN match; none left is
	 *                               {@link ReferenceMatchStatus#NO_MATCH} (EPREL split systems, GOU-3279)
	 * @param unresolvedTie          whether candidates tied on model evidence are records that no product label
	 *                               tells apart; such a tie is {@link ReferenceMatchStatus#AMBIGUOUS} rather than
	 *                               broken by the preference (EPREL split systems, GOU-3279)
	 */
	public record CandidateView<T>(String source, Function<T, String> id, Function<T, Collection<String>> gtins,
			Function<T, String> model, BiFunction<List<T>, String, List<T>> brandFilter,
			BrandCompatibility<T> compatibleBrand, Comparator<T> preference, boolean shortWordEvidenceGuard,
			CandidateNarrowing<T> narrowing, BiPredicate<List<T>, List<String>> unresolvedTie) {

		/** A view without narrowing nor unresolved tie. */
		public CandidateView(String source, Function<T, String> id, Function<T, Collection<String>> gtins,
				Function<T, String> model, BiFunction<List<T>, String, List<T>> brandFilter,
				BrandCompatibility<T> compatibleBrand, Comparator<T> preference, boolean shortWordEvidenceGuard) {
			this(source, id, gtins, model, brandFilter, compatibleBrand, preference, shortWordEvidenceGuard,
					(product, candidates, modelCandidates) -> candidates, (tied, modelCandidates) -> false);
		}

		int score(T candidate, List<String> modelCandidates) {
			return modelEvidenceScore(model.apply(candidate), modelCandidates, shortWordEvidenceGuard);
		}
	}

	/**
	 * Products of one vertical, indexed by resolved brand for {@link #matchBrandModel}. Build it once per pass with
	 * {@link #catalogue}.
	 *
	 * @param verticalId    vertical of the products
	 * @param brandResolver resolution applied to the brand of the products and to the brand of the records
	 * @param byBrand       products with a catalogue brand, by resolved and normalized brand
	 */
	public record VerticalCatalogue(String verticalId, UnaryOperator<String> brandResolver,
			Map<String, List<CatalogueEntry>> byBrand) {
	}

	/**
	 * A product of a {@link VerticalCatalogue} with its model labels.
	 *
	 * @param product the product
	 * @param labels  its model and model candidates ({@link ProductModelCandidateHelper#expandedCandidates})
	 */
	public record CatalogueEntry(Product product, List<String> labels) {
	}

	/**
	 * The brand resolution of the aggregation: {@link BrandService#resolve(String, Map)} with the brand aliases of the
	 * vertical. A catalogue brand is already canonical, and resolving it again returns it unchanged; applied to both
	 * sides, it makes "LG Electronics" and "LG" one brand whenever the brand referential knows the synonym.
	 *
	 * @param brandService   the brand service
	 * @param verticalAliases brand aliases of the vertical ({@code VerticalConfig#getBrandsAlias()}), {@code null}
	 *                        allowed
	 * @return the resolver to give to {@link #catalogue}
	 */
	public static UnaryOperator<String> brandResolver(BrandService brandService, Map<String, String> verticalAliases) {
		return brand -> brandService.resolve(brand, verticalAliases).getBrandName();
	}

	/**
	 * Checks a product found under a GTIN of the record.
	 *
	 * @param request the record
	 * @param product the product found under one of its GTINs, {@code null} when none
	 * @return {@link ReferenceMatchStatus#MATCHED_GTIN}, {@link ReferenceMatchStatus#CATEGORY_CONFLICT} (with the
	 *         product, not attached) when the vertical of the record and the vertical of the product are both known and
	 *         differ, or {@link ReferenceMatchStatus#NO_MATCH} when the product does not carry a GTIN of the record
	 */
	public ReferenceMatch<Product> matchGtin(ReferenceMatchRequest request, Product product) {
		Long productGtin = product == null ? null : numericGtin(product.gtin());
		if (productGtin == null || request.gtins().stream().map(ReferenceMatcher::numericGtin)
				.noneMatch(productGtin::equals)) {
			return ReferenceMatch.noMatch();
		}
		if (StringUtils.isNotBlank(request.vertical()) && StringUtils.isNotBlank(product.getVertical())
				&& !request.vertical().equals(product.getVertical())) {
			LOGGER.info("Rejecting GTIN match of {}: source category {} contradicts vertical {}", product.gtin(),
					request.vertical(), product.getVertical());
			return new ReferenceMatch<>(ReferenceMatchStatus.CATEGORY_CONFLICT, product);
		}
		return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_GTIN, product);
	}

	/**
	 * Indexes the products of a vertical for {@link #matchBrandModel}. Products of another vertical, products without
	 * model label and products without a catalogue brand (blank, or borrowed from an EPREL match only, GOU-3106) are
	 * left out.
	 *
	 * @param verticalId    the vertical
	 * @param products      its products
	 * @param brandResolver brand resolution, applied here to the product brands and by {@link #matchBrandModel} to the
	 *                      record brands; {@link #brandResolver(BrandService, Map)} in production
	 * @return the catalogue
	 */
	public VerticalCatalogue catalogue(String verticalId, Collection<Product> products,
			UnaryOperator<String> brandResolver) {
		Map<String, List<CatalogueEntry>> byBrand = new HashMap<>();
		for (Product product : products) {
			if (product == null || !Objects.equals(verticalId, product.getVertical())
					|| product.isBrandOnlyFromEprel()) {
				continue;
			}
			String brand = resolvedBrand(product.brand(), brandResolver);
			List<String> labels = ProductModelCandidateHelper.expandedCandidates(product);
			if (brand != null && !labels.isEmpty()) {
				byBrand.computeIfAbsent(brand, key -> new ArrayList<>()).add(new CatalogueEntry(product, labels));
			}
		}
		return new VerticalCatalogue(verticalId, brandResolver, byBrand);
	}

	/**
	 * Reverse search for a record without GTIN: the products of its vertical whose resolved brand equals the
	 * record's, resolved by the same {@link VerticalCatalogue#brandResolver()}, and whose model or model candidates
	 * name a model of the record ({@link #modelEvidenceScore}, with the short-word guard). The best model evidence
	 * must be carried by one product only: several products for one model, or sibling variants named equally
	 * ("WAN" for "WAN 280" and "WAN 281"), are {@link ReferenceMatchStatus#AMBIGUOUS}.
	 *
	 * @param request   the record
	 * @param catalogue products of the record's vertical
	 * @return {@link ReferenceMatchStatus#MATCHED_BRAND_MODEL}, {@link ReferenceMatchStatus#AMBIGUOUS}, or
	 *         {@link ReferenceMatchStatus#NO_MATCH}, also when the record has no vertical, another vertical than the
	 *         catalogue, no brand or no model
	 */
	public ReferenceMatch<Product> matchBrandModel(ReferenceMatchRequest request, VerticalCatalogue catalogue) {
		if (StringUtils.isBlank(request.vertical()) || catalogue == null
				|| !request.vertical().equals(catalogue.verticalId()) || request.models().isEmpty()) {
			return ReferenceMatch.noMatch();
		}
		String brand = resolvedBrand(request.brand(), catalogue.brandResolver());
		if (brand == null) {
			return ReferenceMatch.noMatch();
		}
		int highestScore = 0;
		List<Product> best = new ArrayList<>();
		for (CatalogueEntry entry : catalogue.byBrand().getOrDefault(brand, List.of())) {
			int score = request.models().stream().mapToInt(model -> modelEvidenceScore(model, entry.labels(), true))
					.max().orElse(0);
			if (score > highestScore) {
				highestScore = score;
				best.clear();
			}
			if (score > 0 && score == highestScore) {
				best.add(entry.product());
			}
		}
		if (best.isEmpty()) {
			return ReferenceMatch.noMatch();
		}
		if (best.size() > 1) {
			LOGGER.info("Rejecting brand and model match of {} {}: {} products of {} remain", request.brand(),
					request.models(), best.size(), catalogue.verticalId());
			return ReferenceMatch.ambiguous();
		}
		return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, best.getFirst());
	}

	private static String resolvedBrand(String brand, UnaryOperator<String> brandResolver) {
		if (StringUtils.isBlank(brand)) {
			return null;
		}
		return ProductModelCandidateHelper.normalizePhrase(brandResolver.apply(brand));
	}

	/**
	 * A product of a {@link FamilyPopulation}.
	 *
	 * @param product  the product
	 * @param family   family key of its model and offer titles
	 * @param variants     variant words of these texts ({@link ModelFamilyResolver#variants})
	 * @param machineTypes machine types of these texts ({@link ModelFamilyResolver#machineTypes}), empty when none
	 */
	public record FamilyEntry(Product product, String family, Set<String> variants, Set<String> machineTypes) {
	}

	/**
	 * Products with a family key, for {@link #matchFamily}. Build it once per pass with {@link #familyPopulation}.
	 *
	 * @param brandResolver resolution applied to the brands of the products and of the records
	 * @param byBrand       products by brand of the rule that read their key ({@code ASUS})
	 */
	public record FamilyPopulation(UnaryOperator<String> brandResolver, Map<String, List<FamilyEntry>> byBrand) {
	}

	/**
	 * Result of {@link #matchFamily}.
	 *
	 * @param status   {@link ReferenceMatchStatus#MATCHED_FAMILY}, {@link ReferenceMatchStatus#AMBIGUOUS} or
	 *                 {@link ReferenceMatchStatus#NO_MATCH}
	 * @param family   family key of the record, {@code null} when it has none
	 * @param products products linked, empty unless {@link ReferenceMatchStatus#MATCHED_FAMILY}
	 */
	public record FamilyMatch(ReferenceMatchStatus status, String family, List<Product> products) {
	}

	/**
	 * A registry record and the value it gives to the products of its family, for {@link #matchFamilies}.
	 *
	 * @param <V>     value type, compared with {@link Object#equals}
	 * @param id      identifier of the record in its source
	 * @param request brand and model values of the record
	 * @param value   the value
	 */
	public record FamilyRecord<V>(String id, ReferenceMatchRequest request, V value) {
	}

	/**
	 * Values of family records for the products they link. Nothing is written.
	 *
	 * @param <V>       value type
	 * @param values    by product id, the value of the records that link the product, when they all carry it
	 * @param conflicts by product id, the products linked by records of different values, which get no value: the value
	 *                  of each record, by record id
	 */
	public record FamilyValues<V>(Map<Long, V> values, Map<Long, Map<String, V>> conflicts) {
	}

	/**
	 * Reads the family key of each product once, from its model and offer titles, with the rule of its catalogue
	 * brand resolved by {@code brandResolver} ({@link ModelFamilyResolver#resolveDeclared}). Products without a
	 * catalogue brand (blank, or borrowed from an EPREL match), whose brand names no rule (merchant name, other maker)
	 * or without key are left out. The caller chooses the population: the {@code laptop} vertical, or the merchant
	 * categories of GOU-3273.
	 *
	 * @param products      the products
	 * @param brandResolver brand resolution, applied here to the product brands and by {@link #matchFamily} to the
	 *                      record brands; {@link #brandResolver(BrandService, Map)} in production
	 * @return the population
	 */
	public FamilyPopulation familyPopulation(Collection<Product> products, UnaryOperator<String> brandResolver) {
		Map<String, List<FamilyEntry>> byBrand = new HashMap<>();
		for (Product product : products) {
			ProductFamily read = productFamily(product, brandResolver);
			if (read.entry() != null) {
				byBrand.computeIfAbsent(read.resolution().brand(), key -> new ArrayList<>()).add(read.entry());
			}
		}
		return new FamilyPopulation(brandResolver, byBrand);
	}

	/**
	 * The family key of one product, read as {@link #familyPopulation} reads it.
	 *
	 * @param resolution resolution of its model and offer titles, {@code null} when it has no catalogue brand (blank, or
	 *                   borrowed from an EPREL match)
	 * @param entry      its entry in a {@link FamilyPopulation}, {@code null} without key
	 */
	public record ProductFamily(ModelFamilyResolution resolution, FamilyEntry entry) {
	}

	/**
	 * @param product       the product
	 * @param brandResolver brand resolution, as for {@link #familyPopulation}
	 * @return the family key of the product, or why it has none
	 */
	public ProductFamily productFamily(Product product, UnaryOperator<String> brandResolver) {
		if (product == null || StringUtils.isBlank(product.brand()) || product.isBrandOnlyFromEprel()) {
			return new ProductFamily(null, null);
		}
		List<String> texts = titles(product);
		ModelFamilyResolution resolution = familyResolver.resolveDeclared(brandResolver.apply(product.brand()), texts);
		return new ProductFamily(resolution, !resolution.hasFamily() ? null
				: new FamilyEntry(product, resolution.family(), ModelFamilyResolver.variants(resolution.family(), texts),
						familyResolver.machineTypes(resolution.brand(), texts)));
	}

	/**
	 * Products a registry record names by family (P0-12): those of the population whose brand reads its key with the
	 * same rule as the record's, both brands resolved by {@link FamilyPopulation#brandResolver()}, and whose key is
	 * {@link ModelFamilyResolver#compatible compatible} with the record's. The record key is read from all its model
	 * values: ENERGY STAR writes the Dell commercial name in {@code model_number}, the regulatory model in
	 * {@code model_name}. Two guards make it stricter than {@code compatible}: a product code that stops at its digits
	 * ({@code UX3407}, without processor letter) links an equal record code only, and both sides must write the same
	 * {@link ModelFamilyResolver#variants variant words}, the record {@link ModelFamilyResolver#processorKnown knowing
	 * its processor}: a ThinkPad record without processor word nor processor column links nothing, a ThinkPad title
	 * without processor no record. A record that names {@link ModelFamilyResolver#machineTypes machine types}
	 * ({@code 21U2}) does not link a product of another machine type of its family ({@code 21T9}, GOU-4327). One
	 * tolerance (GOU-4326): for a key of an HP series, a screen size that the record gives ("EliteBook 6 G1q 14 inch")
	 * and that the titles of the product do not write after the generation is accepted when those titles write exactly
	 * that size with its unit ({@code 14"}), the other variants being equal; a size is never deduced. The vertical of
	 * the record is not read: the population is the caller's.
	 *
	 * <p>A record of a {@link ModelFamilyRule#listed() listed} rule whose values list models
	 * ({@link ModelFamilyResolver#listedModels}: TCO {@code NP760XJG, NP764XJG, ..., NP764BJG}) is matched model by
	 * model, each as a record of its own value, and links the products of all: its family is the key of the models that
	 * link, when they share one, else {@code null} (no {@link #decidingRecords decision} by the full code of a product).
	 *
	 * @param record     the record
	 * @param population the products
	 * @return {@link ReferenceMatchStatus#MATCHED_FAMILY} with the products, {@link ReferenceMatchStatus#AMBIGUOUS}
	 *         when the model values of the record name several families, {@link ReferenceMatchStatus#NO_MATCH}
	 *         otherwise
	 */
	public FamilyMatch matchFamily(ReferenceMatchRequest record, FamilyPopulation population) {
		String brand = StringUtils.isBlank(record.brand()) ? null : population.brandResolver().apply(record.brand());
		List<String> listed = familyResolver.listedModels(brand, record.models());
		return listed.isEmpty() ? matchFamily(brand, record.models(), population) : matchListed(brand, listed, population);
	}

	/** {@link #matchFamily(ReferenceMatchRequest, FamilyPopulation)} of each listed model, merged. */
	private FamilyMatch matchListed(String brand, List<String> listed, FamilyPopulation population) {
		List<FamilyMatch> matches = listed.stream().map(model -> matchFamily(brand, List.of(model), population)).toList();
		List<FamilyMatch> linking = matches.stream()
				.filter(match -> match.status() == ReferenceMatchStatus.MATCHED_FAMILY).toList();
		Set<String> families = (linking.isEmpty() ? matches : linking).stream().map(FamilyMatch::family)
				.filter(Objects::nonNull).collect(Collectors.toSet());
		String family = families.size() == 1 ? families.iterator().next() : null;
		if (linking.isEmpty()) {
			boolean ambiguous = matches.stream().anyMatch(match -> match.status() == ReferenceMatchStatus.AMBIGUOUS);
			return new FamilyMatch(ambiguous ? ReferenceMatchStatus.AMBIGUOUS : ReferenceMatchStatus.NO_MATCH, family,
					List.of());
		}
		List<Product> products = linking.stream().flatMap(match -> match.products().stream()).distinct().toList();
		return new FamilyMatch(ReferenceMatchStatus.MATCHED_FAMILY, family, products);
	}

	/** {@link #matchFamily(ReferenceMatchRequest, FamilyPopulation)} of a resolved brand and model values. */
	private FamilyMatch matchFamily(String brand, Collection<String> models, FamilyPopulation population) {
		ModelFamilyResolution resolution = familyResolver.resolveDeclared(brand, models);
		if (!resolution.hasFamily()) {
			return new FamilyMatch(resolution.outcome() == Outcome.AMBIGUOUS ? ReferenceMatchStatus.AMBIGUOUS
					: ReferenceMatchStatus.NO_MATCH, null, List.of());
		}
		String family = resolution.family();
		Set<String> variants = ModelFamilyResolver.variants(family, models);
		Set<String> codes = mostPreciseKeys(brand, models);
		Set<String> machineTypes = familyResolver.machineTypes(resolution.brand(), models);
		List<Product> products = !ModelFamilyResolver.processorKnown(family, variants) ? List.of()
				: population.byBrand().getOrDefault(resolution.brand(), List.of()).stream()
						.filter(entry -> linksFamily(family, entry.family()) && variantsLink(family, variants, entry)
								&& codes.stream().anyMatch(code -> ModelFamilyResolver.compatible(code, entry.family()))
								&& linksMachineType(machineTypes, entry.machineTypes()))
						.map(FamilyEntry::product).toList();
		return new FamilyMatch(products.isEmpty() ? ReferenceMatchStatus.NO_MATCH : ReferenceMatchStatus.MATCHED_FAMILY,
				family, products);
	}

	/**
	 * Whether the variant words of a record and of a product agree: equal, or (GOU-4326) for a key of an HP series
	 * the record gives a screen size ("EliteBook 6 G1q 14 inch") that the titles of the product do not write after
	 * the generation, the other variants being equal, and the titles write exactly that size elsewhere
	 * ({@code 14"}, {@link ModelFamilyResolver#writtenScreenSizes}). The size is never deduced: two sizes written, or
	 * none, link nothing.
	 */
	private static boolean variantsLink(String family, Set<String> record, FamilyEntry entry) {
		if (record.equals(entry.variants())) {
			return true;
		}
		if (!ModelFamilyResolver.isHpSeries(family)) {
			return false;
		}
		Set<String> sizes = sizesOf(record);
		return sizes.size() == 1 && entry.variants().equals(withoutSizes(record))
				&& ModelFamilyResolver.writtenScreenSizes(titles(entry.product())).equals(sizes);
	}

	private static Set<String> sizesOf(Set<String> variants) {
		return variants.stream().filter(variant -> variant.chars().allMatch(Character::isDigit))
				.collect(Collectors.toSet());
	}

	private static Set<String> withoutSizes(Set<String> variants) {
		Set<String> sizes = sizesOf(variants);
		return variants.stream().filter(variant -> !sizes.contains(variant)).collect(Collectors.toSet());
	}

	private static List<String> titles(Product product) {
		List<String> titles = new ArrayList<>();
		titles.add(product.provenModel());
		if (product.getOfferNames() != null) {
			titles.addAll(product.getOfferNames());
		}
		return titles;
	}

	/**
	 * Links each record with {@link #matchFamily} and keeps, for each product, the value of the records that link it
	 * when they all carry the same. Records of different values give the value of the {@link #decidingRecords records
	 * the full code of the product decides} when these agree; otherwise no value, and the conflict is listed. Records
	 * without value are skipped. For an HP product linked through the size tolerance of {@link #matchFamily}, the
	 * records of the one size its titles write decide over the records without size; when they contradict each other
	 * they are set aside and the records without size keep the decision (GOU-4326).
	 *
	 * @param <V>        value type
	 * @param records    the records
	 * @param population the products
	 * @return values and conflicts, by product id
	 * @throws IllegalArgumentException when two records share an id, the second hiding the value of the first
	 */
	public <V> FamilyValues<V> matchFamilies(Collection<FamilyRecord<V>> records, FamilyPopulation population) {
		return matchFamilies(records, population, (record, match) -> {
		});
	}

	/**
	 * {@link #matchFamilies(Collection, FamilyPopulation)} that also gives the match of each record with a value to
	 * {@code observer}, in order (coverage report, GOU-3861).
	 *
	 * @param <V>        value type
	 * @param records    the records
	 * @param population the products
	 * @param observer   receives each record with a value and its {@link #matchFamily match}
	 * @return values and conflicts, by product id
	 * @throws IllegalArgumentException when two records share an id
	 */
	public <V> FamilyValues<V> matchFamilies(Collection<FamilyRecord<V>> records, FamilyPopulation population,
			BiConsumer<FamilyRecord<V>, FamilyMatch> observer) {
		Map<Long, Map<String, V>> byProduct = new LinkedHashMap<>();
		Map<String, String> recordFamilies = new HashMap<>();
		Map<String, Set<String>> recordSizes = new HashMap<>();
		Set<String> ids = new HashSet<>();
		for (FamilyRecord<V> record : records) {
			if (!ids.add(record.id())) {
				throw new IllegalArgumentException("Family record " + record.id() + " given twice");
			}
			if (record.value() == null) {
				continue;
			}
			FamilyMatch match = matchFamily(record.request(), population);
			observer.accept(record, match);
			recordFamilies.put(record.id(), match.family());
			if (match.family() != null && ModelFamilyResolver.isHpSeries(match.family())) {
				recordSizes.put(record.id(), sizesOf(ModelFamilyResolver.variants(match.family(), record.request().models())));
			}
			for (Product product : match.products()) {
				byProduct.computeIfAbsent(product.getId(), id -> new LinkedHashMap<>()).put(record.id(),
						record.value());
			}
		}
		Map<Long, String> productFamilies = new HashMap<>();
		population.byBrand().values().forEach(entries -> entries
				.forEach(entry -> productFamilies.put(entry.product().getId(), entry.family())));
		Map<Long, FamilyEntry> entries = new HashMap<>();
		population.byBrand().values().forEach(list -> list.forEach(entry -> entries.put(entry.product().getId(), entry)));
		Map<Long, V> values = new LinkedHashMap<>();
		Map<Long, Map<String, V>> conflicts = new LinkedHashMap<>();
		byProduct.forEach((id, all) -> {
			Map<String, V> byRecord = new HashMap<>(sizedRecordsDecide(all, recordSizes, entries.get(id)));
			Set<V> distinct = new HashSet<>(byRecord.values());
			if (distinct.size() > 1) {
				Map<String, String> linking = new HashMap<>();
				byRecord.keySet().forEach(recordId -> linking.put(recordId, recordFamilies.get(recordId)));
				Set<String> deciding = decidingRecords(productFamilies.get(id), linking);
				if (!deciding.isEmpty()) {
					distinct = new HashSet<>(deciding.stream().map(byRecord::get).toList());
				}
			}
			if (distinct.size() == 1) {
				values.put(id, distinct.iterator().next());
			} else {
				conflicts.put(id, all);
			}
		});
		if (!conflicts.isEmpty()) {
			LOGGER.info("{} products linked by family records of different values get no value", conflicts.size());
		}
		return new FamilyValues<>(values, conflicts);
	}

	/**
	 * GOU-4326: among the records of different values that link an HP product, those that give the one screen size its
	 * titles write ({@code 14"}) decide over the records that give none (the size tolerance of {@link #variantsLink}
	 * links both); without such a record, when records of other sizes also link, or when the records of the written
	 * size contradict each other, they are all set aside and the records without size keep the decision, as when the
	 * size tolerance did not exist.
	 */
	private static <V> Map<String, V> sizedRecordsDecide(Map<String, V> byRecord, Map<String, Set<String>> recordSizes,
			FamilyEntry entry) {
		if (entry == null || !ModelFamilyResolver.isHpSeries(entry.family())) {
			return byRecord;
		}
		Set<String> written = ModelFamilyResolver.writtenScreenSizes(titles(entry.product()));
		Map<String, V> sized = new LinkedHashMap<>();
		byRecord.forEach((recordId, value) -> {
			Set<String> sizes = recordSizes.getOrDefault(recordId, Set.of());
			if (!sizes.isEmpty() && (sizes.equals(written) || sizes.equals(sizesOf(entry.variants())))) {
				sized.put(recordId, value);
			}
		});
		boolean othersSized = byRecord.keySet().stream().anyMatch(
				recordId -> !recordSizes.getOrDefault(recordId, Set.of()).isEmpty() && !sized.containsKey(recordId));
		if (sized.isEmpty() || othersSized) {
			return byRecord;
		}
		if (new HashSet<>(sized.values()).size() > 1) {
			Map<String, V> sizeLess = new LinkedHashMap<>(byRecord);
			sized.keySet().forEach(sizeLess::remove);
			return sizeLess.isEmpty() ? byRecord : sizeLess;
		}
		return sized;
	}

	/**
	 * The records that the full code of a product decides among the records of one family that link it (plan 14
	 * section 11): those whose key is the key of the product, when every other names a shorter key, that is a wider
	 * family. ENERGY STAR certifies {@code X1605V} (15.4 kWh) and {@code X1605VAP} (13.4 kWh): an {@code X1605VAP}
	 * takes the second; an {@code X1605VA} or an {@code X1605V} may be an {@code X1605VAP}, nothing decides.
	 *
	 * @param productFamily  family key of the product
	 * @param recordFamilies family key of each record that links the product, by record id
	 * @return the ids of the deciding records, empty when the code of the product decides nothing
	 */
	public static Set<String> decidingRecords(String productFamily, Map<String, String> recordFamilies) {
		if (productFamily == null) {
			return Set.of();
		}
		Set<String> deciding = new HashSet<>();
		for (Map.Entry<String, String> record : recordFamilies.entrySet()) {
			String family = record.getValue();
			if (productFamily.equals(family)) {
				deciding.add(record.getKey());
			} else if (family == null || family.length() >= productFamily.length()) {
				return Set.of();
			}
		}
		return deciding;
	}

	/**
	 * The most precise keys of the model values of a record, one per value: those that no longer key of another value
	 * completes ({@link ModelFamilyResolver#compatible compatible}, or word by word). The elected family of a record
	 * may be its series ({@code B1503} for "ExpertBook B1 (B1503)" beside {@code B1503CTA}): a product is linked only
	 * when its key goes with one of the codes the record names, so a {@code B1503CVA} is not given the certificate of
	 * the {@code B1503CTA} (GOU-4170).
	 */
	private Set<String> mostPreciseKeys(String brand, Collection<String> models) {
		Set<String> keys = models.stream().map(model -> familyResolver.resolveDeclared(brand, List.of(model)))
				.filter(ModelFamilyResolution::hasFamily).map(ModelFamilyResolution::family)
				.collect(Collectors.toCollection(HashSet::new));
		return keys.stream().filter(key -> keys.stream().noneMatch(other -> other.length() > key.length()
				&& (ModelFamilyResolver.compatible(key, other) || other.startsWith(key + " ")))).collect(Collectors.toSet());
	}

	/**
	 * A record that names machine types links a product of one of them, or a product that writes none; a product of
	 * another machine type is another model of the family ({@code 21T9} beside {@code 21U2}).
	 */
	private static boolean linksMachineType(Set<String> recordTypes, Set<String> productTypes) {
		return recordTypes.isEmpty() || productTypes.isEmpty() || !Collections.disjoint(recordTypes, productTypes);
	}

	private static boolean linksFamily(String recordFamily, String productFamily) {
		return ModelFamilyResolver.compatible(recordFamily, productFamily) && (productFamily.length() >= recordFamily
				.length() || !Character.isDigit(productFamily.charAt(productFamily.length() - 1)));
	}

	/**
	 * Selects exactly one candidate of a search made for a product, with conservative evidence.
	 *
	 * <p>GTIN matches are authoritative. Otherwise, multiple candidates are first narrowed by brand, then by a
	 * whole-label model containment check. This avoids accepting a broad prefix/wildcard hit unless the catalogue has a
	 * longer model label that uniquely names the variant. The {@link CandidateView#narrowing()} of the source applies
	 * first. Sibling variants ("WAN 280", "WAN 281") and {@link CandidateView#unresolvedTie() unresolved ties} left
	 * equal are rejected; other ties go to the greatest model evidence, then to the greatest {@link CandidateView#preference()}.
	 *
	 * <p>Without a catalogue brand, a candidate naming another GTIN is rejected (GOU-3106): a model label such as
	 * "iPhone 15 128 GB" is also registered by resellers under their own GTIN. A brand only borrowed from a previous
	 * EPREL match ({@link Product#isBrandOnlyFromEprel()}) is not a catalogue brand.
	 *
	 * @param <T>             candidate type
	 * @param product         product being completed
	 * @param modelCandidates product model and alternate model labels
	 * @param results         raw search results
	 * @param view            how to read a candidate
	 * @return the selected candidate ({@link ReferenceMatchStatus#MATCHED_GTIN} or
	 *         {@link ReferenceMatchStatus#MATCHED_BRAND_MODEL}), or {@link ReferenceMatchStatus#AMBIGUOUS} or
	 *         {@link ReferenceMatchStatus#NO_MATCH} without candidate
	 */
	public <T> ReferenceMatch<T> selectUnique(Product product, List<String> modelCandidates, List<T> results,
			CandidateView<T> view) {
		Long productGtin = numericGtin(product.gtin());
		List<T> gtinMatches = results.stream().filter(candidate -> hasSameGtin(productGtin, candidate, view)).toList();
		if (gtinMatches.size() == 1) {
			return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_GTIN, gtinMatches.getFirst());
		}
		if (gtinMatches.size() > 1) {
			LOGGER.info("{} GTIN matched {} candidates for {}", view.source(), gtinMatches.size(), product);
			return selectDeterministicBest(gtinMatches, modelCandidates, productGtin, product.brand(), view,
					ReferenceMatchStatus.MATCHED_GTIN, product, "GTIN");
		}

		String brand = product.isBrandOnlyFromEprel() ? null : product.brand();
		if (StringUtils.isBlank(brand)) {
			List<T> withoutConflict = results.stream()
					.filter(candidate -> !hasConflictingGtin(productGtin, candidate, view)).toList();
			if (withoutConflict.isEmpty()) {
				LOGGER.warn("Rejecting {} {} results for {}: no catalogue brand and only other GTINs", results.size(),
						view.source(), product);
				return ReferenceMatch.noMatch();
			}
			results = withoutConflict;
		}

		results = view.narrowing().narrow(product, results, modelCandidates);
		if (results.isEmpty()) {
			return ReferenceMatch.noMatch();
		}

		if (results.size() == 1) {
			T onlyResult = results.getFirst();
			if (view.compatibleBrand().test(brand, onlyResult, modelCandidates)
					&& view.score(onlyResult, modelCandidates) > 0) {
				return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, onlyResult);
			}
			LOGGER.warn("Rejecting single {} result {} for {}: missing brand or model evidence", view.source(),
					view.id().apply(onlyResult), product);
			return ReferenceMatch.noMatch();
		}

		List<T> narrowed = view.brandFilter().apply(results, brand);
		if (narrowed.size() == 1) {
			LOGGER.info("Brand filter reduced {} {} results to 1 ({}) for {}-{}", results.size(), view.source(),
					view.id().apply(narrowed.getFirst()), product.brand(), product.model());
			return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, narrowed.getFirst());
		}

		List<T> modelMatches = narrowed.stream().filter(candidate -> view.score(candidate, modelCandidates) > 0)
				.toList();
		if (modelMatches.size() == 1) {
			LOGGER.info("Model label filter reduced {} {} results to 1 ({}) for {}-{}", results.size(), view.source(),
					view.id().apply(modelMatches.getFirst()), product.brand(), product.model());
			return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, modelMatches.getFirst());
		}
		if (modelMatches.size() > 1) {
			int highestScore = modelMatches.stream().mapToInt(candidate -> view.score(candidate, modelCandidates))
					.max().orElse(0);
			List<T> bestMatches = modelMatches.stream()
					.filter(candidate -> view.score(candidate, modelCandidates) == highestScore).toList();
			if (bestMatches.size() == 1) {
				LOGGER.info("Model label filter (best score) reduced {} {} results to 1 ({}) for {}-{}",
						results.size(), view.source(), view.id().apply(bestMatches.getFirst()), product.brand(),
						product.model());
				return new ReferenceMatch<>(ReferenceMatchStatus.MATCHED_BRAND_MODEL, bestMatches.getFirst());
			}
			if (view.unresolvedTie().test(bestMatches, modelCandidates)) {
				LOGGER.warn("Rejecting {} tied {} records {} for {}: no product reference tells them apart",
						bestMatches.size(), view.source(), ids(bestMatches, view), product);
				return ReferenceMatch.ambiguous();
			}
			if (hasSiblingDrift(bestMatches, view)
					&& bestMatches.stream().noneMatch(candidate -> hasSameGtin(productGtin, candidate, view))) {
				LOGGER.warn("Rejecting {} {} model-label matches {} for {} because sibling variants remain ambiguous",
						bestMatches.size(), view.source(), ids(bestMatches, view), product);
				return ReferenceMatch.ambiguous();
			}
			return selectDeterministicBest(bestMatches, modelCandidates, productGtin, brand, view,
					ReferenceMatchStatus.MATCHED_BRAND_MODEL, product, "model label");
		}
		return selectDeterministicBest(narrowed.isEmpty() ? results : narrowed, modelCandidates, productGtin, brand,
				view, ReferenceMatchStatus.MATCHED_BRAND_MODEL, product, "fallback");
	}

	private <T> ReferenceMatch<T> selectDeterministicBest(List<T> candidates, List<String> modelCandidates,
			Long productGtin, String brand, CandidateView<T> view, ReferenceMatchStatus status, Product product,
			String reason) {
		if (candidates == null || candidates.isEmpty()) {
			return ReferenceMatch.noMatch();
		}
		Comparator<T> order = Comparator.<T>comparingInt(candidate -> view.score(candidate, modelCandidates))
				.thenComparing(view.preference()).reversed();
		List<T> eligible = candidates.stream()
				.filter(candidate -> view.compatibleBrand().test(brand, candidate, modelCandidates))
				.filter(candidate -> view.score(candidate, modelCandidates) > 0
						|| hasSameGtin(productGtin, candidate, view))
				.sorted(order).toList();
		if (eligible.isEmpty()) {
			return ReferenceMatch.noMatch();
		}
		int highestScore = view.score(eligible.getFirst(), modelCandidates);
		List<T> highestScoreMatches = eligible.stream()
				.filter(candidate -> view.score(candidate, modelCandidates) == highestScore).toList();
		if (view.unresolvedTie().test(highestScoreMatches, modelCandidates)) {
			LOGGER.warn("Rejecting deterministic {} {} selection {} for {}: tied records that no product reference"
					+ " tells apart", view.source(), reason, ids(highestScoreMatches, view), product);
			return ReferenceMatch.ambiguous();
		}
		if (highestScoreMatches.size() > 1 && hasSiblingDrift(highestScoreMatches, view)
				&& highestScoreMatches.stream().noneMatch(candidate -> hasSameGtin(productGtin, candidate, view))) {
			LOGGER.warn("Rejecting deterministic {} {} selection {} for {} because sibling variants remain ambiguous",
					view.source(), reason, ids(highestScoreMatches, view), product);
			return ReferenceMatch.ambiguous();
		}
		T selected = eligible.getFirst();
		LOGGER.info("Deterministically selected {} result {} for {} from {} {} candidates", view.source(),
				view.id().apply(selected), product, eligible.size(), reason);
		return new ReferenceMatch<>(status, selected);
	}

	/**
	 * Scores how explicitly the catalogue labels name a reference model: 3 for the same model, 2 when a label
	 * contains it, 1 when it contains a label, 0 otherwise. Containment is by whole words, or without spaces from
	 * {@value #MIN_COMPACT_MODEL_CONTAINMENT_LENGTH} characters. With {@code shortWordEvidenceGuard}, a label found
	 * as a whole word in the model scores 1 from {@value #MIN_COMPACT_MODEL_CONTAINMENT_LENGTH} compact characters
	 * only (GOU-3278).
	 *
	 * @param referenceModel         model identifier of the source
	 * @param modelCandidates        catalogue model labels
	 * @param shortWordEvidenceGuard whether the whole-word rule of score 1 has a minimal length
	 * @return the score
	 */
	public static int modelEvidenceScore(String referenceModel, List<String> modelCandidates,
			boolean shortWordEvidenceGuard) {
		String normalizedModel = ProductModelCandidateHelper.normalizePhrase(referenceModel);
		String compactModel = ProductModelCandidateHelper.compactModel(referenceModel);
		if (normalizedModel == null || compactModel == null) {
			return 0;
		}
		int maxScore = 0;
		for (String modelCandidate : modelCandidates) {
			String normalizedCandidate = ProductModelCandidateHelper.normalizePhrase(modelCandidate);
			String compactCandidate = ProductModelCandidateHelper.compactModel(modelCandidate);
			if (normalizedCandidate == null || compactCandidate == null) {
				continue;
			}
			if (normalizedModel.equals(normalizedCandidate) || compactModel.equals(compactCandidate)) {
				maxScore = Math.max(maxScore, EQUAL_MODEL_SCORE);
			} else if (containsWholePhrase(normalizedCandidate, normalizedModel)
					|| (compactModel.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
							&& compactCandidate.contains(compactModel))) {
				maxScore = Math.max(maxScore, 2);
			} else if ((containsWholePhrase(normalizedModel, normalizedCandidate)
					&& (compactCandidate.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH || !shortWordEvidenceGuard))
					|| (compactCandidate.length() >= MIN_COMPACT_MODEL_CONTAINMENT_LENGTH
							&& compactModel.contains(compactCandidate))) {
				maxScore = Math.max(maxScore, 1);
			}
		}
		return maxScore;
	}

	private static <T> boolean hasSiblingDrift(List<T> candidates, CandidateView<T> view) {
		for (int i = 0; i < candidates.size(); i++) {
			for (int j = i + 1; j < candidates.size(); j++) {
				if (ProductModelCandidateHelper.isSiblingDrift(view.model().apply(candidates.get(i)),
						view.model().apply(candidates.get(j)))) {
					return true;
				}
			}
		}
		return false;
	}

	private static <T> List<String> ids(List<T> candidates, CandidateView<T> view) {
		return candidates.stream().map(view.id()).toList();
	}

	private static <T> boolean hasSameGtin(Long productGtin, T candidate, CandidateView<T> view) {
		if (productGtin == null || candidate == null) {
			return false;
		}
		return candidateGtins(candidate, view).contains(productGtin);
	}

	/**
	 * @param <T>         candidate type
	 * @param productGtin product GTIN, {@code null} when unknown
	 * @param candidate   candidate record
	 * @param view        reading of the candidate
	 * @return {@code true} when the candidate publishes a GTIN and it is not the product's; {@code false} when it has
	 *         none
	 */
	public static <T> boolean hasConflictingGtin(Long productGtin, T candidate, CandidateView<T> view) {
		if (candidate == null || candidateGtins(candidate, view).isEmpty()) {
			return false;
		}
		return productGtin != null && !hasSameGtin(productGtin, candidate, view);
	}

	private static <T> List<Long> candidateGtins(T candidate, CandidateView<T> view) {
		Collection<String> gtins = view.gtins().apply(candidate);
		return gtins == null ? List.of()
				: gtins.stream().map(ReferenceMatcher::numericGtin).filter(Objects::nonNull).toList();
	}

	private static boolean containsWholePhrase(String container, String contained) {
		return (" " + container + " ").contains(" " + contained + " ");
	}

	/**
	 * @param value GTIN as published
	 * @return the numeric GTIN, or {@code null} when absent or not a number
	 */
	public static Long numericGtin(String value) {
		if (value == null) {
			return null;
		}
		try {
			return Long.valueOf(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
