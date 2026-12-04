package dev.credvane.web.api;

import io.micronaut.context.annotation.Property;
import dev.credvane.audit.AuditEntry;
import dev.credvane.audit.AuditService;
import dev.credvane.job.JobRunner;
import dev.credvane.org.Organization;
import dev.credvane.org.OrganizationRepository;
import dev.credvane.secretstore.PlatformSecrets;
import dev.credvane.support.ApiTestSupport;
import dev.credvane.support.FakeIssuer;
import dev.credvane.support.FakeOpenBao;
import dev.credvane.support.FakeSource;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings sections: secret store and exchange tokens. */
@MicronautTest(transactional = false)
class SettingsApiTest extends ApiTestSupport {

    static FakeSource source;

    @Inject PlatformSecrets platform;
    @Inject OrganizationRepository organizationRows;
    @Inject AuditService audit;
    @Inject JobRunner jobs;

    @BeforeAll
    static void start() throws Exception {
        source = new FakeSource();
        source.accept("api-key-1");
    }

    @AfterAll
    static void stop() {
        source.close();
    }

    record Fixture(Organization org, String admin) {
    }

    Fixture fixture() {
        String admin = unique("admin") + "@example.net";
        return new Fixture(organization(admin), admin);
    }

    String message(HttpResponse<String> response) {
        return response.body();
    }

    // ---- shape and access ----

    @Test
    void settingsHaveDefaults() {
        Fixture f = fixture();
        Map<String, Object> settings = json(get("/api/admin/settings", f.admin(), f.org().code()));

        Map<String, Object> store = section(settings, "secretStore");
        assertEquals("MANAGED", store.get("mode"));
        assertEquals(false, store.get("tokenSet"));
        assertEquals(false, store.get("locked"));
        assertTrue(((List<?>) store.get("availableModes")).containsAll(List.of("MANAGED", "bao", "vault")));

        Map<String, Object> tokens = section(settings, "tokens");
        assertEquals(720, ((Number) tokens.get("maxHours")).intValue());
        assertEquals(24, ((Number) tokens.get("defaultHours")).intValue());
    }

    @Test
    void onlyAdminsCanReadOrChangeSettings() {
        Fixture f = fixture();
        String member = unique("member") + "@example.net";
        json(post("/api/admin/users/person", Map.of("email", member, "admin", false), f.admin(), f.org().code()));

        String code = f.org().code();
        assertEquals(HttpStatus.FORBIDDEN, status(get("/api/admin/settings", member, code)));
        assertEquals(HttpStatus.FORBIDDEN,
                status(put("/api/admin/settings/secret-store", Map.of("mode", "MEMORY"), member, code)));
        assertEquals(HttpStatus.FORBIDDEN,
                status(put("/api/admin/settings/tokens", Map.of("maxHours", 5, "defaultHours", 1), member, code)));
        assertEquals(HttpStatus.UNAUTHORIZED, status(get("/api/admin/settings", null, code)));
    }

    // ---- secret store ----

    Map<String, Object> external(Fixture f, FakeOpenBao bao, String token, String mount) {
        Map<String, Object> body = new HashMap<>();
        body.put("mode", "EXTERNAL");
        body.put("uri", bao.uri());
        body.put("mount", mount);
        body.put("token", token);
        return json(put("/api/admin/settings/secret-store", body, f.admin(), f.org().code()));
    }

    @Test
    void anExternalOpenBaoIsCheckedThenSavedWithItsTokenInCredvanesOpenBao() throws Exception {
        try (FakeOpenBao bao = new FakeOpenBao("bao-token")) {
            Fixture f = fixture();
            Map<String, Object> saved = external(f, bao, "bao-token", "kv");

            Map<String, Object> store = section(saved, "secretStore");
            assertEquals("EXTERNAL", store.get("mode"));
            assertEquals(bao.uri(), store.get("uri"));
            assertEquals("kv", store.get("mount"));
            assertEquals(true, store.get("tokenSet"));
            assertFalse(saved.toString().contains("bao-token"), "the token is never returned");
            assertEquals(0, bao.count(), "the connection check cleans up after itself");

            Organization row = organizationRows.findById(f.org().id()).orElseThrow();
            String ref = "orgs/" + f.org().id() + "/config/secret-store-token";
            assertEquals(ref, row.secretStoreConfigRef());
            assertEquals("bao-token", platform.get(ref).orElseThrow().reveal());
            assertEquals(bao.uri(), row.secretStoreUri());
            assertFalse(row.toString().contains("bao-token"));
        }
    }

