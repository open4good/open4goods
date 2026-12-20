package org.open4goods.api.services.imagetext;

import java.util.List;

/**
 * Tells whether the text of an image was added around the product (GOU-4567): marketing line, badge, energy label,
 * legend or datasheet, against a text printed on the product. What a television or a smartphone displays is not added
 * text (owner decision of 19/12/2026).
 */
final class AddedTextRule {

	/** A character this high, as a share of the image height, makes the image a pictogram and not a product view. */
	private static final double PICTOGRAM_HEIGHT = 0.28;
	private static final double PICTOGRAM_SCORE = 0.5;
	/** A box is readable from this confidence and this number of letters or digits. */
	private static final double READABLE_SCORE = 0.8;
	private static final int READABLE_CHARACTERS = 2;
	/** Two lines this high, or a single higher one, are too large for the marking of an appliance. */
	private static final double TWO_LINES_HEIGHT = 0.03;
	private static final double ONE_LINE_HEIGHT = 0.05;

	private AddedTextRule() {
	}

	/**
	 * @param boxes  lines of text of the image
	 * @param shape  where the product is
	 * @param screen true when the product is a screen
	 * @return true when the image carries added text
	 */
	static boolean hasAddedText(List<TextBox> boxes, ProductShape shape, boolean screen) {
		if (boxes.stream().anyMatch(b -> b.score() >= PICTOGRAM_SCORE
				&& Math.min(b.width(), b.height()) >= PICTOGRAM_HEIGHT)) {
			return true;
		}
		List<TextBox> readable = boxes.stream()
				.filter(b -> b.score() >= READABLE_SCORE && b.characters() >= READABLE_CHARACTERS)
				.toList();
		if (screen && !shape.fullFrame()) {
			return readable.stream().anyMatch(b -> !shape.contains(b));
		}
		return readable.stream().filter(b -> b.height() >= TWO_LINES_HEIGHT).count() >= 2
				|| readable.stream().anyMatch(b -> b.height() >= ONE_LINE_HEIGHT);
	}
}
