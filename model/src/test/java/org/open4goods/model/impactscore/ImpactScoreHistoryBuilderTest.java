package org.open4goods.model.impactscore;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.model.impactscore.ImpactScoreHistory.Cause;
import org.open4goods.model.impactscore.ImpactScoreHistory.Change;
import org.open4goods.model.impactscore.ImpactScoreHistory.Point;

/**
 * Weekly points and cause of the last change (GOU-5827). 2026-12-28 is a Monday, 2027-01-03 a Sunday.
 */
class ImpactScoreHistoryBuilderTest {

	private final ImpactScoreHistoryBuilder builder = new ImpactScoreHistoryBuilder("1");

	@Test
	void keepsTheLastDayOfEachIsoWeekAcrossTheYear() {
		day("2026-12-27", 12.4, 2, "a").day("2026-12-28", 12.4, 2, "a").day("2027-01-03", 12.4, 2, "a")
				.day("2027-01-04", 12.4, 2, "a");

		assertThat(build().points()).extracting(Point::date).containsExactly("2026-12-27", "2027-01-03", "2027-01-04");
	}

	@Test
	void aScoreThatMovesUnderTheDisplayedDecimalIsUnchanged() {
		day("2026-12-28", 12.41, 3, "a").day("2026-12-29", 12.44, 3, "b");

		assertThat(build().noteSince()).isEqualTo("2026-12-28");
		assertThat(build().lastChange()).isNull();
	}

	@Test
	void sameScaleMeansTheProductDataChangedOnTheExactDay() {
		day("2026-12-28", 12.4, 3, "a").day("2026-12-30", 11.8, 3, "a").day("2027-01-02", 11.8, 3, "a");

		assertThat(build().points()).hasSize(1);
		assertThat(build().noteSince()).isEqualTo("2026-12-30");
		assertThat(build().lastChange()).isEqualTo(new Change("2026-12-30", 12.4, 11.8, Cause.PRODUCT_DATA, 3));
	}

	@Test
	void aScaleThatMovedOrIsNotKnownNeverBlamesTheProduct() {
		day("2026-12-28", 12.4, 2, "a").day("2026-12-29", 11.8, 2, "b");
		assertThat(build().lastChange().cause()).isEqualTo(Cause.UNKNOWN);

		day("2026-12-30", 11.2, 2, null).day("2026-12-31", 11.0, 2, null);
		assertThat(build().lastChange().cause()).isEqualTo(Cause.UNKNOWN);

		builder.add(new Point("2027-01-01", 10.0, 1L, 9L, 2, "c"), "rev", "");
		builder.add(new Point("2027-01-02", 9.0, 1L, 9L, 2, "c"), "other rev", "");
		assertThat(build().lastChange().cause()).isEqualTo(Cause.UNKNOWN);
	}

	@Test
	void aNewVersionIsTheCauseAndRestartsTheNoteEvenWithTheSameScore() {
		day("2026-12-28", 12.4, 2, "a").day("2026-12-29", 11.8, 3, "b");
		assertThat(build().lastChange()).isEqualTo(new Change("2026-12-29", 12.4, 11.8, Cause.NEW_VERSION, 3));

		day("2026-12-30", 11.8, 4, "c");
		assertThat(build().noteSince()).isEqualTo("2026-12-30");
		assertThat(build().lastChange()).isNull();
	}

	/** GOU-5976: the score of a model is not the one of the page alone, whose data did not change. */
	@Test
	void aPageThatEntersOrLeavesAModelNeverBlamesTheProduct() {
		day("2026-12-28", 12.4, 3, "a", null).day("2026-12-29", 11.8, 3, "a", "");
		assertThat(build().lastChange().cause()).as("alone on both days").isEqualTo(Cause.PRODUCT_DATA);

		day("2026-12-30", 12.4, 3, "a", "1");
		assertThat(build().lastChange()).as("enters").isEqualTo(new Change("2026-12-30", 11.8, 12.4, Cause.UNKNOWN, 3));
		day("2026-12-31", 12.0, 3, "a", "1");
		assertThat(build().lastChange().cause()).as("same model").isEqualTo(Cause.PRODUCT_DATA);
		day("2027-01-01", 11.0, 3, "a", "2");
		assertThat(build().lastChange().cause()).as("another model").isEqualTo(Cause.UNKNOWN);
		day("2027-01-02", 10.0, 3, "a", "");
		assertThat(build().lastChange().cause()).as("leaves, or the setting is emptied").isEqualTo(Cause.UNKNOWN);
		day("2027-01-03", 9.0, 4, "a", "1");
		assertThat(build().lastChange().cause()).as("the version comes first").isEqualTo(Cause.NEW_VERSION);
	}

	private ImpactScoreHistory build() {
		return builder.build("tv");
	}

	private ImpactScoreHistoryBuilderTest day(String date, double score, int version, String scaleId) {
		return day(date, score, version, scaleId, "");
	}

	private ImpactScoreHistoryBuilderTest day(String date, double score, int version, String scaleId,
			String modelGroup) {
		builder.add(new Point(date, score, 1L, 9L, version, scaleId), "rev", modelGroup);
		return this;
	}
}
