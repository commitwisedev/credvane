# SCIM provisioning

With SCIM, your identity provider tells Credvane when people join, change name, and leave. **Deactivating or
deleting someone in the identity provider offboards them in Credvane**: their access ends, their exchange tokens and
credentials are revoked (at the source too where possible), and a report is kept (see
[Offboarding](../tasks/offboarding.md)).

Credvane implements SCIM 2.0 users ([RFC 7643](https://datatracker.ietf.org/doc/html/rfc7643),
[RFC 7644](https://datatracker.ietf.org/doc/html/rfc7644)).

## 1. Get the address and token

**People and workloads → Provisioning (SCIM) → Generate token.**

- **SCIM base URL**: `https://<credvane>/scim/v2`
- **Token**: shown once; the identity provider sends it as `Authorization: Bearer <token>`.

Generating a new token replaces the old one at once. **Revoke** stops provisioning.

## 2. Set up the identity provider

### Microsoft Entra ID

Enterprise application for Credvane → **Provisioning** → mode **Automatic**:

- **Tenant URL**: the SCIM base URL
- **Secret Token**: the token

Test the connection, map `userName` to the user's email (`userPrincipalName` or `mail`), assign users or groups, and
start provisioning. Entra deactivates people by setting `active` to `False`, which Credvane treats as offboarding.

### Okta

In the Okta app for Credvane, enable SCIM provisioning with the SCIM base URL, `userName` as the unique identifier,
and HTTP header (bearer token) authentication with the token. Turn on **Create users**, **Update user attributes** and
**Deactivate users**. Okta deactivates people by setting `active` to `false`.

### Keycloak

Keycloak does not send SCIM to applications itself; it needs a community extension. See
[Keycloak: send SCIM to Credvane](keycloak-scim.md). Without one, offboard people in Credvane with
**People and workloads → Users → Offboard**.

## What Credvane does with each request

| Identity provider does | Credvane does |
|---|---|
| Looks a person up (`GET /Users?filter=userName eq "..."`) | Finds them by email |
| Creates a person (`POST /Users`) | Adds them as a member (`userName`, or the primary email, must be an email address). A person who already exists gets `409` |
| Changes the name (`PUT`, or `PATCH displayName` / `name`) | Renames them |
| Deactivates (`active: false` by `PUT` or `PATCH`) | **Offboards them**, as **People and workloads → Users → Offboard** does |
| Deletes (`DELETE /Users/{id}`) | Offboards them too. They stay as a deactivated user so their audit trail and report remain |
| Reactivates (`active: true`) | Lets them sign in again. Credentials revoked when they were offboarded stay revoked |

Notes:

- Only people are provisioned; identities (service identities for workloads and applications) are managed in Credvane.
- Changes of `userName` or email are accepted and ignored: Credvane identifies people by the email they were created
  with.
- Offboarding through SCIM is audited under the **Identity provider (SCIM)** account, and its report says it was
  started by it.
- Supported filters: `userName eq "..."` and `emails.value eq "..."`. Others get `400 invalidFilter`.
- Not supported: groups, bulk operations, sorting, ETags, password changes.
