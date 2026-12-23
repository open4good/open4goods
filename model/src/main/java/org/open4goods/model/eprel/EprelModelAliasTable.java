package org.open4goods.model.eprel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.util.ProductModelCandidateHelper;

/**
 * Brand table that maps commercial names, regional regulatory numbers and part numbers to the model identifier
 * registered in EPREL.
 *
 * <p>Some manufacturers register a regulatory number that merchants never print: Apple registers {@code A3094}
 * for the "iPhone 15 Plus", while offers carry the commercial name or a part number such as {@code MU163ZD/A}.
 * Public EPREL records have no GTIN, so the EPREL search cannot reach these products without this table.
 *
 * <p>Tables are loaded from {@code classpath*:eprel-model-aliases/{vertical-id}/*.yml}. Resolution is
 * conservative, because a wrong EPREL match gives a product another model's classes:
 * <ul>
 *   <li>the product brand must equal the table brand or one of its other brands (Xiaomi phones are catalogued
 *       under XIAOMI, REDMI and POCO);</li>
 *   <li>each label (offer title, model, part number) casts at most one vote: an exact regulatory number, a known
 *       part-number base, or the longest commercial name found as a whole phrase;</li>
 *   <li>a name preceded by an accessory marker ("pour", "for", "compatible"...) does not vote;</li>
 *   <li>a name listed without EPREL model (sold as 4G and 5G, or without EPREL record) casts an ambiguous vote,
 *       which counts in the total but never wins;</li>
 *   <li>the winner needs a strict majority of the votes, otherwise nothing is resolved.</li>
 * </ul>
 */
public class EprelModelAliasTable
{
    /** Apple-style part number: five-character base, region suffix, then {@code /A} (e.g. {@code MU163ZD/A}). */
    private static final Pattern PART_NUMBER = Pattern.compile("^([A-Z0-9]{5})[A-Z]{1,2}/A$");

    /** Splits glued tokens such as {@code iphone15plus} or {@code 16e} into words. */
    private static final Pattern LETTER_DIGIT_BOUNDARY = Pattern.compile("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])");

    /**
     * A {@code +} (or a full-width plus, U+FF0B) after a word ({@code Note 14 Pro+ 5G}, {@code Pro + 256 Go}), or
     * glued to a number and not followed by a digit ({@code S25+}, {@code Galaxy S24+ 256 Go}, {@code Fairphone 6+},
     * {@code (Gen. 6+)}): it means "Plus". A capacity such as {@code 12+256} or {@code 4+128Go} keeps its {@code +}
     * as a separator (GOU-4693, GOU-4694).
     */
    private static final Pattern MODEL_PLUS = Pattern.compile("(?<=[A-Za-z]) ?[+\\uFF0B]|(?<=\\d)[+\\uFF0B](?!\\d)");

    /** Vote of a name listed without EPREL model: it counts in the total and never wins (GOU-4693). */
    private static final String AMBIGUOUS = "";

    /** Voting titles needed, all for one model, to contradict a code of the product (GOU-4854). */
    private static final int MIN_UNANIMOUS_TITLES = 2;

    /** Words that, just before a commercial name, mean the offer is an accessory for that model. */
    private static final Set<String> ACCESSORY_MARKERS = Set.of("pour", "for", "compatible", "para", "fur", "per",
            "avec", "with");

    /** Words before a commercial name read for an accessory marker: the marker, then the brand and a range name. */
    private static final int ACCESSORY_MARKER_WINDOW = 3;

    private String brand;

    private List<String> otherBrands = new ArrayList<>();

    private String source;

    private String checkedOn;

    /**
     * GTINs the table never resolves: a phone of another market sold under the exact name of a registered one, that
     * no name can set apart (GOU-4694: Chinese Redmi Note 15 Pro+). Quoted digits, leading zeros ignored.
     */
    private List<String> excludedGtins = new ArrayList<>();

    private boolean enabled = true;

    private List<EprelModelAlias> models = new ArrayList<>();

