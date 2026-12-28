package org.open4goods.mcpserver.config;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Pattern;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Finds the client address of a request without trusting headers a client can forge.
 *
 * <p>The JVM listens on the loopback only, behind Caddy, which overwrites {@code X-Real-Ip} with
 * the address of its peer. That peer is either the client itself or a Cloudflare edge, which sets
 * {@code CF-Connecting-IP}. So:</p>
 * <ol>
 * <li>the socket peer is the starting point ({@code server.forward-headers-strategy: none}, so
 * {@code X-Forwarded-For} is never read);</li>
 * <li>a loopback peer is Caddy: its {@code X-Real-Ip} replaces it;</li>
 * <li>a peer inside {@code mcp.rate-limit.cloudflare-ranges} is Cloudflare: its
 * {@code CF-Connecting-IP} is the client.</li>
 * </ol>
 * <p>A header is only read when it is an IP literal, so no value triggers a DNS lookup.</p>
 */
@Component
public class ClientIpResolver {

    static final String REAL_IP_HEADER = "X-Real-Ip";
    static final String CLOUDFLARE_IP_HEADER = "CF-Connecting-IP";

    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");

    private final List<Cidr> cloudflareRanges;

    /**
     * @param properties server settings ({@code mcp.rate-limit.cloudflare-ranges})
     */
    public ClientIpResolver(McpServerProperties properties) {
        this.cloudflareRanges = properties.getRateLimit().getCloudflareRanges().stream().map(Cidr::parse).toList();
    }

    /**
     * @param request current request
     * @return the client address used as rate limit key
     */
    public String clientIp(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        InetAddress peerAddress = literal(peer);
        if (peerAddress != null && peerAddress.isLoopbackAddress()) {
            InetAddress realIp = literal(request.getHeader(REAL_IP_HEADER));
            if (realIp != null) {
                peer = realIp.getHostAddress();
                peerAddress = realIp;
            }
        }
        if (peerAddress != null && isCloudflare(peerAddress)) {
            InetAddress client = literal(request.getHeader(CLOUDFLARE_IP_HEADER));
            if (client != null) {
                return client.getHostAddress();
            }
        }
        return peer;
    }

    private boolean isCloudflare(InetAddress address) {
        return cloudflareRanges.stream().anyMatch(range -> range.contains(address));
    }

    /**
     * @param value a header or socket value
     * @return the address when the value is an IPv4 or IPv6 literal, {@code null} otherwise
     */
    static InetAddress literal(String value) {
        if (value == null) {
            return null;
        }
        String candidate = value.trim();
        if (candidate.length() > 45 || !(IPV4.matcher(candidate).matches() || IPV6.matcher(candidate).matches())) {
            return null;
        }
        try {
            // A dotted quad or a value holding ':' is parsed as a literal, never resolved.
            return InetAddress.getByName(candidate);
        }
        catch (UnknownHostException exception) {
            return null;
        }
    }

    /** An address range in CIDR notation. */
    record Cidr(byte[] network, int prefix) {

        static Cidr parse(String cidr) {
            String[] parts = cidr.trim().split("/");
            InetAddress address = parts.length == 2 ? literal(parts[0]) : null;
            if (address == null) {
                throw new IllegalArgumentException("Invalid CIDR range: " + cidr);
            }
            int prefix = Integer.parseInt(parts[1]);
            if (prefix < 0 || prefix > address.getAddress().length * 8) {
                throw new IllegalArgumentException("Invalid CIDR prefix: " + cidr);
            }
            return new Cidr(address.getAddress(), prefix);
        }

        boolean contains(InetAddress address) {
            byte[] bytes = address.getAddress();
            if (bytes.length != network.length) {
                return false;
            }
            int fullBytes = prefix / 8;
            for (int i = 0; i < fullBytes; i++) {
                if (bytes[i] != network[i]) {
                    return false;
                }
            }
            int remainingBits = prefix % 8;
            if (remainingBits == 0) {
                return true;
            }
            int mask = (0xFF << (8 - remainingBits)) & 0xFF;
            return (bytes[fullBytes] & mask) == (network[fullBytes] & mask);
        }
    }
}
