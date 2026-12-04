package dev.credvane.secretstore;

import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs against a real OpenBao: {@code OPENBAO_TOKEN=... [OPENBAO_URI=http://localhost:8200] ./gradlew test}. */
@MicronautTest(transactional = false)
@EnabledIfEnvironmentVariable(named = "OPENBAO_TOKEN", matches = ".+")
class OpenBaoSecretStoreTest {

    @Inject @Client HttpClient client;

    @Test
    void writesReadsAndDeletesAValue() {
        String uri = System.getenv().getOrDefault("OPENBAO_URI", "http://localhost:8200");
        OpenBaoSettings settings = new OpenBaoSettings(uri, System.getenv("OPENBAO_TOKEN"), "secret");
        OpenBaoSecretStore store = new OpenBaoSecretStore(client.toBlocking(), settings);
        String path = "credvane-test/" + UUID.randomUUID();

        assertTrue(store.get(path).isEmpty());
        store.put(path, SecretValue.of("s3cret"));
        assertEquals("s3cret", store.get(path).orElseThrow().reveal());

        store.delete(path);
        assertTrue(store.get(path).isEmpty());
    }
}