    /**
     * Resolves the EPREL model identifier named by the product labels.
     *
     * @param productBrand brand of the catalogue product
     * @param labels       offer titles, model, alternate models and part numbers of the product
     * @return the EPREL model identifier, or empty when the brand differs, nothing matches, the votes are split or
     *         the winning name is ambiguous
     */
    public Optional<String> resolveEprelModel(String productBrand, Collection<String> labels)
    {
        if (labels == null || !appliesTo(productBrand))
        {
            return Optional.empty();
        }
        Map<String, Integer> votes = new LinkedHashMap<>();
        for (String label : labels)
        {
            vote(label).ifPresent(model -> votes.merge(model, 1, Integer::sum));
        }
        int total = votes.values().stream().mapToInt(Integer::intValue).sum();
        return votes.entrySet().stream()
                .filter(entry -> entry.getValue() * 2 > total)
                .map(Map.Entry::getKey)
                .filter(model -> !AMBIGUOUS.equals(model))
                .findFirst();
    }

    /**
     * Returns the codes of the product that its offer titles contradict (GOU-4854): the exact code of a model of this
     * table, while at least {@value #MIN_UNANIMOUS_TITLES} titles vote and all name another model. A Galaxy A16 5G
     * whose {@code MODEL} is {@code SM-A165F/DSB}, the A16 4G, is an example. One ambiguous or diverging title is
     * enough to contradict nothing. A part number is never contradicted: only regulatory numbers are read.
     *
     * @param productBrand brand of the catalogue product
     * @param titles       offer titles of the product, without its models nor part numbers
     * @param codes        models of the product
     * @return the contradicted codes, as given
     */
    public List<String> contradictedCodes(String productBrand, Collection<String> titles, Collection<String> codes)
    {
        if (titles == null || codes == null || !appliesTo(productBrand))
        {
            return List.of();
        }
        List<String> known = codes.stream().filter(code -> !exactModels(code).isEmpty()).distinct().toList();
        if (known.isEmpty())
        {
            return List.of();
        }
        List<String> votes = titles.stream().map(this::vote).flatMap(Optional::stream).toList();
        if (votes.size() < MIN_UNANIMOUS_TITLES || votes.contains(AMBIGUOUS) || votes.stream().distinct().count() > 1)
        {
            return List.of();
        }
        return known.stream().filter(code -> !exactModels(code).contains(votes.getFirst())).toList();
    }

    /**
     * EPREL models of the entries whose regulatory number, registered or of another region, is the label. Several
     * entries can share one compact form: "The Fairphone (Gen.6) Model: FP6" and "The Fairphone (Gen.6+) Model: FP6".
     */
    private List<String> exactModels(String label)
    {
        String compact = ProductModelCandidateHelper.compactModel(label);
        return models.stream()
                .filter(alias -> alias.eprelModel() != null)
                .filter(alias -> sameCode(compact, alias.eprelModel())
                        || alias.otherModels().stream().anyMatch(other -> sameCode(compact, other)))
                .map(EprelModelAlias::eprelModel)
                .toList();
    }

    /**
     * Tells whether the table must not resolve a product, whatever its titles.
     *
     * @param gtin GTIN of the product, with or without leading zeros
     * @return true when the GTIN is listed in {@code excludedGtins}
     */
    public boolean excludes(String gtin)
    {
        String digits = StringUtils.stripStart(gtin, "0");
        return StringUtils.isNotEmpty(digits)
                && excludedGtins.stream().anyMatch(excluded -> digits.equals(StringUtils.stripStart(excluded, "0")));
    }

    /**
     * Checks that the product brand is the table brand or one of its other brands.
     */
    private boolean appliesTo(String productBrand)
    {
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(productBrand);
        if (normalizedBrand == null)
        {
            return false;
        }
        return normalizedBrand.equals(ProductModelCandidateHelper.normalizePhrase(brand)) || otherBrands.stream()
                .anyMatch(other -> normalizedBrand.equals(ProductModelCandidateHelper.normalizePhrase(other)));
    }

    /**
     * Returns the EPREL model named by one label.
     *
     * @param label offer title, model or part number
     * @return EPREL model identifier, an empty string when the longest name found is listed without EPREL model, or
     *         empty when the label names no known model
     */
    Optional<String> vote(String label)
    {
        if (label == null || label.isBlank())
        {
            return Optional.empty();
        }
        String compact = ProductModelCandidateHelper.compactModel(label);
        Matcher partNumber = PART_NUMBER.matcher(label.trim().toUpperCase(Locale.ROOT));
        String mpnBase = partNumber.matches() ? partNumber.group(1) : null;
        for (EprelModelAlias alias : models)
        {
            if (sameCode(compact, alias.eprelModel())
                    || alias.otherModels().stream().anyMatch(other -> sameCode(compact, other))
                    || (mpnBase != null && alias.mpnBases().stream().anyMatch(mpnBase::equalsIgnoreCase)))
            {
                return Optional.ofNullable(alias.eprelModel());
            }
        }

        String phrase = words(label);
        if (phrase == null)
        {
            return Optional.empty();
        }
        EprelModelAlias best = null;
        int bestLength = 0;
        for (EprelModelAlias alias : models)
        {
            for (String name : alias.names())
            {
                String normalizedName = words(name);
                if (normalizedName != null && normalizedName.length() > bestLength
                        && namesModel(phrase, normalizedName))
                {
                    best = alias;
                    bestLength = normalizedName.length();
                }
            }
        }
        if (best == null)
        {
            return Optional.empty();
        }
        return Optional.of(best.eprelModel() == null ? AMBIGUOUS : best.eprelModel());
    }

