package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.imageio.ImageIO;

import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.imagetext.ImageTextProperties.ModelFile;
import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

/** The detector never stops the ingestion (GOU-4567): disabled or without model, it gives no verdict. */
@ExtendWith(OutputCaptureExtension.class)
class AddedTextDetectorTest {

	@TempDir
	Path tmp;

	/** The shipped settings: off, with both models pinned. */
	@Test
	void theApplicationSettingsAreBound() throws Exception {
		MutablePropertySources sources = new MutablePropertySources();
		new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
				.forEach(sources::addLast);

		ImageTextProperties properties = new Binder(ConfigurationPropertySources.from(sources))
				.bind("image-text", ImageTextProperties.class).get();

		assertThat(properties.isEnabled()).isFalse();
		assertThat(properties.getThreads()).isEqualTo(1);
		assertThat(properties.getScreenVerticals()).containsExactly("tv", "smartphones");
		assertThat(List.of(properties.getDetection(), properties.getRecognition())).allSatisfy(model -> {
			assertThat(model.getUrl()).startsWith("https://").contains("/resolve/1cfba2e9");
			assertThat(model.getSha256()).hasSize(64);
		});
	}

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

	/** Freeing a model while it runs crashes the JVM. */
	@Test
	void closeWaitsForTheImageBeingAnalysedThenRefusesTheNext() throws Exception {
		File image = tmp.resolve("image.png").toFile();
		ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", image);
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		TextReader reader = mock(TextReader.class);
		when(reader.read(any())).thenAnswer(i -> {
			started.countDown();
			release.await(10, TimeUnit.SECONDS);
			return List.of();
		});
		AddedTextDetector detector = detector(true, model("missing", "0"), Clock.systemUTC());
		ReflectionTestUtils.setField(detector, "reader", reader);

		CompletableFuture<Boolean> analysis = CompletableFuture.supplyAsync(() -> {
			try {
				return detector.detect(image, "tv");
			} catch (IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
		assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
		CompletableFuture<Void> closing = CompletableFuture.runAsync(detector::close);
		assertThatThrownBy(() -> closing.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
		verify(reader, never()).close();

		release.countDown();
		assertThat(analysis.get(10, TimeUnit.SECONDS)).isFalse();
		closing.get(10, TimeUnit.SECONDS);
		verify(reader).close();
		assertThatThrownBy(() -> detector.detect(image, "tv")).isInstanceOf(IllegalStateException.class);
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
		ImageTextProperties properties = new ImageTextProperties();
		properties.setEnabled(enabled);
		properties.setDetection(model);
		properties.setRecognition(model);
		return new AddedTextDetector(properties, tmp.resolve("models"), mock(ImageMagickService.class), clock);
	}

	private ModelFile model(String name, String sha256) {
		ModelFile model = new ModelFile();
		model.setUrl(tmp.resolve(name).toUri().toString());
		model.setSha256(sha256);
		return model;
	}
}
