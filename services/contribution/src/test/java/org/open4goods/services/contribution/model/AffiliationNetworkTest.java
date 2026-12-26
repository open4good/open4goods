package org.open4goods.services.contribution.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests {@link AffiliationNetwork}: network deduced from the target host, and {@link AffiliationClick#of} keeping
 * only the host of the target URL.
 */
class AffiliationNetworkTest {

    @ParameterizedTest
    @CsvSource({
            "https://www.awin1.com/cread.php?awinmid=1&awinaffid=2&ued=https%3A%2F%2Fshop.example, awin",
            "https://awin1.com/pclick.php?p=1, awin",
            "HTTPS://WWW.AWIN1.COM./cread.php, awin",
            "https://track.effiliation.com/servlet/effi.redir?id_compteur=1, effiliation",
            "https://effiliation.com/x, effiliation",
            "https://track.effinity.fr/r?x=1, effiliation",
            "https://action.metaffiliation.com/trk.php?mclic=P1&redir=https%3A%2F%2Fx, kwanko",
            "https://www.kwanko.com/x, kwanko",
            "https://tc.tradetracker.net/?c=1&m=2&a=3&u=https%3A%2F%2Fx, tradetracker",
            "https://clk.tradetracker.com/x, tradetracker",
            "https://partner.aosom.fr/c?c=1&m=2&a=3&u=https%3A%2F%2Fx, tradetracker",
            "https://partner.aosom.fr/c?u=x&a=3&m=2&c=1#frag, tradetracker",
            "https://qby.mda-electromenager.com/?P5122F758B41F15S1UC41363f080465V4, kwanko",
            "https://qby.mda-electromenager.com/?mclic=P41E6F58B41F21BS1UD4128bd0361328V4, kwanko",
            "https://www.mda-electromenager.com/lave-linge.html, other",
            "https://www.mda-electromenager.com/p?mclic=abc, other",
            "https://www.mda-electromenager.com/p?P5122F758B41F15S1UC41363f080465V4&x=1, other",
            "https://www.darty.com/p?c=abc, other",
            "https://www.darty.com/p?c=1&m=2&a=3, other",
            "https://www.darty.com/p?c=1&m=x&a=3&u=y, other",
            "https://www.darty.com/p?c=1&m=2&a=3#u=y, other",
            "https://www.materiel.net?a_aid=0a1b2c3d4e5f6, materielnet",
            "https://www.materiel.net/produit/202312010001.html?a_aid=0a1b2c3d4e5f6&data1=abc, materielnet",
            "https://www.materiel.net/produit/202312010001.html?utm_source=x&a_aid=1#top, materielnet",
            "https://www.materiel.net/produit/202312010001.html#a_aid=0a1b2c3d4e5f6&a_bid=1, materielnet",
            "https://materiel.net/p?a_aid=1, materielnet",
            "https://www.materiel.net/produit/202312010001.html, other",
            "https://www.materiel.net/produit/202312010001.html?a_aid=, other",
            "https://www.materiel.net/p?a_bid=1, other",
            "https://www.materiel.net.evil.example/p?a_aid=1, other",
            "https://www.notmateriel.net/p?a_aid=1, other",
            "https://www.ldlc.com/fiche/PB0001.html?a_aid=1, other",
            "https://amazon.fr/dp/B000, amazon",
            "https://www.amazon.fr/s?k=3700000000000&tag=nudger-21, amazon",
            "https://www.amazon.de/s?k=3700000000000&tag=x-21, amazon",
            "https://www.amazon.com.be/s?k=3700000000000&tag=x-21, amazon",
            "https://amzn.to/3abc, amazon",
            "https://amzn.eu/d/abc, amazon",
            "https://amazon.fr.evil.com/s?k=1, other",
            "https://www.amazon.com/s?k=1, other",
            "https://notamazon.fr/x, other",
            "https://notkwanko.com/x, other",
            "https://www.darty.com/nav/achat/123.html, other",
            "https://awin1.com.evil.example/cread.php, other",
            "https://notawin1.com/cread.php, other",
            "https://www.example.com/?u=https://www.awin1.com/, other",
            "https://user@www.awin1.com:443/x, awin",
            "https://www.awin1.com:8443?awinmid=1, awin",
            "https://user:pw@evil.example@track.effinity.fr/r, effiliation",
            "https://www.awin1.com.evil.example:443/x, other",
    })
    void fromUrl_deducesTheNetworkFromTheHost(String url, String expected) {
        assertThat(AffiliationNetwork.fromUrl(url).key()).isEqualTo(expected);
    }

    /** Merchant URLs that {@link java.net.URI} rejects (GOU-1185) keep their network. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "https://www.awin1.com/cread.php?awinmid=1&p=https://m.fr/a b|c; awin; www.awin1.com",
            "https://www.awin1.com/cread.php?awinmid=1&ued=https://m.fr/{x}?q=50%-off#top#2; awin; www.awin1.com",
            "https://track.effiliation.com/servlet/effi.redir?id_compteur=1&url=https://www.carrefour.fr/p/jeu de société|v2; effiliation; track.effiliation.com",
            "https://www.darty.com/p/promo 50%|x; other; www.darty.com",
    })
    void fromUrl_readsTheHostOfUrlsWithIllegalCharacters(String url, String expected, String host) {
        assertThat(AffiliationNetwork.fromUrl(url).key()).isEqualTo(expected);
        assertThat(AffiliationNetwork.hostOf(url)).isEqualTo(host);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "not a url", "http://", "/relative/path", "https://exa mple.com/", "https://:443/x",
            "https://www.awin1.com:abc/x", "://www.awin1.com/x", "1https://www.awin1.com/x"})
    void fromUrl_isOtherWithoutReadableHost(String url) {
        assertThat(AffiliationNetwork.fromUrl(url)).isEqualTo(AffiliationNetwork.OTHER);
        assertThat(AffiliationNetwork.hostOf(url)).isNull();
    }

    @Test
    void fromHost_matchesSubDomainsOnly() {
        assertThat(AffiliationNetwork.fromHost("a.b.awin1.com")).isEqualTo(AffiliationNetwork.AWIN);
        assertThat(AffiliationNetwork.fromHost("xawin1.com")).isEqualTo(AffiliationNetwork.OTHER);
        assertThat(AffiliationNetwork.fromHost(null)).isEqualTo(AffiliationNetwork.OTHER);
        // The Materiel.net affiliate id is a parameter: the host alone is a direct link.
        assertThat(AffiliationNetwork.fromHost("www.materiel.net")).isEqualTo(AffiliationNetwork.OTHER);
    }

    @Test
    void click_keepsOnlyTheHostAndTheDeducedNetwork() {
        AffiliationClick click = AffiliationClick.of("darty.com",
                "https://www.awin1.com/cread.php?awinmid=1&clickref=secret", "0123456789012", "/fours/foo", 42L);

        assertThat(click.getId()).isNotBlank();
        assertThat(click.getTs()).isEqualTo(42L);
        assertThat(click.getNetwork()).isEqualTo("awin");
        assertThat(click.getTargetHost()).isEqualTo("www.awin1.com");
        assertThat(click.getMerchant()).isEqualTo("darty.com");
        assertThat(click.getGtin()).isEqualTo("0123456789012");
        assertThat(click.getOriginPath()).isEqualTo("/fours/foo");
    }
}
