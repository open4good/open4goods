package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Product family of a Baromètre SAV edition and the open4goods verticals it
 * covers (family → vertical table). Data only: this module computes nothing
 * from it and routes no product.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceBarometerFamily {

    /** Family id, referenced by {@link ServiceBarometerRating#getFamily()} (e.g. {@code "lave-linge"}). */
    private String family;
    /** Family name as published by the barometer (e.g. {@code "TV LED"}), optional. */
    private String label;
    /** open4goods vertical ids covered by the family. */
    private List<String> verticalIds = new ArrayList<>();
    /** Optional attribute splitting a vertical between families; {@code null} when the whole vertical belongs to it. */
    private ServiceBarometerRouting routing;

    public String getFamily() {
        return family;
    }

    public void setFamily(String family) {
        this.family = family;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public List<String> getVerticalIds() {
        return verticalIds;
    }

    public void setVerticalIds(List<String> verticalIds) {
        this.verticalIds = verticalIds == null ? new ArrayList<>() : verticalIds;
    }

    public ServiceBarometerRouting getRouting() {
        return routing;
    }

    public void setRouting(ServiceBarometerRouting routing) {
        this.routing = routing;
    }
}
