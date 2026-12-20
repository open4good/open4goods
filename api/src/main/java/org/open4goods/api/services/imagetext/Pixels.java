package org.open4goods.api.services.imagetext;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Pixel access shared by the text reader and the product shape. */
final class Pixels {

	private Pixels() {
	}

	/**
	 * Decodes an image, skipping pixels when its longest side is at least twice {@code maxSide}: a 64 megapixel supplier
	 * image would otherwise take 200 MB of heap.
	 *
	 * @param file    image file
	 * @param maxSide the longest side of a reduced image stays at least this long, and below its double
	 * @return the image, null when Java has no reader for its format
	 * @throws IOException when the file cannot be decoded
	 */
	static BufferedImage decode(File file, int maxSide) throws IOException {
		try (ImageInputStream input = ImageIO.createImageInputStream(file)) {
			Iterator<ImageReader> readers = input == null ? Collections.emptyIterator() : ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				return null;
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(input, true, true);
				int step = Math.max(1, Math.max(reader.getWidth(0), reader.getHeight(0)) / maxSide);
				ImageReadParam parameters = reader.getDefaultReadParam();
				// The offset takes the middle of each step, and 0 keeps a side shorter than the step
				parameters.setSourceSubsampling(step, step, Math.min(step, reader.getWidth(0)) / 2,
						Math.min(step, reader.getHeight(0)) / 2);
				return reader.read(0, parameters);
			} finally {
				reader.dispose();
			}
		}
	}

	/**
	 * Draws an image on a white background, reduced when its longest side is above {@code maxSide}.
	 *
	 * @param source  image of any type, possibly transparent
	 * @param maxSide longest side of the result, in pixels
	 * @return an opaque RGB image
	 */
	static BufferedImage onWhite(BufferedImage source, int maxSide) {
		int longest = Math.max(source.getWidth(), source.getHeight());
		double scale = Math.min(1, (double) maxSide / longest);
		BufferedImage current = source;
		int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
		int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
		// Halved step by step: one large bilinear reduction would skip pixels and break thin characters
		while (current.getWidth() / 2 >= width && current.getHeight() / 2 >= height) {
			current = draw(current, current.getWidth() / 2, current.getHeight() / 2);
		}
		return current != source && current.getWidth() == width && current.getHeight() == height ? current
				: draw(current, width, height);
	}

	private static BufferedImage draw(BufferedImage source, int width, int height) {
		BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = target.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(source, 0, 0, width, height, Color.WHITE, null);
		g.dispose();
		return target;
	}

	/** @return the packed RGB pixels, row by row */
	static int[] rgb(BufferedImage image) {
		return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
	}

	/**
	 * Bilinear value of one color channel.
	 *
	 * @param shift 0 for blue, 8 for green, 16 for red
	 */
	static float sample(int[] rgb, int width, int height, double x, double y, int shift) {
		double cx = Math.clamp(x, 0, width - 1d);
		double cy = Math.clamp(y, 0, height - 1d);
		int x0 = (int) cx;
		int y0 = (int) cy;
		int x1 = Math.min(x0 + 1, width - 1);
		int y1 = Math.min(y0 + 1, height - 1);
		double fx = cx - x0;
		double fy = cy - y0;
		double top = (rgb[y0 * width + x0] >> shift & 0xFF) * (1 - fx) + (rgb[y0 * width + x1] >> shift & 0xFF) * fx;
		double bottom = (rgb[y1 * width + x0] >> shift & 0xFF) * (1 - fx) + (rgb[y1 * width + x1] >> shift & 0xFF) * fx;
		return (float) (top * (1 - fy) + bottom * fy);
	}
}
