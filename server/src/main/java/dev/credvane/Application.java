package dev.credvane;

import io.micronaut.openapi.annotation.OpenAPIGroupInfo;
import io.micronaut.runtime.Micronaut;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

@OpenAPIDefinition(
        info = @Info(
                title = "credvane",
                version = "0.0.1"
        )
)
// The versioned admin API (/api/v1/admin) is published as its own document, "admin-v1", separate from the internal
// "credvane" spec above: it is the stable contract automation (Terraform) consumes and the Go provider is generated
// from. Controllers opt in with @OpenAPIGroup("admin-v1"); see openapi.properties for the group's exclusions.
@OpenAPIGroupInfo(
        names = "admin-v1",
        info = @OpenAPIDefinition(
                info = @Info(
                        title = "Credvane Admin API",
                        version = "v1",
                        description = "The versioned admin API for automation (Terraform, CI), authenticated with an "
                                + "admin API key (Authorization: Bearer cat_...). Stable, compatibility-promised "
                                + "surface, separate from Credvane's internal API."
                )
        )
)
// Once any group exists Micronaut only emits per-group files, so the internal API is itself a group ("internal") that
// collects every endpoint without an @OpenAPIGroup (the browser, machine and SCIM APIs). admin-v1 sets
// common-exclude, so these never leak into it, and its own endpoints are grouped, so they never leak into "internal".
@OpenAPIGroupInfo(
        names = "internal",
        info = @OpenAPIDefinition(
                info = @Info(
                        title = "credvane",
                        version = "0.0.1",
                        description = "Credvane's internal API (browser, machine, SCIM, operator). Not a stability "
                                + "contract; the versioned admin API (admin-v1) is the one for automation."
                )
        )
)
public class Application {

    public static void main(String[] args) {
        // No ASCII-art banner when the logs are JSON: a log collector would read it as broken lines.
        boolean json = "json".equalsIgnoreCase(System.getenv("CREDVANE_LOG_FORMAT"));
        Micronaut.build(args).mainClass(Application.class).banner(!json).start();
    }
}