    private static boolean sameCode(String compactLabel, String code)
    {
        return compactLabel != null && compactLabel.equals(ProductModelCandidateHelper.compactModel(code));
    }

    /**
     * Checks that the phrase contains the name as whole words, at least once without an accessory marker among the
     * {@value #ACCESSORY_MARKER_WINDOW} words before: "Coque pour Samsung Galaxy S25 Ultra" does not name the
     * "S25 Ultra" (GOU-4685).
     */
    private static boolean namesModel(String phrase, String name)
    {
        String paddedPhrase = " " + phrase + " ";
        String paddedName = " " + name + " ";
        int from = 0;
        int index;
        while ((index = paddedPhrase.indexOf(paddedName, from)) >= 0)
        {
            String before = paddedPhrase.substring(0, index).trim();
            List<String> previousWords = before.isEmpty() ? List.of() : Arrays.asList(before.split(" "));
            if (previousWords.subList(Math.max(0, previousWords.size() - ACCESSORY_MARKER_WINDOW), previousWords.size())
                    .stream().noneMatch(ACCESSORY_MARKERS::contains))
            {
                return true;
            }
            from = index + 1;
        }
        return false;
    }

    /**
     * Lower-case ASCII words, with letters and digits split ({@code iPhone15Plus} gives {@code iphone 15 plus}), and
     * a {@code +} glued to a model token read as "plus" ({@code S25+} gives {@code s 25 plus}).
     */
    static String words(String value)
    {
        String normalized = ProductModelCandidateHelper.normalizePhrase(
                value == null ? null : MODEL_PLUS.matcher(value).replaceAll(" plus "));
        if (normalized == null)
        {
            return null;
        }
        return LETTER_DIGIT_BOUNDARY.matcher(normalized).replaceAll(" ").replaceAll(" +", " ");
    }

    public String getBrand()
    {
        return brand;
    }

    public void setBrand(String brand)
    {
        this.brand = brand;
    }

    /**
     * @return other catalogue brands of the same manufacturer, matched like {@link #getBrand()} (REDMI and POCO for
     *         the Xiaomi table, GOU-4693)
     */
    public List<String> getOtherBrands()
    {
        return otherBrands;
    }

    public void setOtherBrands(List<String> otherBrands)
    {
        this.otherBrands = otherBrands == null ? new ArrayList<>() : otherBrands;
    }

    /**
     * @return where the table was read (URL of the manufacturer page, catalogue measure)
     */
    public String getSource()
    {
        return source;
    }

    public void setSource(String source)
    {
        this.source = source;
    }

    /**
     * @return date of the last check against the source (ISO date)
     */
    public String getCheckedOn()
    {
        return checkedOn;
    }

    public void setCheckedOn(String checkedOn)
    {
        this.checkedOn = checkedOn;
    }

    /**
     * @return GTINs the table never resolves, see {@link #excludes(String)}
     */
    public List<String> getExcludedGtins()
    {
        return excludedGtins;
    }

    public void setExcludedGtins(List<String> excludedGtins)
    {
        this.excludedGtins = excludedGtins == null ? new ArrayList<>() : excludedGtins;
    }

    /**
     * @return {@code false} when the table is shipped but not applied: the vertical loader skips it, so neither the
     *         EPREL matching nor the commercial name reads it (new brand tables, activated by their own PR,
     *         GOU-4685). {@code true} by default.
     */
    public boolean isEnabled()
    {
        return enabled;
    }

    public void setEnabled(boolean enabled)
    {
        this.enabled = enabled;
    }

    public List<EprelModelAlias> getModels()
    {
        return models;
    }

    public void setModels(List<EprelModelAlias> models)
    {
        this.models = models == null ? new ArrayList<>() : models;
    }
}
