package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Decoding and reduction of the analysed images (GOU-4567). */
class PixelsTest {

	@TempDir
	Path tmp;

	@Test
	void aHugeImageIsReducedWhileDecoded() throws Exception {
		assertThat(size(Pixels.decode(png(1000, 700), 100))).isEqualTo("100x70");
		assertThat(size(Pixels.decode(png(199, 50), 100))).as("below twice the side").isEqualTo("199x50");
		assertThat(size(Pixels.decode(png(1000, 3), 100))).as("side shorter than the step").isEqualTo("100x1");
		assertThat(size(Pixels.decode(png(1, 1), 100))).isEqualTo("1x1");
	}

	@Test
	void anUnknownFormatIsLeftToTheConverter() throws Exception {
		File text = Files.writeString(tmp.resolve("text"), "RIFF....WEBP").toFile();

		assertThat(Pixels.decode(text, 100)).isNull();
	}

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

	private File png(int width, int height) throws Exception {
		File file = tmp.resolve(width + "x" + height + ".png").toFile();
		ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", file);
		return file;
	}

	private static String size(BufferedImage image) {
		return image.getWidth() + "x" + image.getHeight();
	}
}
