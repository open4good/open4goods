package org.open4goods.api.services.completion;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.open4goods.model.util.ProductModelCandidateHelper;

/**
 * Codes that several EPREL models of one brand carry, and that identify none of them (GOU-4943).
 *
 * <p>Electro Depot registers {@code <article number> <model> <finish code>}: {@code 978931 WF 714 A W566C},
 * {@code 10012651 WD 12814 A/E W566C}. A code is shared when at least two models carry it, as whole words with a letter
 * and a digit, after different texts. A code at the start of the models is left out: {@code QW-NI15I47D34X-FR} and
 * {@code QW-NI15I47D34X-IT} are variants of one model, which the suffix rules settle. So is a code that is itself a
 * registered model.
 */
final class SharedModelCodes
{
    /** Shortest compact code, the minimum of a stored model. */
    private static final int MIN_CODE_LENGTH = 4;

    private static final Pattern CODE = Pattern.compile("(?=.*[a-z])(?=.*\\d).{" + MIN_CODE_LENGTH + ",}");

    /** Article number of the retailer before the model: {@code 978931 }, {@code 10011182_}, {@code 10018444 - }. */
    private static final Pattern LEADING_ARTICLE_NUMBER = Pattern.compile("^\\s*\\d{5,}[^\\p{Alnum}]+(?=\\p{Alnum})");

    static final SharedModelCodes NONE = new SharedModelCodes(Map.of());

    private final Map<String, Set<String>> modelsByCode;

    private SharedModelCodes(Map<String, Set<String>> modelsByCode)
    {
        this.modelsByCode = modelsByCode;
    }

    /**
     * @param brandModels EPREL model identifiers of one brand
     * @return the codes several of them share
     */
    static SharedModelCodes of(Collection<String> brandModels)
    {
        Map<String, Carriers> carriers = new HashMap<>();
        Set<String> registered = new HashSet<>();
        for (String model : brandModels)
        {
            String normalized = ProductModelCandidateHelper.normalizePhrase(model);
            if (normalized == null)
            {
                continue;
            }
            registered.add(normalized.replace(" ", ""));
            String[] words = normalized.split(" ");
            StringBuilder before = new StringBuilder(words[0]);
            for (int start = 1; start < words.length; start++)
            {
                String textBefore = before.toString();
                StringBuilder run = new StringBuilder();
                for (int end = start; end < words.length; end++)
                {
                    run.append(words[end]);
                    if (CODE.matcher(run).matches())
                    {
                        carriers.computeIfAbsent(run.toString(), code -> new Carriers(new HashSet<>(),
                                new LinkedHashSet<>())).add(textBefore, model);
                    }
                }
                before.append(words[start]);
            }
        }
        Map<String, Set<String>> shared = new HashMap<>();
        carriers.forEach((code, found) -> {
            if (found.textsBefore().size() > 1 && !registered.contains(code))
            {
                shared.put(code, found.models());
            }
        });
        return new SharedModelCodes(shared);
    }

    /**
     * @param label product model label
     * @return the models that share this code, empty when the label is not a shared code
     */
    Set<String> models(String label)
    {
        return modelsByCode.getOrDefault(String.valueOf(ProductModelCandidateHelper.compactModel(label)), Set.of());
    }

    /**
     * @param labels product model labels
     * @return the labels without the shared codes
     */
    List<String> withoutSharedCodes(List<String> labels)
    {
        return labels.stream().filter(label -> models(label).isEmpty()).toList();
    }

    /** The model without the article number the retailer puts first ({@code 978931 WF 714 A W566C}). */
    static String withoutArticleNumber(String model)
    {
        return LEADING_ARTICLE_NUMBER.matcher(model).replaceFirst("");
    }

    private record Carriers(Set<String> textsBefore, Set<String> models)
    {
        void add(String textBefore, String model)
        {
            textsBefore.add(textBefore);
            models.add(model);
        }
    }
}
