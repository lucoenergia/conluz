# Security & Authorization Policy

This policy is MANDATORY. Every REST controller endpoint MUST enforce it via a `@PreAuthorize` clause (delegating to the `@communityAccessGuard` bean when community/object scope is required). **All authorization lives in the controller layer** — services and repositories must contain no access-control logic (no `CommunityAccessGuard` calls, no `AccessDeniedException`); this is enforced by `AuthorizationLocationArchTest`. Within that layer the rules themselves live in **pure policies** (`domain/admin/community/access/policy`), and the guards are adapters over them — see "Policies and guards" below. The `@Operation` description MUST state the required role(s) so Swagger matches the guard. No endpoint may rely on being "internal" — every endpoint is authorized.

## Roles
- **Platform admin** — `User.isPlatformAdmin() == true` → authority `ROLE_PLATFORM_ADMIN`.
- **Community admin** — active membership with `CommunityRole.COMMUNITY_ADMIN`.
- **Member / regular user** — active membership without admin role.

A membership is **active** when it is accepted and enabled (ADR-0003 §2). A pending membership (not
yet accepted) and a disabled one grant nothing: their holder is answered exactly like someone with no
membership in that community. The two states are independent, and the roster
(`GET /api/v1/communities/{communityId}/memberships`) shows both. Whether a membership is active is
decided only by `CommunityMembership.isActive()`, and in queries by
`ActiveMembershipJpql.ACTIVE_MEMBERSHIP`; `MembershipStateArchTest` enforces it. Owning a supply is
not access: any membership counts for it, pending or disabled included (#341).

## Role privileges

What each role may do, in prose. Not to be confused with the `capabilities`
objects the API returns, which report one endpoint's decision each and are listed in
[`capability-inventory.md`](capability-inventory.md).

- Platform admins can:
  - List, view, create and edit communities, and enable and disable them. A community's aggregated
    data (name, member count, supply count, admin names) is theirs; its members' data is not.
  - Invite, list, re-invite, enable, disable and delete a community's admins (`…/communities/{communityId}/admins`,
    #395, MEM-041), but never enable or disable their own admin membership: that is refused with 403 (MEM-043). Deleting one is refused while they own a supply in the community (MEM-029), and is allowed
    when they are its last active admin; the platform admin then invites a new one.
  - Read any community's contact channels (`GET …/communities/{communityId}/contact`, CTC-001): as the
    last-resort contact of users who cannot sign in, the operator needs them to route those users to
    their community. Replacing them is the community admins' only (CTC-002).
  - List the platform admins (`GET /api/v1/platform-admins`), and revoke the role
    (`POST /api/v1/users/{userId}/revoke-platform-admin`).
  - Read and edit their own account, as any user does (`GET /api/v1/users/current`,
    `PUT /api/v1/users/profile`, `PUT /api/v1/users/current/password`), and deregister from the platform
    (`POST /api/v1/users/current/deregister`, ACC-025), which revokes the role unless they are the last enabled
    platform admin.
  - Invite a person to the platform-admin role, and resend or revoke a pending invitation
    (`POST /api/v1/platform-admins/invite`, `…/{userId}/invitation/resend|revoke`). Inviting grants
    nothing: the role is granted only when the person accepts with the link and the confirmation code
    the inviter gives them out of band (ADR-0004, ACC-014). Apart from the first admin, created by
    `/init`, that is the only way to hold it: granting by id was removed in #447.
- Community admins (scoped to the community they administer) can:
  - Enable and disable the memberships of their members (`POST /api/v1/communities/{communityId}/memberships/{userId}/enable|disable`),
    which only an active admin of the community may do: no platform-admin bypass, and an admin's
    membership is answered 404 (MEM-027). Their own membership is refused with 403, whatever its role (MEM-043).
  - Edit the member record of any membership of their community, theirs included, whatever its role
    and state (`PUT /api/v1/communities/{communityId}/memberships/{userId}/record`): only an active
    admin of the community, with no platform-admin bypass. The account is never written (MEM-028).
  - Register, import, invite, view, list and remove members, and remove the community's other admins
    (`DELETE /api/v1/communities/{communityId}/memberships/{userId}`). Their own membership is refused
    with 403 (MEM-034); a caller who cannot see the community gets 404. They do **not** change a member's
    account: no operation enables or disables an account, which is shared by every community the person belongs to
    and whose email receives password recovery; only the operator does, by hand (#415, ACC-008, ACC-024). Removing a member's last membership also deletes
    their account, unless they are a platform admin or own a supply (MEM-040, ADR-0009 §5); a request to
    erase a person's account beyond that is handled by an operator, following
    [`docs/ops/account-erasure.md`](../ops/account-erasure.md). A member's data in a community is
    edited on their member record (MEM-028); a member is suspended in one community by disabling their
    membership (MEM-027).
  - Import, create, edit, view, list and remove supplies of those members.
  - Create, edit, view, list and remove plants.
  - Create, edit, view, list and remove sharing agreements.
  - Manage supply/plant config (Huawei, Datadis, Shelly).
  - Replace the community's contact channels (`PUT …/communities/{communityId}/contact`, CTC-002), with
    no platform-admin bypass: a platform admin who is not a member is answered 404.
  - Get consumption and production data of any supply or plant they administer.
- Regular users (non-admins) can:
  - See data about supplies they own.
  - See production data of their community/communities.
- The holder of a suspended membership (accepted and disabled) can read that community's contact channels
  (`GET …/communities/{communityId}/contact`, CTC-001), with the response a member gets, and nothing else of the
  community: every other endpoint answers them as someone with no membership in it (MEM-043). The guard is
  `canReadCommunityContact`, used by that endpoint alone. `getCurrentUser` lists these memberships apart
  (MEM-006).
- Any authenticated user can get prices.
- Any user can modify their **own contact details** — email, address and phone number — through
  `PUT /api/v1/users/profile`. An account's name, DNI (`personalId`) and number are not changed by
  any endpoint once it is created (#447, ACC-008); a community keeps its own name and member number
  for each member on the member record (MEM-028). Nobody may enable or disable their own membership (MEM-043).

### What a platform admin does **not** get

Being a platform admin is scoped to the bullets above — communities, their admins, and the
platform-admin role. It confers **no access to another person's account or to a community's
memberships** (#446, ACC-020, MEM-031): `GET /users` and `GET /users/{userId}` are refused, and so is
every endpoint under `…/memberships` (the roster, member records, invitations, member state, role,
deletion, investment and payback). Deleting a community admin's membership goes through `…/admins`
(MEM-041), never through `…/memberships`. A platform admin who is also a member or admin of a community
keeps exactly what that membership gives, in that community only. The only personal data a platform
admin without memberships can obtain about someone else is a community admin's, through `…/admins`
(MEM-021).

Nor does it confer **any access to a supply, plant or sharing agreement**: on those, a platform
admin who neither administers the owning community nor owns the supply is answered exactly like any
other stranger, with a **404**. This is deliberate (`c8bd9554`, "Reviewed and fixed some
missconceptions of the privilege surface of platform admin users"), and every affected endpoint's
`@Operation` description says so — e.g. `GET /supplies/{supplyId}` reads *"Required: Community Admin
of the supply's community, or the supply owner."* Do not "restore" the bypass as if it were an
oversight.

The consequence is an asymmetry that is intended, not a bug: on **community-scoped** endpoints a
non-member platform admin gets **403** (`isMemberOfCommunity`, `canReadCommunityProduction`,
`canListSupplies`, `canListPlants`, `canManageMemberships`), because they *can* see the
community and the denial leaks nothing. The one community-scoped exception is replacing the contact
channels (`canManageCommunityContact`), which answers a non-member platform admin **404** as it does
every non-member (CTC-002); on a **single object** they get **404** (`canReadSupply`,
`canReadPlant`, `canReadSharingAgreement`, `canReadUser`, and the member's private
figures), because they cannot see that object and a 403 would confirm it exists. `GET /users` has no
object, so a platform admin who administers no community is answered **403**.

## Enforcement rules for developers and AI agents
- **Every `@PreAuthorize` is either `isAuthenticated()` or exactly one `@communityAccessGuard.<method>(...)` call.** Composite expressions (`and`, `or`, `!`) and `hasRole(...)` are not permitted: an endpoint's decision must have a single name, so it can be reported to a client as a capability (see
[`capability-inventory.md`](capability-inventory.md)) and evaluated outside a request. Enforced by `PreAuthorizeShapeArchTest`; `PreAuthorizePresenceArchTest` additionally requires every handler method to carry one (the `permitAll()` endpoints are an explicit allowlist).
- Platform-wide actions: use the platform guard methods — `canCreateCommunity()`, `canUpdateCommunity(#communityId)`, `canEnableCommunity(#communityId)`, `canDisableCommunity(#communityId)`, `canRevokePlatformAdmin(#userId)` — never `hasRole('PLATFORM_ADMIN')` in SpEL. These are role checks: they take the object id only so the decision has a subject to be named against, they never inspect it, and they never throw. A denial is always **403**, never 404, exactly as `hasRole` behaved.
- Self-service writes get their own endpoint with `isAuthenticated()` and `@AuthenticationPrincipal`, acting on the caller with no id in the path (`PUT /api/v1/users/profile`, `PUT /api/v1/users/current/password`). Prefer that over widening an object-scoped guard: the administrative endpoint keeps its narrow rule, and an endpoint with no id cannot be pointed at somebody else.
- Community-scoped actions: `@PreAuthorize("@communityAccessGuard.<method>(...)")` using the matching guard method (`canManageCommunity`, `canManageMemberships`, `canManagePlant`, `canCreatePlant`, `canManageSharingAgreement`, `canEditSupply`, `canReadUser`, `canListUsers`, `canChangeMemberState`, `canDeleteMembership`, `canEditMemberRecord`).
- Sharing agreements are admin-only for both reads and writes: use `canReadSharingAgreement` (single-agreement reads), `canListSharingAgreements(#plantId)` (the list endpoint) or `canManageSharingAgreement(#plantId)` (creation) — never `canReadPlant` — to guard sharing-agreement endpoints, so a future endpoint does not silently reopen member-level read access.
- Partition-coefficient reads scoped to a single supply use `canReadSupplyPartitionCoefficients(#supplyId)` — all three of them, history included. It is the same decision as `canReadSupply` (community admin **or** the supply owner) and is kept as its own method so a coefficient read and a plain supply read can diverge without touching call sites. Coefficients describe the owner's own share of a plant's production, so they are not admin-only; what the owner must not see is *pending* periods, and that is enforced by the read (history passes `includePending = isCommunityAdminOfSupply`; the active and at-timestamp reads exclude pending for everyone), never by refusing the request.
- Reaching an object **through another aggregate does not relax its rule**. `GET /users/{userId}/supplies` is guarded by `canListSuppliesOfUser`, not `canReadUser`, because the payload is supply data: a caller who may read the *user* through one community still may not read supplies they neither administer nor own, exactly as `GET /supplies/{supplyId}` tells them. When a listing returns objects of another aggregate, guard it with that aggregate's rule, not the parent's.
- Object reads scoped to ownership/community: enforce `canReadSupply` / `canReadCommunity` (or the matching object-scoped guard method) directly in the controller `@PreAuthorize` (never in the service). The guard method itself throws the matching `*NotFoundException` (→ 404) when the caller cannot see the object — controllers MUST NOT add their own `if (!guard.canX(id)) throw ...` / `ResponseEntity.notFound()` boilerplate. See "Error responses for denied access" below.
- List endpoints: compute the visible scope in the controller via the guard (`visibleCommunityIds()` for membership scope, `adminCommunityIds()` for admin-only scope) and pass it as a plain parameter to the service/repository query — the service must not call the guard itself.
- A listing resolved by a **target id** (`/users/{userId}/supplies`, …) is scoped to what the **caller** may see, not to the target. The guard decides whether the caller may ask; it does not widen what comes back. Derive the scope from the listed aggregate's own policy — the set form of its single-object read rule — so that no row is returned that the object's own `GET` would answer 404 on for the same caller. A guard that admits a caller through *any one* community says nothing about the target's other communities: `GET /users/{userId}/supplies` uses `visibleSuppliesOfUser` (`SupplyAccessPolicy.visibleSuppliesOwnedBy`, the set form of `isVisible`) for exactly this reason (#326). The same holds for a listing with no target: `GET /users` is admitted by `canListUsers` but scoped by `visibleUsers` (`UserAccessPolicy.visibleUsers`, the set form of `canSee`), not by `visibleCommunityIds()` (#336). Pin the equivalence with a policy test over a matrix of callers and rows.
- `isAuthenticated()` alone is acceptable ONLY for endpoints any authenticated user may call without object scope (e.g. `GET /prices`). Otherwise use a `@communityAccessGuard` method.
- Self-service: enabling or disabling one's own membership MUST be rejected for everyone, including admins (MEM-043). That rule lives inside the policies rather than in SpEL: `canChangeMemberState` settles the community first and then refuses the caller's own membership with a 403, before the role check that answers 404 to an admin's membership; `canDeleteMembership` likewise settles the community first and then refuses deleting one's own membership with a 403 (MEM-034), while demoting oneself stays allowed (`canManageMemberships`, subject to MEM-033) and a platform admin may still delete their own admin membership through `…/admins` (MEM-041); `canChangeCommunityAdminState` refuses a platform admin's own admin membership as `canRevokePlatformAdmin` refuses their own role. No endpoint enables, disables (#667, ACC-024) or deletes (#663) an account: an account is deleted only with its last membership (MEM-040), and disabled only by the operator.
- Self-service edits go through their **own endpoint**, not through a widened guard: `PUT /api/v1/users/profile` is `isAuthenticated()` and acts on the caller, so it needs no object-scoped rule and cannot be pointed at anyone else. Add a self-service endpoint rather than a self branch when a user needs to change their own data.
- New endpoints without an authorization clause are NOT permitted. Add a controller test for every endpoint asserting **401** (no token); **404** when an authenticated caller cannot see the targeted object (object-scoped denial); and **403** when the caller can see the object but lacks permission for the action (role/scope denials and self-service).

## Error responses for denied access (401 / 403 / 404)

To avoid leaking the existence of resources, denials are mapped by **visibility**, not just by role:
- **401 Unauthorized** — the request is unauthenticated.
- **404 Not Found** — the authenticated caller **cannot see** the targeted object (it does not exist, or it is outside everything they may read). Returning 403 here would reveal that the object exists.
- **403 Forbidden** — the authenticated caller **can see** the object but is **not permitted to perform this action** (e.g. a non-admin community member hitting a community-admin-only endpoint). They already know it exists, so nothing leaks. Also used for platform-wide role checks (the `PlatformAccessGuard` methods, which never answer 404) and self-service guards (enabling/disabling/deleting one's own account).

How this is enforced (centralized in the guard — no controller boilerplate):
- Object-scoped `@communityAccessGuard` methods perform a **visibility gate then an authorization check**: they **throw the matching `*NotFoundException`** (`CommunityNotFoundException`, `SupplyNotFoundException`, `PlantNotFoundException`, `UserNotFoundException`, `SharingAgreementNotFoundException`) when the caller cannot see the object, and otherwise **return** whether the action is allowed (`false` → 403). They return `false` (never throw) only when the caller is unauthenticated, so anonymous requests become 401.
- Controllers reference the guard directly in `@PreAuthorize` (e.g. `@PreAuthorize("@communityAccessGuard.canReadSupply(#id)")`); they add **no** not-found/forbidden boilerplate. A `*NotFoundException` thrown during `@PreAuthorize` evaluation is mapped to 404 by the global `@RestControllerAdvice` handlers; a `false` result is mapped to 403 by `ConluzAccessDeniedHandler` (or 401 for anonymous callers).
- This is why an object-scoped denial must NEVER be left to fall through to a 403 when the caller cannot see the object — the guard decides 404 vs 403. Throwing a domain `*NotFoundException` from the guard does not violate the "only `ConluzAccessDeniedHandler` references `AccessDeniedException`" rule (it is a different exception type).

### Password change required (403)

A user whose `mustChangePassword` flag is set (their password was chosen by someone else) is refused **every**
authenticated request with 403 and the `USER_PASSWORD_CHANGE_REQUIRED` code, except reading the current user
(`GET /api/v1/users/current`), changing the password (`PUT /api/v1/users/current/password`) and logging out
(`POST /api/v1/logout`). Those three are declared once, in `PasswordChangeAllowedEndpoints`.

- The refusal is not an access rule: it depends on the caller's account state, not on the resource or the action.
  It is answered by `PasswordChangeRequiredFilter`, right after the token has authenticated the caller and before
  any `@PreAuthorize`, so it takes precedence over a 404 or a guard's 403, and it reads the flag from the principal
  already loaded, without a query. It is not logged.
- Public endpoints (`PublicEndpoints`) carry no principal and are unaffected.
- Every endpoint the filter can refuse documents the code: with `@ForbiddenErrorResponse` when its authorization can
  also answer 403, or with `@PasswordChangeRequiredErrorResponse` alone when it cannot (an `isAuthenticated()`
  endpoint, or a guard that answers 404 instead). The three allowed ones declare neither.
  `ForbiddenResponseDeclarationArchTest` enforces this against `PasswordChangeAllowedEndpoints`.

## Policies and guards

The rules are written once, in **pure policies** under `domain/admin/community/access/policy`, and
applied by **guard adapters** under `infrastructure/admin/community/access`.

- A policy takes the caller and an **already-resolved** target (or `null`, meaning the lookup found
  nothing) and returns an `AccessDecision`: `NOT_VISIBLE`, `FORBIDDEN` or `ALLOWED`. It has no Spring
  annotations, no repository, no `AuthService`, and throws nothing. `AccessPolicyPurityArchTest`
  enforces this.
- A guard adapter resolves the caller and loads the target, calls the policy, and translates:
  `NOT_VISIBLE` → throw the aggregate's `*NotFoundException` (→ 404), `FORBIDDEN` → `false` (→ 403),
  `ALLOWED` → `true`. An absent caller is `false` before any policy runs (→ 401).
- `CallerMemberships` is the single spelling of the caller's standing — "active community admin of
  X", "can see community X", "is this user". Add membership questions there, not in a guard.
- The second evaluator is real, not hypothetical: every resource response carries a `capabilities`
  object assembled from these policies over already-loaded entities. Each guard is mapped to the
  capability that reports it — or recorded as reported to nobody, with the reason — in
  [`capability-inventory.md`](capability-inventory.md), and the build fails if a new guard is
  neither.

### Null arguments reach a guard only from an unvalidated source

Argument resolution and `@Valid` run **before** `@PreAuthorize`: `InvocableHandlerMethod` resolves
every argument — deserialising and validating the body, converting `String` to `UUID` — and only then
invokes the proxied controller method where method security evaluates the SpEL. A malformed path
variable is therefore a 400, never a null, and a body field carrying `@NotNull`/`@NotBlank` is a 400
before any guard runs (`CreateSupplyControllerTest` omits the required `communityId` and asserts 400,
where a guard-first order would have produced 404).

So a guard can only see a null from a **request-body field with no validation annotation** or a
`@RequestParam(required = false)`. Today that is `CreateUserBody.communityId` (deliberate — a platform
admin may create a user attached to no community). Every other null-argument branch in the guards is defence in depth and is not
reachable over HTTP; do not treat those branches as live behaviour, and do not add null guards for
path variables.

**No access rule may be written outside `..admin.community.access.policy..`.** The split exists so
the same rule can be evaluated two ways: in front of one request, where a denial must become a
status code, and over a page of already-loaded entities, where loading per item would be an N+1 and
an exception would be the wrong answer shape. A rule spelled in a guard would be available only to
the first.

## State conflicts (409)

`409 Conflict` is **not** an authorization outcome — it signals that a request which is authenticated, authorized and well-formed cannot be applied because it **conflicts with the current state of the resource** (a precondition/invariant violation, not a missing permission or a malformed body). Use it — never 400, 403 or 422 — whenever the operation is legal for this caller but the target's state forbids it right now.

Established uses in this codebase:
- **Integration disabled** — hitting a manual sync / config-dependent endpoint while the integration is turned off: `DatadisDisabledException`, `ShellyDisabledException`, `HuaweiDisabledException` (e.g. auto-sync is enabled, so the Huawei manual sync endpoints respond `409`).
- **Invariant would be broken** — an action that would violate a domain invariant, e.g. revoking the last platform admin (`LastPlatformAdminException`), or demoting or removing a community's last active admin (`MembershipLastActiveAdminException`, MEM-033).

Enforcement rules for developers and AI agents:
- Model each conflict as a dedicated domain exception thrown by the **service** (not the controller), and map it to `HttpStatus.CONFLICT` in the module's `@RestControllerAdvice` `*ExceptionHandler` via `errorBuilder.build(message, HttpStatus.CONFLICT)`, with an i18n message key. Do not build the `ResponseEntity` in the controller.
- Document the `409` response on the endpoint's `@Operation`/`@ApiResponse` so Swagger matches the behavior.
- Add a controller test asserting **409** for the conflicting-state case (alongside the 401/403/404 tests required above).
