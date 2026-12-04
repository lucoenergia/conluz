# Capability inventory

Every resource response carries a `capabilities` object telling the caller what they may do with
that resource. The values are computed by the **same policies** that authorize the endpoints
(`domain/admin/community/access/policy`), so a client can render its whole UI without re-deriving a
single access rule.

This document is the reference for what is reported and why. The machine-checkable copy is
`src/test/java/org/lucoenergia/conluz/architecture/CapabilityInventory.java`; if the two ever
disagree, that file is right, because the build enforces it.

See also [`authorization-policy.md`](authorization-policy.md) for the rules themselves, and for the
401/403/404 mapping a capability collapses.

## The rules

1. **Authorization only, never state.** A capability answers "may this caller do this?" and nothing
   else. An agreement that is already published still reports `canManage = true` to an admin: the
   admin *is* allowed to manage it, and it is the agreement's `status` that says the action would be
   rejected right now. Clients read both. Folding state in would make the field mean two things and
   leave no way to tell which one denied it.
2. **The same policies as the guards.** An assembler calls the policy a guard calls, and maps
   `ALLOWED` to `true` and anything else to `false`. It holds no rules of its own. `AccessPolicies`
   hands both sides one instance, so they cannot drift.
   `CapabilityGuardEquivalenceTest` computes every capability both ways over a matrix of callers and
   fails if they disagree.
