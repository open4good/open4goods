package org.open4goods.services.brandsites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.LabelRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.Site;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.ValueRange;
import org.open4goods.services.brandsites.service.BrandSite;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;

class BrandSiteCatalogTest {

    private static final Path VERTICALS = Path.of("../../verticals/src/main/resources");

    @Test
    void loadsBoschAndSmeg() {
        BrandSiteCatalog catalog = BrandSiteCatalog.load();

        assertThat(catalog.brands()).containsExactlyInAnyOrder("bosch", "smeg");
        assertThat(catalog.sites("bosch")).hasSize(1);
        assertThat(catalog.sites("smeg").getFirst().origins()).containsExactly("https://www.smeg.com");
        assertThat(catalog.sites("bosch").getFirst().imageOrigins()).containsExactly("https://media3.bsh-group.com");
        assertThat(catalog.sites("smeg").getFirst().imageOrigins()).as("refused by its robots.txt").isEmpty();
    }

    @Test
    void everyKeyAndVerticalExistsInTheCatalog() {
        BrandSiteCatalog catalog = BrandSiteCatalog.load();
        for (String brand : catalog.brands()) {
            for (BrandSite site : catalog.sites(brand)) {
                site.definition().labels().stream().map(LabelRule::key).filter(key -> key != null)
                        .forEach(key -> assertThat(VERTICALS.resolve("attributes/" + key + ".yml"))
                                .as(brand + " label key " + key).exists());
                site.definition().categories().forEach(rule -> assertThat(
                        VERTICALS.resolve("verticals/" + rule.vertical() + ".yml")).as(brand + " vertical").exists());
            }
        }
        assertThat(Files.isDirectory(VERTICALS)).isTrue();
    }

    @Test
    void grossWeightIsNeverListed() {
        BrandSiteCatalog catalog = BrandSiteCatalog.load();
        for (String brand : catalog.brands()) {
            BrandSite site = catalog.sites(brand).getFirst();
            assertThat(site.target("Poids brut")).as(brand).isEmpty();
            assertThat(site.target("Poids net :")).as(brand).contains("WEIGHT");
        }
    }

    @Test
    void refusesWeightFromALabelWithoutNet() {
        Site bosch = BrandSiteCatalog.load().sites("bosch").getFirst().definition();
        Site broken = new Site(bosch.id(), bosch.hosts(), bosch.imageHosts(), bosch.sitemaps(),
                bosch.productUrl(), bosch.delayMs(), bosch.category(), bosch.categories(), bosch.extraction(), bosch.controlPageMarkers(),
                List.of(new LabelRule("Poids brut", "WEIGHT", null)), null);

        assertThatThrownBy(() -> new BrandSiteCatalog(List.of(new BrandSiteDefinition("bosch", List.of(broken)))))
                .hasMessageContaining("WEIGHT is mapped only from a label that says 'net'");
    }

    @Test
    void refusesARangeInTheWrongOrderOrWithoutLabel() {
        Site bosch = BrandSiteCatalog.load().sites("bosch").getFirst().definition();
        Site broken = new Site(bosch.id(), bosch.hosts(), bosch.imageHosts(), bosch.sitemaps(),
                bosch.productUrl(), bosch.delayMs(), bosch.category(), bosch.categories(), bosch.extraction(), bosch.controlPageMarkers(), bosch.labels(),
                Map.of("NOISE_LEVEL", new ValueRange(90d, 15d), "HEIGHT", new ValueRange(1d, 2d)));

        assertThatThrownBy(() -> new BrandSiteCatalog(List.of(new BrandSiteDefinition("bosch", List.of(broken)))))
                .hasMessageContaining("ranges.NOISE_LEVEL: min and max are required, min first")
                .hasMessageContaining("ranges.HEIGHT: no label gives this key");
    }

    @Test
    void refusesADelayUnderOneSecondAndAnUndeclaredSitemapHost() {
        Site bosch = BrandSiteCatalog.load().sites("bosch").getFirst().definition();
        Site broken = new Site(bosch.id(), bosch.hosts(), List.of("https://media.example/path"),
                List.of("https://elsewhere.example/sitemap.xml"), bosch.productUrl(), 500L, bosch.category(), bosch.categories(), bosch.extraction(),
                bosch.controlPageMarkers(), bosch.labels(), null);

        assertThatThrownBy(() -> new BrandSiteCatalog(List.of(new BrandSiteDefinition("bosch", List.of(broken)))))
                .hasMessageContaining("delay-ms: at least 1000 ms").hasMessageContaining("must be on a declared host")
                .hasMessageContaining("image-hosts: 'https://media.example/path' must be scheme://host[:port] without path");
    }
}
