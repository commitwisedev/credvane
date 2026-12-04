package dev.credvane.credential;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.data.annotation.Id;
import io.micronaut.data.annotation.MappedEntity;

import java.time.Instant;
import java.util.UUID;

@MappedEntity("credential")
public record Credential(
        @Id UUID id,
        UUID organizationId,
        UUID userId,
        UUID specId,
        @Nullable String valueReference,
        CredentialState state,
        @Nullable String stateReason,
        @Nullable Verification verification,
        @Nullable String sourceSubject,
        @Nullable Instant expiry,
        @Nullable Instant lastValidatedAt,
        @Nullable String sourceRevocation,
        Instant createdAt,
        Instant updatedAt,
        /** Keyed fingerprint of the value (see FingerprintService); kept after the value is deleted. */
        @Nullable String valueFingerprint,
        /** The source destination the value may be sent to ({@link dev.credvane.source.SourceDestination}). */
        @Nullable String destination) {

    public static Credential pending(UUID id, UUID organizationId, UUID userId, UUID specId, String valueReference,
                                     @Nullable String valueFingerprint, String destination,
                                     Instant now) {
        return new Credential(id, organizationId, userId, specId, valueReference, CredentialState.PENDING, null,
                null, null, null, null, null, now, now, valueFingerprint, destination);
    }

    public Credential validated(CredentialState newState, @Nullable String reason, @Nullable Verification verification,
                                @Nullable String subject, @Nullable Instant newExpiry, Instant now) {
        return new Credential(id, organizationId, userId, specId, valueReference, newState, reason, verification,
                subject != null ? subject : sourceSubject, newExpiry != null ? newExpiry : expiry, now,
                sourceRevocation, createdAt, now, valueFingerprint, destination);
    }

    /** Drops the value reference: used when the value has been deleted from the secret store. */
    public Credential withoutValue(CredentialState newState, @Nullable String reason, @Nullable String revocation,
                                   Instant now) {
        return new Credential(id, organizationId, userId, specId, null, newState, reason, verification,
                sourceSubject, expiry, lastValidatedAt, revocation, createdAt, now, valueFingerprint, destination);
    }

    public Credential withFingerprint(String fingerprint) {
        return new Credential(id, organizationId, userId, specId, valueReference, state, stateReason, verification,
                sourceSubject, expiry, lastValidatedAt, sourceRevocation, createdAt, updatedAt, fingerprint, destination);
    }

    public Credential withState(CredentialState newState, @Nullable String reason, @Nullable String revocation,
                                Instant now) {
        return new Credential(id, organizationId, userId, specId, valueReference, newState, reason, verification,
                sourceSubject, expiry, lastValidatedAt, revocation, createdAt, now, valueFingerprint, destination);
    }

    /** Pins the value to a source destination: Credvane sends it only there. */
    public Credential withDestination(String newDestination) {
        return new Credential(id, organizationId, userId, specId, valueReference, state, stateReason, verification,
                sourceSubject, expiry, lastValidatedAt, sourceRevocation, createdAt, updatedAt, valueFingerprint,
                newDestination);
    }
}