3. **No per-item queries.** A listing must cost the same number of statements whatever its page
   holds. Most capabilities are decided from the caller's memberships and the entity already loaded,
   so they cost nothing; where a rule needs more (the target's memberships, an agreement's plant, a
   coefficient period's plant and agreement), it is loaded **once for the page** — by the controller,
   or by an assembler that takes the whole page (`UserCapabilitiesAssembler.assembleAll…`,
   `PartitionCoefficientCapabilitiesAssembler.assembleAll`). `ListEndpointQueryCountTest` compares one
   item against five on all eight listings and on the three coefficient reads;
   `CoefficientWriteQueryCountTest` does the same for the write endpoints that return coefficients.
4. **References carry no capabilities.** The `*ReferenceResponse` types in `shared/web/reference` are
   identifiers, not resources. When a response embeds a reference the client may navigate to, the
   permission to open it is a capability of the **embedding** resource, named `canRead<Reference>`,
   and it is computed from the rule of **the endpoint that following the reference calls** — so a
   link that is shown can never be refused. The cases implemented today:

   | Embedding response | Reference | Capability | Rule of |
   |---|---|---|---|
   | `PlantResponse` | `supply` | `capabilities.canReadSupply` | `GET /supplies/{supplyId}` |
   | `PartitionCoefficientResponse` | `sharingAgreement` | `capabilities.canReadSharingAgreement` | `GET /plants/{plantId}/sharing-agreements/{sharingAgreementId}` |

   A new reference a client may follow gets a row here, a capability on its embedding resource, and
   an equivalence assertion against that endpoint's guard.

Nested value objects (contract, distributor, Shelly, files) carry no capabilities either, and
neither do the responses of `permitAll` or plain `isAuthenticated()` endpoints — including
`PUT /users/current/password`, `POST /users/current/deregister` and `POST /users/current/invitations/accept`,
which any authenticated caller may use on themselves. The exception is `PUT /users/profile`: it answers with the caller's
`UserResponse`, which carries the user capabilities like every other `UserResponse`, assembled for
the caller on their own record. No capability reports the endpoint itself, since any authenticated
caller may use it. A partition coefficient
period is not a resource a caller acts on either; it carries capabilities only because of rule 4.

## What is reported

### Platform — `PlatformCapabilitiesResponse`

Returned only by `GET /api/v1/users/current`. These are facts about the caller, not about a user, so
they are deliberately **not** on `UserResponse`: that type is frequently somebody else, and a client
must not read another person's record and conclude something about its own permissions.

| Capability | Guard | Endpoint |
|---|---|---|
| `canCreateCommunity` | `canCreateCommunity` | `POST /communities` |
| `canListUsers` | `canListUsers` | `GET /users` |
| `canAdministerPlatform` | *(no guard — see below)* | — |
| `canListPlatformAdmins` | `canListPlatformAdmins` | `GET /platform-admins` |
| `canInvitePlatformAdmins` | `canManagePlatformAdminInvitations` | `POST /platform-admins/invite` |
| `canSyncPrices` | `canSyncPrices` | `POST /prices/sync` |

`canListPlatformAdmins`, `canInvitePlatformAdmins` and `canSyncPrices` sit on the **platform** scope
because none of them names a resource.
`canAdministerPlatform` gates a *surface* — the communities administration page, the platform
overview, the landing route.

`canListUsers` stays in the contract, but is not a platform admin's any more (#446, ACC-020): it is
`true` only for an active community admin of at least one community, a platform admin included only
when it is one. `canCreateUsers`, which reported creating a user with no community, was removed with
that endpoint (#447).

Note what `canAdministerPlatform` is *not*. `GET /api/v1/communities` is deliberately ungated — any
authenticated caller may call it, scoped to the communities they can see — so who reaches the
communities **administration page** is not a fact about that listing. It is a decision about
administering the platform, and this is the capability that says so.

Five of the six coincide today, and the doc says so rather than leaving a reader to discover it:
`canCreateCommunity`, `canAdministerPlatform`, `canListPlatformAdmins`, `canInvitePlatformAdmins` and
`canSyncPrices` are the *same expression*, all reading `PlatformAccessPolicy.canAdministerPlatform` —
there is no `canCreateCommunity`, `canListPlatformAdmins`, `canInvitePlatformAdmins` or `canSyncPrices`
policy method. They answer different questions — "may I open the administration surface", "may I create
a community", "may I see who the platform admins are", "may I invite a platform admin", "may I
re-synchronise the prices" — and are kept apart so any one can
diverge without a call site changing, the same argument made below for the sharing-agreement pair.
`canCreateUsers` used to be another, through the platform-admin branch of
`UserAccessPolicy.canCreateIn`; it diverged in #446, which is the reason for keeping them apart, and was
removed with the endpoint it reported in #447.

The cost of that, stated plainly: while they coincide **no test can tell them apart**, so swapping
one for another would be caught only once the rules diverge. The guard against it is a comment on
`PlatformCapabilitiesAssembler` and the `isPlatformAdmin` assertion described under "Capabilities
with no guard".

### Community — `CommunityResponse.capabilities`

| Capability | Guard |
|---|---|
| `canRead` | `canReadCommunity` |
| `canUpdate` | `canUpdateCommunity` |
| `canEnable` | `canEnableCommunity` |
| `canDisable` | `canDisableCommunity` |
| `canManageAdmins` | `canManageCommunityAdmins` (invite, list, resend and revoke the invitation of and delete the community's admins; enabling and disabling them is guarded by `canChangeCommunityAdminState`, the same callers less their own admin membership, reported to nobody — see below) |
| `canManage` | `canManageCommunity`; `canManageCommunityContact` (replace the contact channels: the same callers allowed, but a non-member platform admin is answered 404 rather than 403) |
| `canManageMemberships` | `canManageMemberships` |
| `canRegisterMembers` | `canRegisterMembers` |
| `canInviteMembers` | `canInviteMembers` (bulk send of first invitations, or of the invitations of selected members) |
| `canManageMembershipInvestment` | `canManageMembershipInvestment` |
| `canListPlants` | `canListPlants` |
| `canCreatePlants` | *(no guard — see below)* |
| `canReadProduction` | `canReadCommunityProduction` |
| `canListSupplies` | `canListSupplies` |

`canUpdate`, `canEnable`, `canDisable` and `canManageAdmins` are platform-wide decisions: administering
a community does not confer them. `canReadProduction` and `canListSupplies` are the opposite — membership, not
administration, so a platform admin who is not a member gets neither. Nor does it get `canManageMemberships`:
the roster belongs to the community's own admins (#446, MEM-031, ACC-020). `canManageMemberships` reports the
roster, the role change and the deletion; the membership creation it also covered, and `canCreateUsers`, were
removed with their endpoints in #447.

### Supply — `SupplyResponse.capabilities`

| Capability | Guard |
|---|---|
| `canRead` | `canReadSupply` |
| `canEdit` | `canEditSupply` |
| `canDelete` | `canEditSupply` |
| `canReadPartitionCoefficients` | `canReadSupplyPartitionCoefficients` |
| `canCreatePlant` | `canCreatePlant(supplyCode)` |
| `canTransferOwnership` | `canTransferSupplyOwnership` |
| `canImportHourlyCurve` | `canImportSupplyHourlyCurve` |

The owner's shape is the one no role name conveys: they may read their supply and the coefficients
describing their own share, but may not edit it or hang a plant off it.

### Plant — `PlantResponse.capabilities`

| Capability | Guard |
|---|---|
| `canRead` | `canReadPlant` |
| `canManage` | `canManagePlant` |
| `canListSharingAgreements` | `canListSharingAgreements` |
| `canManageSharingAgreements` | `canManageSharingAgreement(plantId)` |
| `canReadSupply` | `canReadSupply(plant.supply.id)` |

`canReadSupply` is rule 4 above. Listing plants is open to any member; the supply behind one is not.

### Sharing agreement — `SharingAgreementResponse.capabilities`

| Capability | Guard |
|---|---|
| `canRead` | `canReadSharingAgreement` |
| `canManage` | `canManageSharingAgreement(plantId, agreementId)` |

Both are the same rule today, and every endpoint returning an agreement already demands it — so no
caller can observe a `false`: one who would have was refused the response. They are reported anyway
because clients read capabilities uniformly, and the two rules are kept apart so they can diverge
without a call site changing.

### Partition coefficient — `PartitionCoefficientResponse.capabilities`

| Capability | Guard |
|---|---|
| `canReadSharingAgreement` | `canReadSharingAgreement(plantId, sharingAgreementId)` |

This is rule 4: a period's `sharingAgreement` is a reference, so the period says whether following
it would succeed. It is computed from `SharingAgreementAccessPolicy.canReadThroughPlant` — the rule
of the endpoint the link opens — over the period's **plant**, not the supply's community. A plant can
be repointed at a supply of another community, taking its coefficients with it, so the two
communities are not guaranteed to match. A period whose plant or agreement no longer resolves
answers `false`.

Every response that embeds `PartitionCoefficientResponse` carries it:
`GET /supplies/{supplyId}/partition-coefficients`, `…/partition-coefficients/active`,
`GET /plants/{plantId}/partition-coefficients/active`, and the replace, activate, deactivate, close
and reopen endpoints under `/plants/{plantId}/sharing-agreements/{sharingAgreementId}/partition-coefficients`.
On the plant and write endpoints it is effectively always `true` — they already demand the same
admin rule — but it is computed, not assumed, and its cost is pinned like any other.

**What depends on it.** conluz-web links each period to
`/production/{plantId}/sharing-agreements/{sharingAgreementId}`, a route guarded client-side on the
plant's `canListSharingAgreements`, not on this capability's guard. The link is safe to show only
while **`canReadSharingAgreement` ⇒ `canListSharingAgreements`**. That holds today because both
reduce to "active community admin of the plant's community", and
`CapabilityGuardEquivalenceTest.readingACoefficientsSharingAgreementImpliesListingThePlantsAgreements`
asserts it over the caller matrix. Whoever splits those rules must keep the implication, or have the
web gate the link on both capabilities.

### User — `UserResponse.capabilities`

| Capability | Guard |
|---|---|
| `canRead` | `canReadUser` |
| `canRevokePlatformAdmin` | `canRevokePlatformAdmin` |
| `canListSupplies` | `canListSuppliesOfUser` |

A community admin may not change another user's account, whatever their role in that user's
communities (#415, ACC-008), and neither may a platform admin (#446, ACC-020). A platform admin receives another user's
`UserResponse` only through a community it administers, and then gets what a community admin gets,
plus `canRevokePlatformAdmin`, which stays for the role management. `canEdit` and
`canGrantPlatformAdmin` were removed in #447 with the endpoints they reported: an account is no longer
edited by id, and the role is granted only by accepting an invitation (ACC-014). `canDelete` was removed
in #663 with `DELETE /users/{userId}` (ADR-0009 §7): an account is deleted only with its last membership
(MEM-040). `canEnable` and `canDisable`, which were `false` for every caller and target, were removed in #667 with
`POST /users/{userId}/enable|disable` (ADR-0009 §2, ACC-024): an account is disabled only by the operator.

`canListSupplies` predicts whether `GET /users/{userId}/supplies` is **allowed**, and it predicts
that exactly: the guard behind it is unchanged by what the listing returns. What the listing is
**scoped to** is a separate question, answered by `SupplyAccessPolicy.visibleSuppliesOwnedBy` — the
set form of the rule `GET /supplies/{supplyId}` applies one supply at a time. The user themselves
receives every supply they own; anyone else receives only those in the communities they administer.
So an admin of A, listing a member of A and B, gets A's supplies and none of B's, and every supply
the listing omits is one `GET /supplies/{supplyId}` would answer 404 on for them (#326). Being let
through by the guard never widens what comes back.

`GET /users` follows the same split. `platform.canListUsers` predicts whether it is **allowed**; what
it is **scoped to** is `UserAccessPolicy.visibleUsers`, the set form of the rule
`GET /users/{userId}` applies one user at a time. Every caller, a platform admin included (#446),
receives themselves and the users with an active membership in a community they **administer** —
not those of a community they merely belong to. So an admin of A who is a plain member of B gets A's
users and none of B's, and every user the listing omits is one `GET /users/{userId}` would answer 404
on for them (#336).

The same scope bounds what each row's `memberships` map carries: everything for the caller's own row;
otherwise only the memberships in communities the caller administers —
what `GET /communities/{communityId}/memberships` would show them. A row no longer reveals a user's
role in a community the caller has nothing to administer. The capabilities on the row are assembled
from the user's **full** memberships *before* the response narrows them, so the narrowing cannot move
any of them.
`GET /users/{userId}` narrows its `memberships` by the same scope, so asking for the user directly
does not reveal what the listing withholds.

Contact details go through `PUT /users/profile`, which any authenticated caller may use and so needs
no capability. `canRevokePlatformAdmin` is always `false` when the user is the caller — nobody may strip their
own role, admins included.

### Platform admin — `PlatformAdminResponse.capabilities`

Each row of `GET /api/v1/platform-admins`.

| Capability | Guard |
|---|---|
| `canRevoke` | `canRevokePlatformAdmin` |
| `canResendInvitation` | `canManagePlatformAdminInvitations` |
| `canRevokeInvitation` | `canManagePlatformAdminInvitations` |

`canRevoke` reads the same policy as `UserResponse.capabilities.canRevokePlatformAdmin`, and like it is always
`false` on the caller's own row. It is decided from the caller and the row's id alone, so the list
costs no query per row.

The last-platform-admin rule is **not** part of it (rule 1): revoking the last enabled platform admin
is refused with 409 `USER_LAST_PLATFORM_ADMIN`, and that is state. The row reports it separately as
`revocable`, computed per row from the loaded list by the same `LastPlatformAdminRule` the revoke
applies: false only for the last enabled platform admin, true for a disabled one. A client offers the revoke when both are `true`.

The list also holds the pending invitations to the role (ADR-0004 §7). `canResendInvitation` and
`canRevokeInvitation` read the same policy as the guard of `POST /platform-admins/invite`, `…/{userId}/invitation/resend`
and `…/{userId}/invitation/revoke`, and are `true` on **every** row for a platform admin, including
rows without an invitation: whether a row is a pending invitation is state, reported as the row's
`invitation` (rule 1). A client offers the role's revoke only on rows without an invitation, and the
invitation's resend and revoke only on rows with one. On a pending row `revocable` and `enabled` are
`null`, since the row holds no role and tells nothing about the account.

### Membership — `MembershipResponse.capabilities`

| Capability | Guard |
|---|---|
| `canUpdateRole` | `canManageMemberships(communityId)` |
| `canDelete` | `canDeleteMembership(communityId, userId)` |
| `canManageInvestment` | `canManageMembershipInvestment(communityId)` |
| `canReadPayback` | `canReadMembershipPrivateData(communityId, userId)` |
| `canInvite` | `canInviteMembers(communityId)` (invite, resend and revoke the invitation) |
| `canEnable` | `canChangeMemberState(communityId, userId)` |
| `canDisable` | `canChangeMemberState(communityId, userId)` |
| `canEditRecord` | `canEditMemberRecord(communityId)` |
| `canListSupplies` | `canListSuppliesOfUser(userId)` |

None of these has a platform-admin branch (#446, MEM-031): a platform admin who is not an active
admin of the community gets every one of them `false`, and is refused the roster that carries them.

`canUpdateRole` is decided on the community alone: any active admin of it may demote any admin,
themselves included (#449, MEM-034). `canDelete` is the same rule except on the caller's own row,
where it is `false`: an admin removes any other admin or member, never themselves (#669, MEM-034).
It is decided per row from the caller and the row's user id, with no query. The last-active-admin
rule is **not** part of them (rule 1): demoting or deleting the community's last active admin is refused with
409 `MEMBERSHIP_LAST_ACTIVE_ADMIN` (MEM-033), and that is state. The row reports it separately as
`MembershipResponse.lastActiveAdmin`, computed per row from the loaded roster by the same
`LastActiveCommunityAdminRule` the role change and the deletion apply, with no query. A client
offers the demotion or the removal when the capability is `true` and `lastActiveAdmin` is `false`.
Deleting a membership whose member owns a supply in the community is refused with 409
`MEMBERSHIP_OWNS_SUPPLIES` (MEM-029), which is state too: the row reports it as
`MembershipResponse.ownsSupplies` (MEM-042), from one query for the whole roster that shares its
condition with the deletion's check, and `CommunityAdminResponse.ownsSupplies` does the same for the
platform admin's deletion of an admin (`DELETE /communities/{communityId}/admins/{userId}`, MEM-041).
A client offers the removal only when `ownsSupplies` is `false` too.

`canEnable` and `canDisable` are the way a community admin suspends a member, since they may not
disable the account (#415, MEM-027). They are decided on the membership in hand, role included: only
an active admin of the community, and only on a `COMMUNITY_MEMBER` membership, so an admin's row
reports both `false` — the platform admin suspends admins through `/communities/{communityId}/admins`
(`canManageAdmins`). The caller's own row reports both `false` too: nobody suspends their own membership (MEM-043),
which the guard refuses with 403 rather than the 404 an admin's membership gets. Both stay `true` whatever the membership's current state; whether it is enabled
right now is `MembershipResponse.enabled`. They are separate fields, like the user's and the
community's `canEnable`/`canDisable`, because they are separate controls to offer.

`canEditRecord` is the way a community admin changes a member's data, since they may not edit the
account (#416, MEM-028). Unlike `canEnable`/`canDisable` it does not depend on the membership in
hand: any membership of the community may be edited, an admin's and the caller's own included, so
it is decided on the community alone — only an active admin of it, with no platform-admin bypass —
and assembled with no query. It stays `true` whatever the record holds; that an admin's record must
keep a contact email is answered by the request (400 `MEMBERSHIP_WITHOUT_CONTACT_EMAIL`).

`canListSupplies` is the user's `canListSupplies`, reported on the membership because
`MembershipResponse.user` is a reference by id that carries no capabilities (#448): the roster offers
a member's supplies on their row. It needs every membership of the member, so it is the one
membership capability that may query — once for a single membership, once for a whole roster.

## What is not reported

### Guards reported to nobody

| Guard | Why |
|---|---|
| `isCommunityAdminOfSupply` | Shapes a response body rather than gating a request — the partition-coefficient history passes it as `includePending`. A client that knew it would learn nothing the response does not already show. |
| `isMemberOfCommunity` | The rule behind `canReadCommunityProduction` and `canListSupplies`, which are what the endpoints use and what the community reports. Naming it again would report one decision twice. |
| `visibleCommunityIds` | A scope for a query, not a decision about an object. The listing it scopes reports its own capabilities on each item. |
| `adminCommunityIds` | As above. |
| `visibleSuppliesOfUser` | As above: it bounds which of a user's supplies `GET /users/{userId}/supplies` returns, after `canListSuppliesOfUser` — reported as `user.canListSupplies` and `membership.canListSupplies` — has let the request through. |
| `visibleUsers` | As above: it bounds which users `GET /users` returns, and which of their memberships each row carries, after `canListUsers` — reported as `platform.canListUsers` — has let the request through. |
| `isCurrentUser` | A fact the client already has. The rules that care about it fold it in and are reported themselves. |
| `canChangeCommunityAdminState` | `canManageCommunityAdmins` — reported as `community.canManageAdmins` — with the caller's own admin membership left out (MEM-043). Which row is the caller's own is a fact the client already has, and the admins listing carries no capabilities per row. |
| `canReadCommunityContact` | `canReadCommunity` — reported as `community.canRead` — and, beyond it, the holder of a suspended membership of the community (MEM-043, CTC-001). That holder is never sent the community, so no capability could reach them; they learn of it from `suspendedMemberships` on the current user, which exists to offer this one read. |

### Capabilities with no guard

`community.canCreatePlants` has none: creating a plant always names a supply, so no endpoint asks
the question community-wide. The community reports it anyway, because a client has to decide whether
to offer the action before any supply is chosen. It is backed by `PlantAccessPolicy.canCreateIn`,
which is the community-admin half of `canCreate`, and a policy test pins the two together.

A `true` here is necessary but not sufficient for any particular supply —
`SupplyCapabilitiesResponse.canCreatePlant` answers that.

`platform.canAdministerPlatform` has none either, for a different reason: no endpoint asks the
question at all. It gates a surface rather than an action, and every endpoint behind that surface
reports its own decision — the client needs a name for "may I open this at all", which is what this
is. It reads `PlatformAccessPolicy.canAdministerPlatform` directly, the same rule the platform guards
adapt.

Having no guard means `CapabilityGuardEquivalenceTest` cannot cover it, and asserting it against
`PlatformAccessPolicy.canAdministerPlatform` would only re-run the line the assembler itself runs. So
its anchor is an assertion in `MembershipAndPlatformCapabilitiesAssemblerTest` that it equals the
`isPlatformAdmin` flag, over the whole caller matrix. That assertion hard-codes today's rule on
purpose: if `canAdministerPlatform` ever stops being `isPlatformAdmin`, it must be **changed
deliberately** as part of deciding what the rule now is, never adjusted to whatever the code has
started returning.

## How to add a capability

1. **Put the rule in a policy.** `..admin.community.access.policy..`, returning an `AccessDecision`.
   Never in a guard, never in an assembler — `AccessPolicyPurityArchTest` and the split exist so the
   same rule can be evaluated in front of one request and over a page.
2. **Give the endpoint a guard method** that adapts the policy, and reference it from a single
   `@PreAuthorize` (`PreAuthorizeShapeArchTest` allows exactly one call).
3. **Add the field** to the resource's `*CapabilitiesResponse`, as a `boolean` listed in the
   class-level `@Schema(requiredProperties = {...})` with a `description`. Use the builder.
4. **Assemble it** in the resource's assembler, from the policy, mapping `ALLOWED` to `true`. If the
   rule needs data the entity does not carry, load it **once per page** — in the controller, or in an
   assembler method that takes the whole page — never per item. If a client will use the capability
   to decide something another guard enforces (a client-side route, say), assert that implication
   too.
5. **Record it** in `CapabilityInventory`: map the guard to `(resource, field)`, or mark the guard
   `SERVER_ONLY` with the reason, or add the capability to `withoutGuard()`. The build fails until
   you do.
6. **Extend the equivalence test** so the new field is computed both ways, and the **HTTP test** for
   that resource so a client's view of it is asserted. A capability with **no guard** has nothing to
   be equal to, so it is omitted there — say so in a comment, and give it an anchor in its assembler
   test that does not merely re-run the assembler's own line.
7. **Refresh the OpenAPI snapshot** (`cp build/openapi/api-docs.actual.json
   src/main/resources/api/docs/api-docs.json`) in the same commit, and note the change for
   `conluz-web` — a new required field is a breaking change for a generated client.
8. **Update this document.**

## Where the tests are

| Test | What it defends |
|---|---|
| `CapabilityCoverageArchTest` | Every guard is classified, every field is backed by one, nothing stale in either direction. |
| `CapabilityGuardEquivalenceTest` | Every capability equals its guard's outcome, over a matrix of callers. |
| `ListEndpointQueryCountTest` | No listing issues a query per item. |
| `CoefficientWriteQueryCountTest` | The write endpoints returning coefficients build their response at a fixed cost. |
| `*CapabilitiesAssemblerTest` | The rules themselves, per assembler. |
| `*CapabilitiesEndpointTest` | What a client actually receives, per resource. |
| `OpenApiSnapshotTest` | The published contract, so a schema change is visible in review. |
