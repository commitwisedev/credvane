package dev.credvane.scim;

import dev.credvane.common.CredvaneException;
import dev.credvane.offboarding.OffboardingService;
import dev.credvane.org.Identity;
import dev.credvane.org.OrganizationService;
import dev.credvane.org.OrganizationUser;
import dev.credvane.org.Principal;
import dev.credvane.org.UserStatus;
import dev.credvane.org.UserType;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Consumes;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Delete;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Patch;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.Produces;
import io.micronaut.http.annotation.Put;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.security.annotation.Secured;
import io.micronaut.security.rules.SecurityRule;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SCIM 2.0 (RFC 7643 and 7644) user provisioning for identity providers such as Okta, Microsoft Entra ID and
 * Keycloak. Authenticated with the organization's SCIM bearer token (People and workloads → Provisioning).
 *
 * <p>People only: creating provisions a person, a display name change renames them, and deactivating
 * ({@code active: false}, by PUT, PATCH or DELETE) <b>offboards</b> them: tokens and credentials are revoked and a
 * report is kept. Reactivating restores sign-in; revoked credentials stay revoked. Deleted people stay as deactivated
 * users, so their audit trail and offboarding report remain; a later GET shows them inactive.
 */
@Tag(name = "SCIM")
@Controller("/scim/v2")
@Secured(SecurityRule.IS_ANONYMOUS)
@ExecuteOn(TaskExecutors.BLOCKING)
@Produces("application/scim+json")
@Consumes({"application/scim+json", "application/json"})
public class ScimController {

    static final String USER_SCHEMA = "urn:ietf:params:scim:schemas:core:2.0:User";
    static final String LIST_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:ListResponse";
    static final String ERROR_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:Error";
    static final String PATCH_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:PatchOp";

    /** The filters identity providers send to look someone up before creating them. */
    private static final Pattern FILTER = Pattern.compile(
            "^\\s*(userName|emails(?:\\.value)?|emails\\[type eq \"work\"]\\.value)\\s+eq\\s+\"([^\"]*)\"\\s*$",
            Pattern.CASE_INSENSITIVE);

    private final ScimTokenService tokens;
    private final OrganizationService organizations;
    private final OffboardingService offboarding;

    public ScimController(ScimTokenService tokens, OrganizationService organizations, OffboardingService offboarding) {
        this.tokens = tokens;
        this.organizations = organizations;
        this.offboarding = offboarding;
    }

    // ---- discovery ----

