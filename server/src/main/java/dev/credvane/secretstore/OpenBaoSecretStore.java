package dev.credvane.secretstore;

import io.micronaut.core.type.Argument;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.BlockingHttpClient;
import io.micronaut.http.client.exceptions.HttpClientException;
import io.micronaut.http.client.exceptions.HttpClientResponseException;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

/** KV v2 client for OpenBao/Vault. One instance per connection settings; instances are cheap. */
public class OpenBaoSecretStore implements SecretStore {

    public static final String TYPE = "openbao";
    private static final Argument<Map<String, Object>> MAP = Argument.mapOf(String.class, Object.class);

    private final BlockingHttpClient client;
    private final OpenBaoSettings settings;

    public OpenBaoSecretStore(BlockingHttpClient client, OpenBaoSettings settings) {
        this.client = client;
        this.settings = settings;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void put(String path, SecretValue value) {
        try {
            client.exchange(HttpRequest.POST(dataUri(path), Map.of("data", Map.of("value", value.reveal())))
                    .header("X-Vault-Token", settings.token()));
        } catch (HttpClientResponseException e) {
            throw new SecretStoreException("OpenBao write failed with status " + e.getStatus().getCode(), e);
        } catch (HttpClientException e) {
            throw new SecretStoreException("OpenBao could not be reached", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<SecretValue> get(String path) {
        try {
            Map<String, Object> body = client.retrieve(
                    HttpRequest.GET(dataUri(path)).header("X-Vault-Token", settings.token()), MAP);
            Object outer = body.get("data");
            if (outer instanceof Map<?, ?> m && ((Map<String, Object>) m).get("data") instanceof Map<?, ?> inner
                    && inner.get("value") instanceof String s) {
                return Optional.of(SecretValue.of(s));
            }
            return Optional.empty();
        } catch (HttpClientResponseException e) {
            if (e.getStatus() == HttpStatus.NOT_FOUND) {
                return Optional.empty();
            }
            throw new SecretStoreException("OpenBao read failed with status " + e.getStatus().getCode(), e);
        } catch (HttpClientException e) {
            throw new SecretStoreException("OpenBao could not be reached", e);
        }
    }

    @Override
    public void delete(String path) {
        try {
            // The metadata endpoint removes the key and all of its versions.
            client.exchange(HttpRequest.DELETE(base() + "/v1/" + settings.mount() + "/metadata/" + path)
                    .header("X-Vault-Token", settings.token()));
        } catch (HttpClientResponseException e) {
            if (e.getStatus() != HttpStatus.NOT_FOUND) {
                throw new SecretStoreException("OpenBao delete failed with status " + e.getStatus().getCode(), e);
            }
        } catch (HttpClientException e) {
            throw new SecretStoreException("OpenBao could not be reached", e);
        }
    }

    private URI dataUri(String path) {
        return URI.create(base() + "/v1/" + settings.mount() + "/data/" + path);
    }

    private String base() {
        String uri = settings.uri();
        return uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri;
    }
}
