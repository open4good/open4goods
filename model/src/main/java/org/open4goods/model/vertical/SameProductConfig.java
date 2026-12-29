package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.List;

/**
 * Same product rule of a vertical (ADR 0027, GOU-5502).
 * <p>
 * The batch judges the duplicate pages one by one in every vertical ({@code SameProductGroups}). Only when
 * {@code sameProduct.enabled} is {@code true} does the api compute the offers of the joined pages ({@code TwinOffers}),
 * and do the readers use them. The default ({@code _default.yml}) is {@code false}; {@code smartphones} and
 * {@code laptop} are never concerned, whatever their flag.
 * </p>
 */
public class SameProductConfig {

	/** Whether the api computes the offers of the joined pages of the vertical, and the readers use them. */
	private boolean enabled = false;

	/**
	 * Attribute keys of the energy label whose values separate two pages registered under different EPREL numbers.
	 */
	private List<String> labelAttributes = new ArrayList<>();

	/**
	 * @return {@code true} when the api computes the offers of the joined pages and the readers use them
	 */
	public boolean isEnabled() {
		return enabled;
	}

	/**
	 * @param enabled whether the api computes the offers of the joined pages and the readers use them
	 */
	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	/**
	 * @return the label attribute keys compared between two different EPREL numbers, never {@code null}
	 */
	public List<String> getLabelAttributes() {
		return labelAttributes;
	}

	/**
	 * @param labelAttributes the label attribute keys compared between two different EPREL numbers
	 */
	public void setLabelAttributes(List<String> labelAttributes) {
		this.labelAttributes = labelAttributes == null ? new ArrayList<>() : labelAttributes;
	}
}
