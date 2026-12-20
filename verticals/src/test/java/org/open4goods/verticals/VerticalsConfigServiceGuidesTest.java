package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Guides listed by {@link VerticalsConfigService}: a {@code draft: true} or
 * {@code published: false} guide stays out of {@code VerticalConfig.guides} and
 * of the default guides, hence out of the sitemap and the category listings
 * (GOU-3077). The guides are read from a temporary directory instead of
 * the classpath guides, so that the fixtures never reach the
 * shipped content.
 */
class VerticalsConfigServiceGuidesTest {

    private static final String GUIDES_PATTERN = "classpath*:guides/*/*.md";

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

        String guidesPattern = guidesRoot.toUri() + "*/*.md";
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

    @Test
    void listsPublishedGuidesOfAVertical() {
        assertThat(verticalsConfigService.getConfigById("tv").getGuides())
                .contains("guide-normal", "guide-explicitly-published", "guide-without-front-matter");
    }

    @Test
    void leavesDraftAndUnpublishedGuidesOutOfAVertical() {
        assertThat(verticalsConfigService.getConfigById("tv").getGuides())
                .doesNotContain("guide-draft", "guide-unpublished", "guide-quoted-draft");
    }

    @Test
    void keepsTheFrontMatterTitleOfAListedGuide() {
        // The home links show this title instead of the slug (GOU-4601).
        assertThat(verticalsConfigService.getConfigById("tv").getGuideTitles())
                .containsEntry("guide-normal", "Guide normal")
                .doesNotContainKeys("guide-draft", "guide-explicitly-published", "guide-without-front-matter");
    }

    @Test
    void appliesTheSameRuleToDefaultGuides() {
        assertThat(verticalsConfigService.getDefaultGuides())
                .contains("default-normal")
                .doesNotContain("default-draft");
    }

    @Test
    void keepsTheFrontMatterDateOfAGuideForTheSitemap() {
        assertThat(verticalsConfigService.getGuideLastModified("tv", "guide-updated")).isEqualTo(LocalDate.parse("2026-11-19"));
        assertThat(verticalsConfigService.getGuideLastModified("tv", "guide-dated")).isEqualTo(LocalDate.parse("2026-10-01"));
        assertThat(verticalsConfigService.getGuideLastModified("tv", "guide-date-time")).isEqualTo(LocalDate.parse("2026-11-20"));
        assertThat(verticalsConfigService.getGuideLastModified("default", "default-normal")).isEqualTo(LocalDate.parse("2026-12-01"));
        // No date, an unreadable date or a draft: no date, hence no sitemap lastmod.
        assertThat(verticalsConfigService.getGuideLastModified("tv", "guide-normal")).isNull();
        assertThat(verticalsConfigService.getGuideLastModified("tv", "guide-without-front-matter")).isNull();
        assertThat(verticalsConfigService.getGuideLastModified("tv", "guide-bad-date")).isNull();
        assertThat(verticalsConfigService.getConfigById("tv").getGuides()).contains("guide-bad-date");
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
