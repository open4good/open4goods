package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;

/**
 * Public links and client channels.
 */
class LinkServiceTest {

    private final McpServerProperties properties = properties();
    private final LinkService links = new LinkService(properties);

    @Test
    void offerLinkKeepsTheEncodedTokenVerbatim() {
        // front-api URL-encodes the token once; re-encoding "%" would make the /contrib/ redirect fail.
        assertThat(links.offerLink("H4sIAAAA%2B%2Fabc%3D%3D", null, "claude"))
                .isEqualTo("https://nudger.fr/contrib/H4sIAAAA%2B%2Fabc%3D%3D?from=/mcp/claude");
    }

    @Test
    void offerLinkFallsBackOnTheContribPathOfFrontApi() {
        // What front-api actually sends today: no stored token, url = /contrib/<token> (mapAggregatedPrice).
        assertThat(links.offerLink(null, "/contrib/H4sI%2Bnew%3D", "chatgpt"))
                .isEqualTo("https://nudger.fr/contrib/H4sI%2Bnew%3D?from=/mcp/chatgpt");
        assertThat(links.offerLink(" ", "/contrib/abc?x=1", "claude"))
                .isEqualTo("https://nudger.fr/contrib/abc?x=1&from=/mcp/claude");
    }

    @Test
    void aRawMerchantUrlNeverBecomesALink() {
        assertThat(links.offerLink(null, "https://merchant.example/product/1", "claude")).isNull();
        assertThat(links.offerLink(null, "//merchant.example/contrib/x", "claude")).isNull();
        assertThat(links.offerLink(null, "/contrib/", "claude")).isNull();
        assertThat(links.offerLink(null, null, "claude")).isNull();
    }

    @Test
    void sitePathsAcceptBothSlugForms() {
        assertThat(links.productUrl("/tv/samsung-x")).isEqualTo("https://nudger.fr/tv/samsung-x?utm_source=mcp&utm_medium=mcp");
        assertThat(links.categoryUrl("televiseurs")).isEqualTo("https://nudger.fr/televiseurs?utm_source=mcp&utm_medium=mcp");
        assertThat(links.productUrl(null)).isNull();
        assertThat(links.categoryUrl(" ")).isNull();
    }

    @Test
    void visitTagsExtendAnExistingQuery() {
        assertThat(links.productUrl("/tv/samsung-x?a=1"))
                .isEqualTo("https://nudger.fr/tv/samsung-x?a=1&utm_source=mcp&utm_medium=mcp");
        assertThat(links.categoryUrl("televiseurs?a=1"))
                .isEqualTo("https://nudger.fr/televiseurs?a=1&utm_source=mcp&utm_medium=mcp");
    }

    @Test
    void theOtherPagesCarryNoVisitTag() {
        assertThat(links.methodologyUrl()).isEqualTo("https://nudger.fr/impact-score");
        assertThat(links.openDataUrl()).isEqualTo("https://nudger.fr/opendata");
        assertThat(links.contactUrl()).isEqualTo("https://nudger.fr/contact");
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
