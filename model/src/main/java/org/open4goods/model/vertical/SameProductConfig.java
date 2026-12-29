package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.List;

/**
 * Same product rule of a vertical (ADR 0027, GOU-5502).
 * <p>
 * The batch judges the duplicate pages one by one in every vertical ({@code SameProductGroups}). The readers use the
 * joined pages only when {@code sameProduct.enabled} is {@code true}. The default ({@code _default.yml}) is
 * {@code false}; {@code smartphones} is never concerned, whatever its flag.
 * </p>
 */
public class SameProductConfig {

	/** Whether the readers use the joined pages of the vertical. */
	private boolean enabled = false;

	/**
	 * Attribute keys of the energy label whose values separate two pages registered under different EPREL numbers.
	 */
	private List<String> labelAttributes = new ArrayList<>();

	/**
	 * @return {@code true} when the readers use the joined pages of the vertical
	 */
	public boolean isEnabled() {
		return enabled;
	}

	/**
	 * @param enabled whether the readers use the joined pages of the vertical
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
