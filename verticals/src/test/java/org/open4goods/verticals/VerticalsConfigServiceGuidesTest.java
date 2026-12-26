package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.Localisable;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.vertical.BuyingGuide;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Guides listed by {@link VerticalsConfigService}: a {@code draft: true} or
 * {@code published: false} guide stays out of {@link VerticalConfig#guides(Edition)} and
 * of the default guides, hence out of the sitemap and the category listings
 * (GOU-3077). The guides are read from a temporary directory instead of
 * the classpath guides, so that the fixtures never reach the
 * shipped content.
 */
class VerticalsConfigServiceGuidesTest {

    private static final String GUIDES_PATTERN = "classpath*:guides/*/**/*.md";

    /** Second segment of the other pages of a vertical: LOCALIZED_ROUTE_PATHS of the frontend. */
    private static final Set<String> RESERVED_SEGMENTS = Set.of("ecoscore", "umweltbewertung", "questions", "fragen");

    @TempDir
    static Path tempDir;

    /** The vertical id is read from the directory under a {@code /guides/} segment. */
    private static Path guidesRoot;

    private static VerticalsConfigService verticalsConfigService;

    @BeforeAll
    static void setUp() throws IOException {
        guidesRoot = Files.createDirectories(tempDir.resolve("guides"));
        writeGuide("tv", "guide-normal", "title: \"Guide normal\"\ntype: \"guide\"\n");
        writeGuide("tv", "guide-explicitly-published", "draft: false\npublished: true\n");
        writeGuide("tv", "guide-draft", "title: \"Brouillon\"\ndraft: true\n");
        writeGuide("tv", "guide-unpublished", "published: false\n");
        writeGuide("tv", "guide-quoted-draft", "draft: \"true\"\n");
        Files.writeString(Files.createDirectories(guidesRoot.resolve("tv")).resolve("guide-without-front-matter.md"),
                "# Guide\n\nNo front-matter.\n", StandardCharsets.UTF_8);
        writeGuide("tv", "guide-updated", "date: \"2026-10-01\"\nupdatedAt: \"2026-11-19\"\n");
        writeGuide("tv", "guide-dated", "date: 2026-10-01\n");
        writeGuide("tv", "guide-date-time", "updatedAt: \"2026-11-20T09:30:00+01:00\"\n");
        writeGuide("tv", "guide-bad-date", "updatedAt: \"bientôt\"\n");
        writeGuide("default", "default-normal", "title: \"Guide transverse\"\nupdatedAt: \"2026-12-01\"\n");
        writeGuide("default", "default-draft", "draft: true\n");
        writeGuide("tv/de", "ratgeber", "title: \"Welcher Fernseher?\"\nupdatedAt: \"2026-12-20\"\n");
        writeGuide("tv/de", "ratgeber-entwurf", "draft: true\n");
        // Same slug as a French guide: each edition keeps its own title and date.
        writeGuide("tv/de", "guide-updated", "title: \"Auf Deutsch\"\nupdatedAt: \"2026-12-21\"\n");
        // Not places of a guide: no edition, the French folder, one level too deep, no vertical.
        writeGuide("tv/es", "guia", "title: \"Guía\"\n");
        writeGuide("tv/fr", "guide-en-double", "title: \"Guide\"\n");
        writeGuide("tv/de/alt", "ratgeber-alt", "title: \"Alt\"\n");
        writeGuide("default/de", "ratgeber-ohne-kategorie", "title: \"Ohne Kategorie\"\n");

        String guidesPattern = guidesRoot.toUri() + "*/**/*.md";
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver() {
            @Override
            public Resource[] getResources(String locationPattern) throws IOException {
                return super.getResources(GUIDES_PATTERN.equals(locationPattern) ? guidesPattern : locationPattern);
            }
        };

        verticalsConfigService = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), resolver);
    }

    private static void writeGuide(String verticalId, String slug, String frontMatter) throws IOException {
        Path directory = Files.createDirectories(guidesRoot.resolve(verticalId));
        Files.writeString(directory.resolve(slug + ".md"),
                "---\n" + frontMatter + "---\n\n# " + slug + "\n\nBody.\n", StandardCharsets.UTF_8);
    }

    private static List<String> slugs(List<BuyingGuide> guides) {
        return guides.stream().map(BuyingGuide::slug).toList();
    }

    private static List<BuyingGuide> tvGuides(Edition edition) {
        return verticalsConfigService.getConfigById("tv").guides(edition);
    }

    private static BuyingGuide tvGuide(Edition edition, String slug) {
        return tvGuides(edition).stream().filter(guide -> guide.slug().equals(slug)).findFirst().orElseThrow();
    }

    @Test
    void listsPublishedGuidesOfAVertical() {
        assertThat(slugs(tvGuides(Edition.FR_FR)))
                .contains("guide-normal", "guide-explicitly-published", "guide-without-front-matter");
    }

    @Test
    void leavesDraftAndUnpublishedGuidesOutOfAVertical() {
        assertThat(slugs(tvGuides(Edition.FR_FR)))
                .doesNotContain("guide-draft", "guide-unpublished", "guide-quoted-draft");
    }

    @Test
    void anEditionListsItsOwnGuidesOnly() {
        assertThat(tvGuides(Edition.DE_AT)).containsExactlyInAnyOrder(
                new BuyingGuide("ratgeber", "Welcher Fernseher?", LocalDate.parse("2026-12-20")),
                new BuyingGuide("guide-updated", "Auf Deutsch", LocalDate.parse("2026-12-21")));
        assertThat(slugs(tvGuides(Edition.FR_FR))).containsExactlyInAnyOrder("guide-normal",
                "guide-explicitly-published", "guide-without-front-matter", "guide-updated", "guide-dated",
                "guide-date-time", "guide-bad-date");
        assertThat(tvGuide(Edition.FR_FR, "guide-updated").lastModified()).isEqualTo(LocalDate.parse("2026-11-19"));
        // Same language as nudger.fr, another market: the French guides are not for it.
        assertThat(tvGuides(Edition.FR_BE)).isEmpty();
    }

    @Test
    void keepsTheFrontMatterTitleOfAListedGuide() {
        // The home links show this title instead of the slug (GOU-4601).
        assertThat(tvGuide(Edition.FR_FR, "guide-normal").title()).isEqualTo("Guide normal");
        assertThat(tvGuide(Edition.FR_FR, "guide-explicitly-published").title()).isNull();
        assertThat(tvGuide(Edition.FR_FR, "guide-without-front-matter").title()).isNull();
    }

    @Test
    void appliesTheSameRuleToDefaultGuides() {
        assertThat(verticalsConfigService.getDefaultGuides()).containsExactly(
                new BuyingGuide("default-normal", "Guide transverse", LocalDate.parse("2026-12-01")));
    }

    @Test
    void keepsTheFrontMatterDateOfAGuideForTheSitemap() {
        assertThat(tvGuide(Edition.FR_FR, "guide-dated").lastModified()).isEqualTo(LocalDate.parse("2026-10-01"));
        assertThat(tvGuide(Edition.FR_FR, "guide-date-time").lastModified()).isEqualTo(LocalDate.parse("2026-11-20"));
        // No date or an unreadable date: no date, hence no sitemap lastmod.
        assertThat(tvGuide(Edition.FR_FR, "guide-normal").lastModified()).isNull();
        assertThat(tvGuide(Edition.FR_FR, "guide-without-front-matter").lastModified()).isNull();
        assertThat(tvGuide(Edition.FR_FR, "guide-bad-date").lastModified()).isNull();
    }

    /**
     * The page {@code /{vertical}/{slug}} shows a sub-category before a guide of the same slug, and its route takes
     * neither a leading digit nor the slug of another page of the vertical.
     */
    private static List<String> unreachableGuides(VerticalConfig vertical) {
        List<String> refused = new ArrayList<>();
        for (Edition edition : Edition.values()) {
            Set<String> taken = vertical.getSubCategories().stream()
                    .map(subCategory -> edition.localise(subCategory.getSlug()))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            taken.addAll(RESERVED_SEGMENTS);
            slugs(vertical.guides(edition)).stream()
                    .filter(slug -> taken.contains(slug) || !slug.matches("[a-z][a-z0-9-]*"))
                    .map(slug -> edition.tag() + " /" + vertical.getId() + "/" + slug)
                    .forEach(refused::add);
        }
        return refused;
    }

    @Test
    void everyShippedGuideHasASlugItsPageAccepts() {
        VerticalsConfigService shipped = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

        assertThat(shipped.getConfigsWithoutDefault()).anyMatch(vertical -> !vertical.guides(Edition.FR_FR).isEmpty());
        assertThat(shipped.getConfigsWithoutDefault()).flatMap(VerticalsConfigServiceGuidesTest::unreachableGuides)
                .as("guides whose slug is a sub-category or a page of the vertical, or that the route refuses")
                .isEmpty();
    }

    @Test
    void listsEveryShippedGermanGuideInItsEditionOnly() throws IOException {
        VerticalsConfigService shipped = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        List<String> files = new ArrayList<>();
        for (Resource resource : new PathMatchingResourcePatternResolver().getResources("classpath*:guides/*/de/*.md")) {
            String[] path = resource.getURL().getPath().split("/");
            files.add(path[path.length - 3] + "/" + path[path.length - 1].replace(".md", ""));
        }

        assertThat(files).isNotEmpty();
        assertThat(shippedGuides(shipped, Edition.DE_AT)).containsExactlyInAnyOrderElementsOf(files);
        assertThat(shippedGuides(shipped, Edition.FR_FR)).isNotEmpty().doesNotContainAnyElementsOf(files);
    }

    private static List<String> shippedGuides(VerticalsConfigService service, Edition edition) {
        return service.getConfigsWithoutDefault().stream()
                .flatMap(vertical -> slugs(vertical.guides(edition)).stream().map(slug -> vertical.getId() + "/" + slug))
                .toList();
    }

    @Test
    void refusesASlugTakenByASubCategoryOfTheSameLanguageOrStartingWithADigit() {
        VerticalSubCategory subCategory = new VerticalSubCategory();
        subCategory.setSlug(new Localisable<>());
        subCategory.getSlug().put("fr", "televiseurs-oled");
        subCategory.getSlug().put("de", "oled-fernseher");
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("tv");
        vertical.setSubCategories(List.of(subCategory));
        for (String slug : List.of("televiseurs-oled", "oled-fernseher", "100-hz", "umweltbewertung", "ratgeber")) {
            vertical.addGuide(Edition.DE_AT, new BuyingGuide(slug, null, null));
        }

        assertThat(unreachableGuides(vertical)).containsExactly("de-AT /tv/oled-fernseher", "de-AT /tv/100-hz",
                "de-AT /tv/umweltbewertung");
    }

    @Test
    void extractsTheFrontMatterBlock() {
        assertThat(VerticalsConfigService.extractFrontMatter("---\ndraft: true\n---\n# Title\n"))
                .isEqualTo("draft: true\n");
        assertThat(VerticalsConfigService.extractFrontMatter("﻿---\r\ndraft: true\r\n---\r\n"))
                .isEqualTo("draft: true\n");
        assertThat(VerticalsConfigService.extractFrontMatter("# Title\n---\ndraft: true\n---\n")).isNull();
        assertThat(VerticalsConfigService.extractFrontMatter("---\ndraft: true\n")).isNull();
    }
}
