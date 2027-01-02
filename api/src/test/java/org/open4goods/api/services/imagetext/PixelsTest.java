package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

/** Reduction of the analysed images (GOU-4567). */
class PixelsTest {

	@Test
	void theResultIsOpaqueOnWhiteAndNeverEnlarged() {
		BufferedImage transparent = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
		transparent.setRGB(0, 0, Color.RED.getRGB());

		BufferedImage same = Pixels.onWhite(transparent, 100);
		assertThat(size(same)).isEqualTo("40x20");
		assertThat(new Color(same.getRGB(0, 0))).isEqualTo(Color.RED);
		assertThat(new Color(same.getRGB(20, 10))).isEqualTo(Color.WHITE);

		BufferedImage reduced = Pixels.onWhite(transparent, 10);
		assertThat(size(reduced)).isEqualTo("10x5");
		assertThat(new Color(reduced.getRGB(9, 4))).isEqualTo(Color.WHITE);
	}

	private static String size(BufferedImage image) {
		return image.getWidth() + "x" + image.getHeight();
	}
}
