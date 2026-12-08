package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Product attribute that splits a vertical between several Baromètre SAV
 * families, e.g. {@code LOADING_TYPE} {@code ["FRONT"]} for front-loading
 * washing machines. Data only: no product is routed by this module.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceBarometerRouting {

    /** open4goods attribute key (e.g. {@code LOADING_TYPE}, {@code INSTALLATION_TYPE}). */
    private String attribute;
    /** Attribute values that belong to the family. */
    private List<String> values = new ArrayList<>();

    public String getAttribute() {
        return attribute;
    }

    public void setAttribute(String attribute) {
        this.attribute = attribute;
    }

    public List<String> getValues() {
        return values;
    }

    public void setValues(List<String> values) {
        this.values = values == null ? new ArrayList<>() : values;
    }
}
