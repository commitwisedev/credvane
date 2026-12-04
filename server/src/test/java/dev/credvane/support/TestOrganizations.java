package dev.credvane.support;

import dev.credvane.org.Identity;
import dev.credvane.org.Organization;
import dev.credvane.org.OrganizationService;
import dev.credvane.org.OrganizationUser;
import dev.credvane.org.OrganizationUserRepository;
import dev.credvane.org.UserStatus;
import dev.credvane.org.UserType;
import jakarta.inject.Singleton;

import java.time.Instant;
import java.util.UUID;

/** Test classpath only: an organization of a test's own, so tests do not see each other's data. */
@Singleton
public class TestOrganizations {

    private final OrganizationService organizations;
    private final OrganizationUserRepository users;

    public TestOrganizations(OrganizationService organizations, OrganizationUserRepository users) {
        this.organizations = organizations;
        this.users = users;
    }

    /** A new organization with this person as its admin. Select it with {@link TestOrganizationResolver#HEADER}. */
    public Organization withAdmin(String email) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Organization org = organizations.create("Org " + suffix, "o" + suffix, null, null);
        users.save(new OrganizationUser(UUID.randomUUID(), org.id(), "Admin " + email, Identity.normalize(email), UserType.PERSON,
                UserStatus.ACTIVE, true, Instant.now()));
        return org;
    }
}
