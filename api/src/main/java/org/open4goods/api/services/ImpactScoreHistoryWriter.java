package org.open4goods.api.services;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import org.open4goods.api.services.aggregation.services.batch.scores.AppliedScale;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.model.impactscore.ImpactScoreSnapshotBuilder;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Durable ImpactScore history (GOU-5818), outside the product index: after each batch of a vertical whose ImpactScore
 * checks pass, one line per product and the scale of the run; after each open data pass, a dated copy of the
 * ImpactScore files.
 *
 * <pre>
 * &lt;folder&gt;/&lt;vertical&gt;/&lt;YYYY-MM-DD&gt;.csv.gz        one line per product of the cohort
 * &lt;folder&gt;/&lt;vertical&gt;/&lt;YYYY-MM-DD&gt;.scale.json    bounds, weights and statistics of the run
 * &lt;folder&gt;/opendata/&lt;YYYY-MM-DD&gt;/impact-*         copy of the published ImpactScore open data
 * </pre>
 *
 * <p>The date is the Paris day of the run: a second run the same day replaces the files of the day. Every file is
 * written to a temporary file of the same folder, then renamed. Nothing is ever purged. A failure is logged and
 * never thrown: the batch and the open data pass go on. Format: {@code docs/impactscore/snapshots.md}.
 */
public class ImpactScoreHistoryWriter {

	private static final Logger logger = LoggerFactory.getLogger(ImpactScoreHistoryWriter.class);

	/** Day of a run, in the timezone of the batches and of the open data cron. */
	static final ZoneId ZONE = ZoneId.of("Europe/Paris");

	/** Columns of the score file, in order. */
	static final List<String> COLUMNS = List.of("gtin", "status", "notRatedReason", "score", "position", "ratedCount",
			"coverage", "methodologyVersion", "methodologyRevision", "scaleId", "modelGroup");

	/** Status of a product of the cohort excluded from the scoring; its causes fill {@code notRatedReason}. */
	static final String EXCLUDED = "EXCLUDED";

	/** Name of the open data copies folder, next to the vertical folders. */
	static final String OPEN_DATA_FOLDER = "opendata";

	private static final String OPEN_DATA_PREFIX = "impact-";

	private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

	private final Path folder;
	private final String applicationVersion;
	private final String applicationCommit;
	private final Clock clock;

	/**
	 * @param folder             history folder, created when missing
	 * @param applicationVersion closest release tag of the running build, may be {@code null}
	 * @param applicationCommit  commit of the running build, may be {@code null}
	 * @param clock              dates the files
	 */
	public ImpactScoreHistoryWriter(Path folder, String applicationVersion, String applicationCommit, Clock clock) {
		this.folder = Objects.requireNonNull(folder, "folder");
		this.applicationVersion = blankToNull(applicationVersion);
		this.applicationCommit = blankToNull(applicationCommit);
		this.clock = Objects.requireNonNull(clock, "clock");
	}

	/**
	 * Writes the score file and the scale file of a vertical for the day. Never throws.
	 *
	 * @param vertical the vertical, already scored
	 * @param cohort   its products having offers, excluded ones included
	 * @param scales   normalization applied to each score of the run
	 * @param models   the models the run counted once, {@link ImpactScoreModels#NONE} when it counted each product
	 */
	public void write(VerticalConfig vertical, Collection<Product> cohort, Map<String, AppliedScale> scales,
			ImpactScoreModels models) {
		try {
			LocalDate day = LocalDate.now(clock.withZone(ZONE));
			Path verticalFolder = folder.resolve(vertical.getId());
			Map<String, Object> scale = scale(vertical, cohort, scales == null ? Map.of() : scales, day);
			String scaleId = (String) scale.get("scaleId");
			Path scaleFile = verticalFolder.resolve(day + ".scale.json");
			writeAtomically(scaleFile, out -> JSON.writeValue(out, scale));
			Path scoreFile = verticalFolder.resolve(day + ".csv.gz");
			writeAtomically(scoreFile, out -> writeScores(out, cohort, scaleId, models));
			logger.info("ImpactScore history of {} written: {} ({} bytes, {} lines), {} ({} bytes), scale {}",
					vertical.getId(), scoreFile, Files.size(scoreFile), cohort.size(), scaleFile, Files.size(scaleFile),
					scaleId);
		} catch (Exception e) {
			logger.error("ImpactScore history not written for vertical {}, the batch goes on", vertical.getId(), e);
		}
	}

