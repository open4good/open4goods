package org.open4goods.api.services.completion;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic smartphone references of the EPREL lever 9 (GOU-4047, GOU-4025 §4), read without web search.
 *
 * <ul>
 * <li>Samsung code: the product labels carry {@code SM-F966BDBBEUE}, {@code Sm-f966b} or {@code SM-S948} while EPREL
 * registers {@code SM-F966B/DS} or {@code SM-S948B/DS}. The code is the series letter, three digits and the region
 * letter, {@code B} (European variant) when absent; several codes give none.</li>
 * </ul>
 */
final class SmartphoneReferenceMatcher
{
    /** Series letter, three digits, then the region letter or the end of the code ({@code SM-S9480} is no code). */
    private static final Pattern SAMSUNG_CODE = Pattern.compile(
            "(?<![A-Z0-9])SM[- ]?([A-Z])(\\d{3})(?:([A-Z])|(?![A-Z0-9]))", Pattern.CASE_INSENSITIVE);

    /** Region letter of the European variants, registered in EPREL. */
    private static final String EUROPEAN_REGION = "B";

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
}
