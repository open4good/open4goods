package org.open4goods.api.services.completion;

import java.text.Normalizer;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.open4goods.model.util.ProductModelCandidateHelper;

/**
 * Tells {@code Tab A9} from {@code Tab A9+} in the labels of a product (GOU-5914).
 *
 * <p>{@link ProductModelCandidateHelper#compactModel(String)} leaves the "+" out, so both models are equal for every
 * EPREL matching rule. Only a "+" (or the word "Plus") that ends the name counts: "8+256 Go", "Tab A9 + étui" or
 * "Tab A9 Pro+" say nothing of a "+" after {@code Tab A9}. The offer titles are the evidence; the stored catalogue
 * model has lost its final "+", so a model without "+" proves nothing.
 */
final class PlusSignMatcher
{
    /** What the labels of a product say of a name. */
    enum Reading
    {
        /** The name is followed by "+" or "Plus". */
        PLUS,
        /** The name is written without "+". */
        PLAIN,
        /** The name is absent, or the labels disagree. */
        UNKNOWN
    }

    /** Final "+" of a model, a double sign excluded. */
    private static final Pattern FINAL_SIGN = Pattern.compile("(?<=[a-z0-9)])\\s?\\+\\s*$");

    /** Energy class that ends a model ({@code KG39 A+}): no part of its name. */
    private static final Pattern FINAL_ENERGY_CLASS = Pattern.compile("(?:^|[^a-z0-9])a\\s?\\+\\s*$");

    /**
     * Energy class of the former scale that ends a model of any group but the smartphones, glued to a digit or apart
     * ({@code CUBECV40A++}, GOU-5957).
     */
    private static final Pattern FORMER_ENERGY_CLASS = Pattern.compile("(?:^|[^a-z])a\\s?\\+{1,3}\\s*$");

    /** Final word "Plus" of a model, glued to a digit at most ({@code C1Plus}). */
    private static final Pattern FINAL_WORD = Pattern.compile("(?:(?<=\\d)|(?<=[^a-z0-9]))plus\\s*$");

    /** Shortest name read in the titles, in compact characters. */
    private static final int MIN_NAME_LENGTH = 2;

    /** Goods sold with the product: the "+" before them joins two goods. */
    private static final String BUNDLED = "\\s*(?:(?:un|une|son|sa|the)\\s+)?(?:stylet|stylo|pen|etui|coque|housse|folio"
            + "|cover|case|clavier|keyboard|souris|mouse|ecran|film|verre|protection|protecteur|chargeur|charger|cable"
            + "|support|station|dock|casque|ecouteurs|buds|montre|watch|carte|sacoche|sac|enceinte|accessoires?"
            + "|garantie|kit|pack|hotte|table|plaque|four)s?(?![a-z0-9])";

    /** Words after which "plus" compares or adds ("plus de 300 litres", "plus économique"). */
    private static final String COMPARED = "(?:de|des|d|du|que|economique|econome|silencieu(?:x|se)|facile|grande?"
            + "|petite?|rapide|performante?)(?![a-z0-9])";

    /** What follows a name that ends with "+" or "Plus". */
    private static final Pattern PLUS_AFTER = Pattern.compile("\\+(?![a-z0-9+]|\\s+\\+|" + BUNDLED + ")"
            + "|\\+(?=[45]g(?![a-z0-9]))"
            + "|\\s+\\+(?=\\s*(?:$|[-,;:()/|]))"
            + "|(?:(?<=\\d)|[^a-z0-9+]{1,3})plus(?![a-z0-9])(?!\\s+" + COMPARED + ")");

    /** "Plus" cut to its first letter by merchants ({@code G 5812 SCi Active P Noir}). */
    private static final Pattern SHORT_PLUS_AFTER = Pattern.compile("[^a-z0-9+]{1,3}p(?![a-z0-9+])");

    /** A "+" of the offer, not of the name, with goods that leave the name without "+". */
    private static final Pattern BUNDLE_AFTER = Pattern.compile("\\s+\\+" + BUNDLED);

    /** A "+" that says nothing ({@code + 128 Go}, {@code ++}), or a longer name. */
    private static final Pattern NOTHING_AFTER = Pattern.compile("\\s*\\+"
            + "|[^a-z0-9+]{0,3}(?:pro|max|ultra|lite|mini|se|fe|neo)(?![a-z])");

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

    private PlusSignMatcher()
    {
    }

    /**
     * Tells whether a model ends with "+" or "Plus".
     *
     * @param model EPREL model identifier or product reference, may be {@code null}
     * @return true for {@code Tab A9+}, {@code NEO +} and {@code Tab Plus}; false for {@code KG39 A+}
     */
    static boolean isPlus(String model)
    {
        return model != null && !withoutPlus(lower(model)).equals(lower(model));
    }

    /** Tells whether a model ends with the word "Plus" in full, as {@code G 5812 SCi Active Plus}. */
    static boolean endsWithPlusWord(String model)
    {
        return model != null && FINAL_WORD.matcher(lower(model)).find();
    }

    /**
     * Tells whether a model ends with an energy class of the former scale, glued to a digit or apart. Not for
     * smartphones: their label never had such a class, and {@code 5A+} would be a name there.
     */
    static boolean endsWithFormerEnergyClass(String model)
    {
        return model != null && FORMER_ENERGY_CLASS.matcher(lower(model)).find();
    }

