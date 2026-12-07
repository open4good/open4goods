package org.open4goods.model.util;

import java.util.regex.Pattern;

/**
 * Plausibility rule of the manufacturer part numbers kept in {@code externalIds.mpn} (GOU-3843).
 * <p>
 * The "reference" columns of the merchant feeds sometimes hold a category ("TV LED/LCD"), a title
 * ("TV LED HD CELED32HD26B7 32 pouces Noir") or a marketplace seller ("OCStore", "Super10count").
 * A value is kept only when it has the shape of a part number:
 * <ul>
 * <li>one token of 3 to 40 letters, digits or {@code . / _ + -}, without whitespace;</li>
 * <li>at least one digit (seller names such as "Arboremedia" have none);</li>
 * <li>no run of 4 lowercase letters (words such as "Super10count" or "123consommables").</li>
 * </ul>
 * The frontend applies the same rule before publishing the Product JSON-LD {@code mpn}
 * ({@code frontend/app/utils/product-mpn.ts}).
 */
public final class ManufacturerPartNumbers {

    private static final Pattern PART_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9./_+-]{2,39}");
    private static final Pattern DIGIT = Pattern.compile("\\d");
    private static final Pattern LOWERCASE_WORD = Pattern.compile("[a-z]{4,}");

    private ManufacturerPartNumbers() {
    }

    /**
     * Tells whether a value has the shape of a manufacturer part number.
     *
     * @param value the raw value, trimmed before the check
     * @return {@code true} for a plausible part number, {@code false} for a blank value, a label or a seller name
     */
    public static boolean isPlausible(String value) {
        if (value == null) {
            return false;
        }
        String candidate = value.trim();
        return PART_NUMBER.matcher(candidate).matches()
                && DIGIT.matcher(candidate).find()
                && !LOWERCASE_WORD.matcher(candidate).find();
    }
}
