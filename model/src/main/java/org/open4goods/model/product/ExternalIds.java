package org.open4goods.model.product;

import java.util.HashSet;
import java.util.Set;

public class ExternalIds {

	/**
	 * The amazon identifier
	 */
	private String asin;

	/**
	 * The icecat identifier
	 */
	private String icecat;

	/**
	 * Id of the Icecat category of the product ({@code GeneralInfo.Category.CategoryID}: 151 for "Laptops"), set by
	 * the Icecat completion with {@link #icecat}. Read by the vertical resolution of the verticals that require their
	 * Icecat category ({@code icecatCategoryRequired}, GOU-3919). Kept in {@code _source} only ({@code externalIds} is
	 * not dynamic in the product mapping). {@code null} until the product is found in Icecat.
	 */
	private Integer icecatCategoryId;


	/**
	 * The icecat identifier
	 */
	private String eprel;


	/**
	 * The Wikidata Q-identifier (e.g. "Q12345")
	 */
	private String wikidata;

	/**
	 * Known mpn's
	 */
	private Set<String> mpn = new HashSet<>();

	/**
	 * Known sku's
	 */
	private Set<String> sku = new HashSet<>();






	public String getAsin() {
		return asin;
	}

	public void setAsin(String asin) {
		this.asin = asin;
	}

	public Set<String> getMpn() {
		return mpn;
	}

	public void setMpn(Set<String> mpn) {
		this.mpn = mpn;
	}

	public Set<String> getSku() {
		return sku;
	}

	public void setSku(Set<String> sku) {
		this.sku = sku;
	}

	public String getIcecat() {
		return icecat;
	}

	public void setIcecat(String icecat) {
		this.icecat = icecat;
	}

	public Integer getIcecatCategoryId() {
		return icecatCategoryId;
	}

	public void setIcecatCategoryId(Integer icecatCategoryId) {
		this.icecatCategoryId = icecatCategoryId;
	}

	public String getEprel() {
		return eprel;
	}

	public void setEprel(String eprel) {
		this.eprel = eprel;
	}

	public String getWikidata() {
		return wikidata;
	}

	public void setWikidata(String wikidata) {
		this.wikidata = wikidata;
	}

}
