package fr.xephi.authme.premium.ipaccess;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Objects;

/** Matches a numeric IPv4 or IPv6 address or CIDR network without DNS lookups. */
public final class IpAddressMatcher {

    private final byte[] networkAddress;
    private final int prefixLength;

    private IpAddressMatcher(byte[] networkAddress, int prefixLength) {
        this.networkAddress = networkAddress.clone();
        this.prefixLength = prefixLength;
    }

    /**
     * Parses an IP literal or CIDR network.
     *
     * @param value numeric IP literal, optionally followed by a CIDR prefix
     * @return parsed matcher
     * @throws IllegalArgumentException if the input is not a valid numeric address or CIDR network
     */
    public static IpAddressMatcher parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("IP address must not be empty");
        }
        String[] parts = value.trim().split("/", -1);
        if (parts.length > 2 || parts[0].isBlank()) {
            throw new IllegalArgumentException("Invalid IP address or CIDR: " + value);
        }

        byte[] address = parseAddress(parts[0]);
        // Java represents IPv4-mapped IPv6 literals (for example ::ffff:192.0.2.1)
        // as four-byte Inet4Address instances. Normalize them to IPv4 deliberately,
        // while interpreting an explicitly supplied prefix in the original IPv6 space.
        boolean ipv4MappedIpv6 = parts[0].indexOf(':') >= 0 && address.length == 4;
        int maxPrefixLength = ipv4MappedIpv6 ? 128 : address.length * Byte.SIZE;
        int prefixLength = ipv4MappedIpv6 ? 32 : maxPrefixLength;
        if (parts.length == 2) {
            if (!parts[1].matches("[0-9]{1,3}")) {
                throw new IllegalArgumentException("Invalid CIDR prefix: " + value);
            }
            try {
                prefixLength = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid CIDR prefix: " + value, e);
            }
            if (prefixLength < 0 || prefixLength > maxPrefixLength
                || (ipv4MappedIpv6 && prefixLength < 96)) {
                throw new IllegalArgumentException("CIDR prefix out of range: " + value);
            }
            if (ipv4MappedIpv6) {
                prefixLength -= 96;
            }
        }

        maskNetworkAddress(address, prefixLength);
        return new IpAddressMatcher(address, prefixLength);
    }

    /**
     * Returns whether the supplied address belongs to this address or network.
     *
     * @param address address to check
     * @return true if the address matches
     */
    public boolean matches(InetAddress address) {
        if (address == null) {
            return false;
        }
        byte[] candidate = address.getAddress();
        if (candidate.length == 16 && networkAddress.length == 4 && isIpv4Mapped(candidate)) {
            candidate = Arrays.copyOfRange(candidate, 12, 16);
        }
        if (candidate.length != networkAddress.length) {
            return false;
        }

        int fullBytes = prefixLength / Byte.SIZE;
        for (int i = 0; i < fullBytes; i++) {
            if (candidate[i] != networkAddress[i]) {
                return false;
            }
        }

        int remainingBits = prefixLength % Byte.SIZE;
        if (remainingBits == 0) {
            return true;
        }
        int mask = (0xFF << (Byte.SIZE - remainingBits)) & 0xFF;
        return (candidate[fullBytes] & mask) == (networkAddress[fullBytes] & mask);
    }

    private static byte[] parseAddress(String value) {
        if (value.indexOf(':') >= 0) {
            if (!value.matches("[0-9a-fA-F:.]+")) {
                throw new IllegalArgumentException("Invalid IPv6 address: " + value);
            }
            try {
                byte[] address = InetAddress.getByName(value).getAddress();
                if (address.length != 16 && address.length != 4) {
                    throw new IllegalArgumentException("Invalid IPv6 address: " + value);
                }
                return address;
            } catch (UnknownHostException e) {
                throw new IllegalArgumentException("Invalid IPv6 address: " + value, e);
            }
        }

        String[] octets = value.split("\\.", -1);
        if (octets.length != 4) {
            throw new IllegalArgumentException("Invalid IPv4 address: " + value);
        }
        byte[] address = new byte[4];
        for (int i = 0; i < octets.length; i++) {
            if (!octets[i].matches("[0-9]{1,3}")) {
                throw new IllegalArgumentException("Invalid IPv4 address: " + value);
            }
            int octet = Integer.parseInt(octets[i]);
            if (octet > 255) {
                throw new IllegalArgumentException("Invalid IPv4 address: " + value);
            }
            address[i] = (byte) octet;
        }
        return address;
    }

    private static boolean isIpv4Mapped(byte[] address) {
        for (int i = 0; i < 10; i++) {
            if (address[i] != 0) {
                return false;
            }
        }
        return (address[10] & 0xFF) == 0xFF && (address[11] & 0xFF) == 0xFF;
    }

    private static void maskNetworkAddress(byte[] address, int prefixLength) {
        int fullBytes = prefixLength / Byte.SIZE;
        int remainingBits = prefixLength % Byte.SIZE;
        if (remainingBits > 0) {
            int mask = (0xFF << (Byte.SIZE - remainingBits)) & 0xFF;
            address[fullBytes] = (byte) (address[fullBytes] & mask);
            fullBytes++;
        }
        for (int i = fullBytes; i < address.length; i++) {
            address[i] = 0;
        }
    }

    /**
     * Returns a normalized representation of this address or network.
     *
     * @return canonical numeric address, with a CIDR suffix when it is not a single host
     */
    @Override
    public String toString() {
        String address;
        try {
            address = InetAddress.getByAddress(networkAddress).getHostAddress();
        } catch (UnknownHostException e) {
            throw new IllegalStateException("Unexpected IP address length", e);
        }
        return prefixLength == networkAddress.length * Byte.SIZE
            ? address : address + "/" + prefixLength;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof IpAddressMatcher)) {
            return false;
        }
        IpAddressMatcher that = (IpAddressMatcher) other;
        return prefixLength == that.prefixLength && java.util.Arrays.equals(networkAddress, that.networkAddress);
    }

    @Override
    public int hashCode() {
        return Objects.hash(java.util.Arrays.hashCode(networkAddress), prefixLength);
    }
}
