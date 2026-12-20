package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Steps around the models (GOU-4567), on synthetic outputs: the models themselves are not in the repository. */
class TextReaderTest {

	private static final int W = 200;
	private static final int H = 100;

	@Test
	void aBandBecomesOneEnlargedBox() {
		float[] probabilities = new float[W * H];
		fill(probabilities, 40, 30, 120, 10, 0.9f);

		List<RotatedBox> boxes = TextReader.boxes(probabilities, W, H);

		assertThat(boxes).hasSize(1);
		RotatedBox box = boxes.getFirst();
		assertThat(box.centerX()).isCloseTo(100, within(1d));
		assertThat(box.centerY()).isCloseTo(35, within(1d));
		// 120 x 10 band, each side moved outwards by area x 1.6 / perimeter, about 7.4
		assertThat(box.width()).isCloseTo(135, within(2d));
		assertThat(box.height()).isCloseTo(25, within(2d));
	}

	@Test
	void separateBandsGiveSeparateBoxesAndWeakOrTinyAreasNone() {
		float[] probabilities = new float[W * H];
		fill(probabilities, 10, 10, 60, 8, 0.9f);
		fill(probabilities, 10, 50, 60, 8, 0.9f);
		fill(probabilities, 120, 10, 60, 8, 0.4f);
		fill(probabilities, 120, 50, 1, 1, 0.9f);

		assertThat(TextReader.boxes(probabilities, W, H)).hasSize(2);
	}

	@Test
	void aTiltedLineKeepsItsAngle() {
		float[] probabilities = new float[W * H];
		for (int x = 20; x < 160; x++) {
			fill(probabilities, x, 20 + x / 4, 1, 8, 0.9f);
		}

		RotatedBox box = TextReader.boxes(probabilities, W, H).getFirst();

		assertThat(Math.toDegrees(Math.atan2(box.uy(), box.ux()))).isCloseTo(14, within(2d));
		assertThat(box.width()).isGreaterThan(4 * box.height());
	}

	@Test
	void decodingDropsBlanksAndRepeatsAndCountsLettersAndDigitsOnly() {
		// blank, A, -, 4, space
		boolean[] lettersOrDigits = { false, true, false, true, false };
		float[] scores = steps(5, new int[] { 1, 1, 0, 1, 2, 3, 4 }, 0.9f);

		TextReader.Reading reading = TextReader.decode(scores, lettersOrDigits);

		assertThat(reading.characters()).as("A, A again after a blank, 4").isEqualTo(3);
		assertThat(reading.score()).isCloseTo(0.9, within(1e-6));
		assertThat(TextReader.decode(steps(5, new int[] { 0, 0 }, 0.9f), lettersOrDigits))
				.isEqualTo(new TextReader.Reading(0, 0));
	}

	@Test
	void theLostEndOfTheAlphabetIsToleratedAndAnotherAlphabetRefused() {
		// blank + 4 known + 2 lost + space
		assertThat(TextReader.lettersOrDigits("A\n-\n7\n\u7597\n", 8))
				.containsExactly(false, true, false, true, true, true, true, false);
		assertThatThrownBy(() -> TextReader.lettersOrDigits("A\nB\n", 6625))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TextReader.lettersOrDigits("A\nB\n", 3))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private static void fill(float[] probabilities, int x0, int y0, int width, int height, float value) {
		for (int y = y0; y < y0 + height; y++) {
			for (int x = x0; x < x0 + width; x++) {
				probabilities[y * W + x] = value;
			}
		}
	}

	private static float[] steps(int classes, int[] best, float score) {
		float[] scores = new float[classes * best.length];
		for (int i = 0; i < best.length; i++) {
			scores[i * classes + best[i]] = score;
		}
		return scores;
	}
}