	/**
	 * Copies the ImpactScore files ({@code impact-*}) of the published open data into
	 * {@code <folder>/opendata/<YYYY-MM-DD>/}. The gtin and isbn datasets are not copied. Never throws.
	 *
	 * @param openDataDirectory folder of the published open data files
	 */
	public void copyOpenData(Path openDataDirectory) {
		try {
			Path target = folder.resolve(OPEN_DATA_FOLDER).resolve(LocalDate.now(clock.withZone(ZONE)).toString());
			long bytes = 0;
			int files = 0;
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(openDataDirectory, OPEN_DATA_PREFIX + "*")) {
				for (Path source : stream) {
					if (!Files.isRegularFile(source)) {
						continue;
					}
					writeAtomically(target.resolve(source.getFileName().toString()), out -> Files.copy(source, out));
					bytes += Files.size(source);
					files++;
				}
			}
			logger.info("ImpactScore open data copied to {}: {} files, {} bytes", target, files, bytes);
		} catch (Exception e) {
			logger.error("ImpactScore open data not copied from {}, the pass goes on", openDataDirectory, e);
		}
	}

	/**
	 * The scale of the run, in the order of the file. Up to version 2, {@code scaleId} fingerprints what decides a score
	 * (version, thresholds, weights, methods, bounds, p25 of each criterion), not the date, the build or the statistics.
	 * In version 3 the scale is frozen: {@code scaleId} is the {@link ImpactScoreConfig#getScaleRevision()} of its file,
	 * the same every day, and each criterion also has the {@code lowValue} given to an unknown value.
	 */
	Map<String, Object> scale(VerticalConfig vertical, Collection<Product> cohort, Map<String, AppliedScale> scales,
			LocalDate day) {
		ImpactScoreConfig config = vertical.getImpactScoreConfig() == null ? new ImpactScoreConfig()
				: vertical.getImpactScoreConfig();
		List<Product> rated = cohort.stream().filter(p -> !p.isExcluded()).filter(ImpactScoreHistoryWriter::isRated)
				.toList();
		List<Double> scores = rated.stream().map(p -> ImpactScoreSnapshotBuilder.ratedScore(p, p.getImpactScoreMeta()))
				.filter(Objects::nonNull).toList();

		Map<String, Object> thresholds = new LinkedHashMap<>();
		thresholds.put("minRealWeightCoverage", config.minRealWeightCoverage());
		thresholds.put("minRealCriteriaCount", config.minRealCriteriaCount());
		thresholds.put("minRatedForPositionLabel", config.minRatedForPositionLabel());
		Map<String, Double> labels = new LinkedHashMap<>();
		for (ImpactScorePositionLabel label : config.positionLabels()) {
			labels.put(label.getLevel(), label.getMinBetterThan());
		}
		thresholds.put("positionLabels", labels);

		StringBuilder canonical = new StringBuilder();
		canonical.append("v=").append(config.effectiveMethodologyVersion()).append(';');
		canonical.append("coverage=").append(canonical(config.minRealWeightCoverage())).append(';');
		canonical.append("criteria=").append(config.minRealCriteriaCount()).append(';');
		canonical.append("labelMin=").append(config.minRatedForPositionLabel()).append(';');
		labels.forEach((level, min) -> canonical.append("label:").append(level).append('=').append(canonical(min)).append(';'));

		Map<String, Object> criteria = new LinkedHashMap<>();
		new TreeMap<>(config.activeCriteriasPonderation()).forEach((key, weight) -> {
			AppliedScale applied = scales.get(key);
			Double p25 = quantile(rated.stream().map(p -> relativeValue(p, key)).filter(Objects::nonNull).toList(), 0.25);
			Map<String, Object> criterion = new LinkedHashMap<>();
			criterion.put("weight", weight);
			criterion.put("method", applied == null ? null : applied.method());
			criterion.put("betterIs", applied == null ? null : applied.betterIs());
			criterion.put("lowerBound", applied == null ? null : applied.lowerBound());
			criterion.put("upperBound", applied == null ? null : applied.upperBound());
			criterion.put("count", applied == null ? null : applied.count());
			criterion.put("mean", applied == null ? null : applied.mean());
			criterion.put("stdDev", applied == null ? null : applied.stdDev());
			criterion.put("p25Relative", p25);
			if (config.isV3Active()) {
				criterion.put("lowValue", lowValue(config, key));
			}
			criteria.put(key, criterion);
			canonical.append(key).append('|').append(canonical(weight)).append('|')
					.append(applied == null ? "-" : applied.method()).append('|')
					.append(canonical(applied == null ? null : applied.lowerBound())).append('|')
					.append(canonical(applied == null ? null : applied.upperBound())).append('|')
					.append(canonical(p25)).append(';');
		});

		Map<String, Object> ret = new LinkedHashMap<>();
		ret.put("vertical", vertical.getId());
		ret.put("date", day.toString());
		ret.put("generatedAt", clock.instant().toString());
		ret.put("applicationVersion", applicationVersion);
		ret.put("applicationCommit", applicationCommit);
		ret.put("methodologyVersion", config.effectiveMethodologyVersion());
		ret.put("methodologyRevision", config.getMethodologyRevision());
		ret.put("scaleId", config.isV3Active() ? config.getScaleRevision() : fingerprint(canonical.toString()));
		ret.put("cohortCount", cohort.size());
		ret.put("excludedCount", cohort.stream().filter(Product::isExcluded).count());
		ret.put("ratedCount", rated.size());
		ret.put("medianScore", quantile(scores, 0.5));
		ret.put("thresholds", thresholds);
		ret.put("criteria", criteria);
		return ret;
	}

	/** Low value of a criterion in version 3, {@code null} for a brand criterion, which has none. */
	private static Double lowValue(ImpactScoreConfig config, String key) {
		ImpactScoreScale.Criterion criterion = config.getScale() == null ? null
				: config.getScale().getCriteria().get(key);
		return criterion == null ? null : criterion.getLowValue();
	}

	/** One line of the score file, in the order of {@link #COLUMNS}. */
	static List<String> row(Product product, String scaleId, ImpactScoreModels models) {
		ImpactScoreMeta meta = product.getImpactScoreMeta();
		List<String> row = new ArrayList<>(COLUMNS.size());
		row.add(product.gtin());
		if (product.isExcluded()) {
			row.add(EXCLUDED);
			row.add(String.join("|", product.getExcludedCauses() == null ? List.of()
					: product.getExcludedCauses().stream().sorted().toList()));
		} else {
			row.add(meta == null ? null : meta.getStatus());
			row.add(meta == null ? null : meta.getNotRatedReason());
		}
		boolean rated = !product.isExcluded() && isRated(product);
		row.add(rated ? decimal(ImpactScoreSnapshotBuilder.ratedScore(product, meta)) : null);
		boolean ranked = rated && product.getRanking() != null && product.getRanking().getGlobalCount() > 0;
		row.add(ranked ? Long.toString(product.getRanking().getGlobalPosition()) : null);
		row.add(ranked ? Long.toString(product.getRanking().getGlobalCount()) : null);
		row.add(meta == null ? null : decimal(meta.getRealWeightCoverage()));
		row.add(meta == null || meta.getMethodologyVersion() == null ? null : meta.getMethodologyVersion().toString());
		row.add(meta == null ? null : meta.getMethodologyRevision());
		row.add(scaleId);
		// Only what the ranks of the run counted once: the indexer counts these lines once too (GOU-5878)
		row.add(models.id(product));
		return row;
	}

	private void writeScores(OutputStream out, Collection<Product> cohort, String scaleId, ImpactScoreModels models)
			throws IOException {
		GZIPOutputStream gzip = new GZIPOutputStream(out);
		Writer writer = new OutputStreamWriter(gzip, StandardCharsets.UTF_8);
		writer.write(String.join(",", COLUMNS));
		writer.write('\n');
		List<Product> sorted = cohort.stream().sorted(Comparator.comparing(Product::gtin, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
		for (Product product : sorted) {
			List<String> row = row(product, scaleId, models);
			for (int i = 0; i < row.size(); i++) {
				if (i > 0) {
					writer.write(',');
				}
				writer.write(csv(row.get(i)));
			}
			writer.write('\n');
		}
		writer.flush();
		gzip.finish();
	}

	private static boolean isRated(Product product) {
		ImpactScoreMeta meta = product.getImpactScoreMeta();
		return meta != null && ImpactScoreMeta.Status.RATED.name().equals(meta.getStatus());
	}

	/** Relative value (0 to 5) of a real criterion of the product, {@code null} when missing or imputed. */
	private static Double relativeValue(Product product, String key) {
		Score score = product.getScores() == null ? null : product.getScores().get(key);
		if (score == null || Boolean.TRUE.equals(score.getVirtual()) || score.getRelativ() == null) {
			return null;
		}
		return score.getRelativ().getValue();
	}

	/** Linear-interpolation quantile, as the monthly snapshot; {@code null} without value. */
	static Double quantile(List<Double> values, double q) {
		if (values.isEmpty()) {
			return null;
		}
		List<Double> sorted = values.stream().sorted().toList();
		double rank = q * (sorted.size() - 1);
		int low = (int) Math.floor(rank);
		int high = (int) Math.ceil(rank);
		return sorted.get(low) + (sorted.get(high) - sorted.get(low)) * (rank - low);
	}

	private static String canonical(Double value) {
		return value == null ? "-" : String.format(Locale.ROOT, "%.6g", value);
	}

	private static String fingerprint(String canonical) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash).substring(0, 8);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String decimal(Double value) {
		if (value == null || value.isNaN() || value.isInfinite()) {
			return null;
		}
		return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	private static String csv(String value) {
		if (value == null) {
			return "";
		}
		if (value.indexOf(',') < 0 && value.indexOf('"') < 0 && value.indexOf('\n') < 0 && value.indexOf('\r') < 0) {
			return value;
		}
		return '"' + value.replace("\"", "\"\"") + '"';
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}

	/** Writes to a temporary file of the same folder, then renames it over the target. */
	private static void writeAtomically(Path target, OutputWriter content) throws IOException {
		Files.createDirectories(target.getParent());
		Path tmp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
		try {
			try (OutputStream out = Files.newOutputStream(tmp)) {
				content.write(out);
			}
			makeReadable(tmp);
			Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(tmp);
		}
	}

	/**
	 * Sets {@code rw-r--r--}: temporary files are created as 0600, which the read-only account that copies the history
	 * off the host cannot read (GOU-5834). No-op on file systems without POSIX permissions.
	 */
	private static void makeReadable(Path path) throws IOException {
		try {
			Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-r--r--"));
		} catch (UnsupportedOperationException e) {
			logger.debug("POSIX permissions not supported for {}", path);
		}
	}

	@FunctionalInterface
	private interface OutputWriter {
		void write(OutputStream out) throws IOException;
	}
}
