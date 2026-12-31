package org.open4goods.api.services.reference;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.brandsites.BrandSiteReferenceProviders;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyMatch;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyPopulation;
import org.open4goods.api.services.reference.ReferenceProjectionReport.Outcome;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.product.Product;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.model.product.SourceAttribution.Scope;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.productrepository.services.ProductRepository.OfferState;
import org.open4goods.services.referencedatasets.config.yml.EprelModelRule;
import org.open4goods.services.referencedatasets.config.yml.MatchMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionMode;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshot;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshotDiff;
import org.open4goods.services.referencedatasets.model.SnapshotEntry;
import org.open4goods.services.referencedatasets.provider.ReferenceDatasetProvider;
import org.open4goods.services.referencedatasets.service.ReferenceRowCountException;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Projects the records of the reference sources onto existing products (P0-5, P0-10, GOU-3308;
 * {@code docs/datasources/integration/README.md} section 3.2).
 * <p>
 * A pass reads the source as a stream and diffs it against its state snapshot: an unchanged record already projected
 * is neither read nor written. The others are matched ({@link ReferenceMatcher}: GTIN by lots of {@value #BATCH_SIZE},
 * then brand and model for the records without GTIN when the source says {@code GTIN_THEN_BRAND_MODEL}; by family for
 * {@code FAMILY}, P0-12), turned into a
 * synthetic {@link DataFragment} restricted to the {@code project} whitelist, aggregated by the standard chain and
 * queued for indexation with their {@link SourceAttribution}. A record that disappeared or ended removes the data of
 * the source from its product.
 * <p>
 * The brand sites (ADR 0028) are one source each, {@code brand-<brand>}, under one datasource name: the settings, the
 * snapshot and the reports follow the source, everything written on a product follows
 * {@link ReferenceDatasetProvider#datasourceName()}. A pass of a disabled brand only removes its values.
 * <p>
 * Only {@link ProjectionMode#ENRICH_EXISTING} runs: an unknown product leaves the record pending, tried again at the
 * next pass. Only {@link ProjectionPart#ATTRIBUTES} can be written: the fragment never carries a price, a category or
 * a name, whatever the source. A pass that writes needs the source enabled. Passes run one at a time, on a single thread: two sources may enrich the same product.
 */
@Service
public class ReferenceProjectionService {

	private static final Logger LOGGER = LoggerFactory.getLogger(ReferenceProjectionService.class);

	/** Records per product lookup, and products per indexation page. */
	public static final int BATCH_SIZE = 500;

	/** Reports kept per source. */
	static final int MAX_REPORTS = 5;

	/** Tag of a brand image followed by its rank on the page: the resources of a product have no order. */
	public static final String BRAND_IMAGE_RANK_TAG = "brand-image-";

	/** Fields read to build a brand and model catalogue ({@link ReferenceMatcher#catalogue}). */
	static final String[] CATALOGUE_FIELDS = { "id", "vertical", "attributes.referentielAttributes", "akaModels",
			"akaBrands", "eprelDatas.supplierOrTrademark" };

	/** Fields that {@link ReferenceMatcher#productFamily} reads, as {@link LaptopCoverageService#FIELDS}. */
	static final String[] FAMILY_FIELDS = { "id", "attributes.referentielAttributes", "offerNames", "akaBrands",
			"eprelDatas.supplierOrTrademark" };

	/** Fields that {@link EprelModelMatcher#decide} reads. */
	static final String[] EPREL_MODEL_FIELDS = { "id", "eprelDatas.modelIdentifier", "eprelDatas.supplierOrTrademark",
			"eprelDatas.onMarketStartDate", "eprelDatas.onMarketFirstStartDate" };

	/** Fields read to find the products of a disappeared record. */
	static final String[] ATTRIBUTION_FIELDS = { "id", "sourceAttributions" };

	/** Longest wait for the write of the products of a removed brand, as long as the batch waits for its own. */
	private static final Duration WRITE_TIMEOUT = Duration.ofMinutes(10);

	/** State of the passes of a source. */
	public enum RunState {
		IDLE, QUEUED, RUNNING
	}

	/**
	 * Settings, state and last reports of a source, newest report first.
	 *
	 * @param id          source identifier
	 * @param enabled     whether the source runs (scheduled, or manually without dry run)
	 * @param cron        schedule, {@code null} for manual runs only
	 * @param projection  projection mode
	 * @param project     whitelist of product parts
	 * @param state       state of its passes
	 * @param lastReports last reports, newest first
	 */
	public record SourceStatus(String id, boolean enabled, String cron, ProjectionMode projection,
			List<ProjectionPart> project, RunState state, List<ReferenceProjectionReport> lastReports) {
	}

	private final Map<String, ReferenceDatasetProvider> providers = new LinkedHashMap<>();
	private final ReferenceDatasetsProperties properties;
	private final ReferenceSnapshotService snapshots;
	private final ProductRepository repository;
	private final StandardAggregator aggregator;
	private final BarcodeValidationService barcodeValidationService;
	private final Function<String, UnaryOperator<String>> brandResolvers;
	private final RemoteFileCachingService remoteFileCachingService;
	private final Path workFolder;
	private final ReferenceMatcher matcher = new ReferenceMatcher();
	private final ModelFamilyResolver familyResolver = new ModelFamilyResolver();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "reference-projection");
		thread.setDaemon(true);
		return thread;
	});
	private final Map<String, RunState> states = new ConcurrentHashMap<>();
	private final Map<String, Deque<ReferenceProjectionReport>> reports = new ConcurrentHashMap<>();

	@Autowired
	public ReferenceProjectionService(List<ReferenceDatasetProvider> providers, BrandSiteReferenceProviders brands,
			ReferenceDatasetsProperties properties,
			ProductRepository repository, AggregationFacadeService aggregationFacadeService,
			BarcodeValidationService barcodeValidationService, BrandService brandService,
			VerticalsConfigService verticalsConfigService, RemoteFileCachingService remoteFileCachingService,
			ApiProperties apiProperties) {
		this(Stream.concat(providers.stream(), brands.all().stream()).toList(), properties, new ReferenceSnapshotService(Path.of(apiProperties.getRootFolder(), "reference-datasets")),
				repository, aggregationFacadeService.getStandardAggregator(), barcodeValidationService,
				vertical -> ReferenceMatcher.brandResolver(brandService, brandAliases(verticalsConfigService, vertical)),
				remoteFileCachingService, Path.of(apiProperties.getRootFolder(), ".work", "reference-datasets"));
	}

	ReferenceProjectionService(List<ReferenceDatasetProvider> providers, ReferenceDatasetsProperties properties,
			ReferenceSnapshotService snapshots, ProductRepository repository, StandardAggregator aggregator,
			BarcodeValidationService barcodeValidationService, Function<String, UnaryOperator<String>> brandResolvers,
			RemoteFileCachingService remoteFileCachingService, Path workFolder) {
		providers.forEach(provider -> this.providers.put(provider.id(), provider));
		this.properties = properties;
		this.snapshots = snapshots;
		this.repository = repository;
		this.aggregator = aggregator;
		this.barcodeValidationService = barcodeValidationService;
		this.brandResolvers = brandResolvers;
		this.remoteFileCachingService = remoteFileCachingService;
		this.workFolder = workFolder;
	}

	private static Map<String, String> brandAliases(VerticalsConfigService verticalsConfigService, String vertical) {
		VerticalConfig config = verticalsConfigService.getConfigById(vertical);
		return config == null ? null : config.getBrandsAlias();
	}

	/**
	 * @param sourceId source identifier
	 * @return whether a provider reads this source
	 */
	public boolean hasProvider(String sourceId) {
		return providers.containsKey(sourceId);
	}

	/**
	 * @param sourceId source identifier
	 * @return whether a pass that writes may run: the source is enabled, or its pass only removes its values
	 */
	public boolean canWrite(String sourceId) {
		return properties.source(sourceId).isEnabled() || retractsWhenDisabled(sourceId);
	}

	private boolean retractsWhenDisabled(String sourceId) {
		return hasProvider(sourceId) && providers.get(sourceId).retractsWhenDisabled();
	}

	/**
	 * @return the disabled sources whose pass may have values to remove: those with a snapshot
	 */
	public List<String> sourcesToRetract() {
		return providers.keySet().stream().filter(id -> !properties.source(id).isEnabled() && retractsWhenDisabled(id))
				.filter(id -> Files.exists(snapshots.snapshotFile(id))).toList();
	}

	/**
	 * @return settings, state and last reports of every source with a provider
	 */
	public List<SourceStatus> statuses() {
		return providers.keySet().stream().map(id -> {
			ReferenceSourceProperties source = properties.source(id);
			Deque<ReferenceProjectionReport> last = reports.getOrDefault(id, new ArrayDeque<>());
			List<ReferenceProjectionReport> copy;
			synchronized (last) {
				copy = List.copyOf(last);
			}
			return new SourceStatus(id, source.isEnabled(), source.getCron(), source.getProjection(),
					List.copyOf(source.getProject()), states.getOrDefault(id, RunState.IDLE), copy);
		}).toList();
	}

	/**
	 * Queues a pass of a source on the projection thread.
	 *
	 * @param sourceId source identifier, with a provider
	 * @param dryRun   when {@code true}, matches and counts without writing products nor the snapshot
	 * @return {@code false} when a pass of this source is already queued or running
	 */
	public boolean submit(String sourceId, boolean dryRun) {
		if (!hasProvider(sourceId)) {
			throw new IllegalArgumentException("No provider for reference source " + sourceId);
		}
		if (states.putIfAbsent(sourceId, RunState.QUEUED) != null) {
			LOGGER.warn("Reference projection of {} already queued or running: not queued again", sourceId);
			return false;
		}
		executor.submit(() -> {
			states.put(sourceId, RunState.RUNNING);
			try {
				project(sourceId, dryRun);
			} finally {
				states.remove(sourceId);
			}
		});
		return true;
	}

	/**
	 * Runs one pass, in the calling thread, and keeps its report.
	 *
	 * @param sourceId source identifier, with a provider
	 * @param dryRun   when {@code true}, matches and counts without writing products nor the snapshot
	 * @return the report of the pass
	 */
	ReferenceProjectionReport project(String sourceId, boolean dryRun) {
		ReferenceImportReport importReport = new ReferenceImportReport(sourceId);
		ReferenceProjectionReport report = new ReferenceProjectionReport(sourceId, dryRun, importReport);
		try {
			ReferenceSourceProperties source = properties.source(sourceId);
			String refusal = refusal(providers.get(sourceId), source, dryRun);
			if (!dryRun && !source.isEnabled() && retractsWhenDisabled(sourceId)) {
				retractDisabled(providers.get(sourceId), report);
			} else if (refusal != null) {
				importReport.abort(refusal);
			} else {
				run(providers.get(sourceId), source, dryRun, report);
			}
		} catch (ReferenceRowCountException e) {
			LOGGER.error("{}", e.getMessage());
		} catch (Exception e) {
			LOGGER.error("Reference projection of {} failed", sourceId, e);
			report.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
		}
		importReport.finish();
		LOGGER.warn("{}", report);
		Deque<ReferenceProjectionReport> last = reports.computeIfAbsent(sourceId, k -> new ArrayDeque<>());
		synchronized (last) {
			last.addFirst(report);
			while (last.size() > MAX_REPORTS) {
				last.removeLast();
			}
		}
		return report;
	}

	/** Why a source cannot be projected, {@code null} when it can. */
	private static String refusal(ReferenceDatasetProvider provider, ReferenceSourceProperties source, boolean dryRun) {
		if (!dryRun && !source.isEnabled()) {
			return "the source is disabled (reference-datasets.<id>.enabled): dry runs only";
		}
		if (source.getProjection() != ProjectionMode.ENRICH_EXISTING) {
			return "projection " + source.getProjection() + " is refused until the P0-11 prerequisites are delivered"
					+ " (GOU-3296, CTO decision of 2026-12-01): only ENRICH_EXISTING runs";
		}
		if (!source.allows(ProjectionPart.ATTRIBUTES)) {
			return "the project whitelist " + source.getProject() + " allows nothing this projection writes"
					+ " (only attributes, P0-10)";
		}
		if (source.allows(ProjectionPart.RESOURCES) && !provider.emitsImages()) {
			return "the project whitelist " + source.getProject() + " holds resources, accepted for the brand sites only"
					+ " (ADR 0028)";
		}
		return null;
	}

	/**
	 * Removes from the products every value of a disabled source, without reading it: enabling it again projects them
	 * from its store. A source without snapshot projected nothing and costs no product read. The snapshot is deleted once
	 * the products read again from Elasticsearch no longer carry the source; until then the next pass tries again. Its
	 * records are pending from the start, so that enabling the source restores the values already removed.
	 */
	private void retractDisabled(ReferenceDatasetProvider provider, ReferenceProjectionReport report) throws IOException {
		ReferenceSnapshot previous = snapshots.load(provider.id()).orElse(null);
		if (previous == null) {
			return;
		}
		snapshots.save(snapshots.retracted(previous));
		Pass pass = new Pass(provider, null, false, report, new HashMap<>());
		if (retract(pass, provider::owns) && isRetracted(pass)) {
			snapshots.delete(provider.id());
		} else {
			report.fail("the removal of some values is not confirmed: the next pass tries again");
		}
	}

	/** Waits for the write of the products of the pass, then reads them: a refused or lost write is seen here. */
	private boolean isRetracted(Pass pass) {
		try {
			if (repository.awaitQueuedProductsWritten(WRITE_TIMEOUT) > 0) {
				return false;
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
		for (List<Long> lot : partition(pass.projected)) {
			AggregationLookup lookup = repository.multiGetForAggregation(lot);
			if (!lookup.failedIds().isEmpty() || lookup.found().values().stream()
					.anyMatch(product -> carries(product, pass.datasource, pass.provider::owns))) {
				return false;
			}
		}
		return true;
	}

	private static boolean carries(Product product, String datasource, Predicate<String> recordIds) {
		SourceAttribution attribution = product.getSourceAttributions() == null ? null
				: product.getSourceAttributions().get(datasource);
		return attribution != null && recordIds.test(attribution.sourceRecordId());
	}

	private void run(ReferenceDatasetProvider provider, ReferenceSourceProperties source, boolean dryRun,
			ReferenceProjectionReport report) throws IOException, ReferenceRowCountException {
		String sourceId = provider.id();
		ReferenceImportReport importReport = report.getImport();
		ReferenceSnapshot previous = snapshots.load(sourceId).orElse(null);
		Map<String, SnapshotEntry> before = previous == null ? Map.of() : previous.entries();
		boolean family = source.getMatch() == MatchMode.FAMILY;
		Map<String, ReferenceRecord> toRead = new LinkedHashMap<>();
		ReferenceSnapshotDiff diff;
		try (Stream<ReferenceRecord> records = provider.read(download(provider), importReport)) {
			// Keeps only what the diff will ask to project: an unchanged record already projected is never kept. A
			// family pass links every record again: the value of a product depends on all the records of its family.
			diff = snapshots.diff(sourceId, records.peek(record -> {
				SnapshotEntry entry = before.get(record.sourceRecordId());
				if (family || entry == null || entry.state() == EntryState.PENDING
						|| !entry.contentHash().equals(snapshots.contentHash(record))) {
					toRead.putIfAbsent(record.sourceRecordId(), record);
				}
			}), source.getMinRowsRatio(), importReport);
		}
		Map<String, EntryState> outcomes = new HashMap<>();
		if (family) {
			projectFamilies(new Pass(provider, diff, dryRun, report, outcomes), toRead.values(), provider,
					source.getEprelModel());
			if (!dryRun) {
				snapshots.save(snapshots.next(previous, diff, outcomes));
			}
			return;
		}
		report.unchanged(diff.unchanged().size());
		if (previous == null && !dryRun && provider.retractsWhenDisabled()) {
			// Cut before its end, this first pass leaves the trace that a disabled source needs to remove its values
			snapshots.save(snapshots.next(null, diff, Map.of()));
		}

		Set<String> retracted = new HashSet<>(diff.removed());
		List<ReferenceRecord> active = new ArrayList<>();
		for (String id : diff.toProject()) {
			ReferenceRecord record = toRead.get(id);
			if (record == null) {
				continue; // still pending, and unreadable this time (ReferenceImportReport.unreadable)
			}
			if (record.state() == RecordState.ENDED) {
				retracted.add(id);
				outcomes.put(id, EntryState.ENDED);
				report.ended();
			} else {
				active.add(record);
			}
		}
		Pass pass = new Pass(provider, diff, dryRun, report, outcomes);
		if (!retracted.isEmpty()) {
			retract(pass, retracted::contains);
		}
		project(pass, active, source.getMatch());
		if (!dryRun) {
			snapshots.save(snapshots.next(previous, diff, outcomes));
		}
	}

	/** Downloads the files of the source into its work folder, emptied first. */
	private Path download(ReferenceDatasetProvider provider) throws IOException {
		Path folder = workFolder.resolve(provider.id());
		if (Files.isDirectory(folder)) {
			try (Stream<Path> files = Files.list(folder)) {
				for (Path file : files.toList()) {
					Files.deleteIfExists(file);
				}
			}
		}
		Files.createDirectories(folder);
		List<URI> urls = provider.resolveDownloadUrls();
		for (int i = 0; i < urls.size(); i++) {
			File file = remoteFileCachingService.downloadToTmpFile(urls.get(i).toString(), provider.id() + "-" + i);
			Files.move(file.toPath(), folder.resolve(provider.id() + "-" + i + ".csv"), StandardCopyOption.REPLACE_EXISTING);
		}
		return folder;
	}

	/** Products touched by a pass, with the {@code lastChange} they were read with. */
	private static final class Pass {
		final ReferenceDatasetProvider provider;
		/** Name of the values on the products, which several sources may share. */
		final String datasource;
		final ReferenceSnapshotDiff diff;
		final boolean dryRun;
		final ReferenceProjectionReport report;
		final Map<String, EntryState> outcomes;
		final Set<Long> projected = new HashSet<>();
		final Map<Long, Product> page = new LinkedHashMap<>();
		final Map<Long, Long> readVersions = new HashMap<>();

		Pass(ReferenceDatasetProvider provider, ReferenceSnapshotDiff diff, boolean dryRun, ReferenceProjectionReport report,
				Map<String, EntryState> outcomes) {
			this.provider = provider;
			this.datasource = provider.datasourceName();
			this.diff = diff;
			this.dryRun = dryRun;
			this.report = report;
			this.outcomes = outcomes;
		}
	}

	/**
	 * Removes the data of the source from the products of these records (disappeared, ended).
	 *
	 * @return {@code false} when a product could not be read
	 */
	private boolean retract(Pass pass, Predicate<String> recordIds) {
		Set<Long> ids;
		try (Stream<Product> products = repository.exportAllWithSource(pass.datasource, ATTRIBUTION_FIELDS, BATCH_SIZE)) {
			ids = products.filter(product -> carries(product, pass.datasource, recordIds)).map(Product::getId)
					.collect(Collectors.toSet());
		}
		return retractProducts(pass, ids);
	}

	/**
	 * Removes the data of the source from these products.
	 *
	 * @return {@code false} when a product could not be read
	 */
	private boolean retractProducts(Pass pass, Set<Long> ids) {
		boolean complete = true;
		for (List<Long> lot : partition(ids)) {
			AggregationLookup lookup = repository.multiGetForAggregation(lot);
			complete &= lookup.failedIds().isEmpty();
			for (Product product : lookup.found().values()) {
				pass.readVersions.put(product.getId(), product.getLastChange());
				product.removeDatasourceData(pass.datasource);
				try {
					aggregator.onProduct(product);
				} catch (AggregationSkipException e) {
					LOGGER.warn("Aggregation skipped while retracting {} from {}: {}", pass.datasource, product.getId(),
							e.getMessage());
				}
				pass.report.retracted();
				pass.projected.add(product.getId());
				queue(pass, product);
			}
		}
		flush(pass);
		return complete;
	}

	private void project(Pass pass, List<ReferenceRecord> records, MatchMode matchMode) {
		List<ReferenceRecord> withoutGtin = new ArrayList<>();
		for (List<ReferenceRecord> lot : partition(records)) {
			Map<ReferenceRecord, Set<Long>> ids = new LinkedHashMap<>();
			lot.forEach(record -> ids.put(record, productIds(record)));
			AggregationLookup lookup = repository.multiGetForAggregation(
					ids.values().stream().flatMap(Set::stream).collect(Collectors.toSet()));
			ids.forEach((record, productIds) -> {
				if (productIds.isEmpty()) {
					withoutGtin.add(record);
				} else {
					project(pass, record, matchGtin(record, productIds, lookup));
				}
			});
			flush(pass);
		}
		if (matchMode == MatchMode.GTIN_THEN_BRAND_MODEL) {
			projectByBrandModel(pass, withoutGtin);
		} else {
			withoutGtin.forEach(record -> project(pass, record, ReferenceMatch.noMatch()));
		}
		flush(pass);
	}

	private Set<Long> productIds(ReferenceRecord record) {
		Set<Long> ids = new HashSet<>();
		for (String gtin : record.gtins()) {
			Long id = barcodeValidationService.toProductId(gtin);
			if (id != null) {
				ids.add(id);
			}
		}
		return ids;
	}

	/** The product found under a GTIN of the record; several products, or a failed lookup, are ambiguous. */
	private ReferenceMatch<Product> matchGtin(ReferenceRecord record, Set<Long> productIds, AggregationLookup lookup) {
		if (productIds.stream().anyMatch(lookup.failedIds()::contains)) {
			return ReferenceMatch.noMatch();
		}
		ReferenceMatchRequest request = request(record);
		List<ReferenceMatch<Product>> found = productIds.stream().map(lookup.found()::get).filter(Objects::nonNull)
				.map(product -> matcher.matchGtin(request, product)).toList();
		List<ReferenceMatch<Product>> matched = found.stream().filter(ReferenceMatch::isMatched).toList();
		if (matched.size() > 1) {
			return ReferenceMatch.ambiguous();
		}
		if (matched.size() == 1) {
			return matched.getFirst();
		}
		return found.stream().filter(m -> m.status() == ReferenceMatchStatus.CATEGORY_CONFLICT).findFirst()
				.orElse(ReferenceMatch.noMatch());
	}

	private void projectByBrandModel(Pass pass, List<ReferenceRecord> records) {
		Map<String, List<ReferenceRecord>> byVertical = new LinkedHashMap<>();
		for (ReferenceRecord record : records) {
			if (StringUtils.isBlank(record.category()) || record.models().isEmpty()) {
				project(pass, record, ReferenceMatch.noMatch());
			} else {
				byVertical.computeIfAbsent(record.category(), k -> new ArrayList<>()).add(record);
			}
		}
		byVertical.forEach((vertical, verticalRecords) -> {
			ReferenceMatcher.VerticalCatalogue catalogue;
			try (Stream<Product> products = repository.exportAllInVerticals(List.of(vertical), CATALOGUE_FIELDS, BATCH_SIZE)) {
				catalogue = matcher.catalogue(vertical, products.toList(), brandResolvers.apply(vertical));
			}
			Map<ReferenceRecord, ReferenceMatch<Product>> matches = new LinkedHashMap<>();
			verticalRecords.forEach(record -> matches.put(record, matcher.matchBrandModel(request(record), catalogue)));
			Set<Long> matchedIds = matches.values().stream().filter(ReferenceMatch::isMatched)
					.map(match -> match.candidate().getId()).collect(Collectors.toSet());
			Map<Long, Product> full = new HashMap<>();
			for (List<Long> lot : partition(matchedIds)) {
				full.putAll(repository.multiGetForAggregation(lot).found());
			}
			matches.forEach((record, match) -> {
				if (match.isMatched()) {
					Product product = full.get(match.candidate().getId());
					match = product == null ? ReferenceMatch.noMatch() : new ReferenceMatch<>(match.status(), product);
				}
				project(pass, record, match);
			});
		});
	}

	private static ReferenceMatchRequest request(ReferenceRecord record) {
		return new ReferenceMatchRequest(record.gtins(), record.brand(), record.models(), record.category());
	}

	/** Records the outcome of one record and, when attached, projects it onto its product. */
	private void project(Pass pass, ReferenceRecord record, ReferenceMatch<Product> match) {
		String id = record.sourceRecordId();
		Outcome outcome = switch (match.status()) {
			case MATCHED_GTIN -> Outcome.MATCHED_GTIN;
			case MATCHED_BRAND_MODEL -> Outcome.MATCHED_BRAND_MODEL;
			case AMBIGUOUS -> Outcome.AMBIGUOUS;
			case CATEGORY_CONFLICT -> Outcome.CATEGORY_CONFLICT;
			case NO_MATCH -> Outcome.PENDING;
			case MATCHED_FAMILY -> throw new IllegalStateException("Family links are not projected yet: " + id);
		};
		Product product = match.isMatched() ? pass.page.getOrDefault(match.candidate().getId(), match.candidate()) : null;
		if (product != null && isTaken(pass, product, id)) {
			outcome = Outcome.AMBIGUOUS;
			product = null;
		}
		pass.report.count(record.category(), outcome);
		if (product == null) {
			pass.outcomes.put(id, EntryState.PENDING);
			return;
		}
		if (outcome == Outcome.MATCHED_GTIN && StringUtils.isBlank(record.category()) != StringUtils.isBlank(product.getVertical())) {
			pass.report.inconsistentVertical();
		}
		pass.outcomes.put(id, write(pass, record, product, Scope.SKU) ? EntryState.PROJECTED : EntryState.PENDING);
	}

	/** Writes a record onto a product and queues it; {@code false} when the aggregation skips the product. */
	private boolean write(Pass pass, ReferenceRecord record, Product product, Scope scope) {
		String id = record.sourceRecordId();
		pass.readVersions.putIfAbsent(product.getId(), product.getLastChange());
		// The record replaces the whole previous contribution of the source: an attribute it no longer emits must
		// not keep its stale value against another source (GOU-4166). The attribution and the datasource code are
		// written back below. The images it still lists stay, with their analysis (GOU-5536). A skip only depends on
		// the product barcode, so a product purged then skipped was never queued in this pass and is not indexed.
		product.removeDatasourceData(pass.datasource, record.images());
		String contentHash = contentHash(pass, record);
		// Before the aggregation, which dates the elected values from it (AttributeProvenance)
		product.getSourceAttributions().put(pass.datasource, new SourceAttribution(id, record.recordUrl(),
				record.sourceUpdatedAt() == null ? null : record.sourceUpdatedAt().toEpochMilli(),
				record.retrievedAt() == null ? System.currentTimeMillis() : record.retrievedAt().toEpochMilli(), contentHash,
				scope));
		DataFragment fragment = fragment(pass.datasource, product, record);
		try {
			aggregator.onDatafragment(fragment, product);
		} catch (AggregationSkipException e) {
			LOGGER.warn("Aggregation skipped while projecting {} onto {}: {}", id, product.getId(), e.getMessage());
			return false;
		}
		// The key makes the product list the source (Product.sources), which the retraction searches.
		product.getDatasourceCodes().put(pass.datasource, (long) contentHash.hashCode());
		pass.projected.add(product.getId());
		queue(pass, product);
		return true;
	}

	/**
	 * {@link MatchMode#FAMILY} (P0-12): links every record to the products of its family in its vertical
	 * ({@link ReferenceMatcher#matchFamily}). A product named by several records keeps those its full code decides
	 * ({@link ReferenceMatcher#decidingRecords}, plan 14 section 11: an {@code X1605VAP} keeps the {@code X1605VAP}
	 * record, not the {@code X1605V} one), then takes the first by {@code precedence}; records that tie with different
	 * attributes leave it without value. The records of a vertical of {@code eprelModel} are matched on the EPREL
	 * model of each product instead ({@link #matchEprelModels}). A product is written
	 * when the record it takes, or its content, changed; a product that carries the source and that no record takes
	 * any more is retracted.
	 */
	private void projectFamilies(Pass pass, Collection<ReferenceRecord> records, ReferenceDatasetProvider provider,
			Map<String, EprelModelRule> eprelModel) {
		Comparator<ReferenceRecord> precedence = provider.familyPrecedence();
		Map<String, List<ReferenceRecord>> byVertical = new LinkedHashMap<>();
		for (ReferenceRecord record : records) {
			if (record.state() == RecordState.ENDED) {
				pass.outcomes.put(record.sourceRecordId(), EntryState.ENDED);
				pass.report.ended();
			} else {
				byVertical.computeIfAbsent(StringUtils.defaultString(record.category()), k -> new ArrayList<>()).add(record);
			}
		}
		Map<ReferenceRecord, ReferenceMatchStatus> statuses = new LinkedHashMap<>();
		Map<Long, List<ReferenceRecord>> byProduct = new HashMap<>();
		Map<Long, String> productFamilies = new HashMap<>();
		Map<ReferenceRecord, String> recordFamilies = new HashMap<>();
		Map<Long, ReferenceRecord> taken = new HashMap<>();
		byVertical.forEach((vertical, verticalRecords) -> {
			if (eprelModel.containsKey(vertical)) {
				taken.putAll(matchEprelModels(pass, vertical, verticalRecords, provider, eprelModel.get(vertical)));
				return;
			}
			FamilyPopulation population = population(vertical);
			if (population != null) {
				population.byBrand().values().forEach(entries -> entries
						.forEach(entry -> productFamilies.put(entry.product().getId(), entry.family())));
			}
			for (ReferenceRecord record : verticalRecords) {
				FamilyMatch match = population == null ? null : matcher.matchFamily(familyRequest(record), population);
				statuses.put(record, match == null ? ReferenceMatchStatus.NO_MATCH : match.status());
				if (match != null) {
					recordFamilies.put(record, match.family());
					match.products().forEach(product -> byProduct.computeIfAbsent(product.getId(), k -> new ArrayList<>())
							.add(record));
				}
			}
		});
		byProduct.forEach((productId, linking) -> {
			ReferenceRecord winner = winner(deciding(productFamilies.get(productId), linking, recordFamilies), precedence);
			if (winner == null) {
				pass.report.familyConflict();
			} else {
				taken.put(productId, winner);
			}
		});
		Set<ReferenceRecord> winners = new HashSet<>(taken.values());
		statuses.forEach((record, status) -> {
			Outcome outcome = switch (status) {
				case MATCHED_FAMILY -> winners.contains(record) ? Outcome.MATCHED_FAMILY : Outcome.OUTRANKED;
				case AMBIGUOUS -> Outcome.AMBIGUOUS;
				default -> Outcome.PENDING;
			};
			pass.report.count(record.category(), outcome);
			pass.outcomes.put(record.sourceRecordId(), outcome == Outcome.MATCHED_FAMILY ? EntryState.PROJECTED
					: EntryState.PENDING);
		});
		Set<Long> stale;
		try (Stream<Product> products = repository.exportAllWithSource(pass.datasource, ATTRIBUTION_FIELDS, BATCH_SIZE)) {
			stale = products.map(Product::getId).filter(id -> !taken.containsKey(id)).collect(Collectors.toSet());
		}
		retractProducts(pass, stale);
		for (List<Long> lot : partition(taken.keySet())) {
			for (Product product : repository.multiGetForAggregation(lot).found().values()) {
				ReferenceRecord record = taken.get(product.getId());
				SourceAttribution current = product.getSourceAttributions() == null ? null
						: product.getSourceAttributions().get(pass.datasource);
				if (current == null || !record.sourceRecordId().equals(current.sourceRecordId())
						|| !contentHash(pass, record).equals(current.contentHash())) {
					write(pass, record, product, statuses.containsKey(record) ? Scope.FAMILY : Scope.SKU);
				}
			}
			flush(pass);
		}
	}

	/**
	 * {@link EprelModelRule} (GOU-5621): each product of the vertical takes the record that names its EPREL model
	 * exactly, or the absence record of the provider ({@link EprelModelMatcher}). A record is projected when a product
	 * takes it, pending otherwise.
	 *
	 * @return the record each product takes
	 */
	private Map<Long, ReferenceRecord> matchEprelModels(Pass pass, String vertical, List<ReferenceRecord> records,
			ReferenceDatasetProvider provider, EprelModelRule rule) {
		EprelModelMatcher eprelMatcher = new EprelModelMatcher(records, provider.familyPrecedence(),
				provider.absenceRecord(vertical), rule);
		Map<Long, ReferenceRecord> taken = new HashMap<>();
		try (Stream<Product> products = repository.exportAllInVerticalsAdaptive(List.of(vertical), EPREL_MODEL_FIELDS,
				BATCH_SIZE, new ExportReadReport())) {
			products.forEach(product -> {
				EprelModelMatcher.Decision decision = eprelMatcher.decide(product);
				switch (decision.kind()) {
					case EQUAL, ABSENT -> taken.put(product.getId(), decision.record());
					case CONFLICT -> pass.report.familyConflict();
					case NEAR -> pass.report.nearModel();
					case NONE -> {
					}
				}
				if (decision.kind() == EprelModelMatcher.Kind.ABSENT) {
					pass.report.notCertified();
				}
			});
		}
		Set<ReferenceRecord> winners = new HashSet<>(taken.values());
		for (ReferenceRecord record : records) {
			boolean projected = winners.contains(record);
			pass.report.count(record.category(), projected ? Outcome.MATCHED_EPREL_MODEL : Outcome.PENDING);
			pass.outcomes.put(record.sourceRecordId(), projected ? EntryState.PROJECTED : EntryState.PENDING);
		}
		return taken;
	}

	/** The content hash of a record of the pass, or of a record the provider makes (an absence record). */
	private String contentHash(Pass pass, ReferenceRecord record) {
		ReferenceSnapshotDiff.CurrentRecord current = pass.diff.current().get(record.sourceRecordId());
		return current == null ? snapshots.contentHash(record) : current.contentHash();
	}

	/** The products of a vertical with a family key, {@code null} without vertical. */
	private FamilyPopulation population(String vertical) {
		if (vertical.isEmpty()) {
			return null;
		}
		// The catalogue repeats a few hundred brands: each is resolved once per pass.
		UnaryOperator<String> resolution = brandResolvers.apply(vertical);
		Map<String, String> resolved = new HashMap<>();
		try (Stream<Product> products = repository.exportAllInVerticalsAdaptive(List.of(vertical), FAMILY_FIELDS,
				BATCH_SIZE, new ExportReadReport())) {
			return matcher.familyPopulation(products.toList(), brand -> resolved.computeIfAbsent(brand, resolution));
		}
	}

	/**
	 * The request of a record linked by family. A record brand that names no rule takes the rule its models cite, as
	 * the coverage report reads TCO ({@link LaptopRegistry}): the file has no brand, the first word of a sales name
	 * may be a series ({@code ThinkPad}).
	 */
	private ReferenceMatchRequest familyRequest(ReferenceRecord record) {
		String brand = familyResolver.resolve(record.brand(), record.models()).brand();
		return new ReferenceMatchRequest(null, StringUtils.defaultIfBlank(brand, record.brand()), record.models(),
				record.category());
	}

	/**
	 * @return the records of {@code linking} that the family key of the product decides
	 *         ({@link ReferenceMatcher#decidingRecords}), all of them when it decides none
	 */
	static List<ReferenceRecord> deciding(String productFamily, List<ReferenceRecord> linking,
			Map<ReferenceRecord, String> recordFamilies) {
		Map<String, String> families = new HashMap<>();
		linking.forEach(record -> families.put(record.sourceRecordId(), recordFamilies.get(record)));
		Set<String> deciding = ReferenceMatcher.decidingRecords(productFamily, families);
		return deciding.isEmpty() ? linking
				: linking.stream().filter(record -> deciding.contains(record.sourceRecordId())).toList();
	}

	/**
	 * @return the first record by {@code precedence}, then by identifier; {@code null} when records that tie with it
	 *         carry other attributes
	 */
	static ReferenceRecord winner(List<ReferenceRecord> records, Comparator<ReferenceRecord> precedence) {
		Comparator<ReferenceRecord> order = precedence == null ? (a, b) -> 0 : precedence;
		ReferenceRecord first = records.stream().min(order.thenComparing(ReferenceRecord::sourceRecordId)).orElseThrow();
		return records.stream().anyMatch(record -> order.compare(record, first) == 0
				&& !record.attributes().equals(first.attributes())) ? null : first;
	}

	/**
	 * A product already projected in this pass, or carrying another record of the source that is still active, is
	 * not overwritten: two records claim it. So is a product carrying a record of another source of the same datasource
	 * name (another brand), which this pass does not read.
	 */
	private static boolean isTaken(Pass pass, Product product, String recordId) {
		if (pass.projected.contains(product.getId()) && !pass.page.containsKey(product.getId())) {
			return true;
		}
		SourceAttribution current = product.getSourceAttributions() == null ? null
				: product.getSourceAttributions().get(pass.datasource);
		if (current == null || recordId.equals(current.sourceRecordId())) {
			return false;
		}
		if (!pass.provider.owns(current.sourceRecordId())) {
			return true;
		}
		ReferenceSnapshotDiff.CurrentRecord other = pass.diff.current().get(current.sourceRecordId());
		return other != null && other.state() == RecordState.ACTIVE;
	}

	/**
	 * The synthetic fragment of a record: GTIN of the product, the attributes of the record, its images for a brand
	 * site, and nothing else (P0-10): no price, category, name or brand ever reaches the product. An image is never
	 * {@code PRIMARY}; the first one of the page is tagged as such, for the choice of a cover. An address another source
	 * already gave stays to that source.
	 */
	static DataFragment fragment(String datasource, Product product, ReferenceRecord record) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(datasource);
		fragment.setDatasourceConfigName(datasource);
		fragment.setReferentielData(true);
		fragment.setLastIndexationDate(System.currentTimeMillis());
		fragment.addReferentielAttribute(ReferentielKey.GTIN, String.valueOf(product.getId()));
		record.attributes().forEach((name, value) -> fragment.addAttribute(name, value,
				SourcedAttribute.UNDETERMINED_LANGUAGE, null));
		Set<String> ofOthers = product.getResources().stream().filter(r -> !datasource.equals(r.getDatasourceName()))
				.map(Resource::getUrl).collect(Collectors.toSet());
		for (int rank = 0; rank < record.images().size(); rank++) {
			String url = record.images().get(rank);
			if (!ofOthers.contains(url)) {
				try {
					fragment.addResource(url, Set.of(BRAND_IMAGE_RANK_TAG + rank));
				} catch (ValidationException e) {
					LOGGER.warn("Image {} of {} left out: {}", url, record.sourceRecordId(), e.getMessage());
				}
			}
		}
		return fragment;
	}

	private void queue(Pass pass, Product product) {
		if (pass.page.put(product.getId(), product) == null) {
			pass.report.modified();
		}
		if (pass.page.size() >= BATCH_SIZE) {
			flush(pass);
		}
	}

	/**
	 * Queues the page for full indexation, after taking the newer realtime offer state of each product (read with
	 * the {@code lastChange} it had when loaded): the projection never adds an offer, so the realtime one wins
	 * ({@code BatchOfferMerger} rule without batch offers, GOU-1709).
	 */
	private void flush(Pass pass) {
		if (pass.page.isEmpty()) {
			return;
		}
		Collection<Product> products = new ArrayList<>(pass.page.values());
		pass.page.clear();
		if (pass.dryRun) {
			return;
		}
		Map<Long, OfferState> newer = repository.newerOfferStates(products,
				product -> pass.readVersions.getOrDefault(product.getId(), product.getLastChange()));
		for (Product product : products) {
			OfferState state = newer.get(product.getId());
			if (state != null) {
				product.setPrice(state.price());
				product.setOffersCount(state.offersCount());
				product.setLastChange(Math.max(product.getLastChange(), state.lastChange()));
			}
		}
		repository.addToFullindexationQueue(products);
	}

	private static <T> List<List<T>> partition(Collection<T> items) {
		List<T> all = new ArrayList<>(items);
		List<List<T>> lots = new ArrayList<>();
		for (int i = 0; i < all.size(); i += BATCH_SIZE) {
			lots.add(all.subList(i, Math.min(all.size(), i + BATCH_SIZE)));
		}
		return lots;
	}
}
