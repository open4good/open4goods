package org.open4goods.api.services.completion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.open4goods.model.util.ProductModelCandidateHelper;

/**
 * Finds the EPREL model of a brand that the offer titles name (GOU-3283, lever 1 of the GOU-3271 analysis), the
 * generalization of the Apple alias table: the catalogue model can be a screen size ({@code 6.52HD}), a capacity
 * ({@code GO/256}) or a whole title, while the titles read "OUKITEL G7 Téléphone Portable…" or
 * "Candy Idea FIDCP X625 LIT 70 L".
 *
 * <p>A model of the brand is named by a label when its compact form equals a run of whole words of the label
 * ({@code Armor  X32 Pro} in "ULEFONE - Armor X32 Pro 5G", {@code KS 7257} in "KS7257-Blanc"), without an accessory
 * marker ("pour", "compatible"…) among the two previous words. A short model ({@code G7}, 4 compact characters or
 * less by default, {@code eprel-matching.title-reference-short-model-length}) must appear with its own words
 * ({@code g7}, not "type c 1" for {@code C1}) in a label that names the brand too. A model needs a digit, and a
 * letter unless it has 5 digits or more: names without digit ({@code Industry}) are generic labels.
 *
 * <p>The labels are the offer titles and a long catalogue model: more than two spaces, a word with a digit, and not
 * an offer title (a title taken for the model, {@code WINECOOLER RETRO XL - CAVE À VIN…}, is no second evidence).
 *
 * <p>A model is kept when it is the only one named once the models a longer named model prolongs are left out
 * ({@code Blade10} under {@code Blade10 Ultra Energy}), and when a strict majority of the titles or the long model
 * name it. Another model named by any label, even a single title, is a sibling variant: nothing is kept.
 *
 * <p>In the smartphone group, a label names a model only when the model ends a commercial name there, see
 * {@link SmartphoneReferenceMatcher#endsName} (GOU-4056): "DOOGEE Note 56 Plus" does not name {@code Note 56}, even
 * when {@code Note 56 Plus} is not registered.
 */
final class TitleReferenceMatcher
{
    /** Words that, just before a model, mean the offer is an accessory for that model (as the Apple table). */
    private static final Set<String> ACCESSORY_MARKERS = Set.of("pour", "for", "compatible", "para", "fur", "per",
            "avec", "with");

    /** A long catalogue model has more spaces than the model candidates of the search accept (2). */
    private static final int LONG_MODEL_MIN_SPACES = 3;

    /** Longest run of words compared to a model. */
    private static final int MAX_RUN_WORDS = 8;

    private static final Pattern DIGIT = Pattern.compile("\\d");
    private static final Pattern LETTER = Pattern.compile("[a-z]");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\d{5,}");

    private final int shortModelLength;

    private final boolean nameEnd;

    /**
     * @param shortModelLength compact length up to which a model must appear with its own words, beside the brand
     */
    TitleReferenceMatcher(int shortModelLength)
    {
        this(shortModelLength, false);
    }

    /**
     * @param shortModelLength compact length up to which a model must appear with its own words, beside the brand
     * @param nameEnd whether the model must end a commercial name in the label (smartphone group)
     */
    TitleReferenceMatcher(int shortModelLength, boolean nameEnd)
    {
        this.shortModelLength = shortModelLength;
        this.nameEnd = nameEnd;
    }

    /**
     * Outcome of a match.
     *
     * @param model  EPREL model identifier named by the labels, {@code null} when none is kept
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
     * Finds the EPREL model of the brand named by the offer titles or the long catalogue model.
     *
     * @param brand catalogue brand
     * @param offerNames offer titles of the product
     * @param catalogueModel catalogue model, read when long
     * @param brandModels EPREL model identifiers registered by the brand in the groups of the vertical
     * @return the model kept, or the reason why none is
     */
    Outcome match(String brand, Collection<String> offerNames, String catalogueModel, Collection<String> brandModels)
    {
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(brand);
        if (normalizedBrand == null || brandModels == null || brandModels.isEmpty())
        {
            return new Outcome(null, "no brand model");
        }
        Map<String, Label> titlesByText = titlesByText(offerNames, normalizedBrand);
        List<Label> titles = List.copyOf(titlesByText.values());
        Set<String> normalizedTitles = titlesByText.keySet();
        Label longModel = longModel(catalogueModel, normalizedTitles, normalizedBrand);
        if (titles.isEmpty() && longModel == null)
        {
            return new Outcome(null, "no title");
        }

        List<Named> kept = named(titles, longModel, brandModels);
        if (kept.isEmpty())
        {
            return new Outcome(null, "no model of the brand named");
        }
        if (kept.size() > 1)
        {
            return new Outcome(null, "several models named " + kept.stream().map(Named::model).toList());
        }
        Named winner = kept.getFirst();
        if (winner.titleHits() * 2 > titles.size())
        {
            return new Outcome(winner.model(), "named by " + winner.titleHits() + " of " + titles.size() + " titles");
        }
        if (winner.inLongModel())
        {
            return new Outcome(winner.model(), "named by the catalogue model");
        }
        return new Outcome(null, winner.model() + " named by " + winner.titleHits() + " of " + titles.size()
                + " titles only");
    }

