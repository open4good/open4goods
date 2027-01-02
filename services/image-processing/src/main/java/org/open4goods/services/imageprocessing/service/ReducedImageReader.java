package org.open4goods.services.imageprocessing.service;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.SampleModel;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decodes an image for its analysis, in less than 16 MB of pixels (GOU-5992). From half a G1 region, 16 MB with the
 * 32 MB regions of the batch, an array is allocated apart and ends in full collections; a 24 megapixel supplier image
 * takes 72 MB.
 */
public class ReducedImageReader {

	private static final Logger logger = LoggerFactory.getLogger(ReducedImageReader.class);

	/** Largest pixel array: under 16 MB, header included. */
	static final int MAX_BYTES = 16 * 1024 * 1024 - 1024;

	private final ImageMagickService imageMagickService;

	/** @param imageMagickService converts the images Java cannot read (WebP) */
	public ReducedImageReader(ImageMagickService imageMagickService) {
		this.imageMagickService = imageMagickService;
	}

	/**
	 * Decodes an image once, converted by ImageMagick when Java cannot read it. Under the limit the pixels are those of
	 * {@link ImageIO#read(File)}; above it, one pixel out of 2, 3 or more is kept on each side.
	 *
	 * @param file image file
	 * @return the image, reduced when its pixels would take 16 MB or more
	 * @throws IOException when neither Java nor ImageMagick can read the file
	 */
	public BufferedImage read(File file) throws IOException {
		try {
			BufferedImage image = decode(file);
			if (image != null) {
				return image;
			}
		} catch (IOException | RuntimeException e) {
			logger.debug("Java cannot read {}, converting it", file, e);
		}
		File converted = imageMagickService.createJavaCompatiblePng(file);
		try {
			BufferedImage image = decode(converted);
			if (image == null) {
				throw new IOException("Image format not supported: " + file.getName());
			}
			return image;
		} finally {
			Files.deleteIfExists(converted.toPath());
		}
	}

	/** @return the image, null when Java has no reader for its format */
	private static BufferedImage decode(File file) throws IOException {
		try (ImageInputStream input = ImageIO.createImageInputStream(file)) {
			Iterator<ImageReader> readers = input == null ? Collections.emptyIterator() : ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				return null;
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(input, true, true);
				int width = reader.getWidth(0);
				int height = reader.getHeight(0);
				int step = step(width, height, bytesPerPixel(reader));
				ImageReadParam parameters = reader.getDefaultReadParam();
				// The offset takes the middle of each step, and 0 keeps a side shorter than the step
				parameters.setSourceSubsampling(step, step, Math.min(step, width) / 2, Math.min(step, height) / 2);
				return reader.read(0, parameters);
			} finally {
				reader.dispose();
			}
		}
	}

	private static int step(int width, int height, int bytesPerPixel) {
		int step = 1;
		while ((long) Math.ceilDiv(width, step) * Math.ceilDiv(height, step) * bytesPerPixel > MAX_BYTES) {
			step++;
		}
		return step;
	}

	/** Bytes of a pixel in the image the reader creates: 3 for a JPEG, 4 with transparency, up to 8 in 16 bits. */
	private static int bytesPerPixel(ImageReader reader) throws IOException {
		SampleModel pixels = reader.getImageTypes(0).next().getSampleModel();
		return pixels.getNumDataElements() * DataBuffer.getDataTypeSize(pixels.getDataType()) / 8;
	}
}
