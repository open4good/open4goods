package org.open4goods.mcpserver.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubCategory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubsetCriteria;
import org.open4goods.mcpserver.dto.ToolResults.CategoryView;
import org.open4goods.mcpserver.dto.ToolResults.SubcategoryView;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Knows which categories Nudger covers, that is which ones carry an ImpactScore.
 *
 * <p>Only the enabled categories count: a category in dark launch ({@code enabled: false}) is not
 * covered, even when front-api returns products for it.</p>
 *
 * <p>A covered category may have sub-categories (search-intent pages of the site): their page is
 * {@code <category page>/<slug>} and their listing always applies their {@code activatedFilters}, converted here
 * exactly as the site does ({@code frontend/app/utils/_subset-to-filters.ts}).</p>
 */
@Service
public class CategoryCatalogService {

    private final FrontApiClient frontApiClient;
    private final LinkService linkService;

    /**
     * @param frontApiClient front-api client (cached category list)
     * @param linkService    public link builder
     */
    public CategoryCatalogService(FrontApiClient frontApiClient, LinkService linkService) {
        this.frontApiClient = frontApiClient;
        this.linkService = linkService;
    }

    /**
     * @param edition edition of the call
     * @return the covered categories, in site order
     */
    public List<CategoryView> coveredCategories(Edition edition) {
        return enabled(edition).stream()
                .map(category -> {
                    List<SubcategoryView> subcategories = subcategories(category).stream()
                            .map(subcategory -> new SubcategoryView(subcategory.id(), subcategoryName(subcategory),
                                    subcategoryUrl(edition, category, subcategory)))
                            .toList();
                    // No description: front-api only has the SEO text of the category page (1.8 KB in all).
                    return new CategoryView(category.id(), category.verticalHomeTitle(),
                            linkService.categoryUrl(edition, category.verticalHomeUrl()),
                            subcategories.isEmpty() ? null : subcategories);
                })
                .toList();
    }

    /**
     * @param edition    edition of the call
     * @param categoryId category identifier given by the agent
     * @return the covered category
     * @throws InvalidInputException when the identifier is too long, unknown or not covered (see
     *                               {@link #notCoveredMessage(Edition, String)})
     */
    public Category requireCovered(Edition edition, String categoryId) {
        InputLimits.checkId("categoryId", categoryId);
        String id = categoryId == null ? null : categoryId.trim();
        return find(edition, id).orElseThrow(() -> new InvalidInputException(notCoveredMessage(edition, id)));
    }

    /**
     * Explains why a category identifier is not covered, so the agent can fix it.
     *
     * <ul>
     * <li>a category front-api lists but does not rate (not enabled): it is not covered by Nudger;</li>
     * <li>any other value: the identifier is unknown. The message lists the valid identifiers and, when one is
     * close (same id, page slug or title once accents and separators are ignored, or a small typo), suggests it.
     * The agent's value is repeated bounded ({@link InputLimits#echo(String)}).</li>
     * </ul>
     *
     * @param edition    edition of the call
     * @param categoryId trimmed identifier given by the agent, not covered
     * @return the French message
     */
    public String notCoveredMessage(Edition edition, String categoryId) {
        String covered = String.join(", ", coveredIds(edition));
        Optional<Category> known = categoryId == null ? Optional.empty() : frontApiClient.categories(edition).stream()
                .filter(Objects::nonNull)
                .filter(category -> categoryId.equals(category.id()))
                .findFirst();
        if (known.isPresent()) {
            return "Catégorie non couverte par Nudger : " + known.get().id() + " n'a pas d'ImpactScore. Catégories "
                    + "couvertes : " + covered + ".";
        }
        String message = "Identifiant de catégorie inconnu : " + InputLimits.echo(categoryId) + ". Utilise un "
                + "identifiant de list_categories : " + covered + ".";
        return closest(edition, categoryId).map(id -> message + " Le plus proche : " + id + ".").orElse(message);
    }

