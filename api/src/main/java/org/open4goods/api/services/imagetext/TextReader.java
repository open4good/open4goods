package org.open4goods.api.services.imagetext;

import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

/**
 * Finds and reads the lines of text of an image with the PP-OCRv4 models (Apache-2.0) on ONNX Runtime (GOU-4567). The
 * steps and constants are those of RapidOCR 1.4.4, used by the study: a detection model gives the probability that
 * each pixel belongs to a text (DBNet), the areas above a threshold become boxes, and a recognition model reads each
 * box (CTC). Safe for use by several threads.
 */
final class TextReader implements AutoCloseable {

	private static final int DETECTION_MIN_SIDE = 736;
	/** Keeps a very long image from being enlarged into a huge one. */
	private static final int DETECTION_MAX_SIDE = 2560;
	private static final int DETECTION_MULTIPLE = 32;
	private static final float PIXEL_THRESHOLD = 0.3f;
	private static final double BOX_THRESHOLD = 0.5;
	private static final double GROW_RATIO = 1.6;
	private static final int MAX_BOXES = 1000;
	private static final int MIN_BOX_SIDE = 3;
	/** Above this height to width ratio, the text runs vertically and is turned before reading. */
	private static final double VERTICAL_RATIO = 1.5;
	private static final int LINE_HEIGHT = 48;
	private static final int LINE_MIN_WIDTH = 320;
	private static final int LINE_MAX_WIDTH = 3200;
	private static final int MAX_MISSING_CHARACTERS = 8;
	/** The models were trained on blue, green, red planes. */
	private static final int[] CHANNEL_SHIFTS = { 0, 8, 16 };

	private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
	private final OrtSession detection;
	private final OrtSession recognition;
	/** For each class of the recognition model, true for a letter or a digit. */
	private final boolean[] lettersOrDigits;

	/**
	 * @param detectionModel   DBNet model
	 * @param recognitionModel CTC model, whose alphabet is in its {@code character} metadata
	 * @param threads          threads used by one image
	 * @throws OrtException when a model cannot be loaded
	 */
	TextReader(Path detectionModel, Path recognitionModel, int threads) throws OrtException {
		this.detection = session(detectionModel, threads);
		try {
			this.recognition = session(recognitionModel, threads);
		} catch (OrtException e) {
			detection.close();
			throw e;
		}
		int classes = (int) ((TensorInfo) recognition.getOutputInfo().values().iterator().next().getInfo())
				.getShape()[2];
		String characters = recognition.getMetadata().getCustomMetadataValue("character").orElse("");
		try {
			this.lettersOrDigits = lettersOrDigits(characters, classes);
		} catch (IllegalArgumentException e) {
			close();
			throw e;
		}
	}

	/**
	 * Tells the classes of the recognition model that are a letter or a digit: class 0 is the CTC blank, then one
	 * character per line, and the last class is the space.
	 * <p>
	 * The Java binding of ONNX Runtime cuts the end of the list when it holds a character outside the basic plane (two
	 * rare ideograms are lost with PP-OCRv4). The order of the others is right, so the few missing ones are taken as
	 * letters; a larger gap means another list, and is refused.
	 *
	 * @param characters list of characters of the model, one per line
	 * @param classes    number of classes of the model
	 * @return for each class, true for a letter or a digit
	 */
	static boolean[] lettersOrDigits(String characters, int classes) {
		List<String> lines = characters.lines().toList();
		int missing = classes - 2 - lines.size();
		if (missing < 0 || missing > MAX_MISSING_CHARACTERS) {
			throw new IllegalArgumentException(lines.size() + " characters for " + classes + " classes");
		}
		boolean[] result = new boolean[classes];
		for (int i = 1; i < classes - 1; i++) {
			result[i] = i > lines.size() || lines.get(i - 1).codePoints().anyMatch(Character::isLetterOrDigit);
		}
		return result;
	}

