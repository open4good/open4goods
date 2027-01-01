package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;

/**
 * Tests {@link FeedLineFingerprint} (GOU-5704, ADR 0030): what changes the fingerprint of a line, and what does not.
 */
class FeedLineFingerprintTest {

    @Test
    void theSameLineHasTheSameFingerprintWhateverTheOrderOfItsColumns() {
        long seed = FeedLineFingerprint.seed(datasource("https://shop.example/a"), false);
        FeedLineFingerprint.Line line = FeedLineFingerprint.of(seed, line("name", "a", "price", "10", "ean", "1"));

        assertThat(FeedLineFingerprint.of(seed, line("ean", "1", "name", "a", "price", "10")).fingerprint())
                .isEqualTo(line.fingerprint());
        assertThat(line.columns()).containsExactly("name", "price", "ean");
        assertThat(line.columnHashes()).hasSize(3).doesNotHaveDuplicates();
    }

    @Test
    void aValueAColumnNameOrAColumnMoreChangesTheFingerprint() {
        long seed = FeedLineFingerprint.seed(datasource("https://shop.example/a"), false);
        long line = FeedLineFingerprint.of(seed, line("name", "a", "price", "10")).fingerprint();

        assertThat(FeedLineFingerprint.of(seed, line("name", "a", "price", "11")).fingerprint()).isNotEqualTo(line);
        // A changed header
        assertThat(FeedLineFingerprint.of(seed, line("title", "a", "price", "10")).fingerprint()).isNotEqualTo(line);
        assertThat(FeedLineFingerprint.of(seed, line("name", "a", "price", "10", "stock", "")).fingerprint())
                .isNotEqualTo(line);
        // Two values swapped between two columns
        assertThat(FeedLineFingerprint.of(seed, line("name", "10", "price", "a")).fingerprint()).isNotEqualTo(line);
        // An empty value is not a missing column, and a null reads as empty
        Map<String, String> withNull = line("name", "a", "price", "10");
        withNull.put("stock", null);
        assertThat(FeedLineFingerprint.of(seed, withNull).fingerprint())
                .isEqualTo(FeedLineFingerprint.of(seed, line("name", "a", "price", "10", "stock", "")).fingerprint());
    }

    /** GOU-5707: the one place where a column of noise would leave the fingerprint; none does yet. */
    @Test
    void anIgnoredColumnDoesNotChangeTheFingerprintAndNoneIsIgnored() {
        assertThat(FeedLineFingerprint.IGNORED_COLUMNS).isEmpty();
        long line = FeedLineFingerprint.of(1, line("name", "a", "noise", "x"), FeedLineColumns.NONE,
                java.util.Set.of("noise")).fingerprint();

        assertThat(FeedLineFingerprint.of(1, line("name", "a", "noise", "y"), FeedLineColumns.NONE,
                java.util.Set.of("noise")).fingerprint()).isEqualTo(line);
        assertThat(FeedLineFingerprint.of(1, line("name", "b", "noise", "x"), FeedLineColumns.NONE,
                java.util.Set.of("noise")).fingerprint()).isNotEqualTo(line);
    }

    /** The URLs carry tokens that change, the import date changes at each import: neither changes the offers. */
    @Test
    void theSeedFollowsTheParsingOfTheFeedOnly() {
        DataSourceProperties datasource = datasource("https://shop.example/a?token=1");
        long seed = FeedLineFingerprint.seed(datasource, false);

        DataSourceProperties other = datasource("https://shop.example/a?token=2");
        other.setImportedAt(1_766_000_000_000L);
        assertThat(FeedLineFingerprint.seed(other, false)).isEqualTo(seed);
        assertThat(FeedLineFingerprint.configuration(datasource)).doesNotContain("token");

        assertThat(FeedLineFingerprint.seed(datasource, true)).isNotEqualTo(seed);
        DataSourceProperties otherCurrency = datasource("https://shop.example/a?token=1");
        otherCurrency.getCsvDatasource().setCurrency(org.open4goods.model.price.Currency.USD);
        assertThat(FeedLineFingerprint.seed(otherCurrency, false)).isNotEqualTo(seed);
        assertThat(FeedLineFingerprint.of(seed, line("name", "a")).fingerprint())
                .isNotEqualTo(FeedLineFingerprint.of(FeedLineFingerprint.seed(datasource, true), line("name", "a"))
                        .fingerprint());
    }

