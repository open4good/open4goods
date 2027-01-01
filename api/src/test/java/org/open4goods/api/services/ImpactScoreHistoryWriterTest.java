package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.aggregation.services.batch.scores.AppliedScale;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * File handling of the ImpactScore history (GOU-5818); the content of a real batch is checked by
 * {@code ImpactScoreRealVerticalsTest}.
 */
class ImpactScoreHistoryWriterTest {

	private static final Clock DAY = Clock.fixed(Instant.parse("2026-12-30T10:00:00Z"), ZoneOffset.UTC);

	@Test
	void aSecondRunTheSameDayReplacesTheFilesOfTheDay(@TempDir Path folder) throws Exception {
		ImpactScoreHistoryWriter writer = new ImpactScoreHistoryWriter(folder, null, null, DAY);

		writer.write(vertical(), List.of(new Product(1L), new Product(2L)), Map.of(), ImpactScoreModels.NONE);
		writer.write(vertical(), List.of(new Product(3L)), Map.of(), ImpactScoreModels.NONE);

		try (InputStream in = new GZIPInputStream(Files.newInputStream(folder.resolve("tv/2026-12-30.csv.gz")))) {
			List<String> lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
			assertThat(lines).hasSize(2);
			assertThat(lines.get(1)).startsWith("3,");
		}
		try (var files = Files.list(folder.resolve("tv"))) {
			assertThat(files.map(f -> f.getFileName().toString()))
					.as("no temporary file left").containsExactlyInAnyOrder("2026-12-30.csv.gz", "2026-12-30.scale.json");
		}
	}

	@Test
	void copiesOnlyTheImpactScoreOpenDataFiles(@TempDir Path openData, @TempDir Path folder) throws Exception {
		Files.writeString(openData.resolve("impact-tv.zip"), "zip");
		Files.writeString(openData.resolve("impact-tv-manifest.json"), "{}");
		Files.writeString(openData.resolve("gtin-open-data.zip"), "gtin");
		Files.writeString(openData.resolve("isbn-open-data.zip"), "isbn");
		Files.createDirectory(openData.resolve("impact-folder"));

		new ImpactScoreHistoryWriter(folder, null, null, DAY).copyOpenData(openData);

		Path copy = folder.resolve("opendata/2026-12-30");
		try (var files = Files.list(copy)) {
			assertThat(files.map(f -> f.getFileName().toString()))
					.containsExactlyInAnyOrder("impact-tv.zip", "impact-tv-manifest.json");
		}
		assertThat(copy.resolve("impact-tv.zip")).hasContent("zip");
	}

	@Test
	void theFilesAreReadableByTheBackupAccount(@TempDir Path openData, @TempDir Path folder) throws Exception {
		Assumptions.assumeTrue(Files.getFileStore(folder).supportsFileAttributeView("posix"));
		Files.writeString(openData.resolve("impact-tv.zip"), "zip");
		ImpactScoreHistoryWriter writer = new ImpactScoreHistoryWriter(folder, null, null, DAY);

		writer.write(vertical(), List.of(new Product(1L)), Map.of(), ImpactScoreModels.NONE);
		writer.copyOpenData(openData);

		for (String name : List.of("tv/2026-12-30.csv.gz", "tv/2026-12-30.scale.json",
				"opendata/2026-12-30/impact-tv.zip")) {
			assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder.resolve(name))))
					.as(name).isEqualTo("rw-r--r--");
		}
	}

	@Test
	void aMissingOpenDataFolderIsLoggedNotThrown(@TempDir Path folder) {
		new ImpactScoreHistoryWriter(folder, null, null, DAY).copyOpenData(folder.resolve("missing"));

		assertThat(folder.resolve("opendata")).doesNotExist();
	}

	@Test
	void theScaleIdOfVersionTwoIsTheFingerprintOfTheAppliedScale(@TempDir Path folder) {
		VerticalConfig vertical = vertical();
		ImpactScoreV2Config v2 = new ImpactScoreV2Config();
		v2.setCriteriasPonderation(Map.of("WARRANTY", 0.6, "WEIGHT", 0.4));
		v2.setMinRealWeightCoverage(0.5);
		v2.setMinRealCriteriaCount(2);
		v2.setPositionLabels(List.of(new ImpactScorePositionLabel("best", 0.9)));
		vertical.getImpactScoreConfig().setV2(v2);
		vertical.getImpactScoreConfig().setMethodologyVersion(2);
		Map<String, AppliedScale> applied = Map.of(
				"WARRANTY", new AppliedScale("MINMAX_FIXED", 0.0, 5.0, "GREATER", 3, 2.0, 0.5),
				"WEIGHT", new AppliedScale("MINMAX_OBSERVED", 1.5, 80.0, "LOWER", 3, 40.0, 10.0));
		ImpactScoreHistoryWriter writer = new ImpactScoreHistoryWriter(folder, null, null, DAY);

		// Value of the code before version 3: the past days stay comparable
		assertThat(writer.scale(vertical, List.of(), applied, LocalDate.of(2026, 12, 30)))
				.containsEntry("scaleId", "bd069f23");
	}

	private static VerticalConfig vertical() {
		ImpactScoreConfig config = new ImpactScoreConfig();
		config.setCriteriasPonderation(Map.of("WARRANTY", 1.0));
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("tv");
		vertical.setImpactScoreConfig(config);
		return vertical;
	}
}
