package dev.credvane.secretstore;

import dev.credvane.source.OutboundUrlGuard;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import jakarta.inject.Singleton;

import java.time.Clock;

/**
 * An OpenBao the organization runs, KV version 2. (Type {@code bao}: {@code openbao} is the type of values in
 * Credvane's own OpenBao and of the older "my own OpenBao" setting, which keeps working for organizations using it.)
 */
@Singleton
public class OpenBaoBackend extends KvBackend {

    public OpenBaoBackend(@Client HttpClient http, OutboundUrlGuard guard, Clock clock) {
        super(http, guard, clock);
    }

    @Override
    public String type() {
        return "bao";
    }

    @Override
    public String displayName() {
        return "OpenBao";
    }

    @Override
    protected boolean namespaces() {
        return false;
    }
}
