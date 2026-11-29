package org.open4goods.nudgerfrontapi.utils;

/**
 * Position of a product among the rated products of its vertical, as shown next to its ImpactScore.
 *
 * <p>Rule of {@code docs/impactscore/v2-design.md}, section 2.4: tied products share a rank, {@code strictlyWorse}
 * is the number of rated products strictly worse ({@code scores.ECOSCORE.ranking}) and the share is
 * {@code strictlyWorse / (ratedCount - 1)}. The position label compares that exact share with the thresholds of
 * {@code positionLabels}.</p>
 *
 * <p>The whole percent is rounded <b>down</b>, so that it never claims more than the share and always agrees with
 * the label: a share of 0.8996 shows 89 % and "good", not 90 % with "good" while "excellent" starts at 90 %. It is
 * computed on integers, since {@code Math.floor(0.29 * 100)} gives 28.</p>
 */
public final class ImpactScorePosition {

    private ImpactScorePosition() {
    }

    /**
     * Share of the other rated products that are strictly worse.
     *
     * @param strictlyWorse rated products strictly worse than the product
     * @param ratedCount    rated products of the vertical, the product included
     * @return the share between 0 and 1, or {@code null} when the product is alone
     */
    public static Double betterThan(long strictlyWorse, long ratedCount) {
        if (ratedCount <= 1) {
            return null;
        }
        return Math.max(0.0, Math.min(1.0, strictlyWorse / (double) (ratedCount - 1)));
    }

    /**
     * Whole percent of the other rated products that are strictly worse, rounded down.
     *
     * @param strictlyWorse rated products strictly worse than the product
     * @param ratedCount    rated products of the vertical, the product included
     * @return the percent between 0 and 100, or {@code null} when the product is alone
     */
    public static Integer betterThanPercent(long strictlyWorse, long ratedCount) {
        if (ratedCount <= 1) {
            return null;
        }
        long percent = 100L * strictlyWorse / (ratedCount - 1);
        return (int) Math.max(0L, Math.min(100L, percent));
    }
}
