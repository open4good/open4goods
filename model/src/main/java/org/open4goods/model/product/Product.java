
package org.open4goods.model.product;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.Iterator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.Standardisable;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ProductAttributes;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.MarketPrices;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Dynamic;
import org.springframework.data.elasticsearch.annotations.Mapping;
import org.springframework.data.elasticsearch.annotations.Setting;
import org.springframework.data.elasticsearch.annotations.WriteTypeHint;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

/*
 * createIndex/alwaysWriteMapping stay false: the repository constructor must never write to Elasticsearch, a transient
 * failure there failed the ui and api startups (GOU-1812). The api alone creates the index or puts this mapping, after
 * its context is created (ProductIndexMappingRunner, GOU-1835). @Setting and @Mapping are still read by createIndex(),
 * createWithMapping() and putMapping().
 */
@Document(indexName = Product.INDEX_NAME, alwaysWriteMapping = false, createIndex = false, writeTypeHint = WriteTypeHint.FALSE, dynamic = Dynamic.FALSE)
@Setting(settingPath = "/product-settings.json")
@Mapping(mappingPath = "/product-mappings.json")
public class Product implements Standardisable {

	private final static Logger logger = LoggerFactory.getLogger(Product.class);

	/**
	 * Concrete global products index, behind the alias {@value #INDEX_ALIAS} (ADR 0026,
	 * docs/operations/product-index-alias.md). Only the api creates it, and only when {@value #INDEX_NAME_PROPERTY}
	 * names it.
	 */
	public static final String DEFAULT_REPO = "products-moustik";

	/**
	 * Alias of the global products index (ADR 0026), read and written by every application when
	 * {@value #INDEX_NAME_PROPERTY} is not set (GOU-4677).
	 */
	public static final String INDEX_ALIAS = "products";

	/**
	 * Spring property naming the products index or alias read and written by every application; resolved by Spring
	 * Data Elasticsearch from {@link Document#indexName()}, read back through
	 * {@code ElasticsearchOperations.getIndexCoordinatesFor(Product.class)}.
	 */
	public static final String INDEX_NAME_PROPERTY = "product-index.name";

	/** Placeholder of the products index name, for {@code @Document} and {@code @Value}. */
	public static final String INDEX_NAME = "${" + INDEX_NAME_PROPERTY + ":" + INDEX_ALIAS + "}";

	/**
	 * Name of the ecoscore
	 */
	public static final String ECOSCORE_NAME = "ECOSCORE";
	private static final int GTIN_PAD_LENGTH = Integer.getInteger("open4goods.product.gtin.pad-length", 0);
	private static final int MODEL_MIN_LENGTH = Integer.getInteger("open4goods.product.model.min-length", 3);
	private static final String MODEL_SPLITTER_REGEX = System
			.getProperty("open4goods.product.model.splitters-regex", "/|\\\\|\\.|-");
	private static final String IMAGE_EXTENSIONS_PROPERTY = "open4goods.product.image.extensions";
	private static final Set<String> DEFAULT_IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");
	private static final Set<String> IMAGE_EXTENSIONS = loadImageExtensions();

	// Should not be used
	// If true, the referentiel attribute will be updated if a shortest version
	// exists in akaModels
	private static final boolean FORCE = false;

	/**
	 * The ID is the gtin
	 */
	@Id
	private Long id;

	/**
	 * The list of external id's for this product
	 */
	private ExternalIds externalIds = new ExternalIds();

	/**
	 * The date this item has been created
	 */
	private long creationDate;

	/**
	 * The last date this product has changed (new data, new comment, * so on...)
	 */
	private long lastChange;

	/** The associated vertical, if any **/
	private String vertical;

	/**
	 * Accessory or spare part, read from the merchant categories of a product
	 * without vertical. Absent for an ordinary product (GOU-2233).
	 */
	private ProductNature nature;

	/**
	 * If true, means the item is excluded from vertical representation (because not
	 * enough data, ....)
	 **/
	private boolean excluded = false;

	/** If set that contains cause of exclusion. **/
	private Set<String> excludedCauses = new HashSet<String>();

	/** If associated eprel product if any **/
	private EprelProduct eprelDatas = null;

	/** The list of other model's known for this product **/
	private Set<String> akaModels = new HashSet<>();

	/** The list of other brands known for this product **/
	private Map<String, String> akaBrands = new HashMap<String, String>();

	/** Namings informations for this product **/
	private ProductTexts names = new ProductTexts();

	private Set<String> offerNames = new LinkedHashSet<>();

	private ProductAttributes attributes = new ProductAttributes();

	private AggregatedPrices price = new AggregatedPrices();

	/**
	 * The datasources participating to this product, with a hashcode used for
	 * fastening data processing (by skipping already processed items)
	 */
	private Map<String, Long> datasourceCodes = new HashMap<>();

	/** Key of {@link #datasourceCodes} holding the signature of the inputs of the last EPREL search (GOU-2099). */
	public static final String EPREL_SEARCH_SIGNATURE_CODE = "eprel.searchSignature";

	/**
	 * Key of {@link #datasourceCodes} marking an EPREL match that comes from the curated table of lever 9 (GOU-4048),
	 * valued with the registration number of the table entry. Absent for every other match.
	 */
	public static final String EPREL_CURATED_MATCH_CODE = "eprel.curatedMatch";

	/**
	 * Key of {@link #datasourceCodes} marking an EPREL match that only the manufacturer reference written in the GTIN
	 * proves (GOU-5071), valued with the registration number. Absent for every other match.
	 */
	public static final String EPREL_GTIN_REFERENCE_CODE = "eprel.gtinReference";

	/**
	 * Key of {@link #datasourceCodes} marking an EPREL match that only the EPREL code or the manufacturer model number
	 * given by a merchant proves (GOU-5915), valued with the registration number. Absent for every other match.
	 */
	public static final String EPREL_MERCHANT_REFERENCE_CODE = "eprel.merchantReference";

	/**
	 * Key of {@link #datasourceCodes} marking a model written from the laptop family of the titles (GOU-4688), valued
	 * with the hash code of the value written, see {@link #adoptModelFamily(String)}. Absent for every other model.
	 */
	public static final String MODEL_FAMILY_CODE = "model.family";

	/**
	 * Key of {@link #datasourceCodes} marking a model written from the curated EPREL table (GOU-5429), valued with the
	 * hash code of the value written, see {@link #adoptCuratedModel(String)}. Absent for every other model.
	 */
	public static final String CURATED_MODEL_CODE = "model.curated";

	/** Datasource name of the EPREL completion ({@code EprelCompletionService.EPREL_DS_NAME}). */
	private static final String EPREL_DATASOURCE = "eprel";

	/** Datasource name shared by the brand sites (ADR 0028, section 5). */
	public static final String MANUFACTURER_DATASOURCE = "manufacturer";

	/** Key of {@link #datasourceCodes} dating the last Wikidata search that found no entity (GOU-2099). */
	public static final String WIKIDATA_MISS_CODE = "wikidata.org.miss";

	/**
	 * Key of {@link #datasourceCodes} dating the last Icecat call that found nothing usable (not found, restricted
	 * or error), kept apart from the {@code icecat.biz} success timestamp. Written by the Icecat completion.
	 */
	public static final String ICECAT_MISS_CODE = "icecat.biz.miss";

	/**
	 * Technical keys written in {@link #datasourceCodes} by the api completions, which are not datasources:
	 * the EPREL search signature, the Wikidata negative cache (GOU-2099), the Icecat negative cache and the markers of a
	 * model read from the laptop family (GOU-4688) or from the curated EPREL table (GOU-5429). Single list,
	 * shared by the completions, {@link #refreshSources()} and the front-api, which lists the product sources
	 * publicly (GOU-2302).
	 */
	public static final Set<String> TECHNICAL_DATASOURCE_CODES = Set.of(EPREL_SEARCH_SIGNATURE_CODE,
			EPREL_CURATED_MATCH_CODE, EPREL_GTIN_REFERENCE_CODE, EPREL_MERCHANT_REFERENCE_CODE, WIKIDATA_MISS_CODE,
			ICECAT_MISS_CODE, MODEL_FAMILY_CODE, CURATED_MODEL_CODE);

	/**
	 * The sources contributing to this product: the keys of {@link #datasourceCodes} minus
	 * {@link #TECHNICAL_DATASOURCE_CODES}. Searchable ({@code keyword}), unlike {@code datasourceCodes} which is not
	 * indexed. Derived: written by {@link #refreshSources()} before each full indexation (GOU-2301).
	 */
	private Set<String> sources = new TreeSet<>();

