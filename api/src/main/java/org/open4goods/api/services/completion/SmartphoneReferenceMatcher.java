package org.open4goods.api.services.completion;

import java.text.Normalizer;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.open4goods.model.util.ProductModelCandidateHelper;

/**
 * Deterministic smartphone references of the EPREL lever 9 (GOU-4047, GOU-4025 §4), read without web search.
 *
 * <ul>
 * <li>Samsung code: the product labels carry {@code SM-F966BDBBEUE}, {@code Sm-f966b} or {@code SM-S948} while EPREL
 * registers {@code SM-F966B/DS} or {@code SM-S948B/DS}. The code is the series letter, three digits and the region
 * letter, {@code B} (European variant) when absent; several codes give none.</li>
 * <li>Commercial name: some brands (Ulefone, Doogee, Cubot) register the commercial name as model identifier
 * ({@code Armor X16}, {@code KINGKONG Dura}). The model is named by an offer title when it follows the brand,
 * compared without case nor separators, and is followed by the end of the title, a punctuation mark, a generic word
 * ("smartphone", "android") or a quantity ({@code 128GB}, {@code 6,52}): "DOOGEE Note 56 Plus" names
 * {@code Note 56 Plus}, never {@code Note 56}. Several models named give none.</li>
 * </ul>
 */
final class SmartphoneReferenceMatcher
{
    /** Series letter, three digits, then the region letter or the end of the code ({@code SM-S9480} is no code). */
    private static final Pattern SAMSUNG_CODE = Pattern.compile(
            "(?<![A-Z0-9])SM[- ]?([A-Z])(\\d{3})(?:([A-Z])|(?![A-Z0-9]))", Pattern.CASE_INSENSITIVE);

    /** Region letter of the European variants, registered in EPREL. */
    private static final String EUROPEAN_REGION = "B";

    /** Words that may follow a commercial name without being part of it. */
    private static final String GENERIC_WORDS = "smartphones?|telephones?|portables?|mobiles?|android|dual|double"
            + "|sim|debloques?|robustes?|incassables?|rugged";

    /**
     * A quantity with its unit or a decimal number: storage, battery, screen size, network generation ({@code 128go},
     * {@code 6,52}, {@code 5g}). A plain number ("KingKong ES 4") is part of the name.
     */
    private static final String QUANTITY = "(?:\\d+(?:[.,]\\d+)?\\s?(?:go|gb|to|tb|mo|mb|mah|mp|hz|w|g|cm|mm|pouces|\")"
            + "|\\d+[.,]\\d+)(?![a-z0-9])";

    /** What follows a commercial name: end, punctuation, a generic word or a quantity. */
    private static final String NAME_END = "(?=\\s*$|\\s*[-,;:()/|+]|\\s+(?:(?:" + GENERIC_WORDS + ")(?![a-z0-9])|"
            + QUANTITY + "))";

    /** Words that, just before the brand, mean the offer is an accessory for that model. */
    private static final Pattern ACCESSORY_BEFORE = Pattern.compile(
            "(?:^|[^a-z0-9])(?:pour|for|compatible|para|fur|per|avec|with)[^a-z0-9]+(?:[a-z0-9]+[^a-z0-9]+)?$");

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

    private SmartphoneReferenceMatcher()
    {
    }

    /**
     * Outcome of a match.
     *
     * @param model  Samsung code or EPREL model identifier named by the labels, {@code null} when none is kept
     * @param reason why nothing is kept, or how the model is named
     */
    record Outcome(String model, String reason)
    {
        boolean matched()
        {
            return model != null;
        }
    }

    /**
     * Reads the Samsung code of the labels: {@code SM-F966B} for {@code SM-F966BDBBEUE}, {@code SM-S948B} for
     * {@code SM-S948}.
     *
     * @param labels model, alternate models, MPN and offer titles of the product
     * @return the only code read, or the reason why none is kept
     */
    static Outcome samsungCode(Collection<String> labels)
    {
        Set<String> codes = new LinkedHashSet<>();
        for (String label : labels)
        {
            if (label == null)
            {
                continue;
            }
            Matcher matcher = SAMSUNG_CODE.matcher(label);
            while (matcher.find())
            {
                String region = matcher.group(3) == null ? EUROPEAN_REGION : matcher.group(3);
                codes.add(("SM-" + matcher.group(1) + matcher.group(2) + region).toUpperCase(Locale.ROOT));
            }
        }
        if (codes.isEmpty())
        {
            return new Outcome(null, "no Samsung code");
        }
        if (codes.size() > 1)
        {
            return new Outcome(null, "several Samsung codes " + codes);
        }
        return new Outcome(codes.iterator().next(), "Samsung code");
    }

