package org.open4goods.api.services.brandsites;

import java.net.URI;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.PageOutcome;
import org.open4goods.services.brandsites.model.PageRow;
import org.open4goods.services.brandsites.service.BrandSite;
import org.open4goods.services.brandsites.service.BrandSiteStore;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.ReferenceDatasetProvider;
import org.open4goods.verticals.SourceClassResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The stored pages of one brand site as a reference source (ADR 0028, section 5): source {@code brand-<brand>}, values
 * under the datasource name {@code manufacturer} shared by every brand, records {@code <brand>:<reference>}. It reads
 * the store only, never the site, and one class serves every brand of {@code brand-sites/*.yml}.
 * <p>
 * Only the listed labels are emitted, and only for a key the vertical of the page has. A keyed value is kept when the
 * parser of its attribute reads it, inside the bounds of the vertical or the range of the brand file (section 6).
 */
public class BrandSiteReferenceProvider implements ReferenceDatasetProvider {

	private static final Logger LOGGER = LoggerFactory.getLogger(BrandSiteReferenceProvider.class);

	/** Rejection of a page whose labels give no value, and which has no image to give. */
	static final String REJECTED_NO_VALUE = "NO_VALUE";

	/** Rejection of a value that the attribute parser cannot read, or outside the bounds of the vertical. */
	static final String REJECTED_UNREADABLE = "UNREADABLE_VALUE";

	/** Rejection of a value outside the range of the brand file. */
	static final String REJECTED_OUT_OF_RANGE = "OUT_OF_RANGE";

	/** Outcomes whose values stay on the products: a page removed by the brand says nothing against them. */
	private static final Set<PageOutcome> PROJECTED_OUTCOMES = EnumSet.of(PageOutcome.PRODUCT, PageOutcome.GONE);

	private final String brand;
	private final List<BrandSite> sites;
	private final BrandSiteStore store;
	private final Function<String, VerticalConfig> verticals;
	private final AttributeRealtimeAggregationService attributes;
	private final Predicate<String> imageReady;

	/**
	 * @param brand      brand identifier of {@code brand-sites/<brand>.yml}
	 * @param sites      its sites
	 * @param store      the store of the pages read
	 * @param verticals  vertical configuration by identifier, {@code null} for an unknown one
	 * @param attributes parser of the attribute values
	 * @param imageReady tells whether an image address can go to a product: the brand is projected with its images and
	 *                   the file is in the image cache
	 */
	public BrandSiteReferenceProvider(String brand, List<BrandSite> sites, BrandSiteStore store,
			Function<String, VerticalConfig> verticals, AttributeRealtimeAggregationService attributes,
			Predicate<String> imageReady) {
		this.brand = brand;
		this.sites = sites;
		this.store = store;
		this.verticals = verticals;
		this.attributes = attributes;
		this.imageReady = imageReady;
	}

	/** @return the source of a brand, {@code reference-datasets.brand-<brand>} */
	static String sourceId(String brand) {
		return "brand-" + brand;
	}

	/** @return the record of a page, also in the snapshot of the source */
	static String recordId(String brand, String reference) {
		return brand + ":" + reference;
	}

	@Override
	public String id() {
		return sourceId(brand);
	}

	@Override
	public String datasourceName() {
		return SourceClassResolver.MANUFACTURER_DATASOURCE;
	}

	@Override
	public boolean owns(String sourceRecordId) {
		return StringUtils.startsWith(sourceRecordId, brand + ":");
	}

	@Override
	public boolean retractsWhenDisabled() {
		return true;
	}

	@Override
	public boolean emitsImages() {
		return true;
	}

	/** @return nothing: the sites are read by {@link BrandSiteSessionService}, at their own pace */
	@Override
	public List<URI> resolveDownloadUrls() {
		return List.of();
	}

	@Override
	public Stream<ReferenceRecord> read(Path source, ReferenceImportReport report) {
		return store.pages(brand, reference -> report.unreadable(recordId(brand, reference)))
				.filter(page -> PROJECTED_OUTCOMES.contains(page.outcome()) && StringUtils.isNotBlank(page.gtin()))
				.sorted(Comparator.comparing(BrandPageRecord::reference))
				.map(page -> record(page, report)).filter(Objects::nonNull);
	}

	private ReferenceRecord record(BrandPageRecord page, ReferenceImportReport report) {
		report.lineRead();
		BrandSite site = sites.stream().filter(s -> s.reference(page.url()).isPresent()).findFirst().orElse(null);
		Map<String, String> values = values(page, site, report);
		// Only the images already in the cache: the image completion of the batch must find them there
		List<String> images = site == null ? List.of() : site.images(page.images()).stream().filter(imageReady).toList();
		if (values.isEmpty() && images.isEmpty()) {
			report.reject(REJECTED_NO_VALUE);
			return null;
		}
		report.validGtin();
		return new ReferenceRecord(recordId(brand, page.reference()), Set.of(page.gtin()), brand, Set.of(page.reference()),
				page.vertical(), values, null, page.url(), null, RecordState.ACTIVE, page.readAt(), images);
	}

	/**
	 * The values of the listed labels, by catalogue key or display name. Between two labels of one key, the first
	 * readable one in the YAML order wins; between two rows of one label, the first readable one of the page.
	 */
	private Map<String, String> values(BrandPageRecord page, BrandSite site, ReferenceImportReport report) {
		VerticalConfig vertical = page.vertical() == null ? null : verticals.apply(page.vertical());
		Map<String, String> values = new LinkedHashMap<>();
		if (vertical == null || site == null || page.rows() == null) {
			return values;
		}
		List<PageRow> rows = page.rows().stream().sorted(Comparator.comparingInt(row -> site.rank(row.label()))).toList();
		for (PageRow row : rows) {
			Optional<String> target = site.target(row.label());
			if (target.isEmpty() || StringUtils.isBlank(row.value()) || values.containsKey(target.get())) {
				continue;
			}
			String name = target.get();
			if (site.isKey(name)) {
				AttributeConfig config = vertical.getAttributesConfig().getAttributeConfigByKey(name);
				// The page of another category than the one of the key: the raw key would show on the product
				if (config == null) {
					continue;
				}
				String rejection = rejection(row.value(), config, vertical, site);
				if (rejection != null) {
					LOGGER.debug("{}:{} {} '{}' not projected: {}", brand, page.reference(), name, row.value(), rejection);
					report.reject(rejection);
					continue;
				}
			}
			values.put(name, row.value());
		}
		return values;
	}

	/** @return why a value is left out, {@code null} when it is kept */
	private String rejection(String value, AttributeConfig config, VerticalConfig vertical, BrandSite site) {
		String parsed;
		try {
			parsed = attributes.parseValue(value, config.getKey(), config, vertical);
		} catch (ValidationException e) {
			return REJECTED_UNREADABLE;
		}
		if (StringUtils.isBlank(parsed)) {
			return REJECTED_UNREADABLE;
		}
		// A numeric attribute that parsed is a plain number (sanitizeNumericValue)
		return config.getFilteringType() == AttributeType.NUMERIC && site.range(config.getKey())
				.filter(range -> !range.contains(Double.parseDouble(parsed))).isPresent() ? REJECTED_OUT_OF_RANGE : null;
	}
}
