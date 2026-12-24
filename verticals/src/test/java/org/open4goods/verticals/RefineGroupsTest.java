package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.mock;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.RefineGroup;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The "Refine your choice" column of each category (GOU-5126): a wrong id must fail here, not on the page.
 */
class RefineGroupsTest {

    /** The brand is not an attribute of the verticals: it has its own filter. */
    private static final String BRAND = "BRAND";

    private static final List<String> LANGUAGES = List.of("en", "fr");

    private static Collection<VerticalConfig> verticals;

    @BeforeAll
    static void setUp() throws Exception {
        verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver()).getConfigs().values();
        assertThat(verticals).extracting(VerticalConfig::getId).contains("tv", "dishwasher", "freezer");
    }

    @Test
    void everyCategoryOffersTheConditionAndTheImpactScoreBestFirst() {
        assertSoftly(softly -> verticals.forEach(vertical -> {
            softly.assertThat(vertical.getRefineGroups()).as(vertical.getId())
                    .anySatisfy(group -> assertThat(group.type()).isEqualTo(RefineGroup.Type.CONDITION))
                    .anySatisfy(group -> assertThat(options(group)).extracting(RefineGroup.Option::subset)
                            .containsExactly("impact_low", "impact_medium", "impact_high"));
        }));
    }

    @Test
    void everyGroupIsCompleteAndTargetsExistingEntries() {
        assertSoftly(softly -> verticals.forEach(vertical -> {
            Set<String> subCategories = ids(vertical.getSubCategories(), VerticalSubCategory::getId);
            Set<String> subsets = ids(vertical.getSubsets(), VerticalSubset::getId);
            Set<String> attributes = ids(vertical.getAttributesConfig().getConfigs(), AttributeConfig::getKey);

            softly.assertThat(vertical.getRefineGroups()).as(vertical.getId()).extracting(RefineGroup::id)
                    .doesNotContainNull().doesNotHaveDuplicates();
            assertLocalised(softly, vertical.getId() + " comparisonCriteria", vertical.getComparisonCriteria());
            softly.assertThat(vertical.getRefineFilters()).as(vertical.getId() + " refineFilters")
                    .doesNotHaveDuplicates()
                    .allMatch(field -> BRAND.equals(field) || attributes.contains(field), "attribute of the vertical");

            for (RefineGroup group : vertical.getRefineGroups()) {
                String name = vertical.getId() + " / " + group.id();
                assertLocalised(softly, name + " title", group.title());
                softly.assertThat(group.layout()).as(name + " layout").isNotNull();
                softly.assertThat(options(group).isEmpty()).as(name + " has options, except for the condition")
                        .isEqualTo(group.type() == RefineGroup.Type.CONDITION);
                for (RefineGroup.Option option : options(group)) {
                    softly.assertThat(Stream.of(option.subCategory(), option.subset()).filter(Objects::nonNull))
                            .as(name + " option: a sub-category or a subset").hasSize(1);
                    softly.assertThat(option.subCategory() == null ? subsets : subCategories).as(name + " option")
                            .contains(option.subCategory() == null ? option.subset() : option.subCategory());
                    assertLocalised(softly, name + " label", option.label());
                    if (option.hint() != null) {
                        assertLocalised(softly, name + " hint", option.hint());
                    }
                }
                if (group.other() != null) {
                    assertLocalised(softly, name + " other", group.other().label());
                    softly.assertThat(attributes).as(name + " other").contains(group.other().field());
                }
                if (group.helpLink() != null) {
                    assertLocalised(softly, name + " helpLink", group.helpLink().label());
                    softly.assertThat(group.helpLink().url()).as(name + " helpLink").startsWith("/");
                }
            }
        }));
    }

    /** Each sub-category page keeps a way in from the column: its own option, or the folded filter on its field. */
    @Test
    void everySubCategoryIsReachable() {
        assertSoftly(softly -> verticals.forEach(vertical -> {
            Set<String> targeted = vertical.getRefineGroups().stream().flatMap(group -> options(group).stream())
                    .map(RefineGroup.Option::subCategory).filter(Objects::nonNull).collect(Collectors.toSet());
            Set<String> filters = vertical.getRefineFilters().stream()
                    .map(field -> "attributes.indexed." + field + ".").collect(Collectors.toSet());

            softly.assertThat(vertical.getSubCategories()).as(vertical.getId())
                    .allMatch(subCategory -> targeted.contains(subCategory.getId())
                            || subCategory.getActivatedFilters().stream().map(SubsetCriteria::getField)
                                    .allMatch(field -> filters.stream().anyMatch(field::startsWith)),
                            "in a group or covered by a folded filter");
        }));
    }

    private static List<RefineGroup.Option> options(RefineGroup group) {
        return group.options() == null ? List.of() : group.options();
    }

    private static <T> Set<String> ids(List<T> values, Function<T, String> id) {
        return values == null ? Set.of() : values.stream().map(id).collect(Collectors.toCollection(HashSet::new));
    }

    private static void assertLocalised(SoftAssertions softly, String name, Map<String, String> texts) {
        softly.assertThat(texts).as(name).isNotNull();
        if (texts != null) {
            LANGUAGES.forEach(language -> softly.assertThat(texts.get(language)).as(name + " " + language).isNotBlank());
        }
    }
}
