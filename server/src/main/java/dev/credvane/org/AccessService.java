package dev.credvane.org;

import dev.credvane.common.CredvaneException;
import io.micronaut.core.annotation.Nullable;
import jakarta.inject.Singleton;

import java.util.UUID;

/** Decides whose credentials a principal may act on. */
@Singleton
public class AccessService {

    private final OrganizationUserRepository users;

    public AccessService(OrganizationUserRepository users) {
        this.users = users;
    }

    /**
     * The user a request acts for: the principal themselves, or, for organization admins, an identity.
     * Credvane gives admins no way to read a person's values: they can act as identities, never as people. This covers
     * Credvane's own roles only; whoever operates the secret store or runs Credvane can read values outside it (see
     * "Who can read values" in docs/guide/concepts.md, which also names the known gap through source settings).
     */
    public OrganizationUser subject(Principal principal, @Nullable UUID subjectId) {
        if (subjectId == null || subjectId.equals(principal.user().id())) {
            return principal.user();
        }
        principal.requireAdmin();
        OrganizationUser subject = users.findByIdAndOrganizationId(subjectId, principal.org().id())
                .orElseThrow(() -> CredvaneException.notFound("user"));
        if (!subject.isIdentity()) {
            throw CredvaneException.forbidden("admins can only act as identities");
        }
        return subject;
    }

    /** True if the principal may read and set values for the credential owner: the owner, or an admin for an identity. */
    public boolean canManageValues(Principal principal, OrganizationUser owner) {
        return owner.id().equals(principal.user().id()) || (principal.admin() && owner.isIdentity());
    }
}