	private OrtSession session(Path model, int threads) throws OrtException {
		try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
			options.setIntraOpNumThreads(threads);
			options.setInterOpNumThreads(1);
			// Every image has its own size: the arena would keep the memory of the largest one
			options.setCPUArenaAllocator(false);
			options.setMemoryPatternOptimization(false);
			return environment.createSession(model.toString(), options);
		}
	}

	/**
	 * @param image opaque image
	 * @return its lines of text, in no particular order
	 * @throws OrtException when a model fails
	 */
	List<TextBox> read(BufferedImage image) throws OrtException {
		int width = image.getWidth();
		int height = image.getHeight();
		int[] rgb = Pixels.rgb(image);
		List<TextBox> boxes = new ArrayList<>();
		for (RotatedBox box : detect(rgb, width, height)) {
			Reading reading = recognise(rgb, width, height, box);
			boxes.add(new TextBox(box.centerX() / width, box.centerY() / height, box.boundingWidth() / height,
					box.boundingHeight() / height, reading.characters(), reading.score()));
		}
		return boxes;
	}

	private List<RotatedBox> detect(int[] rgb, int width, int height) throws OrtException {
		double ratio = Math.max(1, (double) DETECTION_MIN_SIDE / Math.min(width, height));
		ratio = Math.min(ratio, Math.max(1, (double) DETECTION_MAX_SIDE / Math.max(width, height)));
		int w = multiple(width * ratio);
		int h = multiple(height * ratio);
		FloatBuffer input = FloatBuffer.allocate(3 * w * h);
		for (int shift : CHANNEL_SHIFTS) {
			for (int y = 0; y < h; y++) {
				double sourceY = (y + 0.5) * height / h - 0.5;
				for (int x = 0; x < w; x++) {
					input.put(normalise(
							Pixels.sample(rgb, width, height, (x + 0.5) * width / w - 0.5, sourceY, shift)));
				}
			}
		}
		float[] probabilities = run(detection, input.flip(), new long[] { 1, 3, h, w });
		double toImageX = (double) width / w;
		double toImageY = (double) height / h;
		List<RotatedBox> boxes = new ArrayList<>();
		for (RotatedBox box : boxes(probabilities, w, h)) {
			RotatedBox scaled = new RotatedBox(box.centerX() * toImageX, box.centerY() * toImageY, box.ux(), box.uy(),
					box.width() * toImageX, box.height() * toImageY);
			if (scaled.shortSide() > MIN_BOX_SIDE) {
				boxes.add(scaled);
			}
		}
		return boxes;
	}

	private static int multiple(double side) {
		return Math.max(DETECTION_MULTIPLE, (int) Math.round(side / DETECTION_MULTIPLE) * DETECTION_MULTIPLE);
	}

	/**
	 * Turns a probability map into boxes: areas above the threshold, smallest rectangle around each, kept when its mean
	 * probability is high enough, then enlarged because the model is trained on shrunk text areas.
	 */
	static List<RotatedBox> boxes(float[] probabilities, int w, int h) {
		boolean[] text = new boolean[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (probabilities[y * w + x] > PIXEL_THRESHOLD) {
					// Widened by one pixel right and down, to join the parts of a same line
					text[y * w + x] = true;
					text[y * w + Math.min(x + 1, w - 1)] = true;
					text[Math.min(y + 1, h - 1) * w + x] = true;
					text[Math.min(y + 1, h - 1) * w + Math.min(x + 1, w - 1)] = true;
				}
			}
		}
		List<RotatedBox> boxes = new ArrayList<>();
		for (int start = 0; start < text.length && boxes.size() < MAX_BOXES; start++) {
			if (!text[start]) {
				continue;
			}
			RotatedBox box = RotatedBox.around(area(text, w, h, start));
			if (box.shortSide() < MIN_BOX_SIDE || meanProbability(probabilities, w, h, box) < BOX_THRESHOLD) {
				continue;
			}
			RotatedBox grown = box.grow(box.width() * box.height() * GROW_RATIO / (2 * (box.width() + box.height())));
			if (grown.shortSide() >= MIN_BOX_SIDE + 2) {
				boxes.add(grown);
			}
		}
		return boxes;
	}

	/** Empties the connected area of {@code start} and returns its points, sorted by x then y. */
	private static List<int[]> area(boolean[] text, int w, int h, int start) {
		List<int[]> points = new ArrayList<>();
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		queue.add(start);
		text[start] = false;
		while (!queue.isEmpty()) {
			int at = queue.poll();
			int x = at % w;
			int y = at / w;
			points.add(new int[] { x, y });
			for (int ny = Math.max(0, y - 1); ny <= Math.min(h - 1, y + 1); ny++) {
				for (int nx = Math.max(0, x - 1); nx <= Math.min(w - 1, x + 1); nx++) {
					if (text[ny * w + nx]) {
						text[ny * w + nx] = false;
						queue.add(ny * w + nx);
					}
				}
			}
		}
		points.sort(Comparator.<int[]>comparingInt(p -> p[0]).thenComparingInt(p -> p[1]));
		return points;
	}

	private static double meanProbability(float[] probabilities, int w, int h, RotatedBox box) {
		double halfWidth = box.boundingWidth() / 2;
		double halfHeight = box.boundingHeight() / 2;
		double sum = 0;
		int count = 0;
		for (int y = Math.max(0, (int) (box.centerY() - halfHeight)); y <= Math.min(h - 1,
				Math.ceil(box.centerY() + halfHeight)); y++) {
			for (int x = Math.max(0, (int) (box.centerX() - halfWidth)); x <= Math.min(w - 1,
					Math.ceil(box.centerX() + halfWidth)); x++) {
				if (box.contains(x, y)) {
					sum += probabilities[y * w + x];
					count++;
				}
			}
		}
		return count == 0 ? 0 : sum / count;
	}

	private Reading recognise(int[] rgb, int width, int height, RotatedBox box) throws OrtException {
		if (box.height() < VERTICAL_RATIO * box.width()) {
			return recognise(rgb, width, height, box, box.ux(), box.uy(), box.width(), box.height());
		}
		// A vertical text runs upwards or downwards: the direction that reads best is the right one
		Reading upwards = recognise(rgb, width, height, box, box.uy(), -box.ux(), box.height(), box.width());
		Reading downwards = recognise(rgb, width, height, box, -box.uy(), box.ux(), box.height(), box.width());
		return upwards.score() >= downwards.score() ? upwards : downwards;
	}

	/** Reads a box along the direction {@code (ax, ay)}. */
	private Reading recognise(int[] rgb, int width, int height, RotatedBox box, double ax, double ay, double length,
			double thickness) throws OrtException {
		int lineWidth = (int) Math.clamp(Math.ceil(LINE_HEIGHT * length / thickness), 1, LINE_MAX_WIDTH);
		int paddedWidth = Math.max(lineWidth, LINE_MIN_WIDTH);
		FloatBuffer input = FloatBuffer.allocate(3 * LINE_HEIGHT * paddedWidth);
		for (int shift : CHANNEL_SHIFTS) {
			for (int row = 0; row < LINE_HEIGHT; row++) {
				double v = ((row + 0.5) / LINE_HEIGHT - 0.5) * thickness;
				for (int column = 0; column < paddedWidth; column++) {
					if (column >= lineWidth) {
						input.put(0);
						continue;
					}
					double u = ((column + 0.5) / lineWidth - 0.5) * length;
					input.put(normalise(Pixels.sample(rgb, width, height, box.centerX() + u * ax - v * ay,
							box.centerY() + u * ay + v * ax, shift)));
				}
			}
		}
		float[] scores = run(recognition, input.flip(), new long[] { 1, 3, LINE_HEIGHT, paddedWidth });
		return decode(scores, lettersOrDigits);
	}

	/**
	 * Greedy CTC decoding: best class of each step, without the blanks and the repeats.
	 *
	 * @param scores          class probabilities, step by step
	 * @param lettersOrDigits for each class, true for a letter or a digit; class 0 is the blank
	 */
	static Reading decode(float[] scores, boolean[] lettersOrDigits) {
		int classes = lettersOrDigits.length;
		int previous = 0;
		int kept = 0;
		int characters = 0;
		double sum = 0;
		for (int step = 0; step < scores.length / classes; step++) {
			int best = 0;
			for (int c = 1; c < classes; c++) {
				if (scores[step * classes + c] > scores[step * classes + best]) {
					best = c;
				}
			}
			if (best != 0 && best != previous) {
				kept++;
				sum += scores[step * classes + best];
				if (lettersOrDigits[best]) {
					characters++;
				}
			}
			previous = best;
		}
		return new Reading(characters, kept == 0 ? 0 : sum / kept);
	}

	/**
	 * @param characters letters and digits read
	 * @param score      mean confidence of all the characters read
	 */
	record Reading(int characters, double score) {
	}

	private static float normalise(float value) {
		return value / 127.5f - 1;
	}

	private float[] run(OrtSession session, FloatBuffer input, long[] shape) throws OrtException {
		try (OnnxTensor tensor = OnnxTensor.createTensor(environment, input, shape);
				OrtSession.Result result = session.run(Map.of(session.getInputNames().iterator().next(), tensor))) {
			FloatBuffer output = ((OnnxTensor) result.get(0)).getFloatBuffer();
			float[] values = new float[output.remaining()];
			output.get(values);
			return values;
		}
	}

	@Override
	public void close() throws OrtException {
		try (detection) {
			recognition.close();
		}
	}
}
