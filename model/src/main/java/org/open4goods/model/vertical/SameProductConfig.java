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
	 * Whether a page that the batch left separate links its near model (GOU-5753). Independent from {@link #enabled}: it
	 * changes neither offers nor lists.
	 */
	private boolean nearModel = false;

	/**
	 * Attribute keys of the energy label whose values separate two pages registered under different EPREL numbers.
	 */
	private List<String> labelAttributes = new ArrayList<>();

	/**
	 * Words that name, in an offer title, another appliance sold with the one of the vertical ({@code hotte} for an
	 * oven, GOU-5550). Such a title sells a bundle, and its page is never joined. Compared word by word, ignoring case
	 * and accents. Empty: the vertical sells no bundle, and a {@code +} after the model adds nothing (a split air
	 * conditioner is {@code MSZ-HR50VF + MUZ-HR50VF}).
	 */
	private List<String> bundleTerms = new ArrayList<>();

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
	 * @return {@code true} when the separate pages of the vertical link their near model
	 */
	public boolean isNearModel() {
		return nearModel;
	}

	/**
	 * @param nearModel whether the separate pages of the vertical link their near model
	 */
	public void setNearModel(boolean nearModel) {
		this.nearModel = nearModel;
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

	/**
	 * @return the words that name another appliance in a title of the vertical, never {@code null}
	 */
	public List<String> getBundleTerms() {
		return bundleTerms;
	}

	/**
	 * @param bundleTerms the words that name another appliance in a title of the vertical
	 */
	public void setBundleTerms(List<String> bundleTerms) {
		this.bundleTerms = bundleTerms == null ? new ArrayList<>() : bundleTerms;
	}
}
