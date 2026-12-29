package org.open4goods.ui.services;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.ui.services.ProductPageFingerprint.Group;

/**
 * The product pages of the previous sitemap generation of one edition, and the date of their last visible change
 * (GOU-5590). The sitemap dates a page from it rather than from {@code Product.lastChange}, which moves with every
 * reading of the offers.
 *
 * <p>One file per edition, outside the folder served to the public. One line per page: its path, its vertical, its
 * {@link ProductPageFingerprint}, the epoch millisecond of its last visible change ({@code -} when unknown) and the
 * epoch millisecond it left the sitemap ({@code -} while listed). The first line holds the {@link
 * ProductPageFingerprint#VERSION} the fingerprints were computed with; {@code held} lines count the consecutive
 * generations a vertical was held by the massive exit guard.</p>
 *
 * <p>Rules of {@link #update}:</p>
 * <ul>
 *   <li>without previous state, the pages are recorded without a date;</li>
 *   <li>a page listed both times keeps its date unless a group of its fingerprint changed, then it is dated now;</li>
 *   <li>a page new to the sitemap is dated now; a page that left the sitemap is kept {@link #EXIT_RETENTION}, and
 *       keeps its date when it comes back unchanged;</li>
 *   <li>when more than {@link #MASSIVE_EXIT_RATIO} of the listed pages of an exported vertical, and at least
 *       {@link #MASSIVE_EXIT_MIN}, leave at once, the previous state of the vertical is kept, for
 *       {@link #MAX_HELD_RUNS} generations at most.</li>
 * </ul>
 */
final class SitemapLastModState {

	/** First word of the file. */
	static final String HEADER = "sitemap-lastmod-state";

	/** How long a page that left the sitemap is remembered. */
	static final Duration EXIT_RETENTION = Duration.ofDays(90);

	/** Share of the listed pages of a vertical whose exit at once holds the vertical's previous state. */
	static final double MASSIVE_EXIT_RATIO = 0.2;

	/** Fewer exits never hold a vertical: a small vertical losing a page or two is not a massive exit. */
	static final int MASSIVE_EXIT_MIN = 10;

	/** Consecutive generations a vertical can be held before its exits are accepted. */
	static final int MAX_HELD_RUNS = 3;

	private static final String HELD = "held";
	private static final String NONE = "-";

	/**
	 * A page of the state.
	 *
	 * @param vertical    vertical id
	 * @param fingerprint fingerprint of the page when last listed
	 * @param lastChange  epoch millisecond of its last visible change, {@code null} when unknown
	 * @param exitedAt    epoch millisecond it left the sitemap, {@code null} while listed
	 */
	record Entry(String vertical, ProductPageFingerprint fingerprint, Long lastChange, Long exitedAt) {

		boolean listed() {
			return exitedAt == null;
		}
	}

	/**
	 * A page listed by this generation.
	 *
	 * @param path        canonical path, starting with a slash
	 * @param vertical    vertical id
	 * @param fingerprint fingerprint of the page
	 */
	record Observation(String path, String vertical, ProductPageFingerprint fingerprint) {
	}

	/**
	 * Counts of one vertical for the stats log.
	 *
	 * @param changedByGroup pages changed per group, a page counting once in each group that changed
	 * @param changed        pages changed
	 * @param entered        pages that entered the sitemap
	 * @param exited         pages that left it
	 * @param held           whether the massive exit guard kept the previous state of the vertical
	 * @param heldExits      pages missing from a held vertical
	 */
	record VerticalReport(Map<Group, Integer> changedByGroup, int changed, int entered, int exited, boolean held,
			int heldExits) {
	}

	/**
	 * Result of {@link #update}.
	 *
	 * @param state       the state to write
	 * @param lastChanges epoch millisecond of the last visible change per listed path, absent when unknown
	 * @param reports     counts per vertical id, sorted
	 * @param changed     paths changed
	 * @param entered     paths that entered the sitemap
	 * @param exited      paths that left it
	 * @param baseline    whether there was no previous state
	 */
	record Outcome(SitemapLastModState state, Map<String, Long> lastChanges, Map<String, VerticalReport> reports,
			List<String> changed, List<String> entered, List<String> exited, boolean baseline) {
	}

	private final Map<String, Entry> entries;
	private final Map<String, Integer> heldRuns;

	SitemapLastModState(Map<String, Entry> entries, Map<String, Integer> heldRuns) {
		this.entries = entries;
		this.heldRuns = heldRuns;
	}

	Map<String, Entry> entries() {
		return entries;
	}

