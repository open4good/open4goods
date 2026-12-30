package org.open4goods.mcpserver.service;

import java.util.List;

import org.open4goods.mcpserver.exception.InvalidInputException;

/**
 * Bounds of the free text an agent may send, checked before any front-api call, and the bounded echo of that text
 * in error messages.
 *
 * <p>Without them a 900 KB {@code query} or 25 filter values of 30 KB each reached front-api, and a 5 KB
 * {@code categoryId} came back verbatim in the answer. The bounds are well above any real value: category,
 * sub-category and filter identifiers are under 40 characters.</p>
 */
public final class InputLimits {

    /** Longest {@code query}: a brand, a model, a product type or a GTIN. */
    public static final int MAX_QUERY_LENGTH = 200;

    /** Longest {@code categoryId} or {@code subcategoryId}. */
    public static final int MAX_ID_LENGTH = 64;

    /** Longest {@code edition}: longer than any language tag in use. */
    public static final int MAX_EDITION_LENGTH = 35;

    /** Longest filter key. */
    public static final int MAX_FILTER_KEY_LENGTH = 64;

    /** Longest filter value. */
    public static final int MAX_FILTER_VALUE_LENGTH = 100;

    /** Most GTINs accepted in one comparison list, duplicates included, before they are parsed. */
    public static final int MAX_GTIN_LIST_SIZE = 10;

    /** Most characters of an agent value repeated in an error message. */
    static final int ECHO_LENGTH = 40;

    private InputLimits() {
    }

    /**
     * @param query free text of {@code search_products}, possibly {@code null}
     * @throws InvalidInputException when it is too long
     */
    public static void checkQuery(String query) {
        check(query, MAX_QUERY_LENGTH, "query est trop long : " + MAX_QUERY_LENGTH + " caractères au plus. Garde la "
                + "marque, le modèle ou le type de produit.");
    }

    /**
     * @param argument name of the argument ({@code categoryId} or {@code subcategoryId})
     * @param id       identifier given by the agent, possibly {@code null}
     * @throws InvalidInputException when it is too long
     */
    public static void checkId(String argument, String id) {
        check(id, MAX_ID_LENGTH, argument + " est trop long : " + MAX_ID_LENGTH + " caractères au plus. Utilise un "
                + "identifiant renvoyé par list_categories.");
    }

    /**
     * @param key filter key given by the agent, possibly {@code null}
     * @throws InvalidInputException when it is too long
     */
    public static void checkFilterKey(String key) {
        check(key, MAX_FILTER_KEY_LENGTH, "Une clé de filtre est trop longue : " + MAX_FILTER_KEY_LENGTH
                + " caractères au plus. Utilise une clé renvoyée par list_category_filters.");
    }

    /**
     * @param values values of a keyword filter, possibly {@code null}
     * @throws InvalidInputException when one of them is too long
     */
    public static void checkFilterValues(List<String> values) {
        if (values == null) {
            return;
        }
        for (String value : values) {
            check(value, MAX_FILTER_VALUE_LENGTH, "Une valeur de filtre est trop longue : " + MAX_FILTER_VALUE_LENGTH
                    + " caractères au plus. Utilise les valeurs renvoyées par list_category_filters.");
        }
    }

    /**
     * Quotes a value given by the agent for an error message: control characters removed, at most
     * {@value #ECHO_LENGTH} characters.
     *
     * @param value agent value, possibly {@code null}
     * @return the quoted, bounded value
     */
    public static String echo(String value) {
        String clean = value == null ? "" : value.replaceAll("[\\p{Cc}\\p{Cf}]", " ").strip();
        if (clean.length() > ECHO_LENGTH) {
            clean = clean.substring(0, ECHO_LENGTH) + "…";
        }
        return "« " + clean + " »";
    }

    private static void check(String value, int max, String message) {
        if (value != null && value.length() > max) {
            throw new InvalidInputException(message);
        }
    }
}
