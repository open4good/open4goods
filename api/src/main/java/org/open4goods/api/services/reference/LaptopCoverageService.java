package org.open4goods.api.services.reference;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.reference.LaptopCoverageReport.BrandCoverage;
import org.open4goods.api.services.reference.ModelFamilyResolution.Outcome;
import org.open4goods.api.services.reference.ReferenceMatcher.ProductFamily;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Coverage of the laptop registries (TCO Certified, ENERGY STAR, EPEAT) on the laptops with an offer, the report that
 * decides plans 14, 16 and 17 (P0-12, GOU-3861). Read only: the population is read by pages of {@value #PAGE_SIZE}
 * projected products ({@link ProductRepository#exportAllInVerticalsAdaptive}) and each product gets its family key
 * ({@link ReferenceMatcher#productFamily}). No product, snapshot or file is written; the last report stays in memory.
 * One run at a time, on its own thread.
 */
@Service
public class LaptopCoverageService {

	private static final Logger LOGGER = LoggerFactory.getLogger(LaptopCoverageService.class);

	/** Vertical of the population, hidden (GOU-3834): its batch classifies the stock of the laptop categories. */
	static final String VERTICAL = "laptop";

	/**
	 * Fields that {@link ReferenceMatcher#productFamily} reads, and {@code offersCount}. Proof against Elasticsearch:
	 * {@code ProductRepositoryAdaptiveExportIT}.
	 */
	static final String[] FIELDS = { "id", "offersCount", "attributes.referentielAttributes", "offerNames", "akaBrands",
			"eprelDatas.supplierOrTrademark" };

	/** Products per page of the population read. */
	static final int PAGE_SIZE = 500;

	private static final String NO_BRAND = "NO_BRAND";

	/**
	 * @param running whether a run is going on
	 * @param report  the last report, {@code null} before the first run
	 */
	public record Status(boolean running, LaptopCoverageReport report) {
	}

	private final ProductRepository repository;
	private final UnaryOperator<String> brandResolver;
	private final ReferenceMatcher matcher = new ReferenceMatcher();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "laptop-coverage");
		thread.setDaemon(true);
		return thread;
	});
	private final AtomicBoolean running = new AtomicBoolean();
	private volatile LaptopCoverageReport last;

	@Autowired
	public LaptopCoverageService(ProductRepository repository, BrandService brandService,
			VerticalsConfigService verticalsConfigService) {
		this(repository, brand -> ReferenceMatcher.brandResolver(brandService, aliases(verticalsConfigService)).apply(brand));
	}

	LaptopCoverageService(ProductRepository repository, UnaryOperator<String> brandResolver) {
		this.repository = repository;
		this.brandResolver = brandResolver;
	}

	private static Map<String, String> aliases(VerticalsConfigService verticalsConfigService) {
		VerticalConfig config = verticalsConfigService.getConfigById(VERTICAL);
		return config == null ? null : config.getBrandsAlias();
	}

	/**
	 * Starts a run on the report thread. Whatever stops it, an {@link Error} included, ends in the report's
	 * {@code error}.
	 *
	 * @return {@code false} when a run is going on
	 */
	public boolean submit() {
		if (!running.compareAndSet(false, true)) {
			return false;
		}
		Instant submittedAt = Instant.now();
		executor.submit(() -> {
			try {
				last = run();
			} catch (Throwable e) {
				LOGGER.error("Laptop coverage report failed", e);
				last = LaptopCoverageReport.failed(submittedAt, error(e));
			} finally {
				running.set(false);
			}
		});
		return true;
	}

	/** @return whether a run is going on, and the last report */
	public Status status() {
		return new Status(running.get(), last);
	}

	/** Runs the report in the calling thread. */
	LaptopCoverageReport run() {
		Run run = new Run();
		try {
			run.readPopulation();
			if (run.read == 0) {
				run.error = "No product read in the vertical " + VERTICAL
						+ ": no batch has classified it on this index, the report has no population";
			}
		} catch (RuntimeException e) {
			LOGGER.error("Laptop coverage report failed", e);
			run.error = error(e);
		}
		LaptopCoverageReport report = run.report();
		LOGGER.info("Laptop coverage: {} products read, {} with an offer, outcomes {}, read in {} ms, error {}",
				report.productsRead(), report.productsWithOffer(), report.keyOutcomes(), report.readMs(), report.error());
		return report;
	}

	private static String error(Throwable e) {
		return e.getClass().getSimpleName() + ": " + e.getMessage();
	}

	/** Counts of a brand. */
	private static final class Tally {
		long products;
		long withKey;
		long ambiguousKeys;
	}

	/** State of one run. */
	private final class Run {
		final Instant startedAt = Instant.now();
		final ExportReadReport readReport = new ExportReadReport();
		final Map<String, Long> outcomes = new TreeMap<>();
		final Map<String, Tally> brands = new HashMap<>();
		long read;
		long withOffer;
		long readMs;
		String error;

		void readPopulation() {
			long start = System.currentTimeMillis();
			try (Stream<Product> products = repository.exportAllInVerticalsAdaptive(List.of(VERTICAL), FIELDS,
					PAGE_SIZE, readReport)) {
				products.forEach(this::add);
			} finally {
				readMs = System.currentTimeMillis() - start;
			}
		}

		/** Counts a product with its family key outcome, under the brand of the rule that read it. */
		void add(Product product) {
			read++;
			if (product.getOffersCount() == null || product.getOffersCount() <= 0) {
				return;
			}
			withOffer++;
			ProductFamily family = matcher.productFamily(product, brandResolver);
			ModelFamilyResolution resolution = family.resolution();
			String brand = resolution == null ? NO_BRAND
					: StringUtils.defaultIfBlank(resolution.brand(),
							ModelFamilyResolver.normalize(brandResolver.apply(product.brand())));
			Tally tally = brands.computeIfAbsent(brand, key -> new Tally());
			tally.products++;
			outcomes.merge(resolution == null ? NO_BRAND : resolution.outcome().name(), 1L, Long::sum);
			if (family.entry() != null) {
				tally.withKey++;
			} else if (resolution != null && resolution.outcome() == Outcome.AMBIGUOUS) {
				tally.ambiguousKeys++;
			}
		}

		LaptopCoverageReport report() {
			List<BrandCoverage> rows = brands.entrySet().stream()
					.map(entry -> new BrandCoverage(entry.getKey(), entry.getValue().products, entry.getValue().withKey,
							entry.getValue().ambiguousKeys))
					.sorted(Comparator.comparingLong(BrandCoverage::products).reversed()
							.thenComparing(BrandCoverage::brand))
					.toList();
			return new LaptopCoverageReport(startedAt, readMs, read, withOffer, readReport.pageReductions(),
					readReport.skippedProducts(), outcomes, rows, error);
		}
	}
}
