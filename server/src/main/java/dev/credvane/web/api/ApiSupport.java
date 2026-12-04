package dev.credvane.web.api;

import dev.credvane.auth.PrincipalResolver;
import dev.credvane.org.AccessService;
import dev.credvane.org.OrganizationUser;
import dev.credvane.org.Principal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.http.HttpRequest;
import io.micronaut.security.authentication.Authentication;
import jakarta.inject.Singleton;

import java.util.UUID;

/** Shared plumbing for the browser API controllers. */
@Singleton
public class ApiSupport {

    private final PrincipalResolver principals;
    private final AccessService access;

    public ApiSupport(PrincipalResolver principals, AccessService access) {
        this.principals = principals;
        this.access = access;
    }

    public Principal principal(HttpRequest<?> request, Authentication authentication) {
        return principals.resolve(request, authentication);
    }

    /** The user a call acts for: the person, or an identity when an admin passes {@code as}. */
    public OrganizationUser subject(Principal principal, @Nullable String as) {
        return access.subject(principal, parse(as));
    }

    public static UUID parse(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw dev.credvane.common.CredvaneException.invalid("not a valid id");
        }
    }
}
