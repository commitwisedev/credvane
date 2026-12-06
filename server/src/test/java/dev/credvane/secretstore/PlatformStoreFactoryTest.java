package dev.credvane.secretstore;

import dev.credvane.source.OutboundUrlGuard;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Backend selection and schema-driven environment mapping for Credvane's own secret store. No network. */
class PlatformStoreFactoryTest {

    static AwsSecretsManagerBackend aws;

    @BeforeAll
    static void setUp() {
        // fields() is a static schema; the backend makes no connection until open() is called.
        aws = new AwsSecretsManagerBackend(new OutboundUrlGuard(true), new AmbientCredentials(true));
    }

    @AfterAll
    static void tearDown() {
        aws.close();
    }

    static PlatformStoreFactory factory(String type, boolean memoryEnabled, Map<String, String> env) {
        Map<String, String> all = new HashMap<>(env);
        if (type != null && !type.isEmpty()) {
            all.put(PlatformStoreFactory.ENV_TYPE, type);
        }
        return new PlatformStoreFactory(List.of(aws), new InMemorySecretStore(), all::get, memoryEnabled);
    }

    @Test
    void derivesEnvVarNamesFromFieldNames() {
        assertEquals("CREDVANE_SECRET_STORE_ADDRESS", PlatformStoreFactory.envName("address"));
        assertEquals("CREDVANE_SECRET_STORE_SECRET_ACCESS_KEY", PlatformStoreFactory.envName("secretAccessKey"));
        assertEquals("CREDVANE_SECRET_STORE_VAULT_URL", PlatformStoreFactory.envName("vaultUrl"));
        assertEquals("CREDVANE_SECRET_STORE_KMS_KEY_ID", PlatformStoreFactory.envName("kmsKeyId"));
    }

    @Test
    void unsetTypeUsesMemoryWhenItIsSwitchedOn() {
        assertEquals(InMemorySecretStore.TYPE, factory("", true, Map.of()).resolve().type());
    }

    @Test
    void unsetTypeWithNothingConfiguredFailsLoudly() {
        SecretStoreException e = assertThrows(SecretStoreException.class,
                () -> factory("", false, Map.of()).resolve());
        assertTrue(e.getMessage().contains("CREDVANE_SECRET_STORE_PLATFORM_TYPE"));
    }

    @Test
    void memoryTypeIsRejectedUnlessSwitchedOn() {
        assertThrows(SecretStoreException.class, () -> factory("memory", false, Map.of()).resolve());
        assertEquals(InMemorySecretStore.TYPE, factory("memory", true, Map.of()).resolve().type());
    }

    @Test
    void unknownTypeFails() {
        SecretStoreException e = assertThrows(SecretStoreException.class,
                () -> factory("nope", true, Map.of()).resolve());
        assertTrue(e.getMessage().contains("unknown platform secret store type"));
    }

    @Test
    void putsEverythingUnderCredvaneInsideTheOperatorsPrefix() {
        Map<String, String> env = new HashMap<>();
        env.put("CREDVANE_SECRET_STORE_REGION", "eu-west-1");
        env.put("CREDVANE_SECRET_STORE_PREFIX", "example-org/");

        assertEquals("example-org/credvane/", factory("aws", false, env).configFor(aws).settings().get("prefix"));
        assertEquals("credvane/", PlatformStoreFactory.namespaced(null));
        assertEquals("credvane/", PlatformStoreFactory.namespaced("  "));
        assertEquals("example-org/credvane/", PlatformStoreFactory.namespaced("example-org"));
        assertEquals("example-org/credvane/", PlatformStoreFactory.namespaced("example-org-")); // an Azure-style prefix
        assertEquals("teams/example/credvane/", PlatformStoreFactory.namespaced("/teams/example/"));
    }

    @Test
    void mapsEnvToConfigSplittingSecretsAndApplyingDefaults() {
        Map<String, String> env = new HashMap<>();
        env.put("CREDVANE_SECRET_STORE_REGION", "eu-west-1");
        env.put("CREDVANE_SECRET_STORE_AUTH", "access-key");
        env.put("CREDVANE_SECRET_STORE_ACCESS_KEY_ID", "AKIATEST");
        env.put("CREDVANE_SECRET_STORE_SECRET_ACCESS_KEY", "shh");

        SecretStoreBackend.Config config = factory("aws", false, env).configFor(aws);

        assertEquals("eu-west-1", config.settings().get("region"));
        assertEquals("credvane/", config.settings().get("prefix")); // no operator prefix: the namespace alone
        assertEquals("AKIATEST", config.settings().get("accessKeyId"));
        assertEquals("shh", config.secrets().get("secretAccessKey")); // secret, kept out of settings
        assertFalse(config.settings().containsKey("secretAccessKey"));
        assertEquals(PlatformStoreFactory.NO_ORG, config.organizationId());
    }

    @Test
    void requiresConditionalFieldsOnlyWhenTheyApply() {
        // auth defaults to "default" (ambient) → the access-key fields do not apply and are not required.
        Map<String, String> ambient = new HashMap<>();
        ambient.put("CREDVANE_SECRET_STORE_REGION", "eu-west-1");
        SecretStoreBackend.Config config = factory("aws", false, ambient).configFor(aws);
        assertEquals("default", config.settings().get("auth"));
        assertTrue(config.secrets().isEmpty());

        // auth=access-key → accessKeyId becomes required.
        Map<String, String> accessKey = new HashMap<>();
        accessKey.put("CREDVANE_SECRET_STORE_REGION", "eu-west-1");
        accessKey.put("CREDVANE_SECRET_STORE_AUTH", "access-key");
        SecretStoreException e = assertThrows(SecretStoreException.class,
                () -> factory("aws", false, accessKey).configFor(aws));
        assertTrue(e.getMessage().contains("CREDVANE_SECRET_STORE_ACCESS_KEY_ID"));
    }

    @Test
    void rejectsValuesOutsideABackendsAllowedOptions() {
        Map<String, String> env = new HashMap<>();
        env.put("CREDVANE_SECRET_STORE_REGION", "eu-west-1");
        env.put("CREDVANE_SECRET_STORE_AUTH", "bogus");
        SecretStoreException e = assertThrows(SecretStoreException.class,
                () -> factory("aws", false, env).configFor(aws));
        assertTrue(e.getMessage().contains("must be one of"));
    }
}
