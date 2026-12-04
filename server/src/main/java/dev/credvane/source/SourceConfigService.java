package dev.credvane.source;

import dev.credvane.audit.AuditAction;
import dev.credvane.audit.AuditEvent;
import dev.credvane.audit.AuditService;
import dev.credvane.common.CredvaneException;
import dev.credvane.org.Principal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.transaction.annotation.Transactional;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@Singleton
public class SourceConfigService {

    private final SourceConfigRepository repository;
    private final SourceRegistry registry;
    private final OutboundUrlGuard guard;
    private final AuditService audit;
    private final ObjectMapper json;

    public SourceConfigService(SourceConfigRepository repository, SourceRegistry registry,
                                 OutboundUrlGuard guard, AuditService audit, ObjectMapper json) {
        this.repository = repository;
        this.registry = registry;
        this.guard = guard;
        this.audit = audit;
        this.json = json;
    }

    public SourceSettings get(UUID organizationId, String source) {
        return repository.findByOrganizationIdAndSource(organizationId, source).map(this::toSettings)
                .orElseGet(() -> SourceSettings.empty(source));
    }

    @Transactional
    public void save(Principal admin, String source, @Nullable String baseUrl, Map<String, String> values) {
        admin.requireAdmin();
        registry.get(source);
        String url = baseUrl == null || baseUrl.isBlank() ? null : baseUrl.trim();
        try {
            if (url != null) {
                guard.check(url);
            }
            for (Map.Entry<String, String> e : values.entrySet()) {
                if (e.getKey().endsWith("Url") && e.getValue() != null && !e.getValue().isBlank()) {
                    guard.check(e.getValue());
                }
            }
        } catch (IllegalArgumentException e) {
            throw CredvaneException.invalid(e.getMessage());
        }
        String settings;
        try {
            settings = json.writeValueAsString(values);
        } catch (IOException e) {
            throw CredvaneException.invalid("settings could not be saved");
        }
        UUID id = repository.findByOrganizationIdAndSource(admin.org().id(), source)
                .map(SourceConfig::id).orElseGet(UUID::randomUUID);
        SourceConfig config = new SourceConfig(id, admin.org().id(), source, url, settings);
        if (repository.existsById(id)) {
            repository.update(config);
        } else {
            repository.save(config);
        }
        audit.record(AuditEvent.of(admin.org().id(), AuditAction.PROVIDER_CONFIG_SAVED).actor(admin.user().id())
                .target("source", source).with("baseUrl", url).detail(url == null ? "" : url));
    }

    @SuppressWarnings("unchecked")
    private SourceSettings toSettings(SourceConfig config) {
        try {
            Map<String, String> values = json.readValue(config.settings(), Map.class);
            return new SourceSettings(config.source(), config.baseUrl(), values);
        } catch (IOException e) {
            return new SourceSettings(config.source(), config.baseUrl(), Map.of());
        }
    }
}
