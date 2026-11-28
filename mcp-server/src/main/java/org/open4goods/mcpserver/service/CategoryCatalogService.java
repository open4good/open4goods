package org.open4goods.mcpserver.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubCategory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubsetCriteria;
import org.open4goods.mcpserver.dto.ToolResults.CategoryView;
import org.open4goods.mcpserver.dto.ToolResults.SubcategoryView;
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
     * @return the covered categories, in site order
     */
    public List<CategoryView> coveredCategories() {
        return enabled().stream()
                .map(category -> {
                    List<SubcategoryView> subcategories = subcategories(category).stream()
                            .map(subcategory -> new SubcategoryView(subcategory.id(), subcategoryName(subcategory),
                                    subcategoryUrl(category, subcategory)))
                            .toList();
                    return new CategoryView(category.id(), category.verticalHomeTitle(),
                            category.verticalHomeDescription(), linkService.categoryUrl(category.verticalHomeUrl()),
                            subcategories.isEmpty() ? null : subcategories);
                })
                .toList();
    }

    /**
     * @param categoryId category identifier given by the agent
     * @return the covered category
     * @throws IllegalArgumentException when the category is not covered, listing the covered ones
     */
    public Category requireCovered(String categoryId) {
        return find(categoryId == null ? null : categoryId.trim()).orElseThrow(() -> new IllegalArgumentException(
                "Catégorie non couverte. Catégories couvertes : " + String.join(", ", coveredIds())));
    }

    /**
     * @param category      covered category
     * @param subcategoryId sub-category identifier given by the agent
     * @return the sub-category
     * @throws IllegalArgumentException when the category has no such sub-category, listing its sub-categories
     */
    public SubCategory requireSubcategory(Category category, String subcategoryId) {
        String id = subcategoryId == null ? null : subcategoryId.trim();
        List<SubCategory> subcategories = subcategories(category);
        return subcategories.stream()
                .filter(subcategory -> subcategory.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(subcategories.isEmpty()
                        ? "Cette catégorie n'a pas de sous-catégorie."
                        : "Sous-catégorie inconnue pour cette catégorie. Sous-catégories : "
                                + String.join(", ", subcategories.stream().map(SubCategory::id).toList())));
    }

    /**
     * @param category covered category
     * @return the public page of the category
     */
    public String categoryUrl(Category category) {
        return linkService.categoryUrl(category.verticalHomeUrl());
    }

    /**
     * @param category    category of the sub-category
     * @param subcategory sub-category
     * @return the public page of the sub-category, as the site builds it
     */
    public String subcategoryUrl(Category category, SubCategory subcategory) {
        String base = category.verticalHomeUrl() == null ? "" : category.verticalHomeUrl().trim();
        if (!StringUtils.hasText(base)) {
            return null;
        }
        String slug = subcategory.slug().trim();
        return linkService.categoryUrl(base.replaceAll("/+$", "") + "/" + slug.replaceAll("^/+", ""));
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

    private static Double number(String value) {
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
     * @param categoryId vertical identifier, possibly {@code null}
     * @return whether the category is covered
     */
    public boolean isCovered(String categoryId) {
        return find(categoryId).isPresent();
    }

    /**
     * @param categoryId vertical identifier, possibly {@code null}
     * @return the covered category
     */
    public Optional<Category> find(String categoryId) {
        if (categoryId == null) {
            return Optional.empty();
        }
        return enabled().stream().filter(category -> categoryId.equals(category.id())).findFirst();
    }

    /**
     * @return the identifiers of the covered categories
     */
    public List<String> coveredIds() {
        return enabled().stream().map(Category::id).toList();
    }

    private List<Category> enabled() {
        return frontApiClient.categories().stream()
                .filter(Objects::nonNull)
                .filter(category -> category.id() != null && !Boolean.FALSE.equals(category.enabled()))
                .sorted(Comparator.comparing(category -> category.order() == null ? Integer.MAX_VALUE : category.order()))
                .toList();
    }
}
