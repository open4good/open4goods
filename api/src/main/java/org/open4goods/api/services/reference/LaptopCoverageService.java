package org.open4goods.api.services.reference;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.reference.LaptopCoverageReport.BrandCoverage;
import org.open4goods.api.services.reference.LaptopCoverageReport.Link;
import org.open4goods.api.services.reference.LaptopCoverageReport.RegistryCounts;
import org.open4goods.api.services.reference.LaptopCoverageReport.RegistryCoverage;
import org.open4goods.api.services.reference.ModelFamilyResolution.Outcome;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyEntry;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyPopulation;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyRecord;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyValues;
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
 * projected products ({@link ProductRepository#exportAllInVerticalsAdaptive}), the registries from their files in
 * {@link #folder()}; {@link ReferenceMatcher#matchFamilies} links them. No product, snapshot or file is written; the
 * last report stays in memory. One run at a time, on its own thread.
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

	/** Links drawn per registry for a manual check. */
	static final int SAMPLE_SIZE = 20;

	private static final long SAMPLE_SEED = 3861;

	private static final String NO_BRAND = "NO_BRAND";

	/**
	 * @param running whether a run is going on
	 * @param report  the last report, {@code null} before the first run
	 */
	public record Status(boolean running, LaptopCoverageReport report) {
	}

	private final ProductRepository repository;
	private final Supplier<UnaryOperator<String>> brandResolvers;
	private final Path folder;
	private final ReferenceMatcher matcher = new ReferenceMatcher();
	private final ModelFamilyResolver resolver = new ModelFamilyResolver();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "laptop-coverage");
		thread.setDaemon(true);
		return thread;
	});
	private final AtomicBoolean running = new AtomicBoolean();
	private volatile LaptopCoverageReport last;

	@Autowired
	public LaptopCoverageService(ProductRepository repository, BrandService brandService,
			VerticalsConfigService verticalsConfigService, ApiProperties apiProperties) {
		this(repository, () -> ReferenceMatcher.brandResolver(brandService, aliases(verticalsConfigService)),
				Path.of(apiProperties.getRootFolder(), "reference-datasets", "laptop-coverage"));
	}

	/**
	 * @param brandResolvers gives the brand resolution of a run, built once per run with the brand aliases of the
	 *                       vertical at that time
	 * @param folder         folder of the registry files
	 */
	LaptopCoverageService(ProductRepository repository, Supplier<UnaryOperator<String>> brandResolvers, Path folder) {
		this.repository = repository;
		this.brandResolvers = brandResolvers;
		this.folder = folder;
	}

	private static Map<String, String> aliases(VerticalsConfigService verticalsConfigService) {
		VerticalConfig config = verticalsConfigService.getConfigById(VERTICAL);
		return config == null ? null : config.getBrandsAlias();
	}

	/** @return the folder of the registry files, named by {@link LaptopRegistry#file()} */
	public Path folder() {
		return folder;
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
			} else {
				run.link();
			}
		} catch (RuntimeException e) {
			LOGGER.error("Laptop coverage report failed", e);
			run.error = error(e);
		}
		LaptopCoverageReport report = run.report();
		LOGGER.info("Laptop coverage: {} products read, {} with an offer, outcomes {}, {} linked by any registry{}, "
				+ "read in {} ms, linked in {} ms, error {}", report.productsRead(), report.productsWithOffer(),
				report.keyOutcomes(), report.linkedByAny(), report.registries().stream().map(r -> ", " + r.registry()
						+ " " + r.linkedProducts() + " linked by " + r.linkingRecords() + "/" + r.records() + " records")
						.reduce("", String::concat), report.readMs(), report.matchMs(), report.error());
		return report;
	}

	private static String error(Throwable e) {
		return e.getClass().getSimpleName() + ": " + e.getMessage();
	}

	/** A product with a family key: brand of its rule, key, and a title for the sample. */
	private record Keyed(String brand, String family, String title) {
	}

	/** Counts of a brand; by registry: linked, conflicts, ambiguous records. */
	private static final class Tally {
		long products;
		long withKey;
		long ambiguousKeys;
		long linkedByAny;
		final Map<LaptopRegistry, long[]> registries = new EnumMap<>(LaptopRegistry.class);

		long[] registry(LaptopRegistry registry) {
			return registries.computeIfAbsent(registry, key -> new long[3]);
		}
	}

	/** State of one run. */
	private final class Run {
		final Instant startedAt = Instant.now();
		final UnaryOperator<String> brandResolver;
		final ExportReadReport readReport = new ExportReadReport();
		final Map<String, Long> outcomes = new TreeMap<>();
		final Map<String, Tally> brands = new HashMap<>();
		final Map<String, List<FamilyEntry>> byBrand = new HashMap<>();
		final Map<Long, Keyed> keyed = new HashMap<>();
		final List<RegistryCoverage> registries = new ArrayList<>();
		final Set<Long> linkedByAny = new HashSet<>();
		long read;
		long withOffer;
		long readMs;
		long matchMs;
		String error;

		/** Resolves each brand once per run: the catalogue and the registries repeat a few hundred brands. */
		Run() {
			UnaryOperator<String> resolution = brandResolvers.get();
			Map<String, String> resolved = new HashMap<>();
			brandResolver = brand -> resolved.computeIfAbsent(brand, resolution);
		}

		void readPopulation() {
			long start = System.currentTimeMillis();
			try (Stream<Product> products = repository.exportAllInVerticalsAdaptive(List.of(VERTICAL), FIELDS,
					PAGE_SIZE, readReport)) {
				products.forEach(this::add);
			} finally {
				readMs = System.currentTimeMillis() - start;
			}
		}

		/** Counts a product; with a key, keeps its id, key and variants only. */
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
			Tally tally = tally(brand);
			tally.products++;
			outcomes.merge(resolution == null ? NO_BRAND : resolution.outcome().name(), 1L, Long::sum);
			if (family.entry() != null) {
				tally.withKey++;
				byBrand.computeIfAbsent(brand, key -> new ArrayList<>()).add(new FamilyEntry(new Product(product.getId()),
						family.entry().family(), family.entry().variants(), family.entry().machineTypes()));
				keyed.put(product.getId(), new Keyed(brand, family.entry().family(), Optional.ofNullable(product
						.getOfferNames()).flatMap(names -> names.stream().sorted().findFirst()).orElse(product.model())));
			} else if (resolution != null && resolution.outcome() == Outcome.AMBIGUOUS) {
				tally.ambiguousKeys++;
			}
		}

		void link() {
			long start = System.currentTimeMillis();
			try {
				FamilyPopulation population = new FamilyPopulation(brandResolver, byBrand);
				for (LaptopRegistry registry : LaptopRegistry.values()) {
					Path file = folder.resolve(registry.file());
					if (Files.isRegularFile(file)) {
						linkedByAny.addAll(link(registry, registry.read(file), population));
					} else {
						registries.add(new RegistryCoverage(registry, false, 0, 0, 0, 0, 0, 0, 0, 0, List.of()));
					}
				}
				linkedByAny.forEach(id -> tally(keyed.get(id).brand()).linkedByAny++);
			} finally {
				matchMs = System.currentTimeMillis() - start;
			}
		}

		/** Links the records of one registry; returns the products linked. */
		Set<Long> link(LaptopRegistry registry, LaptopRegistry.Read read, FamilyPopulation population) {
			long[] records = new long[2];
			List<Link> links = new ArrayList<>();
			FamilyValues<String> values = matcher.matchFamilies(read.records(), population, (record, match) -> {
				if (match.status() == ReferenceMatchStatus.MATCHED_FAMILY) {
					records[0]++;
					match.products().forEach(product -> links.add(link(registry, record, match.family(), product)));
				} else if (match.status() == ReferenceMatchStatus.AMBIGUOUS) {
					records[1]++;
					tally(recordBrand(record)).registry(registry)[2]++;
				}
			});
			Set<Long> linked = new HashSet<>(values.values().keySet());
			linked.addAll(values.conflicts().keySet());
			linked.forEach(id -> tally(keyed.get(id).brand()).registry(registry)[0]++);
			values.conflicts().keySet().forEach(id -> tally(keyed.get(id).brand()).registry(registry)[1]++);
			Collections.shuffle(links, new Random(SAMPLE_SEED));
			registries.add(new RegistryCoverage(registry, true, read.rows(), read.records().size(), read.duplicates(),
					read.records().stream().filter(record -> record.value() == null).count(), records[0], records[1],
					linked.size(), values.conflicts().size(), List.copyOf(links.subList(0, Math.min(SAMPLE_SIZE,
							links.size())))));
			return linked;
		}

		/** A link of the sample; an EPEAT link keeps the record identifier alone, no data of the registry. */
		Link link(LaptopRegistry registry, FamilyRecord<String> record, String recordFamily, Product linked) {
			Keyed product = keyed.get(linked.getId());
			if (registry == LaptopRegistry.EPEAT) {
				return new Link(record.id(), null, null, linked.gtin(), null, product.title());
			}
			return new Link(record.id(), String.join(" | ", new TreeSet<>(record.request().models())), recordFamily,
					linked.gtin(), product.family(), product.title());
		}

		/** Brand of the rule that read the record, as {@link ReferenceMatcher#matchFamily} reads it. */
		String recordBrand(FamilyRecord<String> record) {
			String brand = record.request().brand();
			return StringUtils.defaultIfBlank(resolver.resolveDeclared(StringUtils.isBlank(brand) ? null
					: brandResolver.apply(brand), record.request().models()).brand(), NO_BRAND);
		}

		Tally tally(String brand) {
			return brands.computeIfAbsent(brand, key -> new Tally());
		}

		LaptopCoverageReport report() {
			List<BrandCoverage> rows = brands.entrySet().stream().map(entry -> {
				Tally tally = entry.getValue();
				Map<LaptopRegistry, RegistryCounts> byRegistry = new EnumMap<>(LaptopRegistry.class);
				registries.stream().filter(RegistryCoverage::present).forEach(registry -> {
					long[] counts = tally.registry(registry.registry());
					byRegistry.put(registry.registry(), new RegistryCounts(counts[0], counts[1], counts[2],
							tally.withKey - counts[0]));
				});
				return new BrandCoverage(entry.getKey(), tally.products, tally.withKey, tally.ambiguousKeys,
						tally.linkedByAny, tally.withKey - tally.linkedByAny, byRegistry);
			}).sorted(Comparator.comparingLong(BrandCoverage::products).reversed().thenComparing(BrandCoverage::brand))
					.toList();
			return new LaptopCoverageReport(startedAt, readMs, matchMs, read, withOffer, readReport.pageReductions(),
					readReport.skippedProducts(), outcomes, linkedByAny.size(), List.copyOf(registries), rows, error);
		}
	}
}
