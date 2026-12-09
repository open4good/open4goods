package org.open4goods.api.services.reference;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Coverage of the laptop registries on the laptops with an offer (P0-12, GOU-3861), computed without writing anything.
 * Linked products are counted with their link: a key alone links nothing.
 *
 * @param startedAt         start of the run
 * @param readMs            time spent reading the population
 * @param matchMs           time spent reading the registries and linking
 * @param productsRead      products of the {@code laptop} vertical read; none sets {@code error}
 * @param productsWithOffer of them, the population: {@code offersCount > 0}
 * @param pageReductions    pages read again with fewer products (Elasticsearch response buffer)
 * @param skippedProducts   products left out, each above the response buffer
 * @param keyOutcomes       population by outcome of the family key ({@code FAMILY}, {@code APPLE}...), {@code NO_BRAND}
 *                          without catalogue brand
 * @param linkedByAny       products linked by at least one registry
 * @param registries        by registry
 * @param brands            by brand: the brand of the rule that read the key, else the catalogue brand; most products
 *                          first
 * @param error             why the report is not usable, {@code null} when complete
 */
public record LaptopCoverageReport(Instant startedAt, long readMs, long matchMs, long productsRead,
		long productsWithOffer, long pageReductions, long skippedProducts, Map<String, Long> keyOutcomes,
		long linkedByAny, List<RegistryCoverage> registries, List<BrandCoverage> brands, String error) {

	/**
	 * @param startedAt start of the run
	 * @param error     what stopped it
	 * @return a report with no count
	 */
	static LaptopCoverageReport failed(Instant startedAt, String error) {
		return new LaptopCoverageReport(startedAt, 0, 0, 0, 0, 0, 0, Map.of(), 0, List.of(), List.of(), error);
	}

	/**
	 * @param registry         the registry
	 * @param present          whether its file was found; an absent registry has no other count
	 * @param rows             rows of the file
	 * @param records          laptop records
	 * @param duplicates       laptop rows left out, their identifier already read
	 * @param withoutValue     records without value, not linked
	 * @param linkingRecords   records that link at least one product
	 * @param ambiguousRecords records whose model values name several families
	 * @param linkedProducts   products linked by at least one record, conflicts included
	 * @param conflictProducts products linked by records of different values, which would get no value
	 * @param sample           up to 20 links drawn at random (seeded), for a manual check
	 */
	public record RegistryCoverage(LaptopRegistry registry, boolean present, long rows, long records, long duplicates,
			long withoutValue, long linkingRecords, long ambiguousRecords, long linkedProducts, long conflictProducts,
			List<Link> sample) {
	}

	/**
	 * @param brand          brand
	 * @param products       products of the population
	 * @param withKey        products with a family key
	 * @param ambiguousKeys  products whose texts name families that are not compatible
	 * @param linkedByAny    products linked by at least one registry
	 * @param keyWithoutLink products with a key that no registry links
	 * @param byRegistry     by registry whose file is present
	 */
	public record BrandCoverage(String brand, long products, long withKey, long ambiguousKeys, long linkedByAny,
			long keyWithoutLink, Map<LaptopRegistry, RegistryCounts> byRegistry) {
	}

	/**
	 * @param linked           products of the brand linked by the registry, conflicts included
	 * @param conflicts        of them, products linked by records of different values
	 * @param ambiguousRecords records of the brand whose model values name several families
	 * @param keyWithoutLink   products of the brand with a key that the registry does not link
	 */
	public record RegistryCounts(long linked, long conflicts, long ambiguousRecords, long keyWithoutLink) {
	}

	/**
	 * A record and a product it links, without registry value: the sample serves to check the link only. An EPEAT link
	 * keeps the record identifier alone (GOU-4106), to be checked on the registry site.
	 *
	 * @param recordId      identifier of the record
	 * @param recordModels  its model values, {@code null} for EPEAT
	 * @param recordFamily  its family key, {@code null} for EPEAT
	 * @param gtin          the product
	 * @param productFamily family key of the product, {@code null} for EPEAT
	 * @param title         an offer title of the product, else its model
	 */
	public record Link(String recordId, String recordModels, String recordFamily, String gtin, String productFamily,
			String title) {
	}
}
