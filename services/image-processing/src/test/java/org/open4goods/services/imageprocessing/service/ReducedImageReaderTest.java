package org.open4goods.services.imageprocessing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** One decoding, under 16 MB of pixels (GOU-5992). */
class ReducedImageReaderTest {

	@TempDir
	Path tmp;

	private final ImageMagickService imageMagick = mock(ImageMagickService.class);
	private final ReducedImageReader reader = new ReducedImageReader(imageMagick);

	/** Type of the image, then the size expected once it is reduced. */
	@ParameterizedTest
	@CsvSource({
			"jpg, 5, 6000, 4000, 2000, 1333", // 3 bytes per pixel: 72 MB in full size
			"png, 6, 6000, 4000, 2000, 1333", // 4 bytes
			"png, 11, 3000, 3000, 1500, 1500", // 16-bit gray: 2 bytes
			"png, 10, 6000, 4000, 3000, 2000", // 8-bit gray: 1 byte
			"png, 5, 100000, 60, 50000, 30", // narrow
			"png, 5, 9000000, 1, 4500000, 1" }) // a side shorter than the step
	void aLargeImageIsReducedUnderTheLimit(String format, int type, int width, int height, int reducedWidth,
			int reducedHeight) throws Exception {
		BufferedImage image = reader.read(write(format, type, width, height));

		assertThat(image.getWidth()).isEqualTo(reducedWidth);
		assertThat(image.getHeight()).isEqualTo(reducedHeight);
		DataBuffer pixels = image.getRaster().getDataBuffer();
		assertThat((long) pixels.getSize() * DataBuffer.getDataTypeSize(pixels.getDataType()) / 8)
				.isLessThanOrEqualTo(ReducedImageReader.MAX_BYTES);
		verifyNoInteractions(imageMagick);
	}

	/** Same pixels, so same hash and same embedding as before. */
	@ParameterizedTest
	@CsvSource({ "jpg, 5, 2360, 2360", "png, 5, 2360, 2360", "png, 6, 2040, 2040", "png, 10, 300, 200",
			"png, 11, 300, 200", "png, 13, 300, 200", "gif, 13, 300, 200" })
	void underTheLimitThePixelsAreThoseOfAFullDecoding(String format, int type, int width, int height)
			throws Exception {
		File file = write(format, type, width, height);
		BufferedImage expected = ImageIO.read(file);

		BufferedImage image = reader.read(file);

		assertThat(image.getType()).isEqualTo(expected.getType());
		assertThat(image.getRaster().getDataElements(0, 0, width, height, null))
				.isEqualTo(expected.getRaster().getDataElements(0, 0, width, height, null));
	}

	@Test
	void aFormatUnknownToJavaIsConvertedThenReduced() throws Exception {
		File webp = Files.writeString(tmp.resolve("image.webp"), "RIFF....WEBP").toFile();
		File converted = write("png", BufferedImage.TYPE_3BYTE_BGR, 6000, 4000);
		when(imageMagick.createJavaCompatiblePng(webp)).thenReturn(converted);

		assertThat(reader.read(webp).getWidth()).isEqualTo(2000);
		assertThat(converted).doesNotExist();
	}

	@Test
	void aFileNobodyReadsIsAnError() throws Exception {
		File text = Files.writeString(tmp.resolve("text"), "text").toFile();
		when(imageMagick.createJavaCompatiblePng(any())).thenThrow(new IOException("not an image"));

		assertThatThrownBy(() -> reader.read(text)).isInstanceOf(IOException.class).hasMessage("not an image");
	}

	/** Writes an image of varied pixels. */
	private File write(String format, int type, int width, int height) throws IOException {
		BufferedImage image = new BufferedImage(width, height, type);
		for (int y = 0; y < height; y += 7) {
			for (int x = 0; x < width; x += 5) {
				image.setRGB(x, y, x * 31 + y * 65_537 | (x % 2 == 0 ? 0xFF000000 : 0x80000000));
			}
		}
		File file = tmp.resolve("image." + format).toFile();
		assertThat(ImageIO.write(image, format, file)).isTrue();
		return file;
	}
}
