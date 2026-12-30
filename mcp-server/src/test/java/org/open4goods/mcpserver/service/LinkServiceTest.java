package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;

/**
 * Public links and client channels.
 */
class LinkServiceTest {

    private final McpServerProperties properties = properties();
    private final LinkService links = new LinkService(new Editions(properties));

    @Test
    void offerLinkKeepsTheEncodedTokenVerbatim() {
        // front-api URL-encodes the token once; re-encoding "%" would make the /contrib/ redirect fail.
        assertThat(links.offerLink(Edition.FR_FR, "H4sIAAAA%2B%2Fabc%3D%3D", null, "claude"))
                .isEqualTo("https://nudger.fr/contrib/H4sIAAAA%2B%2Fabc%3D%3D?from=/mcp/claude");
    }

    @Test
    void offerLinkFallsBackOnTheContribPathOfFrontApi() {
        // What front-api actually sends today: no stored token, url = /contrib/<token> (mapAggregatedPrice).
        assertThat(links.offerLink(Edition.FR_FR, null, "/contrib/H4sI%2Bnew%3D", "chatgpt"))
                .isEqualTo("https://nudger.fr/contrib/H4sI%2Bnew%3D?from=/mcp/chatgpt");
        assertThat(links.offerLink(Edition.FR_FR, " ", "/contrib/abc?x=1", "claude"))
                .isEqualTo("https://nudger.fr/contrib/abc?x=1&from=/mcp/claude");
    }

    @Test
    void aRawMerchantUrlNeverBecomesALink() {
        assertThat(links.offerLink(Edition.FR_FR, null, "https://merchant.example/product/1", "claude")).isNull();
        assertThat(links.offerLink(Edition.FR_FR, null, "//merchant.example/contrib/x", "claude")).isNull();
        assertThat(links.offerLink(Edition.FR_FR, null, "/contrib/", "claude")).isNull();
        assertThat(links.offerLink(Edition.FR_FR, null, null, "claude")).isNull();
    }

    @Test
    void sitePathsAcceptBothSlugForms() {
        assertThat(links.productUrl(Edition.FR_FR, "/tv/samsung-x")).isEqualTo("https://nudger.fr/tv/samsung-x?utm_source=mcp&utm_medium=mcp");
        assertThat(links.categoryUrl(Edition.FR_FR, "televiseurs")).isEqualTo("https://nudger.fr/televiseurs?utm_source=mcp&utm_medium=mcp");
        assertThat(links.productUrl(Edition.FR_FR, null)).isNull();
        assertThat(links.categoryUrl(Edition.FR_FR, " ")).isNull();
    }

    @Test
    void visitTagsExtendAnExistingQuery() {
        assertThat(links.productUrl(Edition.FR_FR, "/tv/samsung-x?a=1"))
                .isEqualTo("https://nudger.fr/tv/samsung-x?a=1&utm_source=mcp&utm_medium=mcp");
        assertThat(links.categoryUrl(Edition.FR_FR, "televiseurs?a=1"))
                .isEqualTo("https://nudger.fr/televiseurs?a=1&utm_source=mcp&utm_medium=mcp");
    }

    @Test
    void theOtherPagesCarryNoVisitTag() {
        assertThat(links.methodologyUrl(Edition.FR_FR)).isEqualTo("https://nudger.fr/impact-score");
        assertThat(links.openDataUrl()).isEqualTo("https://nudger.fr/opendata");
        assertThat(links.contactUrl()).isEqualTo("https://nudger.fr/contact");
    }

    @Test
    void linksAreOnTheSiteOfTheEditionAndTheBudgetPagesOnTheFrenchOne() {
        properties.getEditionBaseUrls().put("fr-BE", "https://nudger.be/");
        LinkService belgian = new LinkService(new Editions(properties));

        assertThat(belgian.offerLink(Edition.FR_BE, "abc", null, "claude"))
                .isEqualTo("https://nudger.be/contrib/abc?from=/mcp/claude");
        assertThat(belgian.productUrl(Edition.FR_BE, "/tv/x")).startsWith("https://nudger.be/tv/x?");
        assertThat(belgian.offerLink(Edition.FR_FR, "abc", null, "claude")).startsWith("https://nudger.fr/contrib/");
        assertThat(belgian.openDataUrl()).isEqualTo("https://nudger.fr/opendata");
        assertThat(belgian.contactUrl()).isEqualTo("https://nudger.fr/contact");
    }

    @Test
    void anAddressOpensAnEditionAndAMistakeFailsTheStartup() {
        properties.getEditionBaseUrls().put("fr-BE", " ");
        assertThat(new Editions(properties).openTags()).containsExactly("fr-FR");
        properties.getEditionBaseUrls().put("fr-BE", "https://nudger.be");
        properties.getEditionBaseUrls().put("de-AT", "https://nudger.at");
        assertThat(new Editions(properties).openTags()).containsExactly("fr-FR", "fr-BE");

        for (Map.Entry<String, String> mistake : Map.of("fr-BE", "nudger.be", "fr-CH", "https://nudger.ch", "fr-FR",
                "https://nudger.fr").entrySet()) {
            McpServerProperties wrong = properties();
            wrong.getEditionBaseUrls().put(mistake.getKey(), mistake.getValue());
            assertThatThrownBy(() -> new Editions(wrong)).as("%s", mistake).isInstanceOf(IllegalStateException.class);
        }
        McpServerProperties withoutFrance = properties();
        withoutFrance.setSiteBaseUrl("");
        assertThatThrownBy(() -> new Editions(withoutFrance)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void onlyKnownClientsBecomeAChannel() {
        ClientChannelResolver resolver = new ClientChannelResolver(properties);

        assertThat(resolver.resolve(" Claude ")).isEqualTo("claude");
        assertThat(resolver.resolve("chatgpt")).isEqualTo("chatgpt");
        assertThat(resolver.resolve("../../admin")).isEqualTo(ClientChannelResolver.UNKNOWN_CLIENT);
        assertThat(resolver.resolve(null)).isEqualTo(ClientChannelResolver.UNKNOWN_CLIENT);
    }

    private static McpServerProperties properties() {
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr/");
        properties.setKnownClients(List.of("claude", "ChatGPT"));
        return properties;
    }
}
