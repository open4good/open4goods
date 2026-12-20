package org.open4goods.api.services.imagetext;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where the product is in an image (GOU-4567), from the areas that are not white.
 *
 * @param parts     upright rectangles around the main parts: the product, or each of its views placed side by side
 * @param fullFrame true when the main part is a picture that runs across the whole width with straight top and bottom
 *                  edges, as a lifestyle or marketing visual, and not a product cut out on white
 */
record ProductShape(List<Area> parts, boolean fullFrame) {

	private static final int GRID = 256;
	private static final int WHITE = 240;
	/** A part counts when it covers this share of the image, and this share of the largest part. */
	private static final double MIN_IMAGE_SHARE = 0.05;
	private static final double MIN_MAIN_SHARE = 0.25;
	/** Distance to the left and right borders, and share of an edge that must be filled, of a full frame picture. */
	private static final double BORDER = 0.01;
	private static final double FILLED_EDGE = 0.9;
	/** Thickness of the observed edges, as a share of the shortest side of the part. */
	private static final double EDGE = 0.04;

	/** A rectangle, in shares of the image width and height. */
	record Area(double left, double top, double right, double bottom) {
		boolean contains(TextBox box) {
			return box.centerX() >= left && box.centerX() <= right && box.centerY() >= top && box.centerY() <= bottom;
		}
	}

	boolean contains(TextBox box) {
		return parts.stream().anyMatch(part -> part.contains(box));
	}

	/**
	 * @param image opaque image, drawn on white
	 * @return the product shape, without part when the image is white
	 */
	static ProductShape of(BufferedImage image) {
		double scale = Math.min(1, (double) GRID / Math.max(image.getWidth(), image.getHeight()));
		int w = Math.max(1, (int) Math.round(image.getWidth() * scale));
		int h = Math.max(1, (int) Math.round(image.getHeight() * scale));
		List<Component> components = components(filled(image, w, h), w, h);
		if (components.isEmpty()) {
			return new ProductShape(List.of(), false);
		}
		Component main = components.getFirst();
		List<Area> parts = components.stream()
				.filter(c -> c.size >= MIN_MAIN_SHARE * main.size && c.size >= MIN_IMAGE_SHARE * w * h)
				.map(c -> new Area((double) c.left / w, (double) c.top / h, (c.right + 1d) / w, (c.bottom + 1d) / h))
				.toList();
		return new ProductShape(parts, main.left <= BORDER * w && main.right + 1 >= (1 - BORDER) * w
				&& main.filledEdge(true) >= FILLED_EDGE && main.filledEdge(false) >= FILLED_EDGE);
	}

	/** Cells whose mean color is not white. */
	private static boolean[][] filled(BufferedImage image, int w, int h) {
		int[] rgb = Pixels.rgb(image);
		boolean[][] filled = new boolean[h][w];
		for (int y = 0; y < h; y++) {
			int fromY = y * image.getHeight() / h;
			int toY = Math.max(fromY + 1, (y + 1) * image.getHeight() / h);
			for (int x = 0; x < w; x++) {
				int fromX = x * image.getWidth() / w;
				int toX = Math.max(fromX + 1, (x + 1) * image.getWidth() / w);
				long red = 0;
				long green = 0;
				long blue = 0;
				for (int sy = fromY; sy < toY; sy++) {
					for (int sx = fromX; sx < toX; sx++) {
						int pixel = rgb[sy * image.getWidth() + sx];
						red += pixel >> 16 & 0xFF;
						green += pixel >> 8 & 0xFF;
						blue += pixel & 0xFF;
					}
				}
				filled[y][x] = Math.min(red, Math.min(green, blue)) < (long) WHITE * (toX - fromX) * (toY - fromY);
			}
		}
		return filled;
	}

	/** Connected areas, the largest first. */
	private static List<Component> components(boolean[][] filled, int w, int h) {
		boolean[][] seen = new boolean[h][w];
		List<Component> components = new ArrayList<>();
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (filled[y][x] && !seen[y][x]) {
					components.add(component(filled, seen, w, h, x, y));
				}
			}
		}
		components.sort(Comparator.<Component>comparingInt(c -> c.size).reversed());
		return components;
	}

	private static Component component(boolean[][] filled, boolean[][] seen, int w, int h, int startX, int startY) {
		Component component = new Component(w, h);
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		queue.add(new int[] { startX, startY });
		seen[startY][startX] = true;
		while (!queue.isEmpty()) {
			int[] at = queue.poll();
			component.add(at[0], at[1]);
			for (int y = Math.max(0, at[1] - 1); y <= Math.min(h - 1, at[1] + 1); y++) {
				for (int x = Math.max(0, at[0] - 1); x <= Math.min(w - 1, at[0] + 1); x++) {
					if (filled[y][x] && !seen[y][x]) {
						seen[y][x] = true;
						queue.add(new int[] { x, y });
					}
				}
			}
		}
		return component;
	}

	private static final class Component {
		private final boolean[][] cells;
		private int size;
		private int left = Integer.MAX_VALUE;
		private int top = Integer.MAX_VALUE;
		private int right = -1;
		private int bottom = -1;

		private Component(int w, int h) {
			cells = new boolean[h][w];
		}

		private void add(int x, int y) {
			cells[y][x] = true;
			size++;
			left = Math.min(left, x);
			top = Math.min(top, y);
			right = Math.max(right, x);
			bottom = Math.max(bottom, y);
		}

		/** Share of the top or bottom edge that belongs to the area. */
		private double filledEdge(boolean upper) {
			int shortest = Math.min(right - left, bottom - top);
			int thickness = Math.min(bottom - top + 1, Math.max(2, (int) Math.round(shortest * EDGE)));
			int from = upper ? top : bottom + 1 - thickness;
			int count = 0;
			for (int y = from; y < from + thickness; y++) {
				for (int x = left; x <= right; x++) {
					if (cells[y][x]) {
						count++;
					}
				}
			}
			return (double) count / (thickness * (right - left + 1));
		}
	}
}
