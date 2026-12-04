package dev.credvane.org;

import dev.credvane.common.CredvaneException;

/** The authenticated person making a request, within their organization. */
public record Principal(Organization org, OrganizationUser user, boolean admin) {

    public void requireAdmin() {
        if (!admin) {
            throw CredvaneException.forbidden("organization admin required");
        }
    }
}
