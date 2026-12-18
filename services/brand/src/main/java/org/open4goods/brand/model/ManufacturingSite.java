package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A place where a company manufactures or assembles products. Manufacturing is
 * category-aware: a company can build TVs in one country and fridges in another,
 * so each site optionally scopes itself to a set of open4goods vertical ids.
 * An empty {@link #categories} list means the site applies to all categories.
 *
 * <p>Coordinates are resolved at enrichment time from the cited sources; the
 * runtime never geocodes. They are optional: a site
 * known only at country level has no {@link #lat} / {@link #lon}, so callers
 * check {@link #hasCoordinates()} first.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ManufacturingSite {

    private List<String> categories = new ArrayList<>();
    private String country;
    private String city;
    /** Latitude, {@code null} when the site is only known at country level. */
    private Double lat;
    /** Longitude, {@code null} when the site is only known at country level. */
    private Double lon;
    private SiteType type = SiteType.FACTORY;
    /** How reliably the site is tied to the category; absent reads as {@link SiteConfidence#UNKNOWN}. */
    private SiteConfidence confidence = SiteConfidence.UNKNOWN;
    private String operator;
    private List<SourcedReference> sources = new ArrayList<>();

    /**
     * @param verticalId an open4goods vertical id
     * @return true when this site applies to the given category (or to all
     *         categories when no scope is set)
     */
    public boolean appliesTo(String verticalId) {
        if (categories == null || categories.isEmpty()) {
            return true;
        }
        return verticalId != null && categories.contains(verticalId);
    }

    /**
     * @return true when both {@link #lat} and {@link #lon} are known
     */
    public boolean hasCoordinates() {
        return lat != null && lon != null;
    }

    /**
     * Copy of this site keeping its country, scope, type and confidence, with the
     * given sources and without city, coordinates or operator: for a site whose
     * location is only known at country level.
     *
     * @param keptSources sources of the copy
     * @return a new site, this one is left unchanged
     */
    public ManufacturingSite countryOnly(List<SourcedReference> keptSources) {
        ManufacturingSite copy = withSources(keptSources);
        copy.setCity(null);
        copy.setLat(null);
        copy.setLon(null);
        copy.setOperator(null);
        return copy;
    }

    /**
     * @param keptSources sources of the copy
     * @return a copy of this site with the given sources, this one is left unchanged
     */
    public ManufacturingSite withSources(List<SourcedReference> keptSources) {
        ManufacturingSite copy = new ManufacturingSite();
        copy.setCategories(new ArrayList<>(categories));
        copy.setCountry(country);
        copy.setCity(city);
        copy.setLat(lat);
        copy.setLon(lon);
        copy.setType(type);
        copy.setConfidence(confidence);
        copy.setOperator(operator);
        copy.setSources(new ArrayList<>(keptSources));
        return copy;
    }

    public List<String> getCategories() {
        return categories;
    }

    public void setCategories(List<String> categories) {
        this.categories = categories == null ? new ArrayList<>() : categories;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = country;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public Double getLat() {
        return lat;
    }

    public void setLat(Double lat) {
        this.lat = lat;
    }

    public Double getLon() {
        return lon;
    }

    public void setLon(Double lon) {
        this.lon = lon;
    }

    public SiteType getType() {
        return type;
    }

    public void setType(SiteType type) {
        this.type = type == null ? SiteType.FACTORY : type;
    }

    public SiteConfidence getConfidence() {
        return confidence;
    }

    public void setConfidence(SiteConfidence confidence) {
        this.confidence = confidence == null ? SiteConfidence.UNKNOWN : confidence;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public List<SourcedReference> getSources() {
        return sources;
    }

    public void setSources(List<SourcedReference> sources) {
        this.sources = sources == null ? new ArrayList<>() : sources;
    }
}
