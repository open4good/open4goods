package org.open4goods.mcpserver.service;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.dto.ToolResults.CategoryView;
import org.springframework.stereotype.Service;

/**
 * Knows which categories Nudger covers, that is which ones carry an ImpactScore.
 *
 * <p>Only the enabled categories count: a category in dark launch ({@code enabled: false}) is not
 * covered, even when front-api returns products for it.</p>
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
                .map(category -> new CategoryView(category.id(), category.verticalHomeTitle(),
                        category.verticalHomeDescription(), linkService.categoryUrl(category.verticalHomeUrl())))
                .toList();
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
