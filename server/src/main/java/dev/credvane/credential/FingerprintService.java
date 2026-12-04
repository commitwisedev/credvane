package dev.credvane.credential;

import dev.credvane.secretstore.PlatformSecrets;
import dev.credvane.secretstore.SecretValue;
import io.micronaut.core.annotation.Nullable;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Keyed fingerprints of credential values: HMAC-SHA256 with a random key kept in Credvane's own secret store, never
 * in the database. A leaked value can then be traced to its credential, while the database alone cannot be used to
 * test guesses. The key is created on first use.
 */
@Singleton
public class FingerprintService {

    private static final Logger LOG = LoggerFactory.getLogger(FingerprintService.class);
    static final String KEY_PATH = "credvane/value-fingerprint-key";

    private final PlatformSecrets platform;
    private volatile byte[] key;

    public FingerprintService(PlatformSecrets platform) {
        this.platform = platform;
    }

    /** The fingerprint of a value (surrounding whitespace ignored), or null if the key cannot be had right now. */
    @Nullable
    public String fingerprint(SecretValue value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.reveal().strip().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | RuntimeException e) {
            LOG.warn("could not fingerprint a credential value: {}", e.getMessage());
            return null;
        }
    }

    private byte[] key() {
        byte[] k = key;
        if (k != null) {
            return k;
        }
        synchronized (this) {
            if (key == null) {
                Optional<SecretValue> stored = platform.get(KEY_PATH);
                if (stored.isEmpty()) {
                    byte[] fresh = new byte[32];
                    new SecureRandom().nextBytes(fresh);
                    platform.put(KEY_PATH, SecretValue.of(Base64.getEncoder().encodeToString(fresh)));
                    // Read back what is stored, in case another instance wrote its key at the same moment.
                    stored = platform.get(KEY_PATH);
                }
                key = Base64.getDecoder().decode(stored.orElseThrow().reveal());
            }
            return key;
        }
    }
}
