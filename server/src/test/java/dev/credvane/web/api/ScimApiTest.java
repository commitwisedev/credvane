package dev.credvane.web.api;

import dev.credvane.job.JobRunner;
import dev.credvane.support.ApiTestSupport;
import dev.credvane.support.FakeSource;
import io.micronaut.context.annotation.Property;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SCIM provisioning as Okta and Entra send it: lookups, create, rename, deactivate (offboards) and reactivate. */
@MicronautTest(transactional = false)
@Property(name = "credvane.default-org.admins", value = "scim-admin@example.com")
class ScimApiTest extends ApiTestSupport {

    static final String ADMIN = "scim-admin@example.com";
    static final String SCIM_JSON = "application/scim+json";
    static FakeSource service;

    @Inject JobRunner jobs;

    @BeforeAll
    static void start() throws Exception {
        service = new FakeSource();
        service.accept("scim-key-1");
    }

    @AfterAll
    static void stop() {
        service.close();
    }

    String token() {
        return (String) json(post("/api/admin/settings/scim/token", Map.of(), ADMIN, null)).get("token");
    }

    MutableHttpRequest<?> scim(MutableHttpRequest<?> request, String token) {
        return request.bearerAuth(token).contentType(SCIM_JSON).accept(SCIM_JSON);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> scimJson(MutableHttpRequest<?> request) {
        return http.toBlocking().retrieve(request, Map.class);
    }

    Map<String, Object> userResource(String email) {
        return Map.of("schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:User"), "userName", email,
                "name", Map.of("givenName", "Pat", "familyName", "Leaver"),
                "emails", List.of(Map.of("value", email, "primary", true, "type", "work")), "active", true);
    }

