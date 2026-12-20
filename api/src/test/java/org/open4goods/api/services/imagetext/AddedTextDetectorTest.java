package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.imagetext.ImageTextProperties.ModelFile;
import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The detector never stops the ingestion (GOU-4567): disabled or without model, it gives no verdict. */
@ExtendWith(OutputCaptureExtension.class)
class AddedTextDetectorTest {

	@TempDir
	Path tmp;

	@Test
	void disabledOrWithoutVerticalNothingIsLoaded() throws Exception {
		Path image = Files.createFile(tmp.resolve("image"));

		assertThat(detector(false, model("missing", "0"), Clock.systemUTC()).detect(image.toFile(), "tv")).isNull();
		assertThat(detector(true, model("missing", "0"), Clock.systemUTC()).detect(image.toFile(), null)).isNull();
		assertThat(tmp.resolve("models")).doesNotExist();
	}

	@Test
	void missingModelGivesNoVerdictAndIsNotTriedAgainForEachImage(CapturedOutput output) throws Exception {
		Clock clock = mock(Clock.class);
		Instant start = Instant.parse("2026-12-20T10:00:00Z");
		when(clock.instant()).thenReturn(start);
		AddedTextDetector detector = detector(true, model("missing", "0"), clock);
		Path image = Files.createFile(tmp.resolve("image"));

		assertThat(detector.detect(image.toFile(), "tv")).isNull();
		assertThat(detector.detect(image.toFile(), "tv")).isNull();
		assertThat(output.getAll().split("Image text models unavailable", -1)).hasSize(2);

		when(clock.instant()).thenReturn(start.plusSeconds(601));
		assertThat(detector.detect(image.toFile(), "tv")).isNull();
		assertThat(output.getAll().split("Image text models unavailable", -1)).hasSize(3);
	}

	@Test
	void aModelIsKeptOnlyWithTheExpectedContent() throws Exception {
		Path source = Files.writeString(tmp.resolve("source"), "model");
		Path folder = tmp.resolve("models");

		assertThatThrownBy(() -> ModelFiles.get(folder, "m.onnx", model("source", DigestUtils.sha256Hex("other"))))
				.isInstanceOf(IOException.class).hasMessageContaining("SHA-256");
		assertThat(folder).isEmptyDirectory();

		ModelFile expected = model("source", DigestUtils.sha256Hex("model"));
		assertThat(ModelFiles.get(folder, "m.onnx", expected)).hasContent("model");
		Files.delete(source);
		assertThat(ModelFiles.get(folder, "m.onnx", expected)).as("local copy").hasContent("model");
		assertThat(folder).isDirectoryNotContaining(file -> file.toString().endsWith(".part"));
	}

	private AddedTextDetector detector(boolean enabled, ModelFile model, Clock clock) {
		return new AddedTextDetector(new ImageTextProperties(enabled, model, model, 1, List.of("tv")),
				tmp.resolve("models"), mock(ImageMagickService.class), clock);
	}

	private ModelFile model(String name, String sha256) {
		return new ModelFile(tmp.resolve(name).toUri().toString(), sha256);
	}
}
