package org.open4goods.api.services.reference;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Coverage of the laptop registries on the laptops with an offer (P0-12, GOU-3861), computed without writing anything.
 * This first part reads the population and its family keys by brand.
 *
 * @param startedAt         start of the run
 * @param readMs            time spent reading the population
 * @param productsRead      products of the {@code laptop} vertical read; none sets {@code error}
 * @param productsWithOffer of them, the population: {@code offersCount > 0}
 * @param pageReductions    pages read again with fewer products (Elasticsearch response buffer)
 * @param skippedProducts   products left out, each above the response buffer
 * @param keyOutcomes       population by outcome of the family key ({@code FAMILY}, {@code APPLE}...), {@code NO_BRAND}
 *                          without catalogue brand
 * @param brands            by brand: the brand of the rule that read the key, else the catalogue brand; most products
 *                          first
 * @param error             why the report is not usable, {@code null} when complete
 */
public record LaptopCoverageReport(Instant startedAt, long readMs, long productsRead, long productsWithOffer,
		long pageReductions, long skippedProducts, Map<String, Long> keyOutcomes, List<BrandCoverage> brands,
		String error) {

	/**
	 * @param startedAt start of the run
	 * @param error     what stopped it
	 * @return a report with no count
	 */
	static LaptopCoverageReport failed(Instant startedAt, String error) {
		return new LaptopCoverageReport(startedAt, 0, 0, 0, 0, 0, Map.of(), List.of(), error);
	}

	/**
	 * @param brand         brand
	 * @param products      products of the population
	 * @param withKey       products with a family key
	 * @param ambiguousKeys products whose texts name families that are not compatible
	 */
	public record BrandCoverage(String brand, long products, long withKey, long ambiguousKeys) {
	}
}
