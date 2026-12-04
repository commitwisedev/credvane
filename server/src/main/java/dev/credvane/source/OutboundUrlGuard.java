package dev.credvane.source;

import io.micronaut.context.annotation.Value;
import jakarta.inject.Singleton;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

/**
 * Rejects outbound source URLs that point at the local machine or private networks, because base URLs are
 * organization supplied. Name resolution is checked at call time; a DNS answer that changes between this check and
 * the request is not defended against.
 */
@Singleton
public class OutboundUrlGuard {

    private final boolean allowPrivateHosts;

    public OutboundUrlGuard(@Value("${credvane.sources.allow-private-hosts:false}") boolean allowPrivateHosts) {
        this.allowPrivateHosts = allowPrivateHosts;
    }

    /** Whether private and local hosts are allowed (development and tests, or an on-premises setup). */
    public boolean allowsPrivateHosts() {
        return allowPrivateHosts;
    }

    /** @return the parsed URI, or throws {@link IllegalArgumentException} with a reason safe to show an admin */
    public URI check(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("not a valid URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equals("https") || scheme.equals("http"))) {
            throw new IllegalArgumentException("URL must use http or https");
        }
        if (uri.getHost() == null) {
            throw new IllegalArgumentException("URL has no host");
        }
        if (allowPrivateHosts) {
            return uri;
        }
        if (scheme.equals("http")) {
            throw new IllegalArgumentException("URL must use https");
        }
        refuseInternal(uri.getHost(), "URL points at a private or local address");
        return uri;
    }

    /**
     * Checks a bare host name for connections that are not HTTP (an SMTP server): the same rule as {@link #check}.
     *
     * @throws IllegalArgumentException with a reason safe to show an admin
     */
    public void checkHost(String host) {
        if (host == null || host.isBlank() || host.contains("/") || host.contains(" ")) {
            throw new IllegalArgumentException("not a valid host name");
        }
        if (!allowPrivateHosts) {
            refuseInternal(host, "the host is a private or local address");
        }
    }

    private static void refuseInternal(String host, String message) {
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isInternal(address)) {
                    throw new IllegalArgumentException(message);
                }
            }
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("host cannot be resolved");
        }
    }

    static boolean isInternal(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        // IPv6 unique local addresses, fc00::/7
        return b.length == 16 && (b[0] & 0xfe) == 0xfc;
    }
}