	Map<String, Integer> heldRuns() {
		return heldRuns;
	}

	/**
	 * Compares the pages of this generation with the previous state.
	 *
	 * @param previous          previous state, {@code null} when absent or unreadable
	 * @param observed          the pages this generation lists, unique paths
	 * @param exportedVerticals the verticals this generation exported: only they can be held
	 * @param now               epoch millisecond of this generation, the date of a change
	 * @return the new state, the dates and the counts
	 */
	static Outcome update(SitemapLastModState previous, List<Observation> observed, Set<String> exportedVerticals,
			long now) {
		Map<String, Entry> next = new LinkedHashMap<>();
		Map<String, Long> lastChanges = new HashMap<>();
		Map<String, Counts> counts = new TreeMap<>();
		List<String> changed = new ArrayList<>();
		List<String> entered = new ArrayList<>();
		List<String> exited = new ArrayList<>();

		if (previous == null) {
			for (Observation observation : observed) {
				next.put(observation.path(), new Entry(observation.vertical(), observation.fingerprint(), null, null));
				counts.computeIfAbsent(observation.vertical(), vertical -> new Counts());
			}
			return new Outcome(new SitemapLastModState(next, new TreeMap<>()), lastChanges, reports(counts), changed,
					entered, exited, true);
		}

		Set<String> observedPaths = new HashSet<>();
		observed.forEach(observation -> observedPaths.add(observation.path()));
		Set<String> held = heldVerticals(previous, observedPaths, exportedVerticals);
		Map<String, Integer> heldRuns = new TreeMap<>();
		held.forEach(vertical -> heldRuns.put(vertical, previous.heldRuns.getOrDefault(vertical, 0) + 1));

		for (Observation observation : observed) {
			Counts verticalCounts = counts.computeIfAbsent(observation.vertical(), vertical -> new Counts());
			Entry before = previous.entries.get(observation.path());
			if (held.contains(observation.vertical())) {
				// The previous state of the vertical stands: a page it did not know is dated by a later generation
				if (before != null) {
					next.put(observation.path(), before);
					putDate(lastChanges, observation.path(), before.lastChange());
				}
				continue;
			}
			Long lastChange;
			if (before == null) {
				lastChange = now;
				entered.add(observation.path());
				verticalCounts.entered++;
			} else {
				Set<Group> groups = before.fingerprint().changedGroups(observation.fingerprint());
				lastChange = groups.isEmpty() ? before.lastChange() : Long.valueOf(now);
				if (!before.listed()) {
					entered.add(observation.path());
					verticalCounts.entered++;
				} else if (!groups.isEmpty()) {
					changed.add(observation.path());
					verticalCounts.changed++;
					groups.forEach(group -> verticalCounts.changedByGroup.merge(group, 1, Integer::sum));
				}
			}
			next.put(observation.path(), new Entry(observation.vertical(), observation.fingerprint(), lastChange, null));
			putDate(lastChanges, observation.path(), lastChange);
		}

		for (Map.Entry<String, Entry> previousEntry : previous.entries.entrySet()) {
			String path = previousEntry.getKey();
			Entry before = previousEntry.getValue();
			if (observedPaths.contains(path)) {
				continue;
			}
			if (held.contains(before.vertical())) {
				next.put(path, before);
				if (before.listed()) {
					counts.computeIfAbsent(before.vertical(), vertical -> new Counts()).heldExits++;
				}
			} else if (!before.listed()) {
				if (now - before.exitedAt() < EXIT_RETENTION.toMillis()) {
					next.put(path, before);
				}
			} else {
				next.put(path, new Entry(before.vertical(), before.fingerprint(), before.lastChange(), now));
				exited.add(path);
				counts.computeIfAbsent(before.vertical(), vertical -> new Counts()).exited++;
			}
		}
		held.forEach(vertical -> counts.computeIfAbsent(vertical, key -> new Counts()).held = true);
		return new Outcome(new SitemapLastModState(next, heldRuns), lastChanges, reports(counts), changed, entered,
				exited, false);
	}

	/** Exported verticals losing a massive share of their listed pages, unless held too long already. */
	private static Set<String> heldVerticals(SitemapLastModState previous, Set<String> observedPaths,
			Set<String> exportedVerticals) {
		Map<String, int[]> listedAndMissing = new HashMap<>();
		previous.entries.forEach((path, entry) -> {
			if (entry.listed() && exportedVerticals.contains(entry.vertical())) {
				int[] values = listedAndMissing.computeIfAbsent(entry.vertical(), vertical -> new int[2]);
				values[0]++;
				if (!observedPaths.contains(path)) {
					values[1]++;
				}
			}
		});
		Set<String> held = new HashSet<>();
		listedAndMissing.forEach((vertical, values) -> {
			boolean massive = values[1] >= MASSIVE_EXIT_MIN && values[1] > MASSIVE_EXIT_RATIO * values[0];
			if (massive && previous.heldRuns.getOrDefault(vertical, 0) < MAX_HELD_RUNS) {
				held.add(vertical);
			}
		});
		return held;
	}

