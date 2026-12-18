package org.open4goods.api.services.aggregation.services.batch.scores;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.model.ServiceBarometerEdition;
import org.open4goods.brand.model.ServiceBarometerFamily;
import org.open4goods.brand.model.ServiceBarometerRating;
import org.open4goods.brand.model.ServiceBarometerRouting;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;

/**
 * Value of the {@code BRAND_RELIABILITY} criterion of a product (GOU-4405): the reliability note (0-200) of its
 * commercial brand in the Fnac Darty Baromètre SAV, for the barometer family of its vertical (study GOU-3874,
 * sections 3 to 5, decided by the owner on 07/12). Only the reliability note, read from the brand referential: never
 * derived from the ImpactScore.
 *
 * <p>No value, never 0 nor an average, when:
 * <ul>
 * <li>the product {@code BRAND} is not a reviewed brand or synonym of the referential, is a {@code publisherBrands} of
 * an edition (Proline) or one of the excluded brands;</li>
 * <li>no family of the edition in force covers the vertical, or several do and their {@code routing} does not pick
 * exactly one (attribute absent, unknown value, a value routed to two families); among several families, one
 * without {@code routing} receives no product;</li>
 * <li>the brand has no reliability note for that family in that edition;</li>
 * <li>no edition is in force: the last published edition, until the next one, {@value #VALIDITY_MONTHS} months at
 * most after its {@code publishedAt}.</li>
 * </ul>
 *
 * <p>Built for one run: the edition in force and the excluded brands are resolved once.
 */
public class BrandReliabilityResolver {

	/** An edition is valid at most this many months after its publication. */
	static final int VALIDITY_MONTHS = 24;

	private final BrandService brandService;
	private final Optional<ServiceBarometerEdition> edition;
	/** Canonical names of the excluded brands. */
	private final Set<String> excludedBrands;

	/**
	 * @param brandService   the brand referential
	 * @param excludedBrands own brands of Fnac Darty, resolved through the referential synonyms, excluded on top of
	 *                       the {@code publisherBrands} of the editions
	 * @param today          date of the run, which sets the edition in force
	 */
	public BrandReliabilityResolver(BrandService brandService, Collection<String> excludedBrands, LocalDate today) {
		this.brandService = brandService;
		this.edition = editionInForce(brandService.getReferential().getServiceBarometerEditions(), today);
		this.excludedBrands = excludedBrands.stream()
				.map(name -> brandService.reviewedCanonicalName(name).orElse(brandService.sanitizeBrand(name)))
				.collect(Collectors.toUnmodifiableSet());
	}

	/**
	 * @param product    the product, whose {@code BRAND} and indexed routing attribute are read
	 * @param verticalId the vertical of the product
	 * @return the note with its source, or the reason why the product has none
	 */
	public BrandReliability resolve(Product product, String verticalId) {
		if (edition.isEmpty()) {
			return BrandReliability.none("no edition in force");
		}
		Optional<String> brand = brandService.reviewedCanonicalName(product.brand());
		if (brand.isEmpty()) {
			return BrandReliability.none("unknown brand");
		}
		if (excludedBrands.contains(brand.get()) || brandService.isServiceBarometerPublisherBrand(brand.get())) {
			return BrandReliability.none("excluded brand");
		}
		Optional<ServiceBarometerFamily> family = family(edition.get(), verticalId, product);
		if (family.isEmpty()) {
			return BrandReliability.none("no family");
		}
		List<ServiceBarometerRating> ratings = brandService.serviceBarometer(brand.get()).stream()
				.filter(rating -> edition.get().getEdition().equalsIgnoreCase(rating.getEdition()))
				.filter(rating -> family.get().getFamily().equalsIgnoreCase(rating.getFamily()))
				.filter(rating -> rating.getReliability() != null)
				.toList();
		// Two different notes for the same brand and family: a referential error, no value rather than a choice
		if (ratings.stream().map(ServiceBarometerRating::getReliability).distinct().count() != 1) {
			return BrandReliability.none(ratings.isEmpty() ? "no note" : "conflicting notes");
		}
		return new BrandReliability(BrandReliability.VALUED, edition.get(), family.get(), ratings.getFirst());
	}

