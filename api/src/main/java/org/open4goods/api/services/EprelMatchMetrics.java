package org.open4goods.api.services;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;

/**
 * EPREL match rate per vertical, measured after each batch (GOU-1893).
 *
 * <p>The population is the products with a brand, a model and at least one offer (the ones EPREL can be searched
 * for). Among them, those carrying EPREL data are split into matched by GTIN (the EPREL GTIN equals the product
 * GTIN) and matched by brand and model (every other match). The rate and its variation since the previous batch of
 * the same vertical (kept in memory: the first batch after a restart has no variation) are logged on one line and
 * published as Micrometer gauges {@code eprel.match.*{vertical}} (actuator {@code /actuator/metrics}).
 */
public class EprelMatchMetrics {

	private static final Logger logger = LoggerFactory.getLogger(EprelMatchMetrics.class);

	/**
	 * Name of the logger of the brand equivalences accepted on an equal model (GOU-3280, GOU-3629). A child of this
	 * class's logger, it inherits its INFO level ({@code application.yml}) and the {@code eprel-match.log} appender of
	 * {@link org.open4goods.api.config.EprelMatchLogFile}: the lines are kept on beta and prod, where
	 * {@code org.open4goods} is at warn, without raising any other logger.
	 */
	public static final String BRAND_EQUIVALENCE_LOGGER = EprelMatchMetrics.class.getName() + ".brandEquivalence";

	/** Logger of the matches by a merchant reference and of its divergences (GOU-5915), written to the same file. */
	public static final String MERCHANT_REFERENCE_LOGGER = EprelMatchMetrics.class.getName() + ".merchantReference";

	/** Logger of the matches the final "+" guard refuses or replaces (GOU-5954), written to the same file. */
	public static final String PLUS_SIGN_LOGGER = EprelMatchMetrics.class.getName() + ".plusSign";

	/**
	 * Counts of one batch.
	 *
	 * @param eligible products with brand, model and offer
	 * @param byGtin eligible products matched by GTIN
	 * @param byModel eligible products matched by brand and model
	 * @param byTable matched products whose match comes from the curated table (GOU-4048), counted in byGtin or
	 *                byModel too
	 * @param byMerchant matched products whose match comes from a merchant reference (GOU-5915), counted in byGtin or
	 *                byModel too
	 */
	public record Result(int eligible, int byGtin, int byModel, int byTable, int byMerchant) {

		/** @return all matched products */
		public int matched() {
			return byGtin + byModel;
		}

		/** @return matched / eligible, 0 when nothing is eligible */
		public double rate() {
			return eligible == 0 ? 0.0 : matched() / (double) eligible;
		}
	}

	private final MeterRegistry meterRegistry;
	private final Map<String, Result> previous = new ConcurrentHashMap<>();
	private final Map<String, AtomicLong> gauges = new ConcurrentHashMap<>();

	/**
	 * @param meterRegistry optional registry, null to only log
	 */
	public EprelMatchMetrics(MeterRegistry meterRegistry) {
		this.meterRegistry = meterRegistry;
	}

	/**
	 * Measures, logs and publishes the match of a vertical.
	 *
	 * @param verticalId the vertical id
	 * @param products the products of the batch
	 * @return the counts
	 */
	public Result record(String verticalId, Collection<Product> products) {
		Result result = measure(products);
		Result before = previous.put(verticalId, result);
		String variation = before == null ? "n/a"
				: String.format("%+.2f", (result.rate() - before.rate()) * 100);
		logger.info("eprel_match vertical={} eligible={} matched={} byGtin={} byModel={} byTable={} byMerchant={} rate={}% variationPts={}",
				verticalId, result.eligible(), result.matched(), result.byGtin(), result.byModel(), result.byTable(),
				result.byMerchant(), String.format("%.2f", result.rate() * 100), variation);
		publish(verticalId, result, before);
		return result;
	}

	/**
	 * @param products the products to look at
	 * @return the counts
	 */
	static Result measure(Collection<Product> products) {
		int eligible = 0;
		int byGtin = 0;
		int byModel = 0;
		int byTable = 0;
		int byMerchant = 0;
		for (Product p : products) {
			if (p.getOffersCount() == null || p.getOffersCount() <= 0 || StringUtils.isBlank(p.brand())
					|| StringUtils.isBlank(p.model())) {
				continue;
			}
			eligible++;
			EprelProduct eprel = p.getEprelDatas();
			if (eprel == null || eprel.isWithdrawn()) {
				continue;
			}
			if (p.getDatasourceCodes().containsKey(Product.EPREL_CURATED_MATCH_CODE)) {
				byTable++;
			}
			if (p.getDatasourceCodes().containsKey(Product.EPREL_MERCHANT_REFERENCE_CODE)) {
				byMerchant++;
			}
			if (matchesGtin(p.gtin(), eprel)) {
				byGtin++;
			} else {
				byModel++;
			}
		}
		return new Result(eligible, byGtin, byModel, byTable, byMerchant);
	}

	private static boolean matchesGtin(String gtin, EprelProduct eprel) {
		Long numeric = numeric(gtin);
		return numeric != null && (numeric.equals(eprel.getNumericGtin()) || numeric.equals(numeric(eprel.getGtinIdentifier())));
	}

	private static Long numeric(String value) {
		if (StringUtils.isBlank(value) || !value.trim().chars().allMatch(Character::isDigit)) {
			return null;
		}
		try {
			return Long.valueOf(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void publish(String verticalId, Result r, Result before) {
		if (meterRegistry == null) {
			return;
		}
		set("eligible", verticalId, r.eligible());
		set("matched", verticalId, r.matched());
		set("matched.gtin", verticalId, r.byGtin());
		set("matched.model", verticalId, r.byModel());
		set("matched.table", verticalId, r.byTable());
		set("matched.merchant", verticalId, r.byMerchant());
		// rates are stored in basis points (1 % = 100) so a long gauge is enough
		set("rate.bp", verticalId, Math.round(r.rate() * 10_000));
		set("rate.variation.bp", verticalId, before == null ? 0 : Math.round((r.rate() - before.rate()) * 10_000));
	}

	private void set(String name, String verticalId, long value) {
		gauges.computeIfAbsent(name + "|" + verticalId, k -> {
			AtomicLong g = new AtomicLong();
			meterRegistry.gauge("eprel.match." + name, Tags.of("vertical", verticalId), g);
			return g;
		}).set(value);
	}
}