	/**
	 * The record each reference source enriched this product from (link, dates, content hash), keyed by datasource
	 * name (P0-5, GOU-3302). Written by the reference projection only; {@link #datasourceCodes} keeps its technical
	 * role. Kept in {@code _source} only: the mapping declares it {@code "dynamic": false}.
	 */
	private Map<String, SourceAttribution> sourceAttributions = new HashMap<>();

	/**
	 * The media resources for this data
	 */
	private Set<Resource> resources = new HashSet<>();

	private String coverImagePath;

	/**
	 * Informations and resources related to the gtin
	 */
	private GtinInfo gtinInfos = new GtinInfo();

	/**
	 * The google taxonomy id
	 */
	private Integer googleTaxonomyId;

	/**
	 * The set of participating "productCategories", on datasources that build this
	 * aggregatedData
	 */
	private Set<String> datasourceCategories = new HashSet<>();

	/**
	 * The product category path by datasources
	 */
	private Map<String, String> categoriesByDatasources = new HashMap<String, String>();

	/**
	 * The product descriptions by datasources.
	 */
	private Map<String, String> descriptionsByDatasource = new HashMap<String, String>();

	/**
	 * Manufacturer product page identified during review-source discovery.
	 */
	@Deprecated(since = "2026-06", forRemoval = false)
	private String officialUrl;

	/**
	 * Manufacturer support pages identified during review-source discovery, grouped by
	 * language.
	 */
	@Deprecated(since = "2026-06", forRemoval = false)
	private Localisable<String, Set<String>> officialSupportUrls = new Localisable<String, Set<String>>();

	private Map<String, Score> scores = new HashMap<>();

	/**
	 * Generic source URL inventory used by the product enrichment pipeline.
	 */
	private ProductSourceUrls sourceUrls = new ProductSourceUrls();

	private EcoScoreRanking ranking = new EcoScoreRanking();

	/**
	 * How the last batch assessed the ImpactScore (methodology, date, coverage), {@code null} when never assessed.
	 */
	private ImpactScoreMeta impactScoreMeta;

	/**
	 * Group of the pages of the same product under several GTINs, with its master page, as the last batch computed it
	 * (GOU-2733). {@code null} when the product is alone in its group.
	 */
	private ProductDuplicateGroup duplicateGroup;

	/**
	 * Typed link to the pages of the same product, decided on proof by the last batch (ADR 0027). {@code null} when the
	 * product is not a candidate, that is without {@link #duplicateGroup}.
	 */
	private ProductModelGroup modelGroup;

	/**
	 * Legacy text embedding retained until the legacy index is replaced. Public
	 * product search excludes this field and no longer computes it.
	 */
	@Field(type = FieldType.Dense_Vector, dims = 512)
	private float[] embedding;

	/**
	 * Legacy cache key associated with {@link #embedding}. It remains serialized only
	 * until the legacy index is replaced.
	 */
	private long embeddingTextHash;

	public Map<String, String> getDescriptionsByDatasource() {
		return descriptionsByDatasource;
	}

	public void setDescriptionsByDatasource(final Map<String, String> descriptionsByDatasource) {
		this.descriptionsByDatasource = descriptionsByDatasource;
	}

	/**
	 * Returns the manufacturer product page URL identified for this product.
	 *
	 * @return manufacturer product page URL, or {@code null} when unknown
	 */
	public String getOfficialUrl() {
		if (officialUrl == null && sourceUrls != null) {
			officialUrl = sourceUrls.getUrls().stream()
					.filter(source -> source.getType() == ProductSourceUrlType.OFFICIAL_PRODUCT)
					.map(ProductSourceUrl::getUrl)
					.filter(url -> url != null && !url.isBlank())
					.findFirst()
					.orElse(null);
		}
		return officialUrl;
	}

	/**
	 * Sets the manufacturer product page URL identified for this product.
	 *
	 * @param officialUrl manufacturer product page URL
	 */
	public void setOfficialUrl(String officialUrl) {
		this.officialUrl = officialUrl;
		if (StringUtils.isNotBlank(officialUrl)) {
			ProductSourceUrl sourceUrl = new ProductSourceUrl(officialUrl);
			sourceUrl.setType(ProductSourceUrlType.OFFICIAL_PRODUCT);
			sourceUrl.setStatus(ProductSourceUrlStatus.IDENTIFIED);
			sourceUrl.setProvider(ProductSourceProvider.OFFICIAL_DOMAIN);
			getSourceUrls().add(sourceUrl);
		}
	}

	/**
	 * Returns official manufacturer support pages grouped by language.
	 *
	 * @return localised manufacturer support page URLs
	 */
	public Localisable<String, Set<String>> getOfficialSupportUrls() {
		if ((officialSupportUrls == null || officialSupportUrls.isEmpty()) && sourceUrls != null) {
			Localisable<String, Set<String>> supportUrls = new Localisable<String, Set<String>>();
			sourceUrls.getUrls().stream()
					.filter(source -> source.getType() == ProductSourceUrlType.OFFICIAL_SUPPORT)
					.forEach(source -> {
						String url = source.getUrl();
						if (url != null && !url.isBlank()) {
							String lang = "default";
							try {
								java.net.URI uri = java.net.URI.create(url.trim());
								String path = uri.getPath();
								if (path != null) {
									for (String segment : path.split("/")) {
										if (segment.matches("[a-zA-Z]{2}([_-][a-zA-Z]{2})?")) {
											lang = segment.substring(0, 2).toLowerCase(Locale.ROOT);
											break;
										}
									}
								}
							} catch (Exception e) {
								// ignore
							}
							supportUrls.computeIfAbsent(lang, ignored -> new HashSet<String>()).add(url);
						}
					});
			officialSupportUrls = supportUrls;
		}
		return officialSupportUrls;
	}

	/**
	 * Sets official manufacturer support pages grouped by language.
	 *
	 * @param officialSupportUrls localised manufacturer support page URLs
	 */
	public void setOfficialSupportUrls(Localisable<String, Set<String>> officialSupportUrls) {
		this.officialSupportUrls = officialSupportUrls == null ? new Localisable<String, Set<String>>()
				: officialSupportUrls;
	}

	/**
	 * Adds an official manufacturer support page for a language.
	 *
	 * @param language   ISO language code, or {@code default} when unknown
	 * @param supportUrl official support page URL
	 */
	public void addOfficialSupportUrl(String language, String supportUrl) {
		if (StringUtils.isBlank(supportUrl)) {
			return;
		}
		String key = StringUtils.isBlank(language) ? "default" : language.trim().toLowerCase(Locale.ROOT);
		officialSupportUrls.computeIfAbsent(key, ignored -> new HashSet<String>()).add(supportUrl);
		ProductSourceUrl sourceUrl = new ProductSourceUrl(supportUrl);
		sourceUrl.setType(ProductSourceUrlType.OFFICIAL_SUPPORT);
		sourceUrl.setStatus(ProductSourceUrlStatus.IDENTIFIED);
		sourceUrl.setProvider(ProductSourceProvider.OFFICIAL_DOMAIN);
		getSourceUrls().add(sourceUrl);
	}

	//////////////////// :
	// Stored (and computed) to help elastic querying / sorting
	////////////////////
	/** number of commercial offers **/
	private Integer offersCount = 0;

	@Transient
	private List<Resource> cachedImages;

	@Transient
	private int cachedImagesSignature;

	// /**
	// * Informations about participant datas and aggegation process
	// */
	// @Field(index = false, store = false, type = FieldType.Object)
	// private AggregationResult aggregationResult = new AggregationResult();

	public Product() {
		super();
	}

	public Product(final Long id) {
		super();
		this.id = id.longValue();

	}

	@Override
	public Set<Standardisable> standardisableChildren() {
		final Set<Standardisable> ret = new HashSet<>(price.standardisableChildren());
		return ret;
	}

	@Override
	public void standardize(final StandardiserService standardiser, final Currency currency) {

		for (final Standardisable s : standardisableChildren()) {
			s.standardize(standardiser, currency);
		}

	}

	@Override
	public String toString() {
		return "id:" + id;
	}

