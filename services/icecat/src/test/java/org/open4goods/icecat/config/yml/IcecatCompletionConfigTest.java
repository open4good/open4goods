package org.open4goods.icecat.config.yml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** GOU-4401: the Icecat language follows the market (ADR 0025), without a French fallback. */
class IcecatCompletionConfigTest {

    @Test
    void theFrenchMarketIsCalledInFrenchByDefault() {
        assertThat(new IcecatCompletionConfig().language()).isEqualTo("fr");
    }

    @Test
    void theLanguageIsTheOneOfTheMarket() {
        IcecatCompletionConfig config = new IcecatCompletionConfig();
        config.getLanguages().put("AT", " DE ");
        config.setMarket("AT");

        assertThat(config.language()).isEqualTo("de");
    }

    @Test
    void aMarketWithoutLanguageIsAnErrorNotFrench() {
        IcecatCompletionConfig config = new IcecatCompletionConfig();
        config.setMarket("AT");

        assertThatThrownBy(config::language).isInstanceOf(IllegalStateException.class).hasMessageContaining("AT");
    }

    @Test
    void aMalformedLanguageIsRefused() {
        IcecatCompletionConfig config = new IcecatCompletionConfig();
        config.getLanguages().put("FR", "fr&x=1");

        assertThatThrownBy(config::language).isInstanceOf(IllegalStateException.class);
    }
}