    @Get("/ServiceProviderConfig")
    public HttpResponse<?> serviceProviderConfig(HttpRequest<?> request) {
        return withAuth(request, actor -> HttpResponse.ok(Map.of(
                "schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:ServiceProviderConfig"),
                "patch", Map.of("supported", true),
                "bulk", Map.of("supported", false, "maxOperations", 0, "maxPayloadSize", 0),
                "filter", Map.of("supported", true, "maxResults", 200),
                "changePassword", Map.of("supported", false),
                "sort", Map.of("supported", false),
                "etag", Map.of("supported", false),
                "authenticationSchemes", List.of(Map.of("type", "oauthbearertoken", "name", "Bearer token",
                        "description", "The SCIM token from People and workloads → Provisioning")))));
    }

    @Get("/ResourceTypes")
    public HttpResponse<?> resourceTypes(HttpRequest<?> request) {
        return withAuth(request, actor -> HttpResponse.ok(list(List.of(Map.of(
                "schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:ResourceType"),
                "id", "User", "name", "User", "endpoint", "/Users", "schema", USER_SCHEMA)), 1, 1)));
    }

    @Get("/Schemas")
    public HttpResponse<?> schemas(HttpRequest<?> request) {
        return withAuth(request, actor -> HttpResponse.ok(list(List.of(Map.of(
                "schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:Schema"),
                "id", USER_SCHEMA, "name", "User",
                "attributes", List.of(
                        attribute("userName", "string", true, true),
                        attribute("displayName", "string", false, false),
                        attribute("active", "boolean", false, false),
                        Map.of("name", "emails", "type", "complex", "multiValued", true, "required", false),
                        Map.of("name", "name", "type", "complex", "multiValued", false, "required", false)))),
                1, 1)));
    }

    // ---- users ----

    @Get("/Users")
    public HttpResponse<?> users(HttpRequest<?> request, @QueryValue @Nullable String filter,
                                 @QueryValue @Nullable Integer startIndex, @QueryValue @Nullable Integer count) {
        return withAuth(request, actor -> {
            List<OrganizationUser> people;
            if (filter != null && !filter.isBlank()) {
                Matcher m = FILTER.matcher(filter);
                if (!m.matches()) {
                    return error(HttpStatus.BAD_REQUEST, "Only filters of the form userName eq \"...\" or "
                            + "emails.value eq \"...\" are supported.", "invalidFilter");
                }
                people = organizations.findPersonByEmail(actor.org().id(), Identity.normalize(m.group(2)))
                        .map(List::of).orElseGet(List::of);
            } else {
                people = people(actor);
            }
            int start = startIndex == null || startIndex < 1 ? 1 : startIndex;
            int size = count == null || count < 0 ? 100 : Math.min(count, 200);
            List<Map<String, Object>> page = people.stream().skip(start - 1L).limit(size)
                    .map(u -> resource(request, u)).toList();
            return HttpResponse.ok(list(page, people.size(), start));
        });
    }

    @Get("/Users/{id}")
    public HttpResponse<?> user(HttpRequest<?> request, @PathVariable String id) {
        return withAuth(request, actor -> person(actor, id)
                .<MutableHttpResponse<?>>map(u -> HttpResponse.ok(resource(request, u)))
                .orElseGet(() -> notFound(id)));
    }

    @Post("/Users")
    public HttpResponse<?> create(HttpRequest<?> request, @Body Map<String, Object> body) {
        return withAuth(request, actor -> {
            String email = email(body);
            if (email == null) {
                return error(HttpStatus.BAD_REQUEST, "userName (or a primary email) must be an email address.",
                        "invalidValue");
            }
            if (organizations.findPersonByEmail(actor.org().id(), email).isPresent()) {
                return error(HttpStatus.CONFLICT, "A person with the userName " + email + " already exists.",
                        "uniqueness");
            }
            OrganizationUser created = organizations.addPerson(actor, email, displayName(body), false);
            if (Boolean.FALSE.equals(active(body.get("active")))) {
                created = organizations.setStatus(actor, created.id(), UserStatus.DEACTIVATED);
            }
            return HttpResponse.created(resource(request, created));
        });
    }

    /** Replaces the person: their name, and whether they are active (inactive offboards them). */
    @Put("/Users/{id}")
    public HttpResponse<?> replace(HttpRequest<?> request, @PathVariable String id, @Body Map<String, Object> body) {
        return withAuth(request, actor -> person(actor, id).<MutableHttpResponse<?>>map(u -> {
            String name = displayName(body);
            if (name != null) {
                organizations.rename(actor, u.id(), name);
            }
            Object raw = body.get("active");
            Boolean active = active(raw);
            if (raw != null && active == null) {
                return error(HttpStatus.BAD_REQUEST, "active must be true or false.", "invalidValue");
            }
            // A PUT without active leaves the status alone: only an explicit true reactivates a person.
            OrganizationUser after = active == null ? organizations.user(actor.org().id(), u.id())
                    : setActive(actor, u, active);
            return HttpResponse.ok(resource(request, after));
        }).orElseGet(() -> notFound(id)));
    }

    /**
     * Applies PatchOp operations. Understood: {@code active} (with or without a path, as a boolean or the strings
     * "True"/"False" Entra sends), and the display name ({@code displayName}, {@code name.formatted}, or given and
     * family names). Other attributes, such as userName and emails, are accepted and ignored.
     */
    @Patch("/Users/{id}")
    public HttpResponse<?> patch(HttpRequest<?> request, @PathVariable String id, @Body Map<String, Object> body) {
        return withAuth(request, actor -> person(actor, id).<MutableHttpResponse<?>>map(u -> {
            Boolean active = null;
            Map<String, Object> names = new LinkedHashMap<>();
            if (!(body.get("Operations") instanceof Collection<?> operations)) {
                return error(HttpStatus.BAD_REQUEST, "A PatchOp needs Operations.", "invalidSyntax");
            }
            for (Object o : operations) {
                if (!(o instanceof Map<?, ?> op)) {
                    continue;
                }
                String kind = String.valueOf(op.get("op")).toLowerCase(Locale.ROOT);
                if (!kind.equals("replace") && !kind.equals("add")) {
                    continue;
                }
                Object path = op.get("path");
                Object value = op.get("value");
                if (path == null && value instanceof Map<?, ?> values) {
                    for (Map.Entry<?, ?> e : values.entrySet()) {
                        String key = String.valueOf(e.getKey());
                        if (key.equalsIgnoreCase("active")) {
                            active = active(e.getValue());
                        } else {
                            names.put(key, e.getValue());
                        }
                    }
                } else if (path != null) {
                    String p = path.toString();
                    if (p.equalsIgnoreCase("active")) {
                        active = active(value);
                    } else {
                        names.put(p, value);
                    }
                }
            }
            String name = displayName(names);
            if (name != null) {
                organizations.rename(actor, u.id(), name);
            }
            OrganizationUser after = active == null ? organizations.user(actor.org().id(), u.id())
                    : setActive(actor, u, active);
            return HttpResponse.ok(resource(request, after));
        }).orElseGet(() -> notFound(id)));
    }

    /** Deleting offboards the person; they stay as a deactivated user so the audit trail and report remain. */
    @Delete("/Users/{id}")
    public HttpResponse<?> delete(HttpRequest<?> request, @PathVariable String id) {
        return withAuth(request, actor -> person(actor, id).<MutableHttpResponse<?>>map(u -> {
            setActive(actor, u, false);
            return HttpResponse.noContent();
        }).orElseGet(() -> notFound(id)));
    }

    // ---- helpers ----

    /** Deactivating offboards (revokes tokens and credentials, keeps a report); reactivating restores sign-in. */
    private OrganizationUser setActive(Principal actor, OrganizationUser user, boolean active) {
        if (!active && (user.isActive() || !offboarding.hasOffboarding(actor, user.id()))) {
            offboarding.offboard(actor, user.id());
        } else if (active && !user.isActive()) {
            organizations.setStatus(actor, user.id(), UserStatus.ACTIVE);
        }
        return organizations.user(actor.org().id(), user.id());
    }

    private interface Handler {
        MutableHttpResponse<?> handle(Principal actor);
    }

    // Decision (see issue #73): unlike the machine and admin APIs, SCIM keeps authenticating in-controller
    // rather than through a Micronaut Security AuthenticationFetcher + @Secured. SCIM must return errors — including the
    // 401 for a missing or bad token — in the application/scim+json error schema (RFC 7644); Micronaut's rejection
    // handler produces a generic body. Moving SCIM onto @Secured would mean adding a SCIM-format rejection handler whose
    // only job is to reproduce what this helper already does, so the in-controller check is the right tool here.
    private MutableHttpResponse<?> withAuth(HttpRequest<?> request, Handler handler) {
        String header = request.getHeaders().getAuthorization().orElse("");
        String presented = header.regionMatches(true, 0, "Bearer ", 0, 7) ? header.substring(7).trim() : "";
        Optional<Principal> actor = tokens.authenticate(presented);
        if (actor.isEmpty()) {
            return error(HttpStatus.UNAUTHORIZED, "A valid SCIM bearer token is required.", null)
                    .header("WWW-Authenticate", "Bearer");
        }
        try {
            return handler.handle(actor.get());
        } catch (CredvaneException e) {
            return error(e.status(), e.getMessage(), null);
        }
    }

    private List<OrganizationUser> people(Principal actor) {
        return organizations.allUsers(actor.org().id()).stream().filter(u -> u.type() == UserType.PERSON).toList();
    }

    private Optional<OrganizationUser> person(Principal actor, String id) {
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return organizations.findPerson(actor.org().id(), uuid);
    }

    private static Map<String, Object> resource(HttpRequest<?> request, OrganizationUser u) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("schemas", List.of(USER_SCHEMA));
        r.put("id", u.id().toString());
        r.put("userName", u.email());
        r.put("displayName", u.name());
        r.put("name", Map.of("formatted", u.name()));
        r.put("emails", u.email() == null ? List.of() : List.of(Map.of("value", u.email(), "primary", true,
                "type", "work")));
        r.put("active", u.isActive());
        r.put("meta", Map.of("resourceType", "User", "created", u.createdAt().toString(),
                "location", request.getPath().replaceAll("/Users(/.*)?$", "") + "/Users/" + u.id()));
        return r;
    }

    private static Map<String, Object> list(List<?> resources, int total, int start) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("schemas", List.of(LIST_SCHEMA));
        l.put("totalResults", total);
        l.put("startIndex", start);
        l.put("itemsPerPage", resources.size());
        l.put("Resources", resources);
        return l;
    }

    private static MutableHttpResponse<?> error(HttpStatus status, String detail, @Nullable String scimType) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("schemas", List.of(ERROR_SCHEMA));
        e.put("status", String.valueOf(status.getCode()));
        if (scimType != null) {
            e.put("scimType", scimType);
        }
        e.put("detail", detail);
        return HttpResponse.status(status).body(e);
    }

    private static MutableHttpResponse<?> notFound(String id) {
        return error(HttpStatus.NOT_FOUND, "No user " + id + ".", null);
    }

    private static Map<String, Object> attribute(String name, String type, boolean required, boolean unique) {
        return Map.of("name", name, "type", type, "multiValued", false, "required", required,
                "uniqueness", unique ? "server" : "none");
    }

    /** userName if it is an email, else the primary (or first) email. */
    @Nullable
    static String email(Map<String, Object> body) {
        Object userName = body.get("userName");
        if (userName != null && Identity.isEmail(userName.toString())) {
            return Identity.normalize(userName.toString());
        }
        if (body.get("emails") instanceof Collection<?> emails) {
            List<Map<?, ?>> all = new ArrayList<>();
            emails.forEach(e -> {
                if (e instanceof Map<?, ?> m) {
                    all.add(m);
                }
            });
            Optional<Map<?, ?>> chosen = all.stream().filter(m -> Boolean.TRUE.equals(m.get("primary"))).findFirst()
                    .or(() -> all.stream().findFirst());
            if (chosen.isPresent() && chosen.get().get("value") != null
                    && Identity.isEmail(chosen.get().get("value").toString())) {
                return Identity.normalize(chosen.get().get("value").toString());
            }
        }
        return null;
    }

    /** displayName, else name.formatted, else given and family names; from a resource or from PATCH paths. */
    @Nullable
    static String displayName(Map<String, Object> body) {
        Object display = body.get("displayName");
        if (display != null && !display.toString().isBlank()) {
            return display.toString().trim();
        }
        Map<?, ?> name = body.get("name") instanceof Map<?, ?> n ? n : Map.of();
        Object formatted = name.get("formatted") != null ? name.get("formatted") : body.get("name.formatted");
        if (formatted != null && !formatted.toString().isBlank()) {
            return formatted.toString().trim();
        }
        Object given = name.get("givenName") != null ? name.get("givenName") : body.get("name.givenName");
        Object family = name.get("familyName") != null ? name.get("familyName") : body.get("name.familyName");
        String joined = ((given == null ? "" : given + " ") + (family == null ? "" : family)).trim();
        return joined.isEmpty() ? null : joined;
    }

    /** A boolean, or the strings "true"/"false" in any case (Entra sends "False"). */
    @Nullable
    static Boolean active(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value != null && (value.toString().equalsIgnoreCase("true") || value.toString().equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(value.toString());
        }
        return null;
    }
}
