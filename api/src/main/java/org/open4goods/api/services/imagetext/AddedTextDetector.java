package org.open4goods.api.services.imagetext;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.open4goods.services.imageprocessing.service.ReducedImageReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.onnxruntime.OrtException;

/**
 * Detects the text added to the product images (GOU-4567). The models are downloaded and loaded at the first image, so
 * a disabled detector costs nothing and a missing model never stops the api: the images are then left without verdict,
 * and the {@code image-text} backfill completes them later.
 */
public class AddedTextDetector implements AutoCloseable {

	private static final Logger logger = LoggerFactory.getLogger(AddedTextDetector.class);

	/** Longest side of the analysed image, as in the study that set the thresholds. */
	private static final int MAX_SIDE = 1024;
	/** Wait after a failed load: a model host that is down must not slow each image. */
	private static final Duration RETRY_AFTER = Duration.ofMinutes(10);

	private final ImageTextProperties properties;
	private final Path modelsFolder;
	private final ReducedImageReader imageReader;
	private final Clock clock;
	/** Shared by the images being analysed, exclusive to close: freeing a model in use crashes the JVM. */
	private final ReadWriteLock inUse = new ReentrantReadWriteLock();
	private boolean closed;
	private TextReader reader;
	private Instant nextLoad = Instant.MIN;

	/**
	 * @param properties         settings
	 * @param modelsFolder       folder where the models are kept once downloaded
	 * @param imageMagickService converts the images Java cannot read (WebP)
	 * @param clock              time source of the load retries
	 */
	public AddedTextDetector(ImageTextProperties properties, Path modelsFolder, ImageMagickService imageMagickService,
			Clock clock) {
		this.properties = properties;
		this.modelsFolder = modelsFolder;
		this.imageReader = new ReducedImageReader(imageMagickService);
		this.clock = clock;
	}

	/** @return true when the detection is enabled by the configuration */
	public boolean isEnabled() {
		return properties.isEnabled();
	}

	/**
	 * Analyses one image file, decoded only when it is analysed.
	 *
	 * @param file       image file
	 * @param verticalId vertical of the product; null for a product without vertical, which is not analysed
	 * @return true or false, null when the image was not analysed: detection disabled, model unavailable or no vertical
	 * @throws IOException           when the image cannot be read or a model fails on it
	 * @throws IllegalStateException when the detector is closed, the api being shut down
	 */
	public Boolean detect(File file, String verticalId) throws IOException {
		return detect(() -> imageReader.read(file), verticalId);
	}

	/**
	 * Analyses one image already decoded by {@link ReducedImageReader}, with the same verdict as its file.
	 *
	 * @param image      decoded image
	 * @param verticalId vertical of the product; null for a product without vertical, which is not analysed
	 * @return true or false, null when the image was not analysed: detection disabled, model unavailable or no vertical
	 * @throws IOException           when a model fails on the image
	 * @throws IllegalStateException when the detector is closed, the api being shut down
	 */
	public Boolean detect(BufferedImage image, String verticalId) throws IOException {
		return detect(() -> image, verticalId);
	}

	private Boolean detect(ImageSource source, String verticalId) throws IOException {
		if (!properties.isEnabled() || verticalId == null) {
			return null;
		}
		inUse.readLock().lock();
		try {
			if (closed) {
				throw new IllegalStateException("Image text detector closed");
			}
			TextReader textReader = reader();
			if (textReader == null) {
				return null;
			}
			BufferedImage image = Pixels.onWhite(source.read(), MAX_SIDE);
			return AddedTextRule.hasAddedText(textReader.read(image), ProductShape.of(image),
					properties.getScreenVerticals().contains(verticalId));
		} catch (OrtException e) {
			throw new IOException("Text detection failed", e);
		} finally {
			inUse.readLock().unlock();
		}
	}

	/** Gives the image once the detector is ready. */
	@FunctionalInterface
	private interface ImageSource {
		BufferedImage read() throws IOException;
	}

	private synchronized TextReader reader() {
		if (reader == null && !clock.instant().isBefore(nextLoad)) {
			try {
				reader = new TextReader(ModelFiles.get(modelsFolder, "detection.onnx", properties.getDetection()),
						ModelFiles.get(modelsFolder, "recognition.onnx", properties.getRecognition()),
						properties.getThreads());
				logger.info("Image text models loaded from {}", modelsFolder);
			} catch (IOException | OrtException | RuntimeException | LinkageError e) {
				nextLoad = clock.instant().plus(RETRY_AFTER);
				logger.error("Image text models unavailable, images left without verdict for {}", RETRY_AFTER, e);
			}
		}
		return reader;
	}

	/** Waits for the images being analysed, then frees the models. */
	@Override
	public void close() {
		inUse.writeLock().lock();
		try {
			closed = true;
			if (reader != null) {
				reader.close();
				reader = null;
			}
		} catch (OrtException e) {
			logger.warn("Cannot close the image text models", e);
		} finally {
			inUse.writeLock().unlock();
		}
	}
}