	/**
	 * Removes all data coming from the given datasource. This includes datasource
	 * bookkeeping, the record attribution ({@link #sourceAttributions}), brand
	 * aliases, category markers, descriptions and attribute sources. The resources of
	 * {@link #MANUFACTURER_DATASOURCE} leave too, and the cover when it was one of them: the product then has none
	 * until an image completion takes it, which never comes without an offer. Any other source keeps its resources:
	 * an address is held by the first source that sent it, others may sell with it (GOU-5536).
	 * Datasource-specific payloads (such as EPREL external ids and cached
	 * product data) are also cleared when the datasource matches. Offers are not
	 * touched: see {@code DatasourcePurgeService} in the api module.
	 *
	 * <p>A category is only removed from {@link #datasourceCategories} when no other
	 * datasource still maps to it.
	 *
	 * @param datasourceName the datasource identifier (exact for keyed maps,
	 *                       case-insensitive for attribute sources)
	 * @return true when at least one piece of data was removed
	 */
	public boolean removeDatasourceData(String datasourceName) {
		return removeDatasourceData(datasourceName, Set.of());
	}

	/**
	 * As {@link #removeDatasourceData(String)}, for a brand written again at once: the resources it still lists stay as
	 * they are, with their analysis, and the cover with them (GOU-5536).
	 *
	 * @param datasourceName the datasource identifier
	 * @param keptUrls       URLs of the resources of the brand to keep
	 * @return true when at least one piece of data was removed
	 */
	public boolean removeDatasourceData(String datasourceName, Collection<String> keptUrls) {
		if (StringUtils.isBlank(datasourceName)) {
			return false;
		}

		// GOU-3106: a referentiel brand that only EPREL vouched for leaves with the EPREL match, otherwise the
		// brand cleaning would keep re-offering it as the product's own brand.
		boolean dropEprelBrand = EPREL_DATASOURCE.equalsIgnoreCase(datasourceName) && isBrandOnlyFromEprel();

		boolean changed = akaBrands.remove(datasourceName) != null;

		changed |= removeDatasourceFromIndexedAttributes(attributes.getIndexed(), datasourceName);
		changed |= removeDatasourceFromProductAttributes(attributes.getAll(), datasourceName);

		changed |= datasourceCodes.remove(datasourceName) != null;
		if (sourceAttributions != null) {
			changed |= sourceAttributions.remove(datasourceName) != null;
		}

		if (descriptionsByDatasource != null) {
			changed |= descriptionsByDatasource.remove(datasourceName) != null;
		}

		String removedCategory = categoriesByDatasources.remove(datasourceName);
		if (removedCategory != null) {
			changed = true;
			if (!categoriesByDatasources.containsValue(removedCategory)) {
				datasourceCategories.remove(removedCategory);
			}
		}
		changed |= datasourceCategories.remove(datasourceName);

		if (MANUFACTURER_DATASOURCE.equals(datasourceName)) {
			changed |= removeBrandResources(keptUrls);
		}

		if (EPREL_DATASOURCE.equalsIgnoreCase(datasourceName)) {
			changed |= externalIds.getEprel() != null || eprelDatas != null;
			externalIds.setEprel(null);
			eprelDatas = null;
		}
		if (dropEprelBrand) {
			attributes.getReferentielAttributes().remove(ReferentielKey.BRAND);
			// Another source's brand takes the slot, as the brand cleaning would elect it.
			akaBrands.entrySet().stream().filter(e -> StringUtils.isNotBlank(e.getValue()))
					.min(Entry.comparingByKey())
					.ifPresent(e -> attributes.addReferentielAttribute(ReferentielKey.BRAND, e.getValue()));
			changed = true;
		}
		return changed;
	}

	private boolean removeBrandResources(Collection<String> keptUrls) {
		if (resources == null) {
			return false;
		}
		List<Resource> removed = resources.stream()
				.filter(r -> MANUFACTURER_DATASOURCE.equals(r.getDatasourceName()) && !keptUrls.contains(r.getUrl())).toList();
		if (removed.isEmpty()) {
			return false;
		}
		if (removed.stream().anyMatch(r -> r.getResourceType() != null && r.path().equals(coverImagePath))) {
			coverImagePath = null;
		}
		Set<Resource> left = new HashSet<>(resources);
		removed.forEach(left::remove);
		setResources(left);
		return true;
	}

	/**
	 * Tells whether the EPREL record attached to this product names another GTIN (GOU-3106): its GTIN is known and
	 * differs from the product's. Such a record was found by model label and may belong to a reseller (Telcos
	 * s. r. o. registers "iPhone 15 128 GB" under 8588009843207), so its supplier must not name the brand. A
	 * record without GTIN is not a conflict: most EPREL records publish none.
	 *
	 * @return {@code true} when EPREL data is present with a known GTIN different from the product GTIN
	 */
	public boolean isEprelGtinConflicting() {
		if (eprelDatas == null) {
			return false;
		}
		Long productGtin = numericGtin(gtin());
		Long eprelNumericGtin = eprelDatas.getNumericGtin();
		Long eprelIdentifierGtin = numericGtin(eprelDatas.getGtinIdentifier());
		if (productGtin == null || (eprelNumericGtin == null && eprelIdentifierGtin == null)) {
			return false;
		}
		return !productGtin.equals(eprelNumericGtin) && !productGtin.equals(eprelIdentifierGtin);
	}

	/**
	 * Tells whether the referentiel brand only comes from EPREL (GOU-3106): it equals the EPREL supplier (current
	 * record or {@code akaBrands.eprel}) and no other datasource offered it. The referentiel slot does not keep
	 * its source, so this is the only way to tell an EPREL-borrowed brand from a catalogue one. The brand of a match
	 * by a merchant reference ({@link #EPREL_MERCHANT_REFERENCE_CODE}) is a catalogue one: it proved that match.
	 *
	 * @return {@code true} when the brand rests on EPREL alone; {@code false} when blank or vouched for elsewhere
	 */
	public boolean isBrandOnlyFromEprel() {
		String brand = brand();
		if (StringUtils.isBlank(brand) || datasourceCodes.containsKey(EPREL_MERCHANT_REFERENCE_CODE)) {
			return false;
		}
		String normalized = normalizeBrand(brand);
		String eprelSupplier = eprelDatas == null ? null : eprelDatas.getSupplierOrTrademark();
		boolean fromEprel = Stream.of(akaBrands.get(EPREL_DATASOURCE), eprelSupplier)
				.filter(StringUtils::isNotBlank)
				.map(Product::normalizeBrand)
				.anyMatch(normalized::equals);
		return fromEprel && akaBrands.entrySet().stream()
				.filter(e -> !EPREL_DATASOURCE.equalsIgnoreCase(e.getKey()))
				.filter(e -> StringUtils.isNotBlank(e.getValue()))
				.noneMatch(e -> normalized.equals(normalizeBrand(e.getValue())));
	}