    /**
     * Returns the name of a model without its final "+" or "Plus", in compact form.
     *
     * @param model    EPREL model identifier or product reference, may be {@code null}
     * @param supplier supplier left out when the model starts with it, may be {@code null}
     * @return {@code taba9} for {@code Tab A9+} and {@code DOOGEE Tab A9}, {@code null} when nothing readable is left
     */
    static String name(String model, String supplier)
    {
        String name = model == null ? null : ProductModelCandidateHelper.compactModel(withoutPlus(lower(model)));
        String prefix = ProductModelCandidateHelper.compactModel(supplier);
        if (name != null && prefix != null && name.startsWith(prefix))
        {
            name = name.substring(prefix.length());
        }
        return name == null || name.length() < MIN_NAME_LENGTH ? null : name;
    }

    /**
     * Reads whether a product is the "+" model of a name.
     *
     * <p>A strict majority of the offer titles that hold the name decides. A reference of the product written with the
     * "+" decides when the titles do not, and contradicts titles that leave it out: nothing is known then.
     *
     * @param name               compact name given by {@link #name(String, String)}
     * @param supplier           supplier left out of the references
     * @param offerNames         offer titles of the product
     * @param references         model, alternate models and MPN of the product
     * @param plusWordRegistered whether the supplier registers the name with the word "Plus" in full: a "P" after the
     *                           name is then read "Plus"; asked only when a label has this "P"
     * @return the reading
     */
    static Reading read(String name, String supplier, Collection<String> offerNames, Collection<String> references,
            BooleanSupplier plusWordRegistered)
    {
        Pattern pattern = pattern(name);
        int plus = 0;
        int plain = 0;
        for (String offerName : offerNames)
        {
            Reading reading = offerName == null ? Reading.UNKNOWN
                    : readTitle(pattern, lower(offerName), plusWordRegistered);
            plus += reading == Reading.PLUS ? 1 : 0;
            plain += reading == Reading.PLAIN ? 1 : 0;
        }
        if (plus > plain)
        {
            return Reading.PLUS;
        }
        boolean plusReference = references.stream().filter(Objects::nonNull)
                .anyMatch(reference -> isPlus(reference) && name.equals(name(reference, supplier))
                        || hasShortPlus(pattern, lower(reference)) && plusWordRegistered.getAsBoolean());
        if (plusReference)
        {
            return plain > plus ? Reading.UNKNOWN : Reading.PLUS;
        }
        return plain > plus ? Reading.PLAIN : Reading.UNKNOWN;
    }

    /**
     * Tells whether a label of the product holds the name, whatever follows it.
     *
     * @param name       compact name given by {@link #name(String, String)}
     * @param supplier   supplier left out of the references
     * @param offerNames offer titles of the product
     * @param references model, alternate models and MPN of the product
     * @return false when the labels have nothing to compare with the name
     */
    static boolean isNamed(String name, String supplier, Collection<String> offerNames, Collection<String> references)
    {
        Pattern pattern = pattern(name);
        return Stream.concat(offerNames.stream(), references.stream()).filter(Objects::nonNull)
                .anyMatch(label -> pattern.matcher(lower(label)).find() || name.equals(name(label, supplier)));
    }

    private static boolean hasShortPlus(Pattern name, String label)
    {
        return name.matcher(label).results().anyMatch(match -> follows(SHORT_PLUS_AFTER, label, match.end()));
    }

    /** A title that names the product twice is a "+" one as soon as one of them is. */
    private static Reading readTitle(Pattern name, String title, BooleanSupplier plusWordRegistered)
    {
        if (hasShortPlus(name, title) && plusWordRegistered.getAsBoolean())
        {
            return Reading.PLUS;
        }
        Reading reading = Reading.UNKNOWN;
        Matcher matcher = name.matcher(title);
        while (matcher.find())
        {
            if (follows(PLUS_AFTER, title, matcher.end()))
            {
                return Reading.PLUS;
            }
            if (follows(BUNDLE_AFTER, title, matcher.end()) || !follows(NOTHING_AFTER, title, matcher.end()))
            {
                reading = Reading.PLAIN;
            }
        }
        return reading;
    }

    private static boolean follows(Pattern pattern, String title, int from)
    {
        return pattern.matcher(title).region(from, title.length()).useTransparentBounds(true).lookingAt();
    }

    /** The characters of the name with their separators, in whole words; "plus" may be glued to a final digit. */
    private static Pattern pattern(String name)
    {
        StringBuilder regex = new StringBuilder("(?<![a-z0-9])");
        for (int i = 0; i < name.length(); i++)
        {
            regex.append(i == 0 ? "" : "[^a-z0-9+]{0,3}").append(Pattern.quote(name.substring(i, i + 1)));
        }
        boolean endsWithDigit = Character.isDigit(name.charAt(name.length() - 1));
        return Pattern.compile(regex.append(endsWithDigit ? "(?:(?![a-z0-9])|(?=plus(?![a-z0-9])))" : "(?![a-z0-9])")
                .toString());
    }

    private static String withoutPlus(String model)
    {
        if (FINAL_ENERGY_CLASS.matcher(model).find())
        {
            return model;
        }
        return FINAL_WORD.matcher(FINAL_SIGN.matcher(model).replaceFirst("")).replaceFirst("");
    }

    private static String lower(String value)
    {
        return DIACRITICS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT);
    }
}