    /**
     * Finds the EPREL model that the offer titles name right after the brand.
     *
     * @param brand       brand registering its commercial names, as written in the titles
     * @param offerNames  offer titles of the product
     * @param brandModels EPREL model identifiers of the brand
     * @return the only model named, or the reason why none is kept
     */
    static Outcome commercialName(String brand, Collection<String> offerNames, Collection<String> brandModels)
    {
        String brandWords = ProductModelCandidateHelper.normalizePhrase(brand);
        if (brandWords == null || offerNames == null || brandModels == null)
        {
            return new Outcome(null, "no brand model");
        }
        Pattern brandPattern = Pattern.compile("(?<![a-z0-9])" + spaced(brandWords) + "[^a-z0-9]+");
        Map<String, String> named = new LinkedHashMap<>();
        for (String model : brandModels)
        {
            String compact = ProductModelCandidateHelper.compactModel(model);
            if (compact == null || named.containsKey(compact))
            {
                continue;
            }
            Pattern modelPattern = Pattern.compile(glued(compact) + "(?![a-z0-9])" + NAME_END);
            if (offerNames.stream().filter(Objects::nonNull).map(SmartphoneReferenceMatcher::lower)
                    .anyMatch(title -> names(title, brandPattern, modelPattern)))
            {
                named.put(compact, model);
            }
        }
        if (named.isEmpty())
        {
            return new Outcome(null, "no commercial name of the brand named");
        }
        if (named.size() > 1)
        {
            return new Outcome(null, "several commercial names named " + named.values());
        }
        return new Outcome(named.values().iterator().next(), "commercial name after the brand");
    }

    /**
     * Whether a label names the model followed by the end of a commercial name (end, punctuation, generic word or
     * quantity): "DOOGEE Note 56 Plus" names {@code Note 56 Plus}, not {@code Note 56}. Read by the title rule
     * (GOU-4056, {@link TitleReferenceMatcher}) in the smartphone group.
     *
     * @param label   offer title or catalogue model
     * @param compact compact model ({@code note56})
     * @return whether one occurrence of the model, between word boundaries, ends a name
     */
    static boolean endsName(String label, String compact)
    {
        return label != null && compact != null && Pattern.compile("(?<![a-z0-9])" + glued(compact) + "(?![a-z0-9])"
                + NAME_END).matcher(lower(label)).find();
    }

    /** Whether the model follows the brand in the title, the brand not preceded by an accessory marker. */
    private static boolean names(String title, Pattern brandPattern, Pattern modelPattern)
    {
        Matcher brand = brandPattern.matcher(title);
        while (brand.find())
        {
            if (ACCESSORY_BEFORE.matcher(title.substring(0, brand.start())).find())
            {
                continue;
            }
            Matcher model = modelPattern.matcher(title);
            model.region(brand.end(), title.length());
            if (model.lookingAt())
            {
                return true;
            }
        }
        return false;
    }

    /** Lowercase text without accents, as {@link ProductModelCandidateHelper#normalizePhrase} reads letters. */
    private static String lower(String value)
    {
        return DIACRITICS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT).trim();
    }

    /** Words separated by any run of separators. */
    private static String spaced(String words)
    {
        return List.of(words.split(" ")).stream().map(Pattern::quote).collect(Collectors.joining("[^a-z0-9]+"));
    }

    /** Characters of a compact model, with optional separators between them ({@code note56} for "Note 56"). */
    private static String glued(String compact)
    {
        return compact.chars().mapToObj(c -> Pattern.quote(String.valueOf((char) c)))
                .collect(Collectors.joining("[^a-z0-9]*"));
    }
}
