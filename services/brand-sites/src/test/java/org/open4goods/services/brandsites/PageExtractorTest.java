package org.open4goods.services.brandsites;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.open4goods.services.brandsites.model.PageRow;
import org.open4goods.services.brandsites.service.BrandSite;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.open4goods.services.brandsites.service.ExtractedPage;
import org.open4goods.services.brandsites.service.PageExtractor;

/** Reading marks of the YAML on reduced copies of real pages, read on 2026-12-29. */
class PageExtractorTest {

    private final BrandSiteCatalog catalog = BrandSiteCatalog.load();
    private final PageExtractor extractor = new PageExtractor();

    @Test
    void readsABoschDishwasher() throws IOException {
        BrandSite site = catalog.sites("bosch").getFirst();
        ExtractedPage page = extract(site, "bosch-SMS25GI09F", "https://www.bosch-home.fr/fr/product/SMS25GI09F");

        assertThat(page.gtin()).isEqualTo("4242005498581");
        assertThat(page.reference()).isEqualTo("SMS25GI09F");
        assertThat(page.rows()).hasSize(50);
        assertThat(mapped(site, page, "WEIGHT")).contains("47.9 kg");
        assertThat(mapped(site, page, "PLACE_SETTINGS")).isPresent();
        // The footnote call of the label is removed: the label matches the YAML.
        assertThat(mapped(site, page, "CLASSE_ENERGY")).isPresent();
        assertThat(page.rows()).extracting(PageRow::label).noneMatch(label -> label.contains("Note de bas de page"));
        assertThat(page.images()).first().asString().startsWith("https://media3.bsh-group.com/");
    }

    @Test
    void takesTheBoschNetWeightAndLeavesTheGrossWeight() throws IOException {
        BrandSite site = catalog.sites("bosch").getFirst();
        ExtractedPage page = extract(site, "bosch-KIL32NSE0", "https://www.bosch-home.fr/fr/product/KIL32NSE0");

        assertThat(page.gtin()).isEqualTo("4242005321537");
        assertThat(page.rows()).contains(new PageRow("Poids brut", "36.9 kg"));
        assertThat(mapped(site, page, "WEIGHT")).contains("33.8 kg");
        assertThat(mapped(site, page, "FRIDGE_NET_CAPACITY")).isPresent();
    }

    @Test
    void takesTheSmegNetWeightWhenTheGrossWeightComesFirst() throws IOException {
        BrandSite site = catalog.sites("smeg").getFirst();
        ExtractedPage page = extract(site, "smeg-FAB32LRD6", "https://www.smeg.com/fr/produits/FAB32LRD6");

        assertThat(page.gtin()).isEqualTo("8017709350178");
        assertThat(page.reference()).isEqualTo("FAB32LRD6");
        assertThat(page.category()).isEqualTo("Réfrigérateurs");
        assertThat(site.category(page.category())).get().extracting(rule -> rule.vertical()).isEqualTo("refrigerator");
        int gross = page.rows().indexOf(new PageRow("Poids brut", "117.000 kg"));
        int net = page.rows().indexOf(new PageRow("Poids net", "103.400 kg"));
        assertThat(gross).isNotNegative().isLessThan(net);
        assertThat(mapped(site, page, "WEIGHT")).contains("103.400 kg");
    }

    @Test
    void readsASmegDishwasherAndOven() throws IOException {
        BrandSite site = catalog.sites("smeg").getFirst();
        ExtractedPage dishwasher = extract(site, "smeg-STL233CLH", "https://www.smeg.com/fr/produits/STL233CLH");
        ExtractedPage oven = extract(site, "smeg-SF6100VB3", "https://www.smeg.com/fr/produits/SF6100VB3");

        assertThat(site.category(dishwasher.category())).get().extracting(rule -> rule.vertical()).isEqualTo("dishwasher");
        assertThat(mapped(site, dishwasher, "WEIGHT")).contains("44.000 kg");
        assertThat(mapped(site, dishwasher, "PLACE_SETTINGS")).isPresent();
        // The tooltip inside a value is removed.
        assertThat(dishwasher.rows()).extracting(PageRow::value).noneMatch(value -> value.contains("data-toggle"));
        assertThat(site.category(oven.category())).get().extracting(rule -> rule.vertical()).isEqualTo("oven");
        assertThat(mapped(site, oven, "OVEN_CAPACITY")).isPresent();
        assertThat(oven.gtin()).matches("\\d{13}");
    }

    @Test
    void keepsNoTextOverTwoHundredCharacters() throws IOException {
        for (String brand : catalog.brands()) {
            BrandSite site = catalog.sites(brand).getFirst();
            String fixture = "bosch".equals(brand) ? "bosch-SMS25GI09F" : "smeg-STL233CLH";
            ExtractedPage page = extract(site, fixture, "https://example.invalid/" + fixture);
            assertThat(page.rows()).allMatch(row -> row.label().length() <= 200 && row.value().length() <= 200);
        }
    }

    private static Optional<String> mapped(BrandSite site, ExtractedPage page, String target) {
        return page.rows().stream().filter(row -> site.target(row.label()).filter(target::equals).isPresent())
                .map(PageRow::value).findFirst();
    }

    private ExtractedPage extract(BrandSite site, String fixture, String url) throws IOException {
        return extractor.extract(site, fixture(fixture + ".html"), url);
    }

    static String fixture(String name) throws IOException {
        try (InputStream in = PageExtractorTest.class.getResourceAsStream("/fixtures/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
