# Keycloak

Credvane signs people in with OpenID Connect. This guide sets up Keycloak for it: a realm, a client for Credvane, and
an admin group that Credvane maps to its administrators. Any OIDC provider works the same way; Keycloak is what the
local development stack runs.

Credvane talks to one realm and one client. Everyone who can sign in to that client can use Credvane, unless an email
domain is set on **Site settings → General**.

**Shortcut for local development:** `mise run keycloak-setup` does steps 1 to 6 for you (see
[development](../../develop/development.md#keycloak)). The steps below are what it does, for setting it up by hand.

The steps use the Keycloak 24 admin console. Throughout, replace:

| Placeholder | Example | Meaning |
|---|---|---|
| `<keycloak>` | `https://keycloak.example.com` | Keycloak's address |
| `<realm>` | `example` | The realm Credvane uses |
| `<credvane>` | `https://credvane.example.com` | The address people use for Credvane |

## 1. Create the realm

Skip this if you already have a realm for your people.

1. Open `<keycloak>/admin` and sign in.
2. Realm dropdown (top left) → **Create realm**.
3. **Realm name**: `<realm>`. **Enabled**: on. **Create**.

## 2. Create the client for Credvane

This is the account Credvane itself uses to talk to Keycloak.

1. **Clients** → **Create client**.
2. **General settings**
   - **Client type**: OpenID Connect
   - **Client ID**: `credvane`
   - **Name**: Credvane
3. **Capability config**
   - **Client authentication**: **On**. Credvane is a confidential client with a secret.
   - **Authorization**: off.
   - **Authentication flow**: **Standard flow** on. Direct access grants, implicit flow, OAuth device grant and
     **Service accounts roles**: off. Credvane only signs people in through the browser and never calls Keycloak with
     its own identity.
4. **Login settings**
   - **Root URL**: `<credvane>`
   - **Valid redirect URIs**: `<credvane>/oauth/callback/keycloak`
   - **Valid post logout redirect URIs**: `<credvane>/*`
   - **Web origins**: `<credvane>`
5. **Save**.
6. **Credentials** tab → copy the **Client secret**. A deployment sets it as
   `OAUTH_CLIENT_SECRET` (see [deployment](deployment.md#required)); local development keeps it in `.env.local`.

The `keycloak` at the end of the redirect URI is the name of the client in Credvane's configuration
(`micronaut.security.oauth2.clients.keycloak`), not the product. Keep the two in step if you rename either.

## 3. Send group membership in the token

Credvane decides who is an admin from the groups in the person's **ID token**. Keycloak does not send groups unless
the client asks for them.

1. **Clients** → `credvane` → **Client scopes** tab → **credvane-dedicated**.
2. **Add mapper** → **By configuration** → **Group Membership**.
3. Set:
   - **Name**: `groups`
   - **Token Claim Name**: `groups`
   - **Full group path**: **On** (so the claim says `/credvane-admins`). Credvane matches a top-level path to the bare
     name, but a nested group such as `/contractors/credvane-admins` counts only as its full path. With the path off,
     Keycloak sends a nested group as plain `credvane-admins`, and whoever can create a subgroup could make admins.
   - **Add to ID token**: **On**. This is the one Credvane reads.
   - **Add to access token**, **Add to userinfo**: on
4. **Save**.

Check it: **Client scopes** tab → **Evaluate** → pick a user → **Generated ID token**. It should contain
`"groups": ["credvane-admins"]` for a member of the group.

## 4. Create the admin group

1. **Groups** → **Create group** → **Name**: `credvane-admins` → **Create**.
2. Add the people who should administer Credvane: **Users** → the user → **Groups** tab → **Join Group** →
   `credvane-admins`.

`credvane-admins` is Credvane's default admin group. To use a different name, set `CREDVANE_ADMIN_GROUPS` (comma
separated) when starting Credvane, or add the group on **People and workloads → Admins** once you are an admin.

### Using a realm role instead of a group

Credvane also reads the `roles` and `realm_access.roles` claims, so a realm role works too:

1. **Realm roles** → **Create role** → `credvane-admins`.
2. Assign it to users, or to a group (**Groups** → the group → **Role mapping** → **Assign role**).
3. Make sure the role reaches the **ID token**: Keycloak's built-in `roles` scope adds realm roles to the access token
   only. Either add a mapper on **credvane-dedicated** (**By configuration** → **User Realm Role**, **Token Claim
   Name** `roles`, **Add to ID token** on, **Multivalued** on), or rely on the group mapper above.

## 5. Create users

For each person: **Users** → **Add user**.

- **Email**: required. Credvane identifies people by email.
- **Email verified**: on. Credvane requires it: a person whose `email_verified` is not true is refused, so an
  identity provider that lets a user assert an unverified or self-chosen email cannot be used to join a domain-gated
  organization or be resolved as an admin. For a provider that genuinely cannot send the claim and whose email is
  verified and immutable, set `CREDVANE_REQUIRE_VERIFIED_EMAIL=false` (see step 6).
- **First name** / **Last name**: shown in Credvane.
- **Credentials** tab → **Set password**, with **Temporary** off unless you want a password change on first sign-in.

## 6. Point Credvane at the realm

Set these where Credvane runs (for local development, in `.env.local`):

| Setting | Value |
|---|---|
| `OAUTH_ISSUER` | `<keycloak>/realms/<realm>` |
| `OAUTH_CLIENT_ID` | `credvane` |
| `OAUTH_CLIENT_SECRET` | the secret from step 2 |
| `CREDVANE_ADMIN_GROUPS` | optional, default `credvane-admins` |
| `CREDVANE_ADMINS` | optional: emails that are always admins, whatever the token says |
| `CREDVANE_REQUIRE_VERIFIED_EMAIL` | optional, default `true`: require `email_verified` before trusting the email. Set `false` only for a provider that cannot send the claim |

Restart Credvane, open `<credvane>/` and sign in. Use the same host name as in the redirect URI.

## How Credvane decides who is an admin

Someone is an admin when any of these is true:

- their token's `groups`, `roles` or `realm_access.roles` contains a group from `CREDVANE_ADMIN_GROUPS`;
- it contains a group added on **People and workloads → Admins**;
- their email is in `CREDVANE_ADMINS`;
- they were made admin on **People and workloads → Admins** or **People and workloads → Users**.

Groups and emails from configuration are checked on every request and never stored, so the first person to sign in
from the admin group is an admin, and changing the configuration always restores admin access.

## Troubleshooting

| Symptom | Check |
|---|---|
| Keycloak says `Invalid parameter: redirect_uri` | **Valid redirect URIs** must be exactly `<credvane>/oauth/callback/keycloak`, with the host you used in the browser. |
| Signed in, but no admin sections (**Secrets**, **People and workloads**, ...) | Evaluate the ID token (step 3) and look for `groups`. If it is missing, the mapper is not on the ID token. If it is there, compare the name with **People and workloads → Admins** and `CREDVANE_ADMIN_GROUPS`. As a way in, start Credvane with `CREDVANE_ADMINS=<your email>`. |
| `the identity provider did not supply a verified email address` | The user has no email in Keycloak, the `email` scope is not on the client, or **Email verified** is off for the user (step 5). Credvane requires `email_verified` by default; turn it on, or set `CREDVANE_REQUIRE_VERIFIED_EMAIL=false` for a provider that cannot send the claim. |
| After switching realms, still signed in as the old user | Open `<credvane>/oauth/logout` or clear the site's cookies, then sign in again. |
| Logging out shows a Keycloak error | Add `<credvane>/*` to **Valid post logout redirect URIs**. |

## Provisioning

To have Keycloak add people to Credvane and offboard them when they are removed, see
[Keycloak: send SCIM to Credvane](keycloak-scim.md).
