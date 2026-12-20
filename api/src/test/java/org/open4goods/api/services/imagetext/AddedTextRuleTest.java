package org.open4goods.api.services.imagetext;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** What counts as added text (GOU-4567): shapes drawn for the test, text boxes given as the reader would. */
class AddedTextRuleTest {

	private static final boolean SCREEN = true;
	private static final boolean APPLIANCE = false;

	/** A television on white: screen between 20 % and 70 % of the height, on two feet. */
	private static final ProductShape TELEVISION = shape(g -> {
		g.fillRect(50, 200, 900, 500);
		g.fillRect(200, 700, 40, 60);
		g.fillRect(760, 700, 40, 60);
	});

	@Test
	void whatTheScreenDisplaysIsNotAddedText() {
		TextBox displayed = line(0.5, 0.4, 0.1);

		assertThat(AddedTextRule.hasAddedText(List.of(displayed, displayed), TELEVISION, SCREEN)).isFalse();
		assertThat(AddedTextRule.hasAddedText(List.of(displayed, displayed), TELEVISION, APPLIANCE)).isTrue();
	}

	@Test
	void textNextToTheScreenIsAddedText() {
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.5, 0.1, 0.02)), TELEVISION, SCREEN)).isTrue();
	}

	@Test
	void unreadableTextNextToTheScreenIsIgnored() {
		assertThat(AddedTextRule.hasAddedText(
				List.of(new TextBox(0.5, 0.1, 0.2, 0.02, 8, 0.7), new TextBox(0.5, 0.1, 0.2, 0.02, 1, 0.99)),
				TELEVISION, SCREEN)).isFalse();
	}

	@Test
	void eachViewOfAPhoneIsTheProduct() {
		ProductShape twoViews = shape(g -> {
			g.fillRect(100, 100, 350, 800);
			g.fillRect(550, 100, 350, 800);
		});

		assertThat(twoViews.parts()).hasSize(2);
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.25, 0.5, 0.05), line(0.75, 0.5, 0.05)), twoViews, SCREEN))
				.isFalse();
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.5, 0.5, 0.05)), twoViews, SCREEN)).isTrue();
	}

	/** A marketing visual runs across the whole width; a television that does stands on feet. */
	@Test
	void aFullFramePictureHasNoScreenToIgnore() {
		ProductShape visual = shape(g -> g.fillRect(0, 100, 1000, 800));
		ProductShape wideTelevision = shape(g -> {
			g.fillRect(0, 200, 1000, 560);
			g.fillRect(150, 760, 40, 80);
			g.fillRect(810, 760, 40, 80);
		});

		assertThat(visual.fullFrame()).isTrue();
		assertThat(wideTelevision.fullFrame()).isFalse();
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.3, 0.8, 0.06)), visual, SCREEN)).isTrue();
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.3, 0.5, 0.06)), wideTelevision, SCREEN)).isFalse();
	}

	@Test
	void theSmallMarkingOfAnApplianceIsNotAddedText() {
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.5, 0.2, 0.045), line(0.5, 0.3, 0.02)), TELEVISION, APPLIANCE))
				.isFalse();
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.5, 0.2, 0.03), line(0.5, 0.3, 0.03)), TELEVISION, APPLIANCE))
				.isTrue();
		assertThat(AddedTextRule.hasAddedText(List.of(line(0.5, 0.2, 0.05)), TELEVISION, APPLIANCE)).isTrue();
	}

	/** Energy class arrow, repairability index: one character fills the image. */
	@Test
	void aPictogramIsAddedTextInEveryVertical() {
		ProductShape arrow = shape(g -> g.fillRect(0, 100, 1000, 800));
		TextBox letter = new TextBox(0.5, 0.5, 0.35, 0.6, 1, 0.6);

		assertThat(AddedTextRule.hasAddedText(List.of(letter), arrow, SCREEN)).isTrue();
		assertThat(AddedTextRule.hasAddedText(List.of(letter), TELEVISION, SCREEN)).isTrue();
		assertThat(AddedTextRule.hasAddedText(List.of(letter), TELEVISION, APPLIANCE)).isTrue();
		assertThat(AddedTextRule.hasAddedText(List.of(new TextBox(0.5, 0.5, 0.35, 0.6, 1, 0.4)), TELEVISION, SCREEN))
				.as("not a character").isFalse();
	}

	@Test
	void aWhiteImageHasNoProductAndNoText() {
		ProductShape empty = shape(g -> {
		});

		assertThat(empty.parts()).isEmpty();
		assertThat(AddedTextRule.hasAddedText(List.of(), empty, SCREEN)).isFalse();
	}

	private static TextBox line(double x, double y, double height) {
		return new TextBox(x, y, 0.2, height, 8, 0.95);
	}

	private static ProductShape shape(Consumer<Graphics2D> drawing) {
		BufferedImage image = new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, 1000, 1000);
		g.setColor(new Color(30, 60, 120));
		drawing.accept(g);
		g.dispose();
		return ProductShape.of(image);
	}
}
