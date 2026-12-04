package dev.credvane.source;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Facts about a credential value as reported by the source. Adapters report; the core decides what they mean.
 *
 * @param grantedScopes empty when the source cannot say what the credential may do
 * @param sourceSubject the source account the credential belongs to, when it can be determined
 */
public record Inspection(Liveness liveness, Optional<Set<String>> grantedScopes, Optional<Instant> expiresAt,
                         Optional<String> sourceSubject, String note) {

    public static Inspection live(Optional<Set<String>> scopes, Optional<Instant> expiresAt,
                                  Optional<String> subject) {
        return new Inspection(Liveness.LIVE, scopes, expiresAt, subject, "");
    }

    public static Inspection dead(String note) {
        return new Inspection(Liveness.DEAD, Optional.empty(), Optional.empty(), Optional.empty(), note);
    }

    public static Inspection unknown(String note) {
        return new Inspection(Liveness.UNKNOWN, Optional.empty(), Optional.empty(), Optional.empty(), note);
    }
}
