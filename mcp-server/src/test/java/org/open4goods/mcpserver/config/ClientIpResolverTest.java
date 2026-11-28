package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Client address resolution behind Caddy and Cloudflare, including forged headers.
 */
class ClientIpResolverTest {

    private static final String CLOUDFLARE_EDGE = "172.70.1.2";
    private static final String CLIENT = "203.0.113.7";

    private final ClientIpResolver resolver = new ClientIpResolver(properties());

    @Test
    void cloudflareTrafficThroughCaddyIsKeyedByTheVisitor() {
        assertThat(resolver.clientIp(request("127.0.0.1", CLOUDFLARE_EDGE, CLIENT))).isEqualTo(CLIENT);
    }

    @Test
    void directTrafficThroughCaddyIsKeyedByItsPeer() {
        assertThat(resolver.clientIp(request("127.0.0.1", CLIENT, null))).isEqualTo(CLIENT);
    }

    @Test
    void aForgedCloudflareHeaderFromOutsideCloudflareIsIgnored() {
        // Caddy overwrites X-Real-Ip with its real peer: a direct client cannot pass for Cloudflare.
        assertThat(resolver.clientIp(request("127.0.0.1", CLIENT, "198.51.100.1"))).isEqualTo(CLIENT);
    }

    @Test
    void headersAreIgnoredWhenThePeerIsNotCaddy() {
        assertThat(resolver.clientIp(request(CLIENT, "10.0.0.1", "198.51.100.1"))).isEqualTo(CLIENT);
    }

    @Test
    void ipv6CloudflareEdgesAreRecognised() {
        assertThat(resolver.clientIp(request("127.0.0.1", "2606:4700:10::1", "2001:db8::42"))).isEqualTo("2001:db8:0:0:0:0:0:42");
    }

    @Test
    void onlyIpLiteralsAreRead() {
        assertThat(ClientIpResolver.literal("ab.cd")).isNull();
        assertThat(ClientIpResolver.literal("deadbeef")).isNull();
        assertThat(ClientIpResolver.literal("evil.example.com")).isNull();
        assertThat(ClientIpResolver.literal(" 192.0.2.1 ")).isNotNull();
        assertThat(resolver.clientIp(request("127.0.0.1", "not-an-ip", null))).isEqualTo("127.0.0.1");
    }

    @Test
    void rangesArePrefixExact() {
        ClientIpResolver.Cidr range = ClientIpResolver.Cidr.parse("172.64.0.0/13");

        assertThat(range.contains(ClientIpResolver.literal("172.71.255.255"))).isTrue();
        assertThat(range.contains(ClientIpResolver.literal("172.72.0.0"))).isFalse();
        assertThat(range.contains(ClientIpResolver.literal("2606:4700::1"))).isFalse();
        assertThatThrownBy(() -> ClientIpResolver.Cidr.parse("172.64.0.0/40")).isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest request(String peer, String realIp, String cloudflareIp) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setRemoteAddr(peer);
        if (realIp != null) {
            request.addHeader(ClientIpResolver.REAL_IP_HEADER, realIp);
        }
        if (cloudflareIp != null) {
            request.addHeader(ClientIpResolver.CLOUDFLARE_IP_HEADER, cloudflareIp);
        }
        return request;
    }

    private static McpServerProperties properties() {
        McpServerProperties properties = new McpServerProperties();
        properties.getRateLimit().setCloudflareRanges(List.of("172.64.0.0/13", "2606:4700::/32"));
        return properties;
    }
}