    /**
     * Finds the only model the offer titles name, whatever the number of titles that name it (GOU-4943): for models
     * that already carry a code of the product, one title is enough. The models a longer named model prolongs are left
     * out, as in {@link #match}.
     *
     * @param brand catalogue brand
     * @param offerNames offer titles of the product
     * @param models models to look for
     * @return the model, or empty when the titles name none or several
     */
    Optional<String> onlyNamed(String brand, Collection<String> offerNames, Collection<String> models)
    {
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(brand);
        if (normalizedBrand == null)
        {
            return Optional.empty();
        }
        List<Named> named = named(titlesByText(offerNames, normalizedBrand).values(), null, models);
        return named.size() == 1 ? Optional.of(named.getFirst().model()) : Optional.empty();
    }

    /** The labels of the offer titles, by normalized text. */
    private static Map<String, Label> titlesByText(Collection<String> offerNames, String normalizedBrand)
    {
        Map<String, Label> titlesByText = new LinkedHashMap<>();
        if (offerNames != null)
        {
            for (String title : offerNames)
            {
                String normalized = ProductModelCandidateHelper.normalizePhrase(title);
                if (normalized != null)
                {
                    titlesByText.computeIfAbsent(normalized, text -> new Label(text, normalizedBrand)).raws.add(title);
                }
            }
        }
        return titlesByText;
    }

    /** The models the labels name, without those a longer named model prolongs. */
    private List<Named> named(Collection<Label> titles, Label longModel, Collection<String> brandModels)
    {
        Map<String, Named> named = new LinkedHashMap<>();
        for (String model : brandModels)
        {
            String words = ProductModelCandidateHelper.normalizePhrase(model);
            String compact = words == null ? null : words.replace(" ", "");
            if (compact == null || named.containsKey(compact) || !isReference(compact))
            {
                continue;
            }
            boolean shortModel = compact.length() <= shortModelLength;
            int titleHits = (int) titles.stream().filter(title -> names(title, compact, words, shortModel)).count();
            boolean inLongModel = longModel != null && names(longModel, compact, words, shortModel);
            if (titleHits > 0 || inLongModel)
            {
                named.put(compact, new Named(model, compact, titleHits, inLongModel));
            }
        }
        return named.values().stream()
                .filter(candidate -> named.keySet().stream().noneMatch(
                        other -> other.length() > candidate.compact().length() && other.contains(candidate.compact())))
                .toList();
    }

    /** Whether the label names the model, ending a commercial name in one of its texts when required. */
    private boolean names(Label label, String compact, String words, boolean shortModel)
    {
        return label.names(compact, words, shortModel) && (!nameEnd
                || label.raws.stream().anyMatch(raw -> SmartphoneReferenceMatcher.endsName(raw, compact)));
    }

    /** A digit, and a letter unless 5 digits or more: {@code G7}, {@code 01928}; not {@code Industry} nor {@code 70}. */
    private static boolean isReference(String compact)
    {
        return compact.length() >= 2 && DIGIT.matcher(compact).find()
                && (LETTER.matcher(compact).find() || LONG_NUMBER.matcher(compact).find());
    }

    /**
     * The catalogue model as a label when long: more than two spaces, a word with a digit, and neither an offer
     * title nor the beginning of one.
     */
    private static Label longModel(String catalogueModel, Set<String> normalizedTitles, String normalizedBrand)
    {
        String normalized = ProductModelCandidateHelper.normalizePhrase(catalogueModel);
        if (normalized == null || normalized.chars().filter(c -> c == ' ').count() < LONG_MODEL_MIN_SPACES
                || !DIGIT.matcher(normalized).find())
        {
            return null;
        }
        boolean title = normalizedTitles.stream()
                .anyMatch(other -> other.equals(normalized) || other.startsWith(normalized + " "));
        if (title)
        {
            return null;
        }
        Label label = new Label(normalized, normalizedBrand);
        label.raws.add(catalogueModel);
        return label;
    }

    private record Named(String model, String compact, int titleHits, boolean inLongModel)
    {
    }

    /**
     * Runs of whole words of one normalized label, glued ({@code fidcpx625lit}) and spaced ({@code fidcp x625 lit}).
     * A run whose one of the two previous words is an accessory marker is left out ("coque pour oukitel g7").
     * The texts are the titles or catalogue model of this normalized form, as written.
     */
    private static final class Label
    {
        private final List<String> raws = new ArrayList<>();
        private final Set<String> gluedRuns = new HashSet<>();
        private final Set<String> spacedRuns = new HashSet<>();
        private final boolean namesBrand;

        Label(String normalized, String normalizedBrand)
        {
            String[] words = normalized.split(" ");
            for (int start = 0; start < words.length; start++)
            {
                if ((start > 0 && ACCESSORY_MARKERS.contains(words[start - 1]))
                        || (start > 1 && ACCESSORY_MARKERS.contains(words[start - 2])))
                {
                    continue;
                }
                StringBuilder glued = new StringBuilder();
                StringBuilder spaced = new StringBuilder();
                for (int end = start; end < words.length && end < start + MAX_RUN_WORDS; end++)
                {
                    glued.append(words[end]);
                    spaced.append(end == start ? "" : " ").append(words[end]);
                    gluedRuns.add(glued.toString());
                    spacedRuns.add(spaced.toString());
                }
            }
            this.namesBrand = (" " + normalized + " ").contains(" " + normalizedBrand + " ");
        }

        boolean names(String compact, String words, boolean shortModel)
        {
            if (shortModel)
            {
                return namesBrand && spacedRuns.contains(words);
            }
            return gluedRuns.contains(compact);
        }
    }
}