    @Test
    void credentialValuesGoToTheExternalOpenBaoAndComeBack() throws Exception {
        try (FakeOpenBao bao = new FakeOpenBao("bao-token")) {
            Fixture f = fixture();
            String code = f.org().code();
            external(f, bao, "bao-token", "kv");
            json(put("/api/admin/sources/apikey", Map.of("settings", Map.of("probeUrl", source.probeUrl())),
                    f.admin(), code));
            Map<String, Object> spec = json(post("/api/specs", Map.of("name", "deploy-key", "source", "apikey",
                    "allowUnverified", true), f.admin(), code));

            Map<String, Object> credential = json(post("/api/credentials", Map.of("specId", spec.get("id"),
                    "value", "api-key-1"), f.admin(), code));
            String id = (String) credential.get("id");
            assertEquals("api-key-1", bao.value("kv/credentials/" + id), "the value is in the organization's OpenBao");

            jobs.runDue();
            assertEquals("ACTIVE", json(get("/api/credentials/" + id, f.admin(), code)).get("state"));
            assertEquals("api-key-1", json(post("/api/credentials/" + id + "/reveal", Map.of(), f.admin(), code))
                    .get("value"));
        }
    }

    @Test
    void aWrongTokenAnUnreachableServerAndAMissingTokenAreRefusedWithoutChangingAnything() throws Exception {
        try (FakeOpenBao bao = new FakeOpenBao("right-token")) {
            Fixture f = fixture();
            String code = f.org().code();

            HttpResponse<String> wrong = raw(put("/api/admin/settings/secret-store", Map.of("mode", "EXTERNAL",
                    "uri", bao.uri(), "token", "wrong-token"), f.admin(), code));
            assertEquals(HttpStatus.BAD_REQUEST, wrong.getStatus());
            assertTrue(message(wrong).contains("403"));

            HttpResponse<String> down = raw(put("/api/admin/settings/secret-store", Map.of("mode", "EXTERNAL",
                    "uri", "http://127.0.0.1:1", "token", "x"), f.admin(), code));
            assertEquals(HttpStatus.BAD_REQUEST, down.getStatus());
            assertTrue(message(down).contains("could not be reached"));

            HttpResponse<String> noToken = raw(put("/api/admin/settings/secret-store", Map.of("mode", "EXTERNAL",
                    "uri", bao.uri()), f.admin(), code));
            assertTrue(message(noToken).contains("access token is required"));

            HttpResponse<String> noUri = raw(put("/api/admin/settings/secret-store", Map.of("mode", "EXTERNAL",
                    "token", "x"), f.admin(), code));
            assertTrue(message(noUri).contains("address is required"));

            HttpResponse<String> badMount = raw(put("/api/admin/settings/secret-store", Map.of("mode", "EXTERNAL",
                    "uri", bao.uri(), "token", "right-token", "mount", "../etc"), f.admin(), code));
            assertEquals(HttpStatus.BAD_REQUEST, badMount.getStatus());

            Map<String, Object> store = section(json(get("/api/admin/settings", f.admin(), code)), "secretStore");
            assertEquals("MANAGED", store.get("mode"));
            assertNull(organizationRows.findById(f.org().id()).orElseThrow().secretStoreConfigRef());
        }
    }

    @Test
    void theStoredTokenIsKeptWhenOtherFieldsChange() throws Exception {
        try (FakeOpenBao bao = new FakeOpenBao("bao-token")) {
            Fixture f = fixture();
            external(f, bao, "bao-token", "kv");

            Map<String, Object> body = new HashMap<>();
            body.put("mode", "EXTERNAL");
            body.put("uri", bao.uri());
            body.put("mount", "other-mount");
            body.put("token", "");
            Map<String, Object> saved = json(put("/api/admin/settings/secret-store", body, f.admin(), f.org().code()));
            assertEquals("other-mount", section(saved, "secretStore").get("mount"));
            assertEquals(true, section(saved, "secretStore").get("tokenSet"));
        }
    }

    @Test
    void managedModeUsesThePlatformStoreAndUnknownModesAreRefused() {
        Fixture f = fixture();
        String code = f.org().code();
        // "Managed" rides on the platform store (here the in-memory store), so choosing it works: its probe round-trips.
        Map<String, Object> saved = json(put("/api/admin/settings/secret-store", Map.of("mode", "MANAGED"),
                f.admin(), code));
        assertEquals("MANAGED", section(saved, "secretStore").get("mode"));
        // An unknown mode is refused.
        assertEquals(HttpStatus.BAD_REQUEST, status(put("/api/admin/settings/secret-store", Map.of("mode", "NOPE"),
                f.admin(), code)));
    }