    @Test
    void needsTheTokenAndAnswersInScimsErrorFormat() {
        HttpResponse<String> response = raw(HttpRequest.GET("/scim/v2/Users").accept(SCIM_JSON));
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatus());
        assertTrue(response.body().contains("urn:ietf:params:scim:api:messages:2.0:Error"));
        assertEquals(HttpStatus.UNAUTHORIZED, status(scim(HttpRequest.GET("/scim/v2/Users"), "scim_wrong")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void provisionsPeopleAndDeactivatingThemOffboards() {
        json(put("/api/admin/settings/secret-store", Map.of("mode", "MEMORY"), ADMIN, null));
        json(put("/api/admin/sources/apikey", Map.of("settings", Map.of("probeUrl", service.probeUrl())), ADMIN,
                null));
        String token = token();
        assertEquals(true, json(get("/api/admin/settings/scim", ADMIN, null)).get("configured"));
        Map<String, Object> config = scimJson(scim(HttpRequest.GET("/scim/v2/ServiceProviderConfig"), token));
        assertEquals(true, ((Map<?, ?>) config.get("patch")).get("supported"));

        // Okta looks the person up first, then creates them.
        String email = unique("pat") + "@example.com";
        Map<String, Object> none = scimJson(scim(HttpRequest.GET("/scim/v2/Users?filter="
                + java.net.URLEncoder.encode("userName eq \"" + email + "\"", java.nio.charset.StandardCharsets.UTF_8)),
                token));
        assertEquals(0, ((Number) none.get("totalResults")).intValue());
        HttpResponse<Map> created = http.toBlocking().exchange(scim(HttpRequest.POST("/scim/v2/Users",
                userResource(email)), token), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatus());
        String id = (String) created.body().get("id");
        assertEquals("Pat Leaver", created.body().get("displayName"));
        assertEquals(HttpStatus.CONFLICT, status(scim(HttpRequest.POST("/scim/v2/Users", userResource(email)),
                token)));
        Map<String, Object> found = scimJson(scim(HttpRequest.GET("/scim/v2/Users?filter="
                + java.net.URLEncoder.encode("userName eq \"" + email.toUpperCase() + "\"",
                java.nio.charset.StandardCharsets.UTF_8)), token));
        assertEquals(1, ((Number) found.get("totalResults")).intValue());

        // They work for a while: a credential.
        String spec = (String) json(post("/api/specs", Map.of("name", unique("Scim key "), "source", "apikey",
                "scopes", List.of(), "allowUnverified", true), ADMIN, null)).get("id");
        json(post("/api/credentials", Map.of("specId", spec, "value", "scim-key-1"), email, null));
        jobs.runDue();

        // A rename, then Okta deactivates them: that offboards them.
        scimJson(scim(HttpRequest.PATCH("/scim/v2/Users/" + id, Map.of("schemas",
                List.of("urn:ietf:params:scim:api:messages:2.0:PatchOp"), "Operations",
                List.of(Map.of("op", "replace", "path", "displayName", "value", "Pat L.")))), token));
        Map<String, Object> deactivated = scimJson(scim(HttpRequest.PATCH("/scim/v2/Users/" + id, Map.of(
                "schemas", List.of("urn:ietf:params:scim:api:messages:2.0:PatchOp"), "Operations",
                List.of(Map.of("op", "replace", "value", Map.of("active", false))))), token));
        assertEquals(false, deactivated.get("active"));
        assertEquals("Pat L.", deactivated.get("displayName"));
        assertEquals(HttpStatus.FORBIDDEN, status(get("/api/context", email, null)));
        List<Map<String, Object>> reports = jsonList(get("/api/admin/offboardings?user=" + id, ADMIN, null));
        assertEquals(1, reports.size());
        Map<String, Object> report = (Map<String, Object>) reports.get(0).get("report");
        assertEquals("Identity provider (SCIM)", report.get("startedByName"));
        assertEquals(1, ((List<?>) report.get("credentials")).size());

        // Reactivated: they can sign in again (their revoked credentials stay revoked).
        Map<String, Object> back = scimJson(scim(HttpRequest.PUT("/scim/v2/Users/" + id, userResource(email)), token));
        assertEquals(true, back.get("active"));
        assertEquals(HttpStatus.OK, status(get("/api/context", email, null)));

        // Entra deactivates with a path and the string "False".
        Map<String, Object> entra = scimJson(scim(HttpRequest.PATCH("/scim/v2/Users/" + id, Map.of("schemas",
                List.of("urn:ietf:params:scim:api:messages:2.0:PatchOp"), "Operations",
                List.of(Map.of("op", "Replace", "path", "active", "value", "False")))), token));
        assertEquals(false, entra.get("active"));
        assertEquals(2, jsonList(get("/api/admin/offboardings?user=" + id, ADMIN, null)).size());
    }

    @Test
    void deleteOffboardsAndKeepsThePersonInactive() {
        String token = token();
        String email = unique("gone") + "@example.com";
        String id = (String) scimJson(scim(HttpRequest.POST("/scim/v2/Users", userResource(email)), token)).get("id");
        assertEquals(HttpStatus.NO_CONTENT, status(scim(HttpRequest.DELETE("/scim/v2/Users/" + id), token)));
        assertEquals(false, scimJson(scim(HttpRequest.GET("/scim/v2/Users/" + id), token)).get("active"));
        assertEquals(HttpStatus.NOT_FOUND, status(scim(HttpRequest.GET("/scim/v2/Users/" + java.util.UUID.randomUUID()),
                token)));
    }

    @Test
    void aPutWithoutActiveKeepsThePersonDeactivatedAndAnUnreadableValueIsRefused() {
        String token = token();
        String email = unique("quiet") + "@example.com";
        String id = (String) scimJson(scim(HttpRequest.POST("/scim/v2/Users", userResource(email)), token)).get("id");
        assertEquals(HttpStatus.NO_CONTENT, status(scim(HttpRequest.DELETE("/scim/v2/Users/" + id), token)));

        // A profile sync that says nothing about active must not sign a leaver back in.
        Map<String, Object> body = new java.util.HashMap<>(userResource(email));
        body.remove("active");
        Map<String, Object> after = scimJson(scim(HttpRequest.PUT("/scim/v2/Users/" + id, body), token));
        assertEquals(false, after.get("active"));
        assertEquals(HttpStatus.FORBIDDEN, status(get("/api/context", email, null)));

        body.put("active", "maybe");
        assertEquals(HttpStatus.BAD_REQUEST, status(scim(HttpRequest.PUT("/scim/v2/Users/" + id, body), token)));
        assertEquals(false, scimJson(scim(HttpRequest.GET("/scim/v2/Users/" + id), token)).get("active"));

        // Only an explicit true reactivates.
        body.put("active", true);
        assertEquals(true, scimJson(scim(HttpRequest.PUT("/scim/v2/Users/" + id, body), token)).get("active"));
    }

    @Test
    void aDeactivatedPersonWhoWasNeverOffboardedIsOffboardedOnceAndNotAgain() {
        String token = token();
        String email = unique("late") + "@example.com";
        Map<String, Object> body = new java.util.HashMap<>(userResource(email));
        body.put("active", false);
        String id = (String) scimJson(scim(HttpRequest.POST("/scim/v2/Users", body), token)).get("id");
        assertEquals(0, jsonList(get("/api/admin/offboardings?user=" + id, ADMIN, null)).size(),
                "created inactive: deactivated, but no offboarding yet");

        // The identity provider asks again to deactivate (as it does when an earlier attempt failed): this runs it.
        assertEquals(HttpStatus.NO_CONTENT, status(scim(HttpRequest.DELETE("/scim/v2/Users/" + id), token)));
        assertEquals(1, jsonList(get("/api/admin/offboardings?user=" + id, ADMIN, null)).size());
        assertEquals(HttpStatus.NO_CONTENT, status(scim(HttpRequest.DELETE("/scim/v2/Users/" + id), token)));
        assertEquals(1, jsonList(get("/api/admin/offboardings?user=" + id, ADMIN, null)).size(),
                "once is enough");
    }

    @Test
    void unsupportedFiltersAndRevokedTokensAreRefused() {
        String token = token();
        HttpResponse<String> bad = raw(scim(HttpRequest.GET("/scim/v2/Users?filter="
                + java.net.URLEncoder.encode("title pr", java.nio.charset.StandardCharsets.UTF_8)), token));
        assertEquals(HttpStatus.BAD_REQUEST, bad.getStatus());
        assertTrue(bad.body().contains("invalidFilter"));

        String replaced = token();
        assertEquals(HttpStatus.UNAUTHORIZED, status(scim(HttpRequest.GET("/scim/v2/Users"), token)),
                "generating a new token replaces the old one");
        assertEquals(HttpStatus.NO_CONTENT, status(HttpRequest.DELETE("/api/admin/settings/scim/token")
                .header(dev.credvane.support.TestAuthenticationFetcher.HEADER, ADMIN)
                .header("X-Requested-With", "credvane")));
        assertEquals(HttpStatus.UNAUTHORIZED, status(scim(HttpRequest.GET("/scim/v2/Users"), replaced)));
    }
}
