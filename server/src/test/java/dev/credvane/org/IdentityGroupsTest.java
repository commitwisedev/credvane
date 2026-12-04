package dev.credvane.org;

import io.micronaut.security.authentication.Authentication;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where admin groups are read from in the sign-in token. */
class IdentityGroupsTest {

    @Test
    void rolesGroupsAndKeycloakRealmRolesAllCount() {
        Authentication auth = Authentication.build("a@example.com", List.of("from-roles"), Map.of(
                "email", "a@example.com",
                "groups", List.of("/credvane-admins", "plain"),
                "realm_access", Map.of("roles", List.of("realm-role"))));
        Set<String> groups = Identity.groups(auth);
        assertTrue(groups.containsAll(Set.of("from-roles", "/credvane-admins", "credvane-admins", "plain",
                "realm-role")), groups.toString());
    }

    /** Finding 2026-12-03/05: a subgroup named like the admin group, anywhere in the tree, must not count as it. */
    @Test
    void aNestedGroupCountsOnlyAsItsFullPath() {
        Set<String> groups = Identity.groups(Authentication.build("a", List.of(), Map.of(
                "groups", List.of("/contractors/credvane-admins", "/team-x/sub/credvane-admins"))));
        assertFalse(groups.contains("credvane-admins"), groups.toString());
        assertTrue(groups.contains("/contractors/credvane-admins"), groups.toString());
    }

    @Test
    void aTopLevelPathAndABareNameAreTheSameGroup() {
        assertEquals("credvane-admins", Identity.topLevelName("/credvane-admins"));
        assertEquals("credvane-admins", Identity.topLevelName("credvane-admins"));
        assertEquals("/team-x/credvane-admins", Identity.topLevelName("/team-x/credvane-admins"));
        assertEquals("/", Identity.topLevelName("/"));
    }

    @Test
    void aSingleGroupStringAndNoClaimsWork() {
        assertEquals(Set.of("solo"), Identity.groups(Authentication.build("a", List.of(), Map.of("groups", "solo"))));
        assertEquals(Set.of(), Identity.groups(Authentication.build("a", List.of(), Map.of())));
    }
}
