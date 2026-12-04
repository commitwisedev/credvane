package dev.credvane.secretstore;

/**
 * Connection settings for an OpenBao (Vault API compatible) KV v2 mount. Used for an organization's own external
 * OpenBao (its address and mount on the organization, its token from Credvane's platform store). Credvane's own
 * platform store is configured from the environment through {@link PlatformStoreFactory}, not from these.
 */
public record OpenBaoSettings(String uri, String token, String mount) {

    public boolean configured() {
        return uri != null && !uri.isBlank() && token != null && !token.isBlank();
    }
}