	private static Long numericGtin(String value) {
		if (StringUtils.isBlank(value)) {
			return null;
		}
		try {
			return Long.valueOf(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private boolean removeDatasourceFromIndexedAttributes(Map<String, IndexedAttribute> attributesByKey, String datasourceName) {
		boolean changed = false;
		Iterator<Entry<String, IndexedAttribute>> iterator = attributesByKey.entrySet().iterator();
		while (iterator.hasNext()) {
			Entry<String, IndexedAttribute> entry = iterator.next();
			IndexedAttribute attribute = entry.getValue();

			boolean removed = attribute.getSource().removeIf(source -> datasourceName.equalsIgnoreCase(source.getDataSourcename()));

			if (!removed) {
				continue;
			}
			changed = true;

			if (attribute.getSource().isEmpty()) {
				iterator.remove();
				continue;
			}

			String bestValue = attribute.bestValue();
			attribute.setValue(bestValue);
			attribute.setNumericValue(parseNumericOrNull(bestValue));
			// Re-elected without the vertical configuration: the next aggregation gives the provenance again
			attribute.setProvenance(null);
		}
		return changed;
	}

	private boolean removeDatasourceFromProductAttributes(Map<String, ProductAttribute> attributesByKey, String datasourceName) {
		boolean changed = false;
		Iterator<Entry<String, ProductAttribute>> iterator = attributesByKey.entrySet().iterator();
		while (iterator.hasNext()) {
			Entry<String, ProductAttribute> entry = iterator.next();
			ProductAttribute attribute = entry.getValue();

			boolean removed = attribute.getSource().removeIf(source -> datasourceName.equalsIgnoreCase(source.getDataSourcename()));

			if (!removed) {
				continue;
			}
			changed = true;

			if (attribute.getSource().isEmpty()) {
				iterator.remove();
				continue;
			}

			String bestValue = attribute.bestValue();
			attribute.setValue(bestValue);
		}
		return changed;
	}

	private Double parseNumericOrNull(String rawValue) {
		if (rawValue == null) {
			return null;
		}
		try {
			return Double.valueOf(rawValue.trim().replace(",", "."));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	@Override
	public boolean equals(final Object obj) {

		if (obj instanceof Product) {
			return id == (((Product) obj).getId());
		}

		return super.equals(obj);
	}

	/**
	 * Return a set containing AKA brands if not matching the set brand
	 *
	 * @return
	 */
	public Set<String> akaBrands() {
		return akaBrands.values().stream().filter(e -> !e.equals(brand())).collect(Collectors.toSet());

	}

	public String longestOfferName() {
		return offerNames.stream().max(Comparator.comparingInt(String::length)).orElse(null);
	}

	public String shortestOfferName() {
		return offerNames.stream().min(Comparator.comparingInt(String::length)).orElse(null);
	}


	public List<Score> virtualScores() {
		List<Score> ret = scores.values().stream().filter(e -> e.getVirtual()).filter(e -> !e.getName().equals(ECOSCORE_NAME)).sorted((o1, o2) -> o2.getRelativ().getValue().compareTo(o1.getRelativ().getValue())).toList();

		return ret;
	}

	public List<Score> realScores() {
		List<Score> ret = scores.values().stream().filter(e -> !e.getVirtual()).filter(e -> !e.getName().equals(ECOSCORE_NAME)).sorted((o1, o2) -> o2.getRelativ().getValue().compareTo(o1.getRelativ().getValue())).toList();

		return ret;
	}

	/**
	 *
	 * @return the ecoscore or null
	 */
	public Score ecoscore() {
		return scores.get(ECOSCORE_NAME);
	}

	/**
	 * The ImpactScore methodology version the product was last assessed with.
	 *
	 * @return {@code impactScoreMeta.methodologyVersion}, or 1 when missing (legacy score, design
	 *         {@code docs/impactscore/v2-design.md}, 4.2)
	 */
	public int impactScoreMethodologyVersion() {
		return impactScoreMeta == null || impactScoreMeta.getMethodologyVersion() == null ? 1
				: impactScoreMeta.getMethodologyVersion();
	}

	public String caracteristics() {

		StringBuilder sb = new StringBuilder();

		for (Entry<ReferentielKey, String> attr : attributes.getReferentielAttributes().entrySet()) {
			sb.append(" - ").append(attr.getKey().toString()).append(" : ").append(attr.getValue()).append("\n");
		}

		for (IndexedAttribute attr : attributes.getIndexed().values()) {
			sb.append(" - ").append(attr.getName().toString()).append(" : ").append(attr.getValue()).append("\n");
		}

		for (ProductAttribute attr : attributes.getAll().values()) {
			if (attr.getIcecatTaxonomyIds().size() > 0) {
				sb.append(" - ").append(attr.getName().toString()).append(" : ").append(attr.getValue()).append("\n");
			}
		}

		/**
		 *
		 * for (Entry<String, AggregatedAttribute> attr :
		 * attributes.getAggregatedAttributes().entrySet()) { sb.append(" -
		 * ").append(attr.getKey().toString()).append(" :
		 * ").append(attr.getValue().getValue()).append("\n"); }
		 *
		 * for (AggregatedFeature attr : attributes.getFeatures()) { sb.append(" -
		 * ").append(attr.getName().toString()).append("\n"); }
		 *
		 * for (AggregatedAttribute attr : attributes.getUnmapedAttributes()) {
		 * sb.append(" - ").append(attr.getName().toString()).append(" :
		 * ").append(attr.getValue()).append("\n"); }
		 */

		return sb.toString();

	}

	public List<Resource> pdfs() {
		List<Resource> ret = resources.stream().filter(e -> e.getResourceType() != null && e.getResourceType().equals(ResourceType.PDF)).toList();
		return ret;
	}

	public String externalCover() {
		String coverPath = "/icons/no-image.png";

		List<Resource> images = unprocessedimages();
		if (images != null && images.size() > 0) {
			Resource first = images.getFirst();
			if (null != first) {
				coverPath = (first.getUrl());
			}
		}
		return coverPath;
	}

	/**
	 * @return the images that can be shown by their source address. An image of a brand site is not one: it is served
	 *         from our copy only, once processed (ADR 0028, GOU-5536)
	 */
	public List<Resource> unprocessedimages() {
		if (resources == null || resources.isEmpty()) {
			return List.of();
		}
		return resources.stream().filter(e -> e.getUrl() != null)
				.filter(e -> !MANUFACTURER_DATASOURCE.equals(e.getDatasourceName()))
				.filter(this::isSupportedImageResource)
				.toList();
	}

	// Helper for ui
	public List<String> unprocessedImagesUrl() {
		List<String> ret = unprocessedimages().stream().map(e -> e.getUrl()).toList();
		return ret;
	}

	/**
	 * One image per group of views, the largest one. The cover stands for its own group, whatever its size, and comes
	 * first (GOU-5540).
	 *
	 * @return the images of the product
	 */
	public List<Resource> images() {
		if (resources == null || resources.isEmpty()) {
			return List.of();
		}
		int signature = resources.hashCode();
		if (cachedImages != null && cachedImagesSignature == signature) {
			return cachedImages;
		}

		Map<Integer, List<Resource>> imagesByGroup = new HashMap<>();
		Map<Integer, Resource> bestByGroup = new HashMap<>();
		Set<Integer> coverGroups = new HashSet<>();
		List<Resource> coverNoGroup = new ArrayList<>();
		List<Resource> otherNoGroup = new ArrayList<>();

		for (Resource r : resources) {
			if (r.getResourceType() != null && r.getResourceType().equals(ResourceType.IMAGE)) {
				Integer groupId = r.getGroup();
				boolean cover = r.path().equals(coverImagePath);

				if (groupId != null) {
					imagesByGroup.computeIfAbsent(groupId, g -> new ArrayList<>()).add(r);

					Resource best = bestByGroup.get(groupId);
					if (cover || best == null || !coverGroups.contains(groupId) && pixels(r) > pixels(best)) {
						bestByGroup.put(groupId, r);
					}

					if (cover) {
						coverGroups.add(groupId);
					}
				} else {
					if (cover) {
						coverNoGroup.add(r);
					} else {
						otherNoGroup.add(r);
					}
				}
			}
		}

		List<Resource> ret = new ArrayList<>();

		coverGroups.forEach(g -> {
			Resource r = bestByGroup.get(g);
			if (r != null) {
				ret.add(r);
			}
		});

		ret.addAll(coverNoGroup);

		bestByGroup.forEach((g, r) -> {
			if (!coverGroups.contains(g)) {
				ret.add(r);
			}
		});

		ret.addAll(otherNoGroup);

		cachedImagesSignature = signature;
		cachedImages = List.copyOf(ret);
		return cachedImages;
	}

	private int pixels(Resource resource) {
		return resource.getImageInfo() == null ? 0 : resource.getImageInfo().pixels();
	}

	public List<Resource> videos() {
		return resources.stream().filter(e -> e.getResourceType() != null && e.getResourceType().equals(ResourceType.VIDEO)).toList();
	}

	public AggregatedPrice bestPrice() {
		return price == null ? null : price.getMinPrice();
	}

	/**
	 *
	 * @return true if this AggrgatedData has alternateIds
	 */
	public Boolean hasAlternateIds() {
		return akaModels.size() > 0;
	}

	/**
	 * Number of offers of a market (ADR 0025, section 4): {@link #getOffersCount()} for France.
	 *
	 * @param market the market, {@code null} read as France
	 * @return its offers count, 0 when the product is not offered on the market
	 */
	public int offersCount(Market market) {
		Integer count = Market.orDefault(market) == Market.FR ? offersCount
				: price != null && price.forMarket(market) instanceof MarketPrices prices ? prices.getOffersCount() : null;
		return count == null ? 0 : count;
	}

	/**
	 * Sets the number of offers of a market: {@link #setOffersCount(Integer)} for France.
	 *
	 * @param market the market, {@code null} read as France
	 * @param count  its offers count
	 */
	public void setOffersCount(Market market, int count) {
		if (price.forMarketToUpdate(market) instanceof MarketPrices prices) {
			prices.setOffersCount(count);
		} else {
			offersCount = count;
		}
	}

	/**
	 * Whether the product has an offer on one of the markets.
	 *
	 * @param markets the markets
	 * @return {@code true} when one of their {@link #offersCount(Market)} is above 0
	 */
	public boolean isOfferedIn(Collection<Market> markets) {
		return markets.stream().anyMatch(market -> offersCount(market) > 0);
	}

	public boolean hasOccasions() {
		return price.getConditions().stream().anyMatch(ProductCondition::isUsed);
	}

	public String alternateIdsAsText() {
		return StringUtils.join(akaModels, ", ");
	}

	/**
	 *
	 * @return the brand, if availlable from referentiel attributes
	 */
	public String brand() {
		return attributes.getReferentielAttributes().get(ReferentielKey.BRAND);

	}

	/**
	 *
	 * @return the gtin
	 */
	public String gtin() {
		try {
			String referentialGtin = attributes != null && attributes.getReferentielAttributes() != null
					? attributes.getReferentielAttributes().get(ReferentielKey.GTIN)
					: null;
			if (StringUtils.isNotBlank(referentialGtin)) {
				return referentialGtin.trim();
			}
			String rawId = String.valueOf(id);
			if (rawId.length() >= GTIN_PAD_LENGTH) {
				return rawId;
			}
			return StringUtils.leftPad(rawId, GTIN_PAD_LENGTH, '0');
		} catch (final Exception e) {
			System.err.println("NOT A INTEGER GTIN");
			return "-1";
		}
	}

	/**
	 *
	 * @return the brandUid, if availlable from referentiel attributes
	 */
	public String model() {
		return attributes.getReferentielAttributes().get(ReferentielKey.MODEL);
	}

	public String randomModel() {
		List<String> names = new ArrayList<>();
		names.add(model());
		akaModels.forEach(e -> names.add(e));
		Random rand = new Random();
		return names.get(rand.nextInt(names.size()));

	}

	// /**
	// * Returns the name (brand - model)
	// */
	// public String name() {
	// return id();
	// }
	//
	/**
	 * Returns the best human readable name
	 */
	public String bestName() {
		String ret;
		if (StringUtils.isEmpty(brand()) || StringUtils.isEmpty(model())) {
			ret = shortestOfferName();
		} else {
			ret = brandAndModel();
		}

		if (null == ret) {
			ret = gtin();
		}

		return ret;
	}

	/**
	 * Returns the preferred localized name for this product.
	 * <p>
	 * Resolution order:
	 * <ol>
	 *     <li>display name</li>
	 *     <li>card name</li>
	 *     <li>page title</li>
	 *     <li>SEO name</li>
	 *     <li>{@link #bestName()}</li>
	 * </ol>
	 * </p>
	 *
	 * @param language language key (e.g. "en", "fr", or {@code null} for default)
	 * @return the preferred name, never {@code null}
	 */
	public String preferredName(final String language) {
		String resolved = resolveLocalisedName(names == null ? null : names.getDisplayName(), language);
		if (StringUtils.isNotBlank(resolved)) {
			return resolved;
		}

		resolved = resolveLocalisedName(names == null ? null : names.getCardName(), language);
		if (StringUtils.isNotBlank(resolved)) {
			return resolved;
		}

		resolved = resolveLocalisedName(names == null ? null : names.getPageTitle(), language);
		if (StringUtils.isNotBlank(resolved)) {
			return resolved;
		}

		resolved = resolveLocalisedName(names == null ? null : names.getSeoName(), language);
		if (StringUtils.isNotBlank(resolved)) {
			return resolved;
		}

		return ProductNameResolver.resolve(this, null);
	}

	/**
	 * Resolve a localized string from the provided {@link Localisable} container.
	 *
	 * @param localisable localized content
	 * @param language language key (e.g. "en" or "fr")
	 * @return resolved string or empty when missing
	 */
	private String resolveLocalisedName(final Localisable<String, String> localisable, final String language) {
		if (localisable == null || localisable.isEmpty()) {
			return "";
		}

		String resolved = localisable.i18n(language);
		return resolved == null ? "" : resolved.trim();
	}

	/**
	 *
	 * @return All categories in an IHM purpose, without the shortest one
	 */
	public List<String> datasourceCategoriesWithoutShortest() {

		Set<String> ret = new HashSet<>(datasourceCategories.stream().toList());

		ret.remove(shortestCategory());

		List<String> list = new ArrayList<>(ret);

		list.sort(Comparator.comparingInt(String::length));

		return list;

	}

	public String ecoscoreAsString() {
		Score s = ecoscore();
		if (null == s) {
			return "";
		} else {
			return s.getRelativ().getValue() + "/" + StandardiserService.DEFAULT_MAX_RATING;
		}
	}

	public String brandAndModel() {
		String ret = "";
		if (!StringUtils.isEmpty(brand())) {
			ret += brand() + "-";
		}

		ret += model();

		return ret;
	}

	public String compensation() {

		Double c = bestPrice() == null ? 0.0 : bestPrice().getCompensation();
		return String.format("%.2f", c);
	}

	/**
	 *
	 * @return The shortest category for this product
	 */
	public String shortestCategory() {
		return datasourceCategories.stream().min(Comparator.comparingInt(String::length)).orElse(null);
	}

	/**
	 * Return text version of the creation date
	 *
	 * @param locale
	 * @return
	 */
	public String creationDate(Locale locale) {
		DateFormat dateFormat = DateFormat.getDateInstance(DateFormat.DEFAULT, locale);
		String date = dateFormat.format(new Date(creationDate));
		return date;
	}

	public void addResource(final Resource resource) throws ValidationException {

		if (null == resource) {
			return;
		}

		resource.validate();

		// Smart update, time consuming but necessary.

		Resource existing = resources.stream().filter(e -> e.equals(resource)).findFirst().orElse(null);

		if (null == existing) {
			logger.info("Adding new resource : {}", resource);
			resources.add(resource);
		} else {
			logger.info("Updating existing resource : {}", resource);
			// Smart update
			existing.setTags(resource.getTags());
			existing.setHardTags(resource.getHardTags());
			existing.setDatasourceName(resource.getDatasourceName());

			resources.remove(resource);
			resources.add(existing);
		}
		invalidateImageCache();

	}

	public String url(String language) {
		return names.getUrl().getOrDefault(language, names.getUrl().get("default"));
	}

	public void forceModel(String extractedModel) {
		promoteModel(extractedModel, ModelCandidateSource.STRUCTURED_DATA);
	}

	/**
	 * Promotes a high-confidence model candidate as the canonical model and keeps
	 * clean previous values as alternate models.
	 *
	 * @param value high-confidence model candidate
	 * @return {@code true} when the canonical model changed
	 */
	public boolean promoteModel(String value) {
		return promoteModel(value, ModelCandidateSource.STRUCTURED_DATA);
	}

	/**
	 * Promotes a model candidate using source-aware cleaning and drift checks.
	 *
	 * @param value model candidate
	 * @param source evidence source for the candidate
	 * @return {@code true} when the canonical model changed
	 */
	public boolean promoteModel(String value, ModelCandidateSource source) {
		String promoted = ProductModelCandidateHelper.cleanForStorage(value, source);
		if (StringUtils.isEmpty(promoted) || promoted.length() < MODEL_MIN_LENGTH) {
			pruneAkaModels();
			return false;
		}

		// Another source gives the model: the one of the curated table never becomes an alternate model (GOU-5429).
		forgetCuratedModel();
		String existing = ProductModelCandidateHelper.cleanForStorage(model());
		if (StringUtils.isNotEmpty(existing) && ProductModelCandidateHelper.isSiblingDrift(existing, promoted)
				&& !ProductModelCandidateHelper.isStrongSource(source)) {
			pruneAkaModels();
			return false;
		}
		boolean changed = !promoted.equals(existing);
		if (StringUtils.isNotEmpty(existing) && changed) {
			akaModels.add(existing);
		}
		attributes.getReferentielAttributes().put(ReferentielKey.MODEL, promoted);
		pruneAkaModels();
		akaModels.remove(promoted);
		return changed;
	}

	/**
	 * Add the model referentiel attribute, applying some spliting mechanism and
	 * cleaning pass.
	 *
	 * @param value model candidate
	 */
	public void addModel(String value) {
		addModel(value, ModelCandidateSource.DATASOURCE_REFERENTIAL);
	}

	/**
	 * Add the model referential attribute using source-aware cleaning and
	 * confidence-ranked canonical election.
	 *
	 * @param value model candidate
	 * @param source evidence source for the candidate
	 */
	public void addModel(String value, ModelCandidateSource source) {

		String model = ProductModelCandidateHelper.cleanForStorage(value, source);

		if (StringUtils.isEmpty(model) || model.length() < MODEL_MIN_LENGTH) {
			pruneAkaModels();
			return;
		}
		// The model of the curated table competes with no other, and comes back when none is elected (GOU-5429).
		String curatedModel = forgetCuratedModel();
		String existing = ProductModelCandidateHelper.cleanForStorage(model());
		if (StringUtils.isNotEmpty(existing) && ProductModelCandidateHelper.isSiblingDrift(existing, model)
				&& !ProductModelCandidateHelper.isStrongSource(source)) {
			pruneAkaModels();
			return;
		}
		// Splitting on conventionnal suffixes (/ - .)
		String[] frags = model.split(MODEL_SPLITTER_REGEX);

		if (!model.equals(model())) {
			akaModels.add(model);
		}

		if (frags.length > 3) {
			logger.info("Found an alternative model : " + frags[0]);
			String fragmentModel = ProductModelCandidateHelper.cleanForStorage(frags[0]);
			if (StringUtils.isNotEmpty(fragmentModel)) {
				akaModels.add(fragmentModel);
			}
		}

		// Case ref attribute is already set, we keep as it and we remove the elected
		// one from alternativeModels
		if (StringUtils.isEmpty(existing) && StringUtils.isNotEmpty(model())) {
			attributes.getReferentielAttributes().remove(ReferentielKey.MODEL);
		}

		if (StringUtils.isEmpty(existing) || FORCE) {
			String elected = electCanonicalModel(model, source);
			if (null != elected) {
				attributes.getReferentielAttributes().put(ReferentielKey.MODEL, elected);
				akaModels.remove(elected);
			}
		} else {
			akaModels.remove(existing);
		}
		pruneAkaModels();
		adoptCuratedModel(curatedModel);
	}

	/**
	 * Sets the model identifier of the attached EPREL record as canonical model when the product has none and the
	 * storage rules of {@link #addModel(String, ModelCandidateSource)} reject it (GOU-4248): {@code C69}, {@code G6},
	 * {@code CONSTRUCTION 3 5G}, {@code 02428}. The value is cleaned by
	 * {@link ProductModelCandidateHelper#cleanEprelRecordModel(String)}; the global {@code MODEL_MIN_LENGTH} does not
	 * apply to it, and stays for every other source.
	 *
	 * <p>Nothing changes when the product already has a model, when the record names another GTIN (it was found by
	 * its model label, see {@link #isEprelGtinConflicting()}), or when the storage rules accept the identifier:
	 * {@link #addModel(String, ModelCandidateSource)} then decides. The value is never added as alternate model.</p>
	 *
	 * @return {@code true} when the canonical model was set
	 */
	public boolean adoptEprelRecordModel() {
		if (eprelDatas == null || StringUtils.isNotEmpty(model()) || isEprelGtinConflicting()) {
			return false;
		}
		String identifier = eprelDatas.getModelIdentifier();
		if (ProductModelCandidateHelper.cleanForStorage(identifier, ModelCandidateSource.EPREL) != null) {
			return false;
		}
		String model = ProductModelCandidateHelper.cleanEprelRecordModel(identifier);
		if (model == null) {
			return false;
		}
		attributes.getReferentielAttributes().put(ReferentielKey.MODEL, model);
		return true;
	}

	/**
	 * Removes the canonical model equal to the identifier of the attached EPREL record, as
	 * {@link #adoptEprelRecordModel()} writes it, and elects the best alternate model left, if any (GOU-5071).
	 *
	 * @return {@code true} when the canonical model was removed
	 */
	public boolean forgetEprelRecordModel() {
		if (eprelDatas == null || StringUtils.isEmpty(model()) || !model()
				.equals(ProductModelCandidateHelper.cleanEprelRecordModel(eprelDatas.getModelIdentifier()))) {
			return false;
		}
		attributes.getReferentielAttributes().remove(ReferentielKey.MODEL);
		String elected = electCanonicalModel(null, null);
		if (elected != null) {
			attributes.getReferentielAttributes().put(ReferentielKey.MODEL, elected);
			akaModels.remove(elected);
		}
		return true;
	}

	/**
	 * Sets a laptop family ({@code ThinkPad T14 Gen 3}) as canonical model of a product left without model by the
	 * model rules (GOU-4688), and marks it with {@link #MODEL_FAMILY_CODE}. The family is not a reference: it is never
	 * added as alternate model, and {@link #forgetModelFamily()} removes it before the next model election. Nothing
	 * changes when the product has a model, or when the value is blank, a technical token or a category word.
	 *
	 * @param family readable family, may be {@code null}
	 * @return {@code true} when the canonical model was set
	 */
	public boolean adoptModelFamily(String family) {
		if (StringUtils.isNotEmpty(model()) || StringUtils.isBlank(family)
				|| ProductModelCandidateHelper.isTechnicalSpecToken(family)
				|| ProductModelCandidateHelper.isCategoryOrShopName(family)) {
			return false;
		}
		String model = family.strip();
		attributes.getReferentielAttributes().put(ReferentielKey.MODEL, model);
		datasourceCodes.put(MODEL_FAMILY_CODE, (long) model.hashCode());
		return true;
	}

	/**
	 * Removes the model {@link #adoptModelFamily(String)} wrote (GOU-4688), so that a reference found since, or still
	 * held as alternate model, takes its place: the best alternate model left, if any, is elected, as in
	 * {@link #forgetTechnicalModel()}. A family that another model replaced is only dropped from the alternate models.
	 *
	 * @return {@code true} when a family was marked
	 */
	public boolean forgetModelFamily() {
		Long code = datasourceCodes.remove(MODEL_FAMILY_CODE);
		if (code == null) {
			return false;
		}
		akaModels.removeIf(candidate -> candidate.hashCode() == code);
		String stored = model();
		if (stored == null || stored.hashCode() != code) {
			return true;
		}
		attributes.getReferentielAttributes().remove(ReferentielKey.MODEL);
		pruneAkaModels();
		String elected = electCanonicalModel(null, ModelCandidateSource.DATASOURCE_REFERENTIAL);
		if (elected != null) {
			attributes.getReferentielAttributes().put(ReferentielKey.MODEL, elected);
			akaModels.remove(elected);
		}
		return true;
	}

	/**
	 * Sets the verified model of a curated EPREL table entry as canonical model of a product without model (GOU-5429),
	 * and marks it with {@link #CURATED_MODEL_CODE}. The value is shown, it proves nothing: {@link #provenModel()}
	 * leaves it out, it is never added as alternate model, and {@link #forgetCuratedModel()} removes it with the table
	 * match. Nothing changes when the product has a model or when
	 * {@link ProductModelCandidateHelper#cleanEprelRecordModel(String)} refuses the value.
	 *
	 * @param displayModel model of the table entry, may be {@code null}
	 * @return {@code true} when the canonical model was set
	 */
	public boolean adoptCuratedModel(String displayModel) {
		String model = ProductModelCandidateHelper.cleanEprelRecordModel(displayModel);
		if (model == null || StringUtils.isNotEmpty(model())) {
			return false;
		}
		attributes.getReferentielAttributes().put(ReferentielKey.MODEL, model);
		datasourceCodes.put(CURATED_MODEL_CODE, (long) model.hashCode());
		return true;
	}

	/**
	 * Removes the model {@link #adoptCuratedModel(String)} wrote (GOU-5429) and its mark; the best alternate model, if
	 * any, takes its place. A model another source wrote since is kept.
	 *
	 * @return the model removed, to be adopted again while the table match stays; {@code null} when none was held
	 */
	public String forgetCuratedModel() {
		String curatedModel = provenModel() == null ? model() : null;
		datasourceCodes.remove(CURATED_MODEL_CODE);
		if (curatedModel == null) {
			return null;
		}
		attributes.getReferentielAttributes().remove(ReferentielKey.MODEL);
		String elected = electCanonicalModel(null, null);
		if (elected != null) {
			attributes.getReferentielAttributes().put(ReferentielKey.MODEL, elected);
			akaModels.remove(elected);
		}
		return curatedModel;
	}

	/**
	 * The canonical model as evidence for a matching rule (GOU-5429): the model of the product, unless the curated
	 * EPREL table gave it. That one is only shown: a rule reading it would find the record, or another source, again
	 * by itself, and the match could no longer be removed with its table entry.
	 *
	 * @return the canonical model, {@code null} when absent or given by the curated table
	 */
	public String provenModel() {
		String model = model();
		Long code = datasourceCodes.get(CURATED_MODEL_CODE);
		return code != null && model != null && model.hashCode() == code ? null : model;
	}

	/**
	 * Removes the brand EPREL alone gives (GOU-4195), see {@link #isBrandOnlyFromEprel()}: the alternate brand of the
	 * first other datasource, in name order, takes its place, if any. The aggregation offers the EPREL brand again
	 * as long as the product holds its record.
	 *
	 * @return {@code true} when the brand was removed
	 */
	public boolean forgetEprelBrand() {
		if (!isBrandOnlyFromEprel()) {
			return false;
		}
		attributes.getReferentielAttributes().remove(ReferentielKey.BRAND);
		akaBrands.keySet().removeIf(EPREL_DATASOURCE::equalsIgnoreCase);
		akaBrands.entrySet().stream()
				.filter(e -> StringUtils.isNotBlank(e.getValue()))
				.min(Map.Entry.comparingByKey())
				.ifPresent(e -> attributes.getReferentielAttributes().put(ReferentielKey.BRAND, e.getValue()));
		return true;
	}

	/**
	 * Removes a model candidate learned from a source that no longer proves it (GOU-4195): the alternate model of
	 * the same storage form, and the canonical model when equal, which is then elected again among the alternate
	 * models left. The model the curated table gives stays: only {@link #forgetCuratedModel()} removes it.
	 *
	 * @param value model candidate to remove
	 * @param source evidence source the candidate was added with
	 * @return {@code true} when a model was removed
	 */
	public boolean forgetModel(String value, ModelCandidateSource source) {
		String forgotten = ProductModelCandidateHelper.cleanForStorage(value, source);
		if (StringUtils.isEmpty(forgotten)) {
			return false;
		}
		boolean removed = akaModels.removeIf(candidate -> forgotten.equals(ProductModelCandidateHelper.cleanForStorage(candidate)));
		if (forgotten.equals(ProductModelCandidateHelper.cleanForStorage(provenModel()))) {
			attributes.getReferentielAttributes().remove(ReferentielKey.MODEL);
			String elected = electCanonicalModel(null, null);
			if (elected != null) {
				attributes.getReferentielAttributes().put(ReferentielKey.MODEL, elected);
				akaModels.remove(elected);
			}
			removed = true;
		}
		return removed;
	}

	/**
	 * Removes a canonical model that is a technical specification token (GOU-4316), see
	 * {@link ProductModelCandidateHelper#isTechnicalSpecToken(String)}: {@code DDR5-SDRAM}, {@code 802.11AX},
	 * {@code I5-6300U}. The alternate models are then pruned, which drops the technical ones, and the best alternate
	 * model left, if any, is elected; otherwise the product has no model. Nothing changes when the canonical model is
	 * not such a token: technical alternate models are then dropped by {@link #setAkaModels(Set)} and
	 * {@link #pruneAkaModels()}, which clean every alternate model with the storage rules.
	 *
	 * <p>The same applies to a canonical model that starts with a computer category word or is a shop name (GOU-4328),
	 * see {@link ProductModelCandidateHelper#isCategoryOrShopName(String)}: the reference that follows the category
	 * words ({@code T460} in {@code ORDINATEUR PORTABLE T460}) competes with the alternate models.</p>
	 *
	 * @return {@code true} when the canonical model was removed
	 */
	public boolean forgetTechnicalModel() {
		String stored = model();
		if (!ProductModelCandidateHelper.isTechnicalSpecToken(stored)
				&& !ProductModelCandidateHelper.isCategoryOrShopName(stored)) {
			return false;
		}
		attributes.getReferentielAttributes().remove(ReferentielKey.MODEL);
		pruneAkaModels();
		String reference = ProductModelCandidateHelper.cleanForStorage(stored);
		String elected = electCanonicalModel(reference, ModelCandidateSource.DATASOURCE_REFERENTIAL);
		if (elected != null) {
			attributes.getReferentielAttributes().put(ReferentielKey.MODEL, elected);
			akaModels.remove(elected);
		}
		return true;
	}

	/**
	 * Removes the canonical model, every alternate model and the marks of {@link #adoptModelFamily(String)} and
	 * {@link #adoptCuratedModel(String)}, without electing another model: for a brand that publishes no model reference
	 * (GOU-5187), an alternate model is another fragment of the same titles.
	 *
	 * @return {@code true} when a canonical or alternate model was removed
	 */
	public boolean forgetAllModels() {
		datasourceCodes.remove(MODEL_FAMILY_CODE);
		datasourceCodes.remove(CURATED_MODEL_CODE);
		boolean removed = attributes.getReferentielAttributes().remove(ReferentielKey.MODEL) != null
				|| !akaModels.isEmpty();
		akaModels = new HashSet<>();
		return removed;
	}

	private String electCanonicalModel(String latestModel, ModelCandidateSource latestSource) {
		Map<String, ModelCandidateSource> candidates = new HashMap<>();
		String existing = model();
		if (StringUtils.isNotBlank(existing)) {
			candidates.put(existing, ModelCandidateSource.DATASOURCE_REFERENTIAL);
		}
		if (akaModels != null) {
			akaModels.forEach(candidate -> candidates.put(candidate, ModelCandidateSource.DATASOURCE_REFERENTIAL));
		}
		if (StringUtils.isNotBlank(latestModel)) {
			candidates.put(latestModel, latestSource);
		}
		return ProductModelCandidateHelper.electCanonicalModel(candidates).orElse(null);
	}

	/**
	 * Removes weak or duplicate alternate model candidates from this product.
	 */
	public void pruneAkaModels() {
		String canonicalModel = ProductModelCandidateHelper.cleanForStorage(model());
		Set<String> cleanedModels = ProductModelCandidateHelper.cleanForStorage(akaModels).stream()
				.filter(candidate -> !candidate.equals(canonicalModel))
				.filter(candidate -> canonicalModel == null || !ProductModelCandidateHelper.isSiblingDrift(candidate, canonicalModel))
				.collect(Collectors.toCollection(LinkedHashSet::new));
		akaModels = new LinkedHashSet<>(cleanedModels);
	}

	/**
	 * Add the brand referentiel attribute, applying some sanitisation mechanism
	 *
	 * @param value
	 */
	public void addBrand(String datasource, String value, Set<String> brandExclusions, Map<String, String> brandsMappings) {

		if (StringUtils.isEmpty(value)) {
			return;
		}

		String brand = normalizeBrand(value);

		if (isExcludedBrand(brand, brandExclusions)) {
			logger.info("Excluding brand {}", brand);
			return;
		}

		if (null != brandsMappings) {
			String replacement = brandsMappings.get(brand);
			if (null != replacement) {
				String original = brand;
				brand = replacement;
				logger.info("replacing brand {} with {}", original, replacement);
			}
		}

		if (StringUtils.isEmpty(brand())) {
			attributes.addReferentielAttribute(ReferentielKey.BRAND, brand);
		} else if (null != datasource) {
			// A null datasource means "elect this as the referentiel brand"; once a more
			// trusted source has taken that slot the candidate has no key to be filed
			// under, and a null key would not survive serialization.
			if (!akaBrands.values().contains(brand)) {
				akaBrands.put(datasource, brand);
			}

		}
	}

	/**
	 * Tells whether a brand is in an exclusion list. Both sides are compared after the normalisation applied by
	 * {@link #addBrand(String, String, Set, Map)} (spaces, accents, case), so that a configured entry such as
	 * {@code ManoMano FR} excludes the stored {@code MANOMANO FR}.
	 *
	 * @param brand           brand to check, raw or already normalised
	 * @param brandExclusions excluded brands, may be {@code null}
	 * @return {@code true} when the brand is excluded
	 */
	public static boolean isExcludedBrand(String brand, Set<String> brandExclusions) {
		if (StringUtils.isBlank(brand) || brandExclusions == null || brandExclusions.isEmpty()) {
			return false;
		}
		String normalized = normalizeBrand(brand);
		return brandExclusions.stream().filter(StringUtils::isNotBlank).map(Product::normalizeBrand)
				.anyMatch(normalized::equals);
	}

	/**
	 * Normalises a brand as it is stored: single spaces, no accent, upper case.
	 *
	 * @param value raw brand
	 * @return the normalised brand
	 */
	public static String normalizeBrand(String value) {
		return StringUtils.stripAccents(StringUtils.normalizeSpace(value)).toUpperCase();
	}

	/**
	 *
	 * @return the shortest model name
	 */
	public String shortestModel() {
		Set<String> names = new LinkedHashSet<>();
		names.add(model());
		names.addAll(akaModels);
		if (names.size() == 0) {
			return null;
		} else {
			Map<String, ModelCandidateSource> candidates = names.stream()
					.filter(Objects::nonNull)
					.collect(Collectors.toMap(candidate -> candidate, candidate -> ModelCandidateSource.DATASOURCE_REFERENTIAL,
							(left, right) -> left, LinkedHashMap::new));
			return ProductModelCandidateHelper.electCanonicalModel(candidates)
					.orElseGet(() -> names.stream().filter(Objects::nonNull).min(Comparator.comparingInt(String::length)).orElse(null));
		}
	}

	//////////////////////////////////////////
	// Getters / Setters
	//////////////////////////////////////////

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getVertical() {
		return vertical;
	}

	public void setVertical(String vertical) {
		this.vertical = vertical;
	}

	public ProductNature getNature() {
		return nature;
	}

	public void setNature(ProductNature nature) {
		this.nature = nature;
	}

	public long getCreationDate() {
		return creationDate;
	}

	public void setCreationDate(long creationDate) {
		this.creationDate = creationDate;
	}

	public long getLastChange() {
		return lastChange;
	}

	public void setLastChange(long lastChange) {
		this.lastChange = lastChange;
	}

	public ProductTexts getNames() {
		return names;
	}

	public void setNames(ProductTexts names) {
		this.names = names;
	}

	public ProductAttributes getAttributes() {
		return attributes;
	}

	public void setAttributes(ProductAttributes attributes) {
		this.attributes = attributes;
	}

	public AggregatedPrices getPrice() {
		return price;
	}

	public void setPrice(AggregatedPrices price) {
		this.price = price;
	}

	public Set<Resource> getResources() {
		return resources;
	}

	public void setResources(Set<Resource> resources) {
		this.resources = resources;
		invalidateImageCache();
	}

	public EcoScoreRanking getRanking() {
		return ranking;
	}

	public void setRanking(EcoScoreRanking ranking) {
		this.ranking = ranking;
	}

	public ImpactScoreMeta getImpactScoreMeta() {
		return impactScoreMeta;
	}

	public void setImpactScoreMeta(ImpactScoreMeta impactScoreMeta) {
		this.impactScoreMeta = impactScoreMeta;
	}

	public ProductDuplicateGroup getDuplicateGroup() {
		return duplicateGroup;
	}

	public void setDuplicateGroup(ProductDuplicateGroup duplicateGroup) {
		this.duplicateGroup = duplicateGroup;
	}

	public ProductModelGroup getModelGroup() {
		return modelGroup;
	}

	public void setModelGroup(ProductModelGroup modelGroup) {
		this.modelGroup = modelGroup;
	}

	public GtinInfo getGtinInfos() {
		return gtinInfos;
	}

	public void setGtinInfos(GtinInfo gtinInfos) {
		this.gtinInfos = gtinInfos;
	}

	public Set<String> getDatasourceCategories() {
		return datasourceCategories;
	}

	public void setDatasourceCategories(Set<String> datasourceCategories) {
		this.datasourceCategories = datasourceCategories;
	}

	public Map<String, Score> getScores() {
		return scores;
	}

	public void setScores(Map<String, Score> scores) {
		this.scores = scores;
	}

	public Integer getOffersCount() {
		return offersCount;
	}

	public void setOffersCount(Integer offersCount) {
		this.offersCount = offersCount;
	}

	private void invalidateImageCache() {
		cachedImages = null;
		cachedImagesSignature = 0;
	}

	private boolean isSupportedImageResource(Resource resource) {
		if (resource == null || StringUtils.isBlank(resource.getUrl())) {
			return false;
		}
		String url = resource.getUrl().toLowerCase(Locale.ROOT);
		int dotIndex = url.lastIndexOf('.');
		if (dotIndex < 0 || dotIndex == url.length() - 1) {
			return false;
		}
		String extension = url.substring(dotIndex + 1);
		return IMAGE_EXTENSIONS.contains(extension);
	}

	private static Set<String> loadImageExtensions() {
		String configured = System.getProperty(IMAGE_EXTENSIONS_PROPERTY);
		if (StringUtils.isBlank(configured)) {
			return DEFAULT_IMAGE_EXTENSIONS;
		}
		return Arrays.stream(configured.split(","))
				.map(String::trim)
				.filter(StringUtils::isNotBlank)
				.map(String::toLowerCase)
				.collect(Collectors.toSet());
	}

	public Integer getGoogleTaxonomyId() {
		return googleTaxonomyId;
	}

	public void setGoogleTaxonomyId(Integer googleTaxonomyId) {
		this.googleTaxonomyId = googleTaxonomyId;
	}

	public ExternalIds getExternalIds() {
		return externalIds;
	}

	public void setExternalIds(ExternalIds externalId) {
		this.externalIds = externalId;
	}

	public String getCoverImagePath() {
		return coverImagePath;
	}

	public void setCoverImagePath(String coverImagePath) {
		this.coverImagePath = coverImagePath;
		invalidateImageCache();
	}

	public boolean isExcluded() {
		return excluded;
	}

	public void setExcluded(boolean excluded) {
		this.excluded = excluded;
	}

	public Set<String> getOfferNames() {
		return offerNames;
	}

	/**
	 * Sets the offer names, keeping insertion order (oldest first, most recently seen last).
	 */
	public void setOfferNames(Set<String> offerNames) {
		this.offerNames = offerNames == null ? null : new LinkedHashSet<>(offerNames);
	}

	public Map<String, String> getCategoriesByDatasources() {
		return categoriesByDatasources;
	}

	public void setCategoriesByDatasources(Map<String, String> categoriesByDatasources) {
		this.categoriesByDatasources = categoriesByDatasources;
	}

	/**
	 * Recompute {@link #sources} from {@link #datasourceCodes}, without the {@link #TECHNICAL_DATASOURCE_CODES}.
	 * Called by the product repository before each full write.
	 */
	public void refreshSources() {
		Set<String> computed = new TreeSet<>();
		if (datasourceCodes != null) {
			datasourceCodes.keySet().stream().filter(k -> k != null && !TECHNICAL_DATASOURCE_CODES.contains(k))
					.forEach(computed::add);
		}
		this.sources = computed;
	}

	public Set<String> getSources() {
		return sources;
	}

	public void setSources(Set<String> sources) {
		this.sources = sources;
	}

	public Map<String, SourceAttribution> getSourceAttributions() {
		return sourceAttributions;
	}

	public void setSourceAttributions(Map<String, SourceAttribution> sourceAttributions) {
		this.sourceAttributions = sourceAttributions;
	}

	public Map<String, Long> getDatasourceCodes() {
		return datasourceCodes;
	}

	public void setDatasourceCodes(Map<String, Long> datasourceCodes) {
		this.datasourceCodes = datasourceCodes;
	}

	public Map<String, String> getAkaBrands() {
		return akaBrands;
	}

	public void setAkaBrands(Map<String, String> akaBrands) {
		this.akaBrands = akaBrands;
	}

	public Set<String> getAkaModels() {
		return akaModels;
	}

	public void setAkaModels(Set<String> akaModels) {
		this.akaModels = new HashSet<>(ProductModelCandidateHelper.cleanForStorage(akaModels));
		pruneAkaModels();
	}

	public Set<String> getExcludedCauses() {
		return excludedCauses;
	}

	public void setExcludedCauses(Set<String> excludedCauses) {
		this.excludedCauses = excludedCauses;
	}

	public EprelProduct getEprelDatas() {
		return eprelDatas;
	}

	public float[] getEmbedding() {
		return embedding;
	}

	public void setEmbedding(float[] embedding) {
		this.embedding = embedding;
	}

	public ProductSourceUrls getSourceUrls() {
		if (sourceUrls == null) {
			sourceUrls = new ProductSourceUrls();
		}
		return sourceUrls;
	}

	public void setSourceUrls(ProductSourceUrls sourceUrls) {
		this.sourceUrls = sourceUrls == null ? new ProductSourceUrls() : sourceUrls;
	}

	public void setEprelDatas(EprelProduct eprelDatas) {
		this.eprelDatas = eprelDatas;
	}

	public long getEmbeddingTextHash() {
		return embeddingTextHash;
	}

	public void setEmbeddingTextHash(long embeddingTextHash) {
		this.embeddingTextHash = embeddingTextHash;
	}

}
