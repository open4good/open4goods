package org.open4goods.api.services.imagetext;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.open4goods.services.imageprocessing.service.ImageMagickService;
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
	/** Longest side above which a decoded image is already reduced by skipping pixels. */
	private static final int DECODED_SIDE = 2 * MAX_SIDE;
	/** Wait after a failed load: a model host that is down must not slow each image. */
	private static final Duration RETRY_AFTER = Duration.ofMinutes(10);

	private final ImageTextProperties properties;
	private final Path modelsFolder;
	private final ImageMagickService imageMagickService;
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
		this.imageMagickService = imageMagickService;
		this.clock = clock;
	}

	/** @return true when the detection is enabled by the configuration */
	public boolean isEnabled() {
		return properties.isEnabled();
	}

	/**
	 * Analyses one image.
	 *
	 * @param file       image file
	 * @param verticalId vertical of the product; null for a product without vertical, which is not analysed
	 * @return true or false, null when the image was not analysed: detection disabled, model unavailable or no vertical
	 * @throws IOException           when the image cannot be read or a model fails on it
	 * @throws IllegalStateException when the detector is closed, the api being shut down
	 */
	public Boolean detect(File file, String verticalId) throws IOException {
		if (!properties.isEnabled() || verticalId == null) {
			return null;
		}
		inUse.readLock().lock();
		try {
			if (closed) {
				throw new IllegalStateException("Image text detector closed");
			}
			TextReader textReader = reader();
			return textReader == null ? null : detect(textReader, file, verticalId);
		} finally {
			inUse.readLock().unlock();
		}
	}

	private boolean detect(TextReader textReader, File file, String verticalId) throws IOException {
		BufferedImage image = Pixels.onWhite(read(file), MAX_SIDE);
		try {
			return AddedTextRule.hasAddedText(textReader.read(image), ProductShape.of(image),
					properties.getScreenVerticals().contains(verticalId));
		} catch (OrtException e) {
			throw new IOException("Text detection failed on " + file.getName(), e);
		}
	}

	private BufferedImage read(File file) throws IOException {
		try {
			BufferedImage image = Pixels.decode(file, DECODED_SIDE);
			if (image != null) {
				return image;
			}
		} catch (IOException | RuntimeException e) {
			logger.debug("Java cannot read {}, converting it", file, e);
		}
		File converted = imageMagickService.createJavaCompatiblePng(file);
		try {
			BufferedImage image = Pixels.decode(converted, DECODED_SIDE);
			if (image == null) {
				throw new IOException("Image format not supported: " + file.getName());
			}
			return image;
		} finally {
			Files.deleteIfExists(converted.toPath());
		}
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