	/**
	 * Edition in force on a date: the last one published on or before it, if published at most
	 * {@value #VALIDITY_MONTHS} months before. A later edition replaces an earlier one entirely, even for a brand or a
	 * family it no longer rates. An edition without id or readable {@code publishedAt} is ignored.
	 *
	 * @param editions the editions of the referential
	 * @param today    the date of the run
	 * @return the edition in force, empty when none is
	 */
	static Optional<ServiceBarometerEdition> editionInForce(List<ServiceBarometerEdition> editions, LocalDate today) {
		ServiceBarometerEdition last = null;
		LocalDate lastPublished = null;
		for (ServiceBarometerEdition candidate : editions) {
			LocalDate published = publishedAt(candidate);
			if (published != null && !published.isAfter(today) && StringUtils.isNotBlank(candidate.getEdition())
					&& (lastPublished == null || published.isAfter(lastPublished))) {
				last = candidate;
				lastPublished = published;
			}
		}
		if (last == null || today.isAfter(lastPublished.plusMonths(VALIDITY_MONTHS))) {
			return Optional.empty();
		}
		return Optional.of(last);
	}

	/**
	 * Family of the edition that rates a product of the vertical: the only family covering the vertical, unless its
	 * {@code routing} excludes the product; with several families, the only one whose {@code routing} matches the
	 * product. Among several families, one without {@code routing} receives no product and does not block the routed
	 * ones: the referential routes some families of a vertical only (contract of brands-company-mapping, GOU-4428).
	 *
	 * @param edition    the edition in force
	 * @param verticalId the vertical of the product
	 * @param product    the product, whose indexed attributes are read for the routing
	 * @return the family, empty when none or several match
	 */
	static Optional<ServiceBarometerFamily> family(ServiceBarometerEdition edition, String verticalId,
			Product product) {
		List<ServiceBarometerFamily> covering = edition.getFamilies().stream()
				.filter(family -> family.getVerticalIds().contains(verticalId))
				.toList();
		if (covering.size() == 1 && covering.getFirst().getRouting() == null) {
			return Optional.of(covering.getFirst());
		}
		List<ServiceBarometerFamily> routed = covering.stream()
				.filter(family -> family.getRouting() != null && routes(family.getRouting(), product))
				.toList();
		return routed.size() == 1 ? Optional.of(routed.getFirst()) : Optional.empty();
	}

	private static boolean routes(ServiceBarometerRouting routing, Product product) {
		if (StringUtils.isBlank(routing.getAttribute())) {
			return false;
		}
		IndexedAttribute attribute = product.getAttributes().getIndexed().get(routing.getAttribute().trim());
		String value = attribute == null ? null : StringUtils.trimToNull(attribute.getValue());
		return value != null && routing.getValues().stream().anyMatch(expected -> value.equalsIgnoreCase(StringUtils.trim(expected)));
	}

	private static LocalDate publishedAt(ServiceBarometerEdition edition) {
		if (StringUtils.isBlank(edition.getPublishedAt())) {
			return null;
		}
		try {
			return LocalDate.parse(edition.getPublishedAt().trim());
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	/**
	 * Outcome for one product.
	 *
	 * @param outcome {@value #VALUED}, or the reason why the product has no value
	 * @param edition the edition in force, {@code null} without value
	 * @param family  the family of the product, {@code null} without value
	 * @param rating  the note and its source, {@code null} without value
	 */
	public record BrandReliability(String outcome, ServiceBarometerEdition edition, ServiceBarometerFamily family,
			ServiceBarometerRating rating) {

		public static final String VALUED = "valued";

		static BrandReliability none(String reason) {
			return new BrandReliability(reason, null, null, null);
		}

		/**
		 * @return the reliability note (0-200), {@code null} when the product has none
		 */
		public Double value() {
			return rating == null ? null : rating.getReliability().doubleValue();
		}
	}
}
