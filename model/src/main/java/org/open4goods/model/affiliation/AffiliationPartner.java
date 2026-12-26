package org.open4goods.model.affiliation;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.open4goods.model.localization.Market;

public class AffiliationPartner {
	private String id;
	private String name;
	private String logoUrl;
	private String affiliationLink;
	private String portalUrl;
	private Set<String> countryCodes;
	/**
	 * Markets of the source of the partner (ADR 0025): the home market first, that of {@link #affiliationLink}, then the
	 * second markets it is declared for. France by default, as for a source, which says nothing about the countries the
	 * merchant sells in: {@link #countryCodes} does.
	 */
	private List<Market> markets = List.of(Market.FR);

	  @Override
	    public boolean equals(Object o) {
	        if (this == o) return true;
	        if (!(o instanceof AffiliationPartner)) return false;
	        AffiliationPartner that = (AffiliationPartner) o;
	        return Objects.equals(id, that.id)
	                && Objects.equals(name, that.name)
	                && Objects.equals(logoUrl, that.logoUrl)
	                && Objects.equals(affiliationLink, that.affiliationLink)
	                && Objects.equals(countryCodes, that.countryCodes)
	                && Objects.equals(markets, that.markets);
	    }

	    @Override
	    public int hashCode() {
	        return Objects.hash(id, name, logoUrl, affiliationLink, countryCodes, markets);
	    }


	public String getId() {
		return id;
	}
	public void setId(String id) {
		this.id = id;
	}
	public String getName() {
		return name;
	}
	public void setName(String name) {
		this.name = name;
	}
	public String getLogoUrl() {
		return logoUrl;
	}
	public void setLogoUrl(String logoUrl) {
		this.logoUrl = logoUrl;
	}
	public String getAffiliationLink() {
		return affiliationLink;
	}
	public void setAffiliationLink(String affiliationLink) {
		this.affiliationLink = affiliationLink;
	}
	public Set<String> getCountryCodes() {
		return countryCodes;
	}
	public void setCountryCodes(Set<String> countryCodes) {
		this.countryCodes = countryCodes;
	}

	/**
	 * @return the markets of the partner, its home market first; never empty
	 */
	public List<Market> getMarkets() {
		return markets;
	}

	/**
	 * @param markets the markets, home market first; {@code null} or empty, as in an answer written before the field
	 *                existed, is France
	 */
	public void setMarkets(List<Market> markets) {
		this.markets = markets == null || markets.isEmpty() ? List.of(Market.FR) : List.copyOf(markets);
	}

	public String getPortalUrl() {
		return portalUrl;
	}

	public void setPortalUrl(String portalUrl) {
		this.portalUrl = portalUrl;
	}




}