	private static void putDate(Map<String, Long> lastChanges, String path, Long lastChange) {
		if (lastChange != null) {
			lastChanges.put(path, lastChange);
		}
	}

	private static Map<String, VerticalReport> reports(Map<String, Counts> counts) {
		Map<String, VerticalReport> reports = new TreeMap<>();
		counts.forEach((vertical, c) -> reports.put(vertical,
				new VerticalReport(Map.copyOf(c.changedByGroup), c.changed, c.entered, c.exited, c.held, c.heldExits)));
		return reports;
	}

	/**
	 * Reads a state file.
	 *
	 * @param file state file
	 * @return the state, {@code null} when the file does not exist; a state written under another
	 *         {@link ProductPageFingerprint#VERSION} has unknown fingerprints and its dates
	 * @throws IOException              when the file cannot be read
	 * @throws IllegalArgumentException when the file is not a state file
	 */
	static SitemapLastModState read(Path file) throws IOException {
		if (!Files.exists(file)) {
			return null;
		}
		try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			String header = reader.readLine();
			String[] headerParts = header == null ? new String[0] : header.split("\t", -1);
			if (headerParts.length != 2 || !HEADER.equals(headerParts[0])) {
				throw new IllegalArgumentException("Missing header line");
			}
			boolean sameVersion = String.valueOf(ProductPageFingerprint.VERSION).equals(headerParts[1]);
			Map<String, Entry> entries = new LinkedHashMap<>();
			Map<String, Integer> heldRuns = new TreeMap<>();
			String line;
			int lineNumber = 1;
			while ((line = reader.readLine()) != null) {
				lineNumber++;
				String[] parts = line.split("\t", -1);
				if (parts.length == 3 && HELD.equals(parts[0])) {
					heldRuns.put(parts[1], Integer.parseInt(parts[2]));
				} else if (parts.length == 5 && parts[0].startsWith("/") && !parts[1].isEmpty()) {
					// Another version may have other groups: its digests are not compared, its dates stand
					ProductPageFingerprint fingerprint = sameVersion ? ProductPageFingerprint.parse(parts[2])
							: ProductPageFingerprint.unknown();
					entries.put(parts[0], new Entry(parts[1], fingerprint, epoch(parts[3]), epoch(parts[4])));
				} else {
					throw new IllegalArgumentException("Unreadable line " + lineNumber);
				}
			}
			return new SitemapLastModState(entries, heldRuns);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Unreadable number: " + e.getMessage(), e);
		}
	}

	/**
	 * Writes the state atomically: a temporary sibling moved over the previous file.
	 *
	 * @param file state file
	 * @throws IOException when the file cannot be written
	 */
	void write(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling("." + file.getFileName() + ".tmp");
		try {
			try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				writer.write(HEADER + "\t" + ProductPageFingerprint.VERSION + "\n");
				for (Map.Entry<String, Integer> held : heldRuns.entrySet()) {
					writer.write(HELD + "\t" + held.getKey() + "\t" + held.getValue() + "\n");
				}
				for (Map.Entry<String, Entry> entry : entries.entrySet()) {
					if (StringUtils.containsAny(entry.getKey(), '\t', '\n', '\r')) {
						// Not a URL path of the site, and would break the line format
						continue;
					}
					Entry value = entry.getValue();
					writer.write(entry.getKey() + "\t" + value.vertical() + "\t" + value.fingerprint() + "\t"
							+ text(value.lastChange()) + "\t" + text(value.exitedAt()) + "\n");
				}
			}
			try {
				Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(tmp);
		}
	}

	private static Long epoch(String value) {
		return NONE.equals(value) ? null : Long.valueOf(value);
	}

	private static String text(Long epoch) {
		return epoch == null ? NONE : epoch.toString();
	}

	/** Mutable counts of a vertical while comparing. */
	private static final class Counts {
		private final Map<Group, Integer> changedByGroup = new EnumMap<>(Group.class);
		private int changed;
		private int entered;
		private int exited;
		private boolean held;
		private int heldExits;
	}
}