    @Test
    void theSecretStoreIsLockedWhileCredentialValuesLiveInIt() throws Exception {
        try (FakeOpenBao bao = new FakeOpenBao("bao-token")) {
            Fixture f = fixture();
            String code = f.org().code();
            json(put("/api/admin/settings/secret-store", Map.of("mode", "MEMORY"), f.admin(), code));
            json(put("/api/admin/sources/apikey", Map.of("settings", Map.of("probeUrl", source.probeUrl())),
                    f.admin(), code));
            Map<String, Object> spec = json(post("/api/specs", Map.of("name", "k", "source", "apikey",
                    "allowUnverified", true), f.admin(), code));
            Map<String, Object> credential = json(post("/api/credentials", Map.of("specId", spec.get("id"),
                    "value", "api-key-1"), f.admin(), code));

            Map<String, Object> store = section(json(get("/api/admin/settings", f.admin(), code)), "secretStore");
            assertEquals(true, store.get("locked"));
            assertTrue(store.get("lockedReason").toString().contains("1 credential holds its value"));

            HttpResponse<String> move = raw(put("/api/admin/settings/secret-store", Map.of("mode", "EXTERNAL",
                    "uri", bao.uri(), "token", "bao-token"), f.admin(), code));
            assertEquals(HttpStatus.CONFLICT, move.getStatus());
            assertTrue(message(move).contains("revoke them first"));

            assertEquals(HttpStatus.OK, status(put("/api/admin/settings/secret-store", Map.of("mode", "MEMORY"),
                    f.admin(), code)), "saving the same settings is not a change");

            json(post("/api/credentials/" + credential.get("id") + "/revoke", Map.of(), f.admin(), code));
            assertEquals(false, section(json(get("/api/admin/settings", f.admin(), code)), "secretStore")
                    .get("locked"));
            external(f, bao, "bao-token", "kv");
        }
    }

    @Test
    void leavingAnExternalStoreRemovesItsTokenFromCredvanesOpenBao() throws Exception {
        try (FakeOpenBao bao = new FakeOpenBao("bao-token")) {
            Fixture f = fixture();
            external(f, bao, "bao-token", "kv");
            String ref = "orgs/" + f.org().id() + "/config/secret-store-token";
            assertTrue(platform.get(ref).isPresent());

            Map<String, Object> saved = json(put("/api/admin/settings/secret-store", Map.of("mode", "MEMORY"),
                    f.admin(), f.org().code()));
            assertEquals("MEMORY", section(saved, "secretStore").get("mode"));
            assertEquals(false, section(saved, "secretStore").get("tokenSet"));
            assertTrue(platform.get(ref).isEmpty());
            assertNull(organizationRows.findById(f.org().id()).orElseThrow().secretStoreConfigRef());
        }
    }

    // ---- exchange tokens ----

    @Test
    void tokenSettingsAreSavedAndUsedByTheTokenForm() {
        Fixture f = fixture();
        String code = f.org().code();
        Map<String, Object> saved = json(put("/api/admin/settings/tokens", Map.of("maxHours", 48, "defaultHours", 12),
                f.admin(), code));
        assertEquals(48, ((Number) section(saved, "tokens").get("maxHours")).intValue());
        assertEquals(12, ((Number) section(saved, "tokens").get("defaultHours")).intValue());

        Map<String, Object> list = json(get("/api/tokens", f.admin(), code));
        assertEquals(48, ((Number) list.get("maxHours")).intValue());
        assertEquals(12, ((Number) list.get("defaultHours")).intValue());
        assertTrue(audit.recent(f.org().id(), 50).stream().anyMatch(e -> "TOKEN_SETTINGS_UPDATED".equals(e.action())));
    }

    @Test
    void tokenLifetimesMustMakeSense() {
        Fixture f = fixture();
        String code = f.org().code();
        assertEquals(HttpStatus.BAD_REQUEST, status(put("/api/admin/settings/tokens",
                Map.of("maxHours", 24, "defaultHours", 48), f.admin(), code)));
        assertEquals(HttpStatus.BAD_REQUEST, status(put("/api/admin/settings/tokens",
                Map.of("maxHours", 0, "defaultHours", 0), f.admin(), code)));
        assertEquals(HttpStatus.BAD_REQUEST, status(put("/api/admin/settings/tokens",
                Map.of("maxHours", 9000, "defaultHours", 24), f.admin(), code)));
        assertEquals(HttpStatus.BAD_REQUEST, status(put("/api/admin/settings/tokens",
                Map.of("maxHours", 24, "defaultHours", 0), f.admin(), code)));
        assertEquals(720, ((Number) section(json(get("/api/admin/settings", f.admin(), code)), "tokens")
                .get("maxHours")).intValue(), "nothing changed");
    }
}
