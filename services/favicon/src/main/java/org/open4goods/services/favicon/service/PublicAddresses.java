package org.open4goods.services.favicon.service;

import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/** Tells public Internet addresses from the special-purpose ones (IANA registries, RFC 6890). */
final class PublicAddresses {

    private static final Block[] SPECIAL_IPV4 = blocks(
            "0.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", // this network, private
            "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", // CGNAT, loopback, link local
            "192.0.0.0/24", "192.88.99.0/24", "198.18.0.0/15", // protocol assignments, benchmarking
            "192.0.2.0/24", "198.51.100.0/24", "203.0.113.0/24", // documentation
            "224.0.0.0/4", "240.0.0.0/4"); // multicast, reserved and broadcast

    /** The only block of global unicast addresses: loopback, ULA, link local, multicast... are outside. */
    private static final Block GLOBAL_IPV6 = Block.of("2000::/3");

    /** Inside {@link #GLOBAL_IPV6}: protocol assignments (Teredo), documentation. */
    private static final Block[] SPECIAL_IPV6 = blocks("2001::/23", "2001:db8::/32", "3fff::/20");

    /** IPv6 addresses that carry an IPv4 address, which decides. */
    private static final Block NAT64 = Block.of("64:ff9b::/96");
    private static final Block SIX_TO_FOUR = Block.of("2002::/16");

    private PublicAddresses() {
    }

    /** Whether an address is public unicast; IPv4-mapped and IPv4-compatible IPv6 addresses are not. */
    static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            return !isIn(bytes, SPECIAL_IPV4);
        }
        if (NAT64.contains(bytes) || SIX_TO_FOUR.contains(bytes)) {
            int start = NAT64.contains(bytes) ? 12 : 2;
            return !isIn(Arrays.copyOfRange(bytes, start, start + 4), SPECIAL_IPV4);
        }
        return GLOBAL_IPV6.contains(bytes) && !isIn(bytes, SPECIAL_IPV6);
    }

    private static boolean isIn(byte[] address, Block[] blocks) {
        return Arrays.stream(blocks).anyMatch(block -> block.contains(address));
    }

    private static Block[] blocks(String... cidrs) {
        return Arrays.stream(cidrs).map(Block::of).toArray(Block[]::new);
    }

    /** A CIDR block; {@code prefix} holds its {@code length} leading bits. */
    private record Block(BigInteger prefix, int length) {

        static Block of(String cidr) {
            String[] parts = cidr.split("/");
            int length = Integer.parseInt(parts[1]);
            try {
                return new Block(leadingBits(InetAddress.getByName(parts[0]).getAddress(), length), length);
            } catch (UnknownHostException e) {
                throw new IllegalArgumentException(cidr, e);
            }
        }

        boolean contains(byte[] address) {
            return leadingBits(address, length).equals(prefix);
        }

        private static BigInteger leadingBits(byte[] address, int length) {
            return new BigInteger(1, address).shiftRight(address.length * 8 - length);
        }
    }
}
