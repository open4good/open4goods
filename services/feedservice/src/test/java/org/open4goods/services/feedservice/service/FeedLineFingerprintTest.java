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
