package org.open4goods.services.brandsites.service;

import java.text.Normalizer;
import java.util.Locale;

/** Text normalization shared by the catalog, the extractor and the reader. */
public final class BrandSiteText {

    /** Longest label or value kept in the store (ADR 0028, section 9). */
    public static final int MAX_TEXT_LENGTH = 200;

    private BrandSiteText() {
    }

    /**
     * Normalizes a label for the comparison with the YAML: NFKC, typographic apostrophes, spaces collapsed, final
     * colon removed, lower case. {@code "Poids net :"} and {@code "poids  net"} give the same key.
     *
     * @param label a label, may be null
     * @return the comparison key, empty for null
     */
    public static String labelKey(String label) {
        if (label == null) {
            return "";
        }
        String text = collapse(Normalizer.normalize(label, Normalizer.Form.NFKC).replace('\u2019', '\''));
        while (text.endsWith(":")) {
            text = text.substring(0, text.length() - 1).strip();
        }
        return text.toLowerCase(Locale.ROOT);
    }

    /**
     * Normalizes a product reference: upper case letters and digits only. {@code "fab32lrd6"} and
     * {@code "FAB 32-LRD6"} give {@code "FAB32LRD6"}.
     *
     * @param reference a reference, may be null
     * @return the normalized reference, empty for null
     */
    public static String reference(String reference) {
        if (reference == null) {
            return "";
        }
        return reference.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    /**
     * @param text a text, may be null
     * @return the text with the spaces (no-break spaces included) collapsed and stripped, empty for null
     */
    public static String collapse(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\u00a0', ' ').replace('\u202f', ' ').replaceAll("\\s+", " ").strip();
    }
}
