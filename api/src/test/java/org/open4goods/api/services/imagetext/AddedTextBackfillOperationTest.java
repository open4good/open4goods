package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.backfill.BackfillChange;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.resource.Resource;

/** Which images the {@code image-text} backfill analyses and what it writes (GOU-4567). */
class AddedTextBackfillOperationTest {

	private static final String FLAGGED = "aaaa";
	private static final String CLEAN = "bbbb";
	private static final String UNREADABLE = "cccc";
	private static final String NO_FILE = "dddd";

	@TempDir
	Path tmp;

	private final AddedTextDetector detector = mock(AddedTextDetector.class);
	private ResourceService resources;

	@BeforeEach
	void setUp() throws Exception {
		resources = new ResourceService(tmp.toString());
		when(detector.isEnabled()).thenReturn(true);
		cached(FLAGGED);
		cached(CLEAN);
		cached(UNREADABLE);
		when(detector.detect(resources.getCacheFile(resource(FLAGGED)), "tv")).thenReturn(true);
		when(detector.detect(resources.getCacheFile(resource(CLEAN)), "tv")).thenReturn(false);
		when(detector.detect(resources.getCacheFile(resource(UNREADABLE)), "tv")).thenThrow(new IOException("broken"));
	}

	@Test
	void givesAVerdictToEachReadableImage() {
		BackfillChange change = operation(false)
				.plan("1", product(image(FLAGGED), image(CLEAN), image(UNREADABLE), image(NO_FILE))).orElseThrow();

		assertThat(change.params()).isEqualTo(Map.of("verdicts", Map.of(FLAGGED, true, CLEAN, false)));
		assertThat(change.labels()).containsExactlyInAnyOrder("addedText=true", "addedText=false");
		assertThat(change.backup()).isNull();
	}

	@Test
	void missingModelsFailTheRunInsteadOfSkippingTheImages() throws Exception {
		when(detector.detect(any(File.class), any())).thenReturn(null);

		assertThatThrownBy(() -> operation(false).plan("1", product(image(FLAGGED))))
				.hasRootCauseInstanceOf(IllegalStateException.class).hasMessageContaining("models unavailable");
	}

	@Test
	void dryRunCountsTheImagesWithoutRunningTheModels() throws Exception {
		BackfillChange change = operation(true).plan("1", product(image(FLAGGED), image(NO_FILE))).orElseThrow();

		assertThat(change.labels()).containsExactly("toAnalyse", "toAnalyse");
		verify(detector, never()).detect(any(File.class), any());
	}

	@Test
	void leavesOutWhatIsAlreadyAnalysedOrIsNotAUsableImage() throws Exception {
		Map<String, Object> analysed = image(FLAGGED);
		analysed.put("imageInfo", Map.of("width", 10, "addedText", false));
		Map<String, Object> evicted = image(FLAGGED);
		evicted.put("evicted", true);
		Map<String, Object> pdf = image(FLAGGED);
		pdf.put("resourceType", "PDF");
		Map<String, Object> notProcessed = image(FLAGGED);
		notProcessed.put("processed", false);
		Map<String, Object> withoutInfo = image(FLAGGED);
		withoutInfo.remove("imageInfo");

		assertThat(operation(false).plan("1", product(analysed, evicted, pdf, notProcessed, withoutInfo))).isEmpty();
		assertThat(operation(false).plan("1", Map.of("vertical", "tv"))).isEmpty();
		verify(detector, never()).detect(any(File.class), any());
	}

	@Test
	void aFileSharedByTwoResourcesIsAnalysedOnce() throws Exception {
		operation(false).plan("1", product(image(FLAGGED), image(FLAGGED)));

		verify(detector, times(1)).detect(any(File.class), eq("tv"));
	}

	@Test
	void refusesADisabledDetectorAndAnOutOfRangeParallelism() {
		assertThatThrownBy(() -> new AddedTextBackfillOperation(detector, resources, List.of("tv"), true, 0))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AddedTextBackfillOperation(detector, resources, List.of("tv"), true, 9))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AddedTextBackfillOperation(detector, resources, List.of(), true, 1))
				.isInstanceOf(IllegalArgumentException.class);
		when(detector.isEnabled()).thenReturn(false);
		assertThatThrownBy(() -> operation(true)).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("image-text.enabled");
	}

	private AddedTextBackfillOperation operation(boolean dryRun) {
		return new AddedTextBackfillOperation(detector, resources, List.of("tv"), dryRun, 2);
	}

	@SafeVarargs
	private static Map<String, Object> product(Map<String, Object>... images) {
		return Map.of("vertical", "tv", "resources", new ArrayList<>(List.of(images)));
	}

	private static Map<String, Object> image(String cacheKey) {
		Map<String, Object> image = new HashMap<>();
		image.put("cacheKey", cacheKey);
		image.put("resourceType", "IMAGE");
		image.put("processed", true);
		image.put("evicted", false);
		image.put("imageInfo", Map.of("width", 10));
		return image;
	}

	private static Resource resource(String cacheKey) {
		Resource resource = new Resource();
		resource.setCacheKey(cacheKey);
		return resource;
	}

	private void cached(String cacheKey) throws IOException {
		Files.writeString(resources.getCacheFile(resource(cacheKey)).toPath(), cacheKey);
	}
}
