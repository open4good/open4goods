package org.open4goods.model.vertical;

/**
 * Situation of a product in the ImpactScore ranking of its vertical: the factual summary has one sentence per
 * situation, so that it never says "100 %" of the first nor "0 %" of the last (GOU-5104).
 */
public enum RankingSituation {

	/** Alone at the top. */
	FIRST,

	/** At the top with other products. */
	TIED_FIRST,

	/** Same score as more than a third of the rated products: {@code {same}} others share it. */
	SHARED,
	/** Second or third: {@code {rank}} and, optional, {@code {tied}}. */
	PODIUM,

	/** Better than two thirds of the rated products: {@code {percent}} do worse. */
	HIGH,

	/** Middle third: {@code {percent}} do worse. */
	MIDDLE,

	/** Better than less than a third of the rated products: {@code {percent}} do better. */
	LOW,

	/** Better than less than 5 % of the rated products: among the {@code {last}} worst rated. */
	BOTTOM,

	/** No product does worse; optional {@code {tied}}. */
	LAST;

	/**
	 * @return {@code true} when the summary must cite a weak point of the product before a strong one
	 */
	public boolean isBad() {
		return this == LOW || this == BOTTOM || this == LAST;
	}
}