    /**
     * @param category      covered category
     * @param subcategoryId sub-category identifier given by the agent
     * @return the sub-category
     * @throws InvalidInputException when the identifier is too long or the category has no such sub-category,
     *                               listing its sub-categories
     */
    public SubCategory requireSubcategory(Category category, String subcategoryId) {
        InputLimits.checkId("subcategoryId", subcategoryId);
        String id = subcategoryId == null ? null : subcategoryId.trim();
        List<SubCategory> subcategories = subcategories(category);
        return subcategories.stream()
                .filter(subcategory -> subcategory.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new InvalidInputException(subcategories.isEmpty()
                        ? "Cette catégorie n'a pas de sous-catégorie."
                        : "Sous-catégorie inconnue pour cette catégorie. Sous-catégories : "
                                + String.join(", ", subcategories.stream().map(SubCategory::id).toList())));
    }

    /**
     * @param edition  edition of the call
     * @param category covered category
     * @return the public page of the category
     */
    public String categoryUrl(Edition edition, Category category) {
        return linkService.categoryUrl(edition, category.verticalHomeUrl());
    }

    /**
     * @param edition     edition of the call
     * @param category    category of the sub-category
     * @param subcategory sub-category
     * @return the public page of the sub-category, as the site builds it
     */
    public String subcategoryUrl(Edition edition, Category category, SubCategory subcategory) {
        String base = category.verticalHomeUrl() == null ? "" : category.verticalHomeUrl().trim();
        if (!StringUtils.hasText(base)) {
            return null;
        }
        String slug = subcategory.slug().trim();
        return linkService.categoryUrl(edition, base.replaceAll("/+$", "") + "/" + slug.replaceAll("^/+", ""));
    }

    /**
     * Converts the fixed criteria of a sub-category to front-api filters, as the site's sub-category page does:
     * {@code EQUALS} is a term, {@code CONTAINS} a contains, {@code LOWER_THAN} / {@code GREATER_THAN} are strict
     * bounds, the {@code *_OR_EQUAL} ones inclusive bounds, and percents a ranking percentile. A criterion that
     * cannot be converted is skipped, as on the site.
     *
     * @param subcategory sub-category
     * @return the filters, possibly empty
     */
    public static List<Filter> activatedFilters(SubCategory subcategory) {
        List<Filter> filters = new ArrayList<>();
        if (subcategory.activatedFilters() == null) {
            return filters;
        }
        for (SubsetCriteria criteria : subcategory.activatedFilters()) {
            Filter filter = toFilter(criteria);
            if (filter != null) {
                filters.add(filter);
            }
        }
        return filters;
    }

    private static Filter toFilter(SubsetCriteria criteria) {
        if (criteria == null || !StringUtils.hasText(criteria.field())) {
            return null;
        }
        String field = criteria.field();
        if (criteria.fromPercent() != null || criteria.toPercent() != null) {
            return new Filter(field, "rankingPercentile", null,
                    criteria.fromPercent() == null ? null : criteria.fromPercent().doubleValue(),
                    criteria.toPercent() == null ? null : criteria.toPercent().doubleValue());
        }
        if (criteria.operator() == null) {
            return null;
        }
        if ("EQUALS".equals(criteria.operator()) || "CONTAINS".equals(criteria.operator())) {
            return StringUtils.hasLength(criteria.value())
                    ? new Filter(field, "EQUALS".equals(criteria.operator()) ? "term" : "contains",
                            List.of(criteria.value()), null, null)
                    : null;
        }
        Double value = number(criteria.value());
        if (value == null) {
            return null;
        }
        return switch (criteria.operator()) {
            case "LOWER_THAN" -> new Filter(field, "range", null, null, value, null, Boolean.TRUE);
            case "LOWER_THAN_OR_EQUAL" -> new Filter(field, "range", null, null, value);
            case "GREATER_THAN" -> new Filter(field, "range", null, value, null, Boolean.TRUE, null);
            case "GREATER_THAN_OR_EQUAL" -> new Filter(field, "range", null, value, null);
            default -> null;
        };
    }

