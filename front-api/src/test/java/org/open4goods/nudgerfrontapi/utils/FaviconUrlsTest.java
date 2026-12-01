package org.open4goods.nudgerfrontapi.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * GOU-3377: the favicon proxy URL is built from a domain only, never from a merchant name.
 */
class FaviconUrlsTest {

    @ParameterizedTest
    @CsvSource({
            "https://www.boulanger.com/ref/1234567, /api/favicon?url=https://www.boulanger.com",
            "boulanger.com, /api/favicon?url=https://boulanger.com",
            "HTTPS://WWW.Darty.COM:443/, /api/favicon?url=https://www.darty.com",
            "http://shop.example.com:80/x, /api/favicon?url=http://shop.example.com",
            "https://shop.example.com:8443/x, /api/favicon?url=https://shop.example.com:8443"
    })
    void buildsTheProxyUrlFromTheRootOfTheDomain(String url, String expected) {
        assertThat(FaviconUrls.forUrl(url)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "Boulanger", "Villatech", "https://Boulanger:0", "https://Villatech:0",
            "https://boulanger.com:0", "Carrefour - marketplace", "ftp://boulanger.com", "https://boulanger.com."})
    void returnsNullWithoutAValidDomain(String url) {
        assertThat(FaviconUrls.forUrl(url)).isNull();
    }
}
