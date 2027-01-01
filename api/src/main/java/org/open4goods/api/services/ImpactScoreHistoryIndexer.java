package org.open4goods.api.services;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import org.open4goods.model.impactscore.ImpactScoreHistory;
import org.open4goods.model.impactscore.ImpactScoreHistory.Point;
import org.open4goods.model.impactscore.ImpactScoreHistoryBuilder;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the index of the ImpactScore history of the products (GOU-5827) from the daily files of
 * {@link ImpactScoreHistoryWriter}, and from nothing else.
 *
 * <p>After each batch of a vertical, all its files are read again (a year is a few MB) and the documents of the
 * products of its latest file are replaced: a day replaced by a second batch, a missed run or an imported file needs no
 * special case. {@link #rebuild()} drops the index and writes it again from every file.
 */
public class ImpactScoreHistoryIndexer {

	private static final Logger logger = LoggerFactory.getLogger(ImpactScoreHistoryIndexer.class);

	private static final Pattern SCORE_FILE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})\\.csv\\.gz");
	private static final Pattern GTIN = Pattern.compile("\\d{1,18}");

	private final Path folder;
	private final ImpactScoreHistoryRepository repository;

	/**
	 * What a full rebuild wrote.
	 *
	 * @param verticals vertical folders read
	 * @param files     daily files read
	 * @param products  documents written, one per GTIN
	 */
	public record Rebuild(int verticals, int files, int products) {
	}

	/** The files of a vertical, read: histories by GTIN, and GTINs of the latest file, rated or not. */
	private record VerticalHistory(Map<String, ImpactScoreHistoryBuilder> builders, Set<String> latestGtins, int files) {
	}

	/**
	 * @param folder     folder of the daily files, the one of {@link ImpactScoreHistoryWriter}
	 * @param repository storage of the index
	 */
	public ImpactScoreHistoryIndexer(Path folder, ImpactScoreHistoryRepository repository) {
		this.folder = Objects.requireNonNull(folder, "folder");
		this.repository = Objects.requireNonNull(repository, "repository");
	}

	/**
	 * Updates the products of the latest file of a vertical. Never throws: the batch goes on. A product that left the
	 * vertical is not in that file, so its document is left to its new vertical.
	 *
	 * @param verticalId the vertical, whose file of the day is already written
	 */
	public synchronized void index(String verticalId) {
		try {
			VerticalHistory history = read(folder.resolve(verticalId));
			List<ImpactScoreHistory> documents = history.builders().entrySet().stream()
					.filter(e -> history.latestGtins().contains(e.getKey()))
					.map(e -> e.getValue().build(verticalId)).toList();
			repository.saveAll(documents);
			logger.info("ImpactScore history of {} indexed: {} products from {} files", verticalId, documents.size(),
					history.files());
		} catch (Exception e) {
			logger.error("ImpactScore history not indexed for vertical {}, the batch goes on", verticalId, e);
		}
	}

	/**
	 * Drops the index and writes it again from all the files. A GTIN seen in several verticals keeps the history of the
	 * one that rated it last.
	 *
	 * @return what was written
	 * @throws IOException when a file cannot be read; the index is then incomplete, run it again
	 */
	public synchronized Rebuild rebuild() throws IOException {
		List<Path> verticals = new ArrayList<>();
		if (Files.isDirectory(folder)) {
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, Files::isDirectory)) {
				stream.forEach(verticals::add);
			}
		}
		verticals.removeIf(v -> ImpactScoreHistoryWriter.OPEN_DATA_FOLDER.equals(v.getFileName().toString()));
		verticals.sort(null);

		repository.deleteAll();
		Map<String, String> lastDays = new HashMap<>();
		int files = 0;
		for (Path vertical : verticals) {
			VerticalHistory history = read(vertical);
			files += history.files();
			List<ImpactScoreHistory> documents = new ArrayList<>();
			history.builders().forEach((gtin, builder) -> {
				ImpactScoreHistory document = builder.build(vertical.getFileName().toString());
				String day = document.points().getLast().date();
				String known = lastDays.get(gtin);
				if (known == null || known.compareTo(day) < 0) {
					lastDays.put(gtin, day);
					documents.add(document);
				}
			});
			repository.saveAll(documents);
		}
		Rebuild result = new Rebuild(verticals.size(), files, lastDays.size());
		logger.info("ImpactScore history index rebuilt: {}", result);
		return result;
	}

	private static VerticalHistory read(Path verticalFolder) throws IOException {
		List<Path> files = new ArrayList<>();
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(verticalFolder,
				f -> SCORE_FILE.matcher(f.getFileName().toString()).matches())) {
			stream.forEach(files::add);
		}
		// The name is the day: the order of the names is the order of the days
		files.sort(null);

		Map<String, ImpactScoreHistoryBuilder> builders = new HashMap<>();
		Set<String> gtins = Set.of();
		for (Path file : files) {
			try {
				gtins = readDay(file, builders);
			} catch (IOException | RuntimeException e) {
				throw new IOException("Unreadable ImpactScore history file " + file, e);
			}
		}
		return new VerticalHistory(builders, gtins, files.size());
	}

	/** Adds the rated products of a daily file to their history. Returns the GTINs of the file, rated or not. */
	private static Set<String> readDay(Path file, Map<String, ImpactScoreHistoryBuilder> builders) throws IOException {
		String day = LocalDate.parse(file.getFileName().toString().substring(0, 10)).toString();
		Set<String> gtins = new HashSet<>();
		List<Row> rated = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
			String header = reader.readLine();
			List<String> columns = header == null ? List.of() : List.of(header.split(",", -1));
			for (String line = reader.readLine(); line != null; line = reader.readLine()) {
				Row row = new Row(columns, line.split(",", -1));
				if (!GTIN.matcher(row.text("gtin")).matches()) {
					continue;
				}
				gtins.add(row.gtin());
				// Only the reason of an excluded or not rated product is ever quoted: a rated line splits on commas
				if (ImpactScoreMeta.Status.RATED.name().equals(row.text("status")) && !row.text("score").isEmpty()) {
					rated.add(row);
				}
			}
		}

		// The pages of a model share one position, and count once in ratedCount (GOU-5878)
		Set<String> models = new HashSet<>();
		long[] positions = rated.stream().filter(r -> !r.text("position").isEmpty())
				.filter(r -> r.text("modelGroup").isEmpty() || models.add(r.text("modelGroup")))
				.mapToLong(r -> Long.parseLong(r.text("position"))).sorted().toArray();
		Set<String> done = new HashSet<>();
		for (Row row : rated) {
			if (done.add(row.gtin())) {
				builders.computeIfAbsent(row.gtin(), ImpactScoreHistoryBuilder::new)
						.add(row.point(day, positions), row.text("methodologyRevision"),
								row.text("modelGroup"));
			}
		}
		return gtins;
	}

	/** One line of a daily file. */
	private record Row(List<String> columns, String[] values) {

		String text(String column) {
			int index = columns.indexOf(column);
			if (index < 0) {
				throw new IllegalArgumentException("Column " + column + " missing");
			}
			return index < values.length ? values[index] : "";
		}

		/** Barcode without leading zeros, as the id of the product. */
		String gtin() {
			return Long.toString(Long.parseLong(text("gtin")));
		}

		/** Tied products share a position: those placed after are counted, not deduced from the position. */
		Point point(String day, long[] sortedPositions) {
			Long placedAfter = null;
			Long ratedCount = null;
			if (!text("position").isEmpty() && !text("ratedCount").isEmpty()) {
				ratedCount = Long.valueOf(text("ratedCount"));
				placedAfter = (long) sortedPositions.length
						- firstAfter(sortedPositions, Long.parseLong(text("position")));
			}
			String version = text("methodologyVersion");
			String scaleId = text("scaleId");
			// A score without recorded version is of version 1 (ImpactScoreMeta)
			return new Point(day, Double.parseDouble(text("score")), placedAfter, ratedCount,
					version.isEmpty() ? 1 : Integer.parseInt(version), scaleId.isEmpty() ? null : scaleId);
		}

		private static int firstAfter(long[] sorted, long position) {
			int low = 0;
			int high = sorted.length;
			while (low < high) {
				int middle = (low + high) >>> 1;
				if (sorted[middle] <= position) {
					low = middle + 1;
				} else {
					high = middle;
				}
			}
			return low;
		}
	}
}
