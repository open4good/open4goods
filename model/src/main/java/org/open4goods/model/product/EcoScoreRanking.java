package org.open4goods.model.product;

public class EcoScoreRanking {
	
	// The position in the whole vertical
	private long globalPosition;
	// Number of items in ther vertical when the position was computed
	private long globalCount;
	// The best item id in the whole vertical
	private Long globalBest;
	// The better item id in the whole vertical (item just after)
	private Long globalBetter;

	/**
	 * Number of products holding a reserved place (GOU-5744), ties at the last place included; {@code null} when the
	 * vertical reserves none. Written on every ranked product: the reserved places are the positions 1 to this number.
	 */
	private Long reservedCount;
	/** Position by the score alone, ties sharing it; {@code null} when the vertical reserves no place. */
	private Long scorePosition;
	/** Number of rated products with a strictly lower score; {@code null} when the vertical reserves no place. */
	private Long scoreWorse;

	// The position in the specialisation (eg : big TV)
	private long specializedPosition;
	// Number of items in ther vertical when the position was computed
	private long specializedCount;
	// The better item id in the specialisation
	private String specializedBest;
	// The better item id in the specialisation (item just after)
	private String specializedBetter;

	/**
	 * @return another instance with the same values
	 */
	public EcoScoreRanking copy() {
		EcoScoreRanking copy = new EcoScoreRanking();
		copy.globalPosition = globalPosition;
		copy.globalCount = globalCount;
		copy.globalBest = globalBest;
		copy.globalBetter = globalBetter;
		copy.reservedCount = reservedCount;
		copy.scorePosition = scorePosition;
		copy.scoreWorse = scoreWorse;
		copy.specializedPosition = specializedPosition;
		copy.specializedCount = specializedCount;
		copy.specializedBest = specializedBest;
		copy.specializedBetter = specializedBetter;
		return copy;
	}

	/**
	 * Whether the product holds one of the reserved places of its vertical (GOU-5744).
	 *
	 * @return {@code false} as well when the vertical reserves no place or the product is not ranked
	 */
	public boolean holdsReservedPlace() {
		return reservedCount != null && globalPosition > 0 && globalPosition <= reservedCount;
	}

	/**
	 * Whether the reserved places (GOU-5744) put this product before at least one with a strictly better score.
	 *
	 * @return {@code false} as well when the vertical reserves no place
	 */
	public boolean passesBetterScores() {
		return scorePosition != null && globalPosition < scorePosition;
	}

	/**
	 * Whether the reserved places (GOU-5744) put at least one product with a strictly lower score before this one. A
	 * product placed behind holders of the same score only is not concerned.
	 *
	 * @param placedAfter number of products placed after it ({@code scores.ECOSCORE.ranking})
	 * @return {@code false} as well when the vertical reserves no place
	 */
	public boolean passedByLowerScores(long placedAfter) {
		return scoreWorse != null && placedAfter < scoreWorse;
	}

	/**
	 * Rated products this one can be said to do better than: with reserved places (GOU-5744), those it beats on both the
	 * score and the place, so that the figure is true for a product moved up as for a product held back.
	 *
	 * @param placedAfter number of products placed after it ({@code scores.ECOSCORE.ranking})
	 * @return {@code placedAfter} when the vertical reserves no place
	 */
	public long worseProducts(long placedAfter) {
		return scoreWorse == null ? placedAfter : Math.min(placedAfter, scoreWorse);
	}

	public long getGlobalPosition() {
		return globalPosition;
	}
	public void setGlobalPosition(long globalPosition) {
		this.globalPosition = globalPosition;
	}
	public long getGlobalCount() {
		return globalCount;
	}
	public void setGlobalCount(long globalCount) {
		this.globalCount = globalCount;
	}
	public long getSpecializedPosition() {
		return specializedPosition;
	}
	public void setSpecializedPosition(long specializedPosition) {
		this.specializedPosition = specializedPosition;
	}
	public long getSpecializedCount() {
		return specializedCount;
	}
	public void setSpecializedCount(long specializedCount) {
		this.specializedCount = specializedCount;
	}
	
	public String getSpecializedBest() {
		return specializedBest;
	}
	public void setSpecializedBest(String specializedBest) {
		this.specializedBest = specializedBest;
	}
	public String getSpecializedBetter() {
		return specializedBetter;
	}
	public void setSpecializedBetter(String specializedBetter) {
		this.specializedBetter = specializedBetter;
	}
	public Long getGlobalBest() {
		return globalBest;
	}
	public void setGlobalBest(Long globalBest) {
		this.globalBest = globalBest;
	}
	public Long getGlobalBetter() {
		return globalBetter;
	}
	public void setGlobalBetter(Long globalBetter) {
		this.globalBetter = globalBetter;
	}

	public Long getReservedCount() {
		return reservedCount;
	}
	public void setReservedCount(Long reservedCount) {
		this.reservedCount = reservedCount;
	}
	public Long getScorePosition() {
		return scorePosition;
	}
	public void setScorePosition(Long scorePosition) {
		this.scorePosition = scorePosition;
	}
	public Long getScoreWorse() {
		return scoreWorse;
	}
	public void setScoreWorse(Long scoreWorse) {
		this.scoreWorse = scoreWorse;
	}
}
