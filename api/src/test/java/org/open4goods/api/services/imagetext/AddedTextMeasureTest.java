package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.open4goods.api.services.imagetext.ImageTextProperties.ModelFile;
import org.open4goods.services.imageprocessing.service.ImageMagickService;

/**
 * Error of the detector on labelled images (GOU-4567), outside the CI: the images belong to the merchants and the
 * models are not in the repository. {@code IMAGE_TEXT_LABELS} is a tab separated file {@code set, file, vertical,
 * expected, note} and {@code IMAGE_TEXT_MODELS} the folder of {@code detection.onnx} and {@code recognition.onnx}.
 */
@EnabledIfEnvironmentVariable(named = "IMAGE_TEXT_LABELS", matches = ".+")
class AddedTextMeasureTest {

	private static final double MAX_ERROR = 0.10;

	@Test
	void errorStaysUnderTenPercentOnEachLabelledSet() throws Exception {
		List<String> lines = Files.readAllLines(Path.of(System.getenv("IMAGE_TEXT_LABELS")));
		Path models = Path.of(System.getenv("IMAGE_TEXT_MODELS"));
		ImageTextProperties properties = new ImageTextProperties(true,
				new ModelFile("file:unused", sha256(models.resolve("detection.onnx"))),
				new ModelFile("file:unused", sha256(models.resolve("recognition.onnx"))), 1,
				List.of("tv", "smartphones"));
		List<String> errors = new ArrayList<>();
		Map<String, int[]> counts = new TreeMap<>();
		long start = System.nanoTime();
		try (AddedTextDetector detector = new AddedTextDetector(properties, models, new ImageMagickService(),
				Clock.systemUTC())) {
			List<String> results = lines.parallelStream().map(line -> {
				String[] f = line.split("\t", -1);
				try {
					return line + "\t" + detector.detect(new File(f[1]), f[2]);
				} catch (Exception e) {
					return line + "\tfailed " + e.getMessage();
				}
			}).toList();
			for (String result : results) {
				String[] f = result.split("\t", -1);
				int[] c = counts.computeIfAbsent(f[0], k -> new int[4]);
				boolean expected = Boolean.parseBoolean(f[3]);
				boolean actual = "true".equals(f[5]);
				c[expected ? actual ? 0 : 2 : actual ? 1 : 3]++;
				assertThat(f[5]).as(result).isIn("true", "false");
				if (expected != actual) {
					errors.add((expected ? "missed  " : "wrong   ") + result);
				}
			}
		}
		errors.forEach(System.out::println);
		counts.forEach((set, c) -> System.out.printf("%s: %d images, found %d, wrong %d, missed %d, error %.1f %%%n", set,
				c[0] + c[1] + c[2] + c[3], c[0], c[1], c[2], 100d * (c[1] + c[2]) / (c[0] + c[1] + c[2] + c[3])));
		System.out.printf("%.0f s for %d images%n", (System.nanoTime() - start) / 1e9, lines.size());
		counts.forEach((set, c) -> assertThat((double) (c[1] + c[2]) / (c[0] + c[1] + c[2] + c[3])).as(set)
				.isLessThanOrEqualTo(MAX_ERROR));
	}

	private static String sha256(Path file) throws Exception {
		return org.apache.commons.codec.digest.DigestUtils.sha256Hex(Files.readAllBytes(file));
	}
}
