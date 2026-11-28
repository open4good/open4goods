package org.open4goods.model.vertical;

/**
 * Switch of the canonical to the master page for the duplicate pages of a vertical (SEO lot I.7, GOU-2733).
 * <p>
 * The batch groups the pages of the same product under several GTINs and elects a master page in every vertical
 * ({@code ProductDuplicateGroups}). Only when {@code masterCanonical.enabled} is {@code true} do the other pages of a
 * group point their {@code rel=canonical} to the master page and leave the product sitemap. The default
 * ({@code _default.yml}) is {@code false}; {@code smartphones} is never concerned, whatever its flag.
 * </p>
 */
public class MasterCanonicalConfig {

	/** Whether the duplicate pages of the vertical are canonicalised to their master page. */
	private boolean enabled = false;

	/**
	 * @return {@code true} when the duplicate pages of the vertical point to their master page
	 */
	public boolean isEnabled() {
		return enabled;
	}

	/**
	 * @param enabled whether the duplicate pages of the vertical point to their master page
	 */
	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}
}
