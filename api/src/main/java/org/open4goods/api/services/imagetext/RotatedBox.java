package org.open4goods.api.services.imagetext;

import java.util.ArrayList;
import java.util.List;

/**
 * Rectangle of any angle around a line of text.
 *
 * @param centerX horizontal center
 * @param centerY vertical center
 * @param ux      horizontal part of the unit vector along {@code width}
 * @param uy      vertical part of the unit vector along {@code width}
 * @param width   size along the unit vector
 * @param height  size across the unit vector
 */
record RotatedBox(double centerX, double centerY, double ux, double uy, double width, double height) {

	/**
	 * Smallest rectangle around points: one of its sides lies on a side of their convex hull.
	 *
	 * @param points {x, y} points sorted by x then y, at least one
	 * @return the smallest rectangle, turned so that {@code width} is its most horizontal side, left to right
	 */
	static RotatedBox around(List<int[]> points) {
		List<int[]> hull = hull(points);
		RotatedBox best = null;
		for (int i = 0; i < hull.size(); i++) {
			int[] a = hull.get(i);
			int[] b = hull.get((i + 1) % hull.size());
			double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
			RotatedBox box = length == 0 ? along(hull, 1, 0) : along(hull, (b[0] - a[0]) / length, (b[1] - a[1]) / length);
			if (best == null || box.width * box.height < best.width * best.height) {
				best = box;
			}
		}
		return best.upright();
	}

	private static RotatedBox along(List<int[]> hull, double ux, double uy) {
		double minU = Double.MAX_VALUE;
		double maxU = -Double.MAX_VALUE;
		double minV = Double.MAX_VALUE;
		double maxV = -Double.MAX_VALUE;
		for (int[] p : hull) {
			double u = p[0] * ux + p[1] * uy;
			double v = p[1] * ux - p[0] * uy;
			minU = Math.min(minU, u);
			maxU = Math.max(maxU, u);
			minV = Math.min(minV, v);
			maxV = Math.max(maxV, v);
		}
		double u = (minU + maxU) / 2;
		double v = (minV + maxV) / 2;
		return new RotatedBox(u * ux - v * uy, u * uy + v * ux, ux, uy, maxU - minU, maxV - minV);
	}

	private RotatedBox upright() {
		if (Math.abs(ux) >= Math.abs(uy)) {
			return ux >= 0 ? this : new RotatedBox(centerX, centerY, -ux, -uy, width, height);
		}
		// The across direction (-uy, ux) is the most horizontal one
		return uy <= 0 ? new RotatedBox(centerX, centerY, -uy, ux, height, width)
				: new RotatedBox(centerX, centerY, uy, -ux, height, width);
	}

	/** Andrew's monotone chain. */
	private static List<int[]> hull(List<int[]> sorted) {
		if (sorted.size() < 3) {
			return sorted;
		}
		List<int[]> hull = new ArrayList<>();
		for (int pass = 0; pass < 2; pass++) {
			int start = hull.size();
			for (int i = 0; i < sorted.size(); i++) {
				int[] p = sorted.get(pass == 0 ? i : sorted.size() - 1 - i);
				while (hull.size() >= start + 2 && cross(hull.get(hull.size() - 2), hull.getLast(), p) <= 0) {
					hull.removeLast();
				}
				hull.add(p);
			}
			hull.removeLast();
		}
		return hull.isEmpty() ? List.of(sorted.getFirst()) : hull;
	}

	private static long cross(int[] o, int[] a, int[] b) {
		return (long) (a[0] - o[0]) * (b[1] - o[1]) - (long) (a[1] - o[1]) * (b[0] - o[0]);
	}

	double shortSide() {
		return Math.min(width, height);
	}

	/** @return the same box, each side moved outwards by {@code distance} */
	RotatedBox grow(double distance) {
		return new RotatedBox(centerX, centerY, ux, uy, width + 2 * distance, height + 2 * distance);
	}

	/** @return width of the upright rectangle around this box */
	double boundingWidth() {
		return Math.abs(ux) * width + Math.abs(uy) * height;
	}

	/** @return height of the upright rectangle around this box */
	double boundingHeight() {
		return Math.abs(uy) * width + Math.abs(ux) * height;
	}

	boolean contains(double x, double y) {
		double dx = x - centerX;
		double dy = y - centerY;
		return Math.abs(dx * ux + dy * uy) <= width / 2 + 0.5 && Math.abs(dy * ux - dx * uy) <= height / 2 + 0.5;
	}
}
