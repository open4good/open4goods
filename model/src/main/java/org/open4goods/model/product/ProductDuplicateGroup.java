package org.open4goods.model.product;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Group of product pages that are the same product under several GTINs, as the last batch computed it (SEO lot I.7,
 * GOU-2733). Every member of the group holds the same state, except {@link #isCanonicalised()}.
 *
 * <p>The group is the L1 group of {@link ProductDuplicateGroups#groupKey}: same vertical, same normalised brand and
 * same base model. Only groups of at least two pages are stored. The master page is the one that keeps its own
 * canonical and its sitemap entry; the other members point their canonical to it when the vertical enables
 * {@code masterCanonical} ({@link ProductDuplicateGroups#isCanonicalisedDuplicate}).</p>
 */
public class ProductDuplicateGroup {

	/** Group key: vertical, normalised brand and base model, separated by {@code |}. */
	private String key;

	/** Vertical the group was computed in. A product moved to another vertical ignores its stale group. */
	private String vertical;

	/** Id (GTIN) of the master page, {@code null} when no member is indexable (the group then falls under D2). */
	private Long masterId;

	/** GTIN of the master page as written on the page, {@code null} without master. */
	private String masterGtin;

	/** Localised slugs ({@code names.url}) of the master page, read through {@link ProductCanonicalUrl}. */
	private Map<String, String> masterUrl = new HashMap<>();

	/**
	 * Id of the page that won the last batch without being the master yet. It becomes the master if it wins the next
	 * batch too, so that the canonical does not change on a one-batch difference.
	 */
	private Long challengerId;

	/** GTINs of every member, master included, by increasing id. */
	private List<String> gtins = new ArrayList<>();

	/**
	 * Whether this member is not the master of a group that has one (GOU-3326). Written whatever the vertical's
	 * {@code masterCanonical} flag, so that a reader that only sees the index (the product lists of front-api) can
	 * leave such a page out once the vertical enables the canonical to the master page: Elasticsearch cannot compare
	 * {@link #masterId} with the document id.
	 */
	private boolean canonicalised;

	public String getKey() {
		return key;
	}

	public void setKey(String key) {
		this.key = key;
	}

	public String getVertical() {
		return vertical;
	}

	public void setVertical(String vertical) {
		this.vertical = vertical;
	}

	public Long getMasterId() {
		return masterId;
	}

	public void setMasterId(Long masterId) {
		this.masterId = masterId;
	}

	public String getMasterGtin() {
		return masterGtin;
	}

	public void setMasterGtin(String masterGtin) {
		this.masterGtin = masterGtin;
	}

	public Map<String, String> getMasterUrl() {
		return masterUrl;
	}

	public void setMasterUrl(Map<String, String> masterUrl) {
		this.masterUrl = masterUrl == null ? new HashMap<>() : masterUrl;
	}

	public Long getChallengerId() {
		return challengerId;
	}

	public void setChallengerId(Long challengerId) {
		this.challengerId = challengerId;
	}

	public List<String> getGtins() {
		return gtins;
	}

	public void setGtins(List<String> gtins) {
		this.gtins = gtins == null ? new ArrayList<>() : gtins;
	}

	public boolean isCanonicalised() {
		return canonicalised;
	}

	public void setCanonicalised(boolean canonicalised) {
		this.canonicalised = canonicalised;
	}
}