    /** GOU-5714: the kinds of the columns come from the CSV configuration and the default columns of the parsing. */
    @Test
    void theColumnsTakeTheKindTheConfigurationOrTheParsingGivesThem() {
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.setPrice(java.util.Set.of("Tarif Promo"));
        csv.setQuantityInStock("Qté");
        csv.setAffiliatedUrl("lien suivi");
        csv.setImage(java.util.Set.of("visuel"));
        FeedLineColumns columns = FeedLineColumns.of(csv);

        assertThat(columns.kind("tarif_promo")).isEqualTo(FeedLineColumns.Kind.PRICE);
        assertThat(columns.kind("search_price")).isEqualTo(FeedLineColumns.Kind.PRICE);
        assertThat(columns.kind("Qte")).isEqualTo(FeedLineColumns.Kind.STOCK);
        assertThat(columns.kind("availability")).isEqualTo(FeedLineColumns.Kind.STOCK);
        assertThat(columns.kind("pre_order")).isEqualTo(FeedLineColumns.Kind.STOCK);
        assertThat(columns.kind("Lien suivi")).isEqualTo(FeedLineColumns.Kind.URL);
        assertThat(columns.kind("aw_deep_link")).isEqualTo(FeedLineColumns.Kind.URL);
        assertThat(columns.kind("Last Updated")).isEqualTo(FeedLineColumns.Kind.DATE);
        assertThat(columns.kind("visuel")).isEqualTo(FeedLineColumns.Kind.IMAGE);
        assertThat(columns.kind("aw_image_url")).isEqualTo(FeedLineColumns.Kind.IMAGE);
        assertThat(columns.kind("product_name")).isEqualTo(FeedLineColumns.Kind.OTHER);
        assertThat(columns.kind("delivery_cost")).isEqualTo(FeedLineColumns.Kind.OTHER);
        assertThat(FeedLineColumns.NONE.kind("price")).isEqualTo(FeedLineColumns.Kind.OTHER);
        assertThat(FeedLineColumns.of(null).kind("price")).isEqualTo(FeedLineColumns.Kind.PRICE);
    }

    /** The kinds never change the fingerprint; an Awin image keeps a second hash, without its feedId. */
    @Test
    void theKindsKeepTheFingerprintAndAnAwinImageHasASecondHashWithoutItsFeedId() {
        long seed = FeedLineFingerprint.seed(datasource("https://shop.example/a"), false);
        Map<String, String> values = line("ean", "1", "price", "10", "aw_image_url", awinImage("a", 1), "image", "x.jpg");
        FeedLineFingerprint.Line typed = FeedLineFingerprint.of(seed, values, FeedLineColumns.of(null));
        FeedLineFingerprint.Line plain = FeedLineFingerprint.of(seed, values);

        assertThat(typed.fingerprint()).isEqualTo(plain.fingerprint());
        assertThat(typed.columnHashes()).containsExactly(plain.columnHashes());
        assertThat(typed.kinds()).containsExactly(FeedLineColumns.Kind.OTHER, FeedLineColumns.Kind.PRICE,
                FeedLineColumns.Kind.IMAGE, FeedLineColumns.Kind.IMAGE);
        assertThat(plain.awinImageHashes()).isNull();
        // Only the Awin address has a second hash
        assertThat(typed.awinImageHashes()[2]).isNotZero();
        assertThat(typed.awinImageHashes()[3]).isZero();

        FeedLineFingerprint.Line otherFeedId = FeedLineFingerprint.of(seed,
                line("ean", "1", "price", "10", "aw_image_url", awinImage("a", 2), "image", "x.jpg"),
                FeedLineColumns.of(null));
        assertThat(otherFeedId.columnHashes()[2]).isNotEqualTo(typed.columnHashes()[2]);
        assertThat(otherFeedId.awinImageHashes()[2]).isEqualTo(typed.awinImageHashes()[2]);
        FeedLineFingerprint.Line otherImage = FeedLineFingerprint.of(seed,
                line("ean", "1", "price", "10", "aw_image_url", awinImage("b", 1), "image", "x.jpg"),
                FeedLineColumns.of(null));
        assertThat(otherImage.awinImageHashes()[2]).isNotEqualTo(typed.awinImageHashes()[2]);
    }

    @Test
    void onlyTheValuesOfFeedIdAreRemovedFromAnAwinAddress() {
        assertThat(FeedLineColumns.withoutAwinFeedId("https://images2.productserve.com/?url=ssl%3Aa.jpg&feedId=123&k=ab"))
                .isEqualTo("https://images2.productserve.com/?url=ssl%3Aa.jpg&feedId=&k=ab");
        assertThat(FeedLineColumns.withoutAwinFeedId("https://images2.productserve.com/?feedId=9&amp;k=1|"
                + "https://images2.productserve.com/?url=b&amp;feedId=8"))
                .isEqualTo("https://images2.productserve.com/?feedId=&amp;k=1|https://images2.productserve.com/?url=b&amp;feedId=");
        // A parameter that only ends by feedId is kept
        assertThat(FeedLineColumns.withoutAwinFeedId("https://images2.productserve.com/?xfeedId=1"))
                .isEqualTo("https://images2.productserve.com/?xfeedId=1");
        assertThat(FeedLineColumns.withoutAwinFeedId("https://shop.example/a.jpg?feedId=1")).isNull();
        assertThat(FeedLineColumns.withoutAwinFeedId(null)).isNull();
    }

    private static String awinImage(String image, int feedId) {
        return "https://images2.productserve.com/?w=200&h=200&url=ssl%3Awww.shop.example%2F" + image + ".jpg&feedId="
                + feedId + "&k=0f1e2d";
    }

    private static Map<String, String> line(String... columns) {
        Map<String, String> line = new LinkedHashMap<>();
        for (int i = 0; i < columns.length; i += 2) {
            line.put(columns[i], columns[i + 1]);
        }
        return line;
    }

    private static DataSourceProperties datasource(String url) {
        DataSourceProperties datasource = new DataSourceProperties();
        datasource.setName("shop");
        datasource.setDatasourceConfigName("shop.yml");
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.getDatasourceUrls().add(url);
        datasource.setCsvDatasource(csv);
        return datasource;
    }
}