    /**
     * @param value text of a number, possibly {@code null}
     * @return the number, {@code null} when the text is not a finite number
     */
    static Double number(String value) {
        if (value == null) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value.trim());
            return Double.isFinite(parsed) ? parsed : null;
        }
        catch (NumberFormatException exception) {
            return null;
        }
    }

    private static List<SubCategory> subcategories(Category category) {
        return category.subCategories() == null ? List.of() : category.subCategories().stream()
                .filter(Objects::nonNull)
                .filter(subcategory -> StringUtils.hasText(subcategory.id()) && StringUtils.hasText(subcategory.slug()))
                .toList();
    }

    private static String subcategoryName(SubCategory subcategory) {
        return StringUtils.hasText(subcategory.h1Title()) ? subcategory.h1Title().trim() : subcategory.slug().trim();
    }

    /**
     * @param edition    edition of the call
     * @param categoryId vertical identifier, possibly {@code null}
     * @return whether the category is covered
     */
    public boolean isCovered(Edition edition, String categoryId) {
        return find(edition, categoryId).isPresent();
    }

    /**
     * @param edition    edition of the call
     * @param categoryId vertical identifier, possibly {@code null}
     * @return the covered category
     */
    public Optional<Category> find(Edition edition, String categoryId) {
        if (categoryId == null) {
            return Optional.empty();
        }
        return enabled(edition).stream().filter(category -> categoryId.equals(category.id())).findFirst();
    }

    /**
     * @param edition edition of the call
     * @return the identifiers of the covered categories
     */
    public List<String> coveredIds(Edition edition) {
        return enabled(edition).stream().map(Category::id).toList();
    }

    /**
     * Cache key of an identifier given by the agent: the tools trim it and read a blank one as absent, so
     * {@code " washing-machine"} and {@code "washing-machine"}, or {@code null} and {@code "  "}, share an entry.
     *
     * @param id identifier given by the agent, possibly {@code null}
     * @return the trimmed identifier, empty when blank or absent
     */
    public static String normalizedId(String id) {
        return id == null ? "" : id.trim();
    }

    /**
     * @param edition edition of the call
     * @param value   identifier given by the agent
     * @return the covered category whose id, page slug or title matches the value once normalised, else the one
     *         whose id or slug is within a small edit distance
     */
    private Optional<String> closest(Edition edition, String value) {
        String wanted = normalize(value);
        if (wanted.isEmpty()) {
            return Optional.empty();
        }
        List<Category> categories = enabled(edition);
        for (Category category : categories) {
            if (wanted.equals(normalize(category.id())) || wanted.equals(normalize(category.verticalHomeUrl()))
                    || wanted.equals(normalize(category.verticalHomeTitle()))) {
                return Optional.of(category.id());
            }
        }
        int threshold = Math.max(2, wanted.length() / 4);
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Category category : categories) {
            int distance = Math.min(distance(wanted, normalize(category.id())),
                    distance(wanted, normalize(category.verticalHomeUrl())));
            if (distance <= threshold && distance < bestDistance) {
                best = category.id();
                bestDistance = distance;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * @param value a value, possibly {@code null}
     * @return the value lower case, without accents, any run of other characters as one hyphen
     */
    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String bare = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return bare.replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    /**
     * @param first  a short string (identifiers are bounded by {@link InputLimits#MAX_ID_LENGTH})
     * @param second another short string
     * @return their Levenshtein distance
     */
    static int distance(String first, String second) {
        int[] previous = new int[second.length() + 1];
        int[] current = new int[second.length() + 1];
        for (int j = 0; j <= second.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= first.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= second.length(); j++) {
                int substitution = previous[j - 1] + (first.charAt(i - 1) == second.charAt(j - 1) ? 0 : 1);
                current[j] = Math.min(substitution, Math.min(previous[j], current[j - 1]) + 1);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[second.length()];
    }

    private List<Category> enabled(Edition edition) {
        return frontApiClient.categories(edition).stream()
                .filter(Objects::nonNull)
                .filter(category -> category.id() != null && !Boolean.FALSE.equals(category.enabled()))
                .sorted(Comparator.comparing(category -> category.order() == null ? Integer.MAX_VALUE : category.order()))
                .toList();
    }
}
