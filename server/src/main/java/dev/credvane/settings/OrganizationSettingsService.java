package dev.credvane.settings;

import dev.credvane.audit.AuditAction;
import dev.credvane.audit.AuditEvent;
import dev.credvane.audit.AuditService;
import dev.credvane.common.CredvaneException;
import dev.credvane.credential.CredentialRepository;
import dev.credvane.org.Organization;
import dev.credvane.org.OrganizationRepository;
import dev.credvane.org.Principal;
import dev.credvane.source.OutboundUrlGuard;
import dev.credvane.secretstore.InMemorySecretStore;
import dev.credvane.secretstore.PlatformSecrets;
import dev.credvane.secretstore.SecretStoreBackend;
import dev.credvane.secretstore.SecretStoreException;
import dev.credvane.secretstore.SecretStoreRegistry;
import dev.credvane.secretstore.SecretValue;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.transaction.annotation.Transactional;
import jakarta.inject.Singleton;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An organization's settings, in sections: profile (name, email domain, contact), admin groups, single sign-on,
 * secret store and exchange tokens. Admin people are managed through {@link dev.credvane.org.OrganizationService}. Ordinary values are
 * columns on the organization. Secrets (an external secret store's access token) are written to
 * Credvane's own OpenBao and only their path is saved on the organization, so they can be replaced but never read back.
 */
@Singleton
public class OrganizationSettingsService {

    public enum StoreMode {
        /** Credvane's own OpenBao. */
        MANAGED,
        /** An OpenBao the organization runs. */
        EXTERNAL,
        /** In memory; development only. */
        MEMORY,
        /** One of the {@link dev.credvane.secretstore.SecretStoreBackend}s (AWS, Azure, Google, Vault...). */
        BACKEND
    }

    /**
     * {@code uri}, {@code mount} and {@code token} are for an organization's own OpenBao; {@code backend},
     * {@code settings} and {@code secrets} for a {@link StoreMode#BACKEND} (a blank secret keeps the stored one).
     */
    public record SecretStoreInput(StoreMode mode, @Nullable String uri, @Nullable String mount,
                                   @Nullable String token, @Nullable String backend,
                                   @Nullable Map<String, String> settings, @Nullable Map<String, String> secrets) {

        public SecretStoreInput(StoreMode mode, @Nullable String uri, @Nullable String mount, @Nullable String token) {
            this(mode, uri, mount, token, null, null, null);
        }
    }

    /** The outcome of a connectivity check against the organization's configured secret store. */
    public record StoreTestResult(boolean ok, String message) {
    }

    private static final Pattern CLAIM = Pattern.compile("[A-Za-z0-9_:./-]{1,100}");
    private static final Pattern DOMAIN = Pattern.compile("([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}");
    private static final Pattern MOUNT = Pattern.compile("[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*");
    private static final Duration MAX_TOKEN_LIFETIME = Duration.ofDays(365);

    private final OrganizationRepository organizations;
    private final CredentialRepository credentials;
    private final PlatformSecrets platform;
    private final SecretStoreRegistry stores;
    private final OutboundUrlGuard guard;
    private final AuditService audit;

    public OrganizationSettingsService(OrganizationRepository organizations, CredentialRepository credentials,
                                       PlatformSecrets platform, SecretStoreRegistry stores, OutboundUrlGuard guard,
                                       AuditService audit) {
        this.organizations = organizations;
        this.credentials = credentials;
        this.platform = platform;
        this.stores = stores;
        this.guard = guard;
        this.audit = audit;
    }

    // ---- reading ----

    public Organization load(Principal admin) {
        admin.requireAdmin();
        return fresh(admin);
    }

    public StoreMode mode(Organization org) {
        if (InMemorySecretStore.TYPE.equals(org.secretStoreType())) {
            return StoreMode.MEMORY;
        }
        if (stores.usesBackend(org)) {
            return StoreMode.BACKEND;
        }
        return org.externalSecretStore() ? StoreMode.EXTERNAL : StoreMode.MANAGED;
    }

    public Set<StoreMode> availableModes() {
        Set<StoreMode> modes = new LinkedHashSet<>(Set.of(StoreMode.MANAGED, StoreMode.EXTERNAL));
        if (stores.memoryAvailable()) {
            modes.add(StoreMode.MEMORY);
        }
        return modes;
    }

    /** Why the secret store cannot be changed right now, or empty. */
    public Optional<String> lockedReason(Organization org) {
        long held = credentials.countByOrganizationIdAndValueReferenceIsNotNull(org.id());
        if (held == 0) {
            return Optional.empty();
        }
        return Optional.of(held + (held == 1 ? " credential holds its value" : " credentials hold their values")
                + " in the current secret store. Moving values between stores is not supported yet: revoke them first.");
    }

    // ---- profile ----

    public record ProfileInput(@Nullable String name, @Nullable String domain, @Nullable String contactName,
                               @Nullable String contactEmail) {
    }

    @Transactional
    public Organization saveProfile(Principal admin, ProfileInput in) {
        admin.requireAdmin();
        Organization org = fresh(admin);
        String name = blankToNull(in.name());
        if (name == null) {
            throw CredvaneException.invalid("The organization needs a name.");
        }
        if (name.length() > 100 || name.chars().anyMatch(Character::isISOControl)) {
            throw CredvaneException.invalid("The name must be at most 100 characters.");
        }
        String domain = domain(in.domain());
        String contactName = blankToNull(in.contactName());
        if (contactName != null && (contactName.length() > 100 || contactName.chars().anyMatch(Character::isISOControl))) {
            throw CredvaneException.invalid("The contact name must be at most 100 characters.");
        }
        String contactEmail = blankToNull(in.contactEmail());
        if (contactEmail != null) {
            if (!dev.credvane.org.Identity.isEmail(contactEmail) || contactEmail.length() > 254) {
                throw CredvaneException.invalid("The contact email is not a valid email address.");
            }
            contactEmail = contactEmail.trim();
        }
        Organization saved = organizations.update(org.withProfile(name, domain, contactName, contactEmail));
        audit.record(AuditEvent.of(org.id(), AuditAction.PROFILE_SETTINGS_UPDATED).actor(admin.user().id())
                .target("organization", org.id()).with("name", name).with("domain", domain)
                .with("contactName", contactName).with("contactEmail", contactEmail)
                .detail("name=" + name + " domain=" + (domain == null ? "any" : domain) + " contact="
                        + (contactName == null ? "" : contactName) + " <" + (contactEmail == null ? "" : contactEmail)
                        + ">"));
        return saved;
    }

    // ---- admin groups ----

    @Transactional
    public Organization saveAdminGroups(Principal admin, @Nullable java.util.List<String> groups) {
        admin.requireAdmin();
        Organization org = fresh(admin);
        Set<String> cleaned = new LinkedHashSet<>();
        if (groups != null) {
            for (String group : groups) {
                String g = blankToNull(group);
                if (g == null) {
                    continue;
                }
                if (g.length() > 200 || g.contains(",") || g.chars().anyMatch(Character::isISOControl)) {
                    throw CredvaneException.invalid("\"" + g + "\" is not a valid group name (no commas, at most 200 characters).");
                }
                cleaned.add(g);
            }
        }
        Organization saved = organizations.update(org.withAdminGroups(cleaned));
        audit.record(AuditEvent.of(org.id(), AuditAction.ADMIN_GROUPS_UPDATED).actor(admin.user().id())
                .target("organization", org.id()).with("groups", java.util.List.copyOf(cleaned))
                .detail(String.join(",", cleaned)));
        return saved;
    }

    // ---- secret store ----

    @Transactional
    public Organization saveSecretStore(Principal admin, SecretStoreInput in) {
        admin.requireAdmin();
        Organization org = fresh(admin);
        StoreMode current = mode(org);
        StoreMode target = in.mode() == null ? StoreMode.MANAGED : in.mode();
        if (target == StoreMode.BACKEND) {
            return saveBackend(admin, org, current, in);
        }
        if (!availableModes().contains(target)) {
            throw CredvaneException.invalid("The in-memory secret store is only available in development.");
        }

        String uri = null;
        String mount = null;
        String newToken = blankToNull(in.token());
        if (target == StoreMode.EXTERNAL) {
            uri = blankToNull(in.uri());
            if (uri == null) {
                throw CredvaneException.invalid("The OpenBao address is required.");
            }
            try {
                guard.check(uri);
            } catch (IllegalArgumentException e) {
                throw CredvaneException.invalid("OpenBao address: " + e.getMessage());
            }
            uri = uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri;
            mount = blankToNull(in.mount()) == null ? "secret" : in.mount().trim();
            if (!MOUNT.matcher(mount).matches()) {
                throw CredvaneException.invalid("The mount may contain letters, digits, dashes, underscores and slashes.");
            }
            if (newToken == null && current != StoreMode.EXTERNAL) {
                throw CredvaneException.invalid("An access token is required.");
            }
        }

        boolean changes = target != current || newToken != null
                || (target == StoreMode.EXTERNAL && (!uri.equals(org.secretStoreUri()) || !mount.equals(org.secretStoreMount())));
        if (!changes) {
            return org;
        }
        lockedReason(org).ifPresent(reason -> {
            throw CredvaneException.conflict("The secret store cannot be changed: " + reason);
        });

        String ref = null;
        try {
            switch (target) {
                case MANAGED -> stores.verifyManaged(org.id());
                case EXTERNAL -> {
                    SecretValue token = newToken != null ? SecretValue.of(newToken)
                            : platform.get(org.secretStoreConfigRef()).orElseThrow(() -> CredvaneException.invalid(
                            "The stored access token is missing. Enter it again."));
                    stores.verifyExternal(uri, token, mount);
                    ref = configPath(org, "secret-store-token");
                    if (newToken != null) {
                        platform.put(ref, token);
                    }
                }
                case MEMORY -> {
                }
            }
        } catch (SecretStoreException e) {
            throw CredvaneException.invalid("Could not use that secret store: " + e.getMessage() + ".");
        }

        String type = target == StoreMode.MEMORY ? InMemorySecretStore.TYPE : "openbao";
        Organization saved = organizations.update(org.withSecretStore(type, ref, uri, mount));
        if ((current == StoreMode.EXTERNAL || current == StoreMode.BACKEND) && target != current
                && org.secretStoreConfigRef() != null) {
            try {
                platform.delete(org.secretStoreConfigRef());
            } catch (SecretStoreException ignored) {
                // The reference is gone from the organization; a leftover token is harmless and can be cleaned later.
            }
        }
        audit.record(AuditEvent.of(org.id(), AuditAction.SECRET_STORE_SETTINGS_UPDATED).actor(admin.user().id())
                .target("organization", org.id()).with("mode", String.valueOf(target)).with("uri", uri)
                .with("mount", mount).with("secretsChanged", newToken != null)
                .detail("mode=" + target + (uri == null ? "" : " uri=" + uri + " mount=" + mount)
                        + " tokenChanged=" + (newToken != null)));
        return saved;
    }

    /** Saves a backend store: checks required fields, keeps stored secrets left blank, verifies, then saves. */
    private Organization saveBackend(Principal admin, Organization org, StoreMode current, SecretStoreInput in) {
        SecretStoreBackend backend = stores.backend(in.backend())
                .orElseThrow(() -> CredvaneException.invalid("Choose a secret store."));
        boolean sameBackend = current == StoreMode.BACKEND && backend.type().equals(org.secretStoreType());
        Map<String, String> settings = new java.util.LinkedHashMap<>();
        Map<String, String> secrets = new java.util.LinkedHashMap<>(sameBackend ? stores.secretsOf(org) : Map.of());
        boolean secretChanged = false;
        for (SecretStoreBackend.Field field : backend.fields()) {
            String given = field.secret() ? (in.secrets() == null ? null : in.secrets().get(field.name()))
                    : (in.settings() == null ? null : in.settings().get(field.name()));
            String value = blankToNull(given);
            if (!field.options().isEmpty() && value != null && !field.options().contains(value)) {
                throw CredvaneException.invalid(field.label() + " must be one of " + field.options() + ".");
            }
            if (field.secret()) {
                if (value != null) {
                    secrets.put(field.name(), value);
                    secretChanged = true;
                }
            } else if (value != null) {
                settings.put(field.name(), value);
            } else if (field.defaultValue() != null) {
                settings.put(field.name(), field.defaultValue());
            }
        }
        for (SecretStoreBackend.Field field : backend.fields()) {
            boolean present = field.secret() ? secrets.get(field.name()) != null : settings.get(field.name()) != null;
            if (field.required() && !present && field.appliesTo(settings)) {
                throw CredvaneException.invalid(field.label() + " is required.");
            }
        }
        boolean changes = !sameBackend || secretChanged || !settings.equals(stores.settingsOf(org.id()));
        if (!changes) {
            return org;
        }
        lockedReason(org).ifPresent(reason -> {
            throw CredvaneException.conflict("The secret store cannot be changed: " + reason);
        });
        try {
            stores.verifyBackend(backend, new SecretStoreBackend.Config(org.id(), settings, secrets));
        } catch (SecretStoreException e) {
            throw CredvaneException.invalid("Could not use that secret store: " + e.getMessage() + ".");
        }
        String ref = null;
        if (!secrets.isEmpty()) {
            ref = configPath(org, "secret-store-secrets");
            platform.put(ref, SecretValue.of(stores.writeSecrets(secrets)));
        }
        stores.saveSettings(org.id(), settings);
        String previousRef = org.secretStoreConfigRef();
        Organization saved = organizations.update(org.withSecretStore(backend.type(), ref, null, null));
        if (previousRef != null && !previousRef.equals(ref)) {
            try {
                platform.delete(previousRef);
            } catch (SecretStoreException ignored) {
                // The reference is gone from the organization; a leftover secret is harmless and can be cleaned later.
            }
        }
        audit.record(AuditEvent.of(org.id(), AuditAction.SECRET_STORE_SETTINGS_UPDATED).actor(admin.user().id())
                .target("organization", org.id()).with("mode", backend.type()).with("settings", settings)
                .with("secretsChanged", secretChanged)
                .detail("mode=" + backend.type() + " settings=" + settings + " secretsChanged=" + secretChanged));
        return saved;
    }

    /**
     * Checks that the organization's currently configured secret store is reachable and usable, by writing, reading
     * back and deleting a probe value. Connectivity failures come back as {@code ok=false} with the reason rather than
     * as an error, so the admin sees the outcome of the check either way.
     */
    @Transactional
    public StoreTestResult testSecretStore(Principal admin) {
        admin.requireAdmin();
        Organization org = fresh(admin);
        StoreMode mode = mode(org);
        try {
            switch (mode) {
                case MANAGED -> stores.verifyManaged(org.id());
                case EXTERNAL -> {
                    SecretValue token = platform.get(org.secretStoreConfigRef()).orElseThrow(() ->
                            new SecretStoreException("the stored access token is missing; enter it again"));
                    stores.verifyExternal(org.secretStoreUri(), token, org.secretStoreMount());
                }
                case BACKEND -> {
                    SecretStoreBackend backend = stores.backend(org.secretStoreType()).orElseThrow(() ->
                            new SecretStoreException("the configured secret store is no longer available"));
                    stores.verifyBackend(backend, new SecretStoreBackend.Config(org.id(), stores.settingsOf(org.id()),
                            stores.secretsOf(org)));
                }
                case MEMORY -> {
                    // The in-memory store lives in this process; there is nothing to reach.
                }
            }
        } catch (SecretStoreException e) {
            audit.record(AuditEvent.of(org.id(), AuditAction.SECRET_STORE_TESTED).actor(admin.user().id())
                    .target("organization", org.id()).with("mode", String.valueOf(mode)).with("ok", false)
                    .detail("mode=" + mode + " ok=false"));
            return new StoreTestResult(false, e.getMessage());
        }
        audit.record(AuditEvent.of(org.id(), AuditAction.SECRET_STORE_TESTED).actor(admin.user().id())
                .target("organization", org.id()).with("mode", String.valueOf(mode)).with("ok", true)
                .detail("mode=" + mode + " ok=true"));
        return new StoreTestResult(true,
                "Credvane wrote, read back and deleted a test value in the secret store.");
    }

    // ---- exchange tokens ----

    @Transactional
    public Organization saveTokens(Principal admin, long maxHours, long defaultHours) {
        admin.requireAdmin();
        Organization org = fresh(admin);
        Duration max = Duration.ofHours(maxHours);
        Duration def = Duration.ofHours(defaultHours);
        if (maxHours < 1 || max.compareTo(MAX_TOKEN_LIFETIME) > 0) {
            throw CredvaneException.invalid("The maximum lifetime must be between 1 hour and "
                    + MAX_TOKEN_LIFETIME.toHours() + " hours.");
        }
        if (defaultHours < 1 || def.compareTo(max) > 0) {
            throw CredvaneException.invalid("The default lifetime must be at least 1 hour and no more than the maximum.");
        }
        // Lowering the maximum only affects tokens created afterwards; existing tokens keep their expiry.
        Organization saved = organizations.update(org.withTokenSettings(max, def));
        audit.record(AuditEvent.of(org.id(), AuditAction.TOKEN_SETTINGS_UPDATED).actor(admin.user().id())
                .target("organization", org.id()).with("maxHours", max.toHours()).with("defaultHours", def.toHours())
                .detail("max=" + max + " default=" + def));
        return saved;
    }

    // ---- helpers ----

    private Organization fresh(Principal admin) {
        return organizations.findById(admin.org().id()).orElseThrow(() -> CredvaneException.notFound("organization"));
    }

    private static String configPath(Organization org, String name) {
        return "orgs/" + org.id() + "/config/" + name;
    }

    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String scopes(@Nullable String value) {
        if (blankToNull(value) == null) {
            return Organization.DEFAULT_SCOPES;
        }
        Set<String> scopes = new LinkedHashSet<>(Arrays.asList(value.trim().split("[\\s,]+")));
        scopes.removeIf(String::isEmpty);
        if (!scopes.contains("openid")) {
            throw CredvaneException.invalid("The scopes must include openid.");
        }
        if (scopes.stream().anyMatch(s -> !s.matches("[\\x21\\x23-\\x5B\\x5D-\\x7E]+"))) {
            throw CredvaneException.invalid("A scope contains characters that are not allowed.");
        }
        return String.join(" ", scopes);
    }

    private static String claim(@Nullable String value, String fallback, String label) {
        String claim = blankToNull(value) == null ? fallback : value.trim();
        if (!CLAIM.matcher(claim).matches()) {
            throw CredvaneException.invalid("The " + label + " name is not valid.");
        }
        return claim;
    }

    private static String domain(@Nullable String value) {
        String domain = blankToNull(value);
        if (domain == null) {
            return null;
        }
        domain = domain.toLowerCase(Locale.ROOT);
        if (domain.startsWith("@")) {
            domain = domain.substring(1);
        }
        if (!DOMAIN.matcher(domain).matches()) {
            throw CredvaneException.invalid("The email domain must look like example.com.");
        }
        return domain;
    }

    private static String adminRole(@Nullable String value) {
        String role = blankToNull(value);
        if (role != null && (role.length() > 200 || role.chars().anyMatch(Character::isISOControl))) {
            throw CredvaneException.invalid("The admin role is not valid.");
        }
        return role;
    }
}
