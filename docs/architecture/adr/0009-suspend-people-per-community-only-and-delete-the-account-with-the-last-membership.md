# ADR-0009 — Suspend people per community only, and delete the account with the person's last membership, keeping who acted in the audit records

- **Status:** Accepted
- **Date:** 2026-12-03
- **Deciders:** Víctor Cañizares
- **Applies to:** `conluz` — accounts (`users`), memberships (`community_memberships`), every audit attribution;
  `conluz-web` — members, community admins, profile and "no community" pages; the operator's deployment repository —
  the upgrade action and the host command forms of the operator procedures

## Context

Since ADR-0003 an account (`users`: personal ID, full name, account email, password, `enabled`, `is_platform_admin`)
belongs to the person and is shared by every community they belong to, and each community keeps its own member
record on the membership (`community_memberships`). Members are registered by a community's admins (MEM-007); the
platform admin only invites a community's admins (MEM-020) and platform admins (ACC-014).

"Disabling a user" means three different things today:

- **The account** (`users.enabled`, `disabled_at`). A disabled account cannot log in, its sessions stop working and
  it is not sent recovery emails. Since #415 and #446 nobody may call `disableUser` or `enableUser` (ACC-008,
  ACC-020): the flag is set only on accounts that were disabled before, and is still read by the login, by the count
  of enabled platform admins (ACC-013) and by the count of active community admins (MEM-033). A community admin
  cannot see that an account is disabled, nor undo it.
- **A membership** (`community_memberships.enabled`). A community admin suspends a member's membership (MEM-027) and
  the platform admin suspends a community admin's membership (MEM-023). A suspended membership grants nothing in
  that community from the next request (MEM-004), including reading the member's own supplies (SUP-003); the
  person's other memberships are untouched. Nothing is told to a suspended member: they simply stop seeing the
  community, because the current user's memberships list only active ones (MEM-006).
- **The platform-admin role.** It is not suspended, only revoked (ACC-013), and given back only by a new invitation
  with its confirmation code (ACC-014).

A supply has its own, unrelated "disabled": the supply leaves the community from an effective date, and its history
stays its owner's until then.

Removing people is just as fragmented. `deleteMembership` removes someone from one community, refuses a supply owner
(MEM-029) and the last active admin (MEM-033), and always keeps the account. `deleteUser` (ACC-009) deletes the
account with every membership, but nobody may call it, and the web client still carries an unused `remove` action
pointing at it (#325). The platform admin cannot delete a community admin's membership (MEM-031, MEM-034).

There is a latent defect: `supply_ownership_transfers` references `users` three times (`previous_user_id`,
`new_user_id`, `transferred_by`) with no `ON DELETE` rule, and SUP-011 forbids changing those records. Any deletion of
an account that appears in a transfer — the deceased previous holder in the case that motivated #585, or any
community admin who made a transfer — fails on the foreign key, which ACC-009 says must never happen. It is not
reachable today only because nobody can call `deleteUser`.

Finally, people cannot stop using the platform, and a member who leaves the energy community in real life (moves,
sells the dwelling) has no defined flow: removal is almost always refused because they hold a supply with history.

## Decision

### 1. Suspension exists only per community, and means the same whatever the role

Suspending a membership withdraws all access to that community's data, whatever the membership's role, and keeps
everything. It is the only way to suspend someone:

- **Who suspends whom.** A community admin suspends and reactivates its community's members (MEM-027); the platform
  admin suspends and reactivates its community admins (MEM-023). A community admin does not suspend another admin:
  the community demotes them (`updateMembershipRole`, under MEM-033) and then suspends them as a member. Nobody
  suspends their own membership.
- **When it is refused.** Never for being the last active admin when the platform admin does it (a security tool),
  never for owning supplies, and whether the membership is pending or accepted.
- **What stops.** From the person's next request: every read and action in that community, including their own
  supplies, consumption, payback and the community pages (MEM-004, SUP-003); invitations to the membership (MEM-025).
  The membership no longer counts as a member or an admin (MEM-006, MEM-033).
- **What continues.** The account and the person's other memberships; the member record, investment and every
  supply they own, which stay enabled, keep being synchronised and keep counting in the community's figures and
  sharing agreements; supplies can still be transferred to or from them (SUP-009).
- **What is revoked.** A pending membership's active invitation link, in the same transaction: nobody accepts an
  invitation only to find themselves suspended. Reactivating does not issue a new one; the admin resends it.
- **What the person sees.** No email. Their own suspended, accepted memberships are reported to them by community
  id and name only, and the web client tells them their access to that community is suspended. The community's
  contact (CTC) stays readable to them, read-only, so the notice can show whom to contact without routing them to the
  operator. Nothing else of the community is.
- **Reversibility.** Reactivating restores everything, with the data collected meanwhile, except the revoked
  invitation link.

Taking only the admin role away is a demotion. Taking the platform-admin role away is a revocation (ACC-013), which
keeps every membership. No suspension of the account or of the platform-admin role is offered.

### 2. The account flag leaves the API and becomes an operator tool

`enableUser`, `disableUser` and the user capabilities `canEnable` and `canDisable` are removed. `users.enabled` stays,
with its current effects (no login, sessions cut, no recovery email, not counted as an active admin or platform
admin), and is changed only by the operator, with the statements documented in the runbook
`docs/ops/lock-account.md`, for a security incident that must lock a person out of every community at once.

Accounts disabled before this decision are converted, as a recorded upgrade action: every membership of a disabled
account that is not a platform admin is suspended, and the account is enabled, so that each community sees and owns
the suspension. Disabled platform-admin accounts are left as they are and listed in the action's output. The active
invitation link of each pending membership it suspends is revoked, as suspending through the API does (§1), and the
account's `disabled_at` is kept, so that the sessions issued before the lock stay refused. The procedure is
`docs/ops/convert-disabled-accounts.md`, run once as a pre, required [upgrade action](../../upgrade-actions/README.md)
registered in the operator's deployment repository.

### 3. A member who leaves the community is suspended, and their supplies leave or change holder

When a member leaves the energy community, the community admin disables each of their supplies from the date they
left (ADR-0007) (or transfers it to the new holder, SUP-008) and suspends the membership. The person loses access to their
history in the application. A request for their data is answered by the community: a community admin opens any
supply of the community from its detail page, disabled ones included, in the member consumption analysis, with the
periods limited to the time before the supply left, and downloads the CSV (UI-HIS-023) to hand it over. After a
transfer the history follows the new holder (SUP-012), so the departing holder's data is exported before transferring
when they ask for it. Removal (§5) stays for mistakes and for people without supplies.

### 4. A person closes their own access without leaving their communities

A logged-in person MAY deregister from the platform (`POST /users/current/deregister`, `deregisterCurrentUser`),
confirming with their current password. Deregistering MUST, in one transaction: clear the account's password and
account email, and set `password_changed_at` so that every session stops working; delete every token of the account;
keep the personal ID, the name, every membership in its current state and every member record. A platform admin MAY
deregister: the role is revoked in the same transaction, under ACC-013's lock, and the request is refused with 409
`USER_LAST_PLATFORM_ADMIN` exactly when ACC-013 would refuse revoking it. A pending platform-admin invitation of the
person is deleted in the same transaction: deregistering declines it. It MUST be refused with 409
`MEMBERSHIP_LAST_ACTIVE_ADMIN` while the person is the last active admin of any community (MEM-033). When the person
has no membership left, §5 applies and the account is deleted.

Deregistering is not a suspension: the memberships stay active, and the community restores access by sending an
invitation to the accepted membership whose account has no password (MEM-009, MEM-010). Accepting it sets the
password (MEM-016) and keeps the original acceptance instant.

### 5. An account is deleted when it is left with no membership, unless it is a platform admin or owns a supply

Every deletion of a membership (by a community admin, or by the platform admin under §6) and every deregistration
(§4) MUST, in the same transaction and under the user lock it already takes, delete the account when, afterwards,
**all** of these hold: the account has no membership left in any state; it is not a platform admin; it owns no
supply. Otherwise the account MUST be kept unchanged.

Deleting the account deletes its tokens and its pending platform-admin invitation, if any; the inviting platform admin
sees the invitation disappear from the list. Every audit attribution that names the account keeps the person's
identity through its own copy (§8) and loses only the reference. Every other reference to `users` is a condition
above.

The answer, the log lines and the notifications MUST be the same whether or not the account was deleted: whoever
deletes a membership must not learn whether the person belongs to another community (ADR-0003 §3).

A platform admin's account is deleted only when they deregister themselves (§4) and are not the last enabled
platform admin: deregistering revokes the role first, so the account then meets the conditions above. When a community
deletes a platform admin's last membership, the account and the role are kept: no community can take the
platform-admin role away, which only another platform admin (ACC-013) or the person (§4) can do. Owning a supply with no membership is not reachable through the API (SUP-002, MEM-029), so that
condition only protects data older than those rules.

A membership whose member owns a supply in the community is still not deleted (MEM-029). The client is told in
advance through a new `ownsSupplies` state on each membership, reported apart from the capabilities, as
`lastActiveAdmin` is.

### 6. The platform admin deletes any community admin's membership

A platform admin MAY delete the membership of any community admin, pending or accepted
(`DELETE /communities/{communityId}/admins/{userId}`, `deleteCommunityAdmin`). It MUST be refused by MEM-029 and MUST
NOT be refused by MEM-033, as the platform admin's suspension is not. It is notified as an admin deletion (MEM-035),
naming the platform operator as the actor, and §5 applies. Leaving a community without an active admin is accepted;
the platform admin then invites a new one.

### 7. `deleteUser` is removed

`DELETE /users/{userId}`, the user capability `canDelete` and ACC-009 are removed, and #325 is closed as superseded.
An account is deleted only as a consequence of §5. An erasure request beyond §4 is handled by the operator, outside
the application.

### 8. Audit attributions keep their own copy of who acted, and outlive the account

Every column that records **who** did or underwent something, for the record rather than for access, is an audit
attribution: `supply_ownership_transfers.previous_user_id`, `new_user_id` and `transferred_by`;
`sharing_agreement.created_by` and `updated_by`; `sharing_agreement_file.uploaded_by`;
`community_memberships.invited_by`; `platform_admin_invitation.invited_by`; `supply_status_changes.changed_by`;
`supply_status_change_corrections.corrected_by`. Each MUST:

- store, when it is written, a copy of the person's full name and personal ID taken from the account, next to the
  reference;
- reference the account with `ON DELETE SET NULL`, so deleting the account empties only the reference;
- be read, wherever it is shown, from the copy when the reference is empty.

No response of the API exposes the copies. `SharingAgreementResponse.createdBy` and `updatedBy` keep returning the
reference, which is now also empty when the account was deleted; the copy serves the audit of the database and the
operator.

The copy records who acted, not what the account says later. An account's name and personal ID cannot be changed today
(ACC-008), so the copy always matches it while the account exists, and it is read only once the account is gone. Any
operation that corrects an account's name or personal ID — a future API operation, or the operator's manual correction
— MUST update, in the same transaction, the copies of every attribution that still references that account: a
correction of the identity does not change who acted. Copies whose reference is already empty are never updated.
SUP-011's "records are never changed" becomes "never changed, except that a reference to a deleted account is emptied,
a correction of the account's identity is copied, and the retention job empties the copies". Existing rows get their copy from
the account they reference, as part of the migration that adds the columns; a row whose reference is already NULL
keeps an empty copy.

Any new audit attribution MUST follow the same three rules.

**Retention.** A scheduled job removes the personal data of audit attributions after a configurable retention
period, five years by default, counted from when the attribution was written. It empties the copy and the reference
and leaves the row: a supply transfer defines the supply's ownership periods (SUP-010, SUP-012) and an agreement is the
community's data, so deleting the rows would change what the application computes. The job is decided here and
delivered separately; until it exists, the copies are kept without limit.

### How the parts depend on each other

§1 and §2 together make the community the only place a person is suspended; removing the API operations without
converting the disabled accounts would leave blocks that no community can see or lift. §5 without §7 leaves a second,
weaker deletion path. §4 without re-inviting accepted memberships turns deregistration into an action only the
operator can undo. §3 relies on §1 keeping the supplies and their data running while the person is suspended. §5
depends on §8: without the copies, deleting an account named in a transfer either fails on the foreign key or erases
who held the supply.

## What the observable events now mean

- **A person can log in but does not see a community.** Their membership there is suspended (they are told so and
  shown its contact), pending, or deleted.
- **A suspended, pending membership with no valid link.** Expected: suspension revoked it. After reactivating, the
  admin resends it. It is never caused by the account, except under an operator lock (§2).
- **A disabled account.** Set by the operator for a security incident, or a platform admin disabled before this
  decision. Any other one is a defect.
- **A suspended membership whose supplies are still synchronised and counted.** Expected (§1); if the person left the
  community, the supplies must be disabled from the date they left (§3).
- **An account with no memberships.** Expected only for a platform admin, an account created by a platform-admin
  invitation not yet accepted, or one older than this decision. Any other one is a defect.
- **An audit record whose person reference is empty but whose copy is filled.** The account was deleted (§5); the
  copy says who it was. Both empty: the retention period passed (§8), or the row predates the copies and its account
  was already gone.
- **An accepted membership whose account has no password.** The person deregistered (§4); the roster shows "Sin
  acceso a la plataforma", and the admin may invite them again.
- **A community with no active admin after a platform admin action.** Expected after §6 or a suspension; the platform
  admin must invite a new admin.
- **`MEMBERSHIP_OWNS_SUPPLIES` on a removal.** The member still holds a supply in that community, enabled or not. The
  admin transfers it (SUP-008) or deletes it (SUP-001); if an agreement uses it, it cannot be deleted, and the member
  is suspended instead (§3).

## Alternatives considered

**A platform-wide account suspension by the platform admin.** Useful in a security incident, but the platform admin
would need to find people's accounts again, undoing ACC-020 and ADR-0003 §3. The incident case is covered by the
operator's lock (§2) and by the per-community suspensions.

**Keep `enableUser` and `disableUser` as they are.** Endpoints nobody may call, with rules to maintain, and a flag
communities cannot see.

**Let a community admin suspend another admin directly.** One step instead of two, but a second way to sideline a
peer, when demotion under MEM-033 already exists.

**Keep a departed member's membership active, or add a read-only "former member" state.** The first lets them keep
reading the community's current data; the second is the right model, but adds a state to every access check with no
real case yet (revisit condition below).

**Email the suspended member.** More templates and send rules; the notice in the web client reaches the person the
moment they try to use the application.

**Keep a pending invitation link valid on suspension.** Acceptance and suspension are independent (MEM-018), and a
reactivated member would get in without a resend, but the person would accept an invitation and land on a suspension
notice.

**Show only the operator's contact to a suspended person.** Keeps the contact page members-only, but makes Optimener
the first stop for every suspended member of every community.

**Answer data requests by exporting before the supply leaves, or through the hourly-curve download epic.** The first
fails when the person asks months later; the second ties a basic right of access to an epic still being refined.

**Always keep the account on membership deletion (status quo).** Every registration mistake leaves a personal ID and
a name that nobody can see or remove.

**Keep every account named in an audit record.** Keeps the audit through the reference, but a former holder or a
deceased member would keep an account, with credentials, for as long as the record exists, and every new audit table
would add a reason never to delete an account.

**Anonymise the account, or set the audit references to NULL with no copy.** Either way the record would point at
nobody, defeating the only proof of who held a supply or changed an agreement.

**Copy only the full name.** Less personal data, but two people with the same name could not be told apart.

**Delete audit rows after the retention period.** A supply transfer defines ownership periods and an agreement is the
community's data; deleting them would change what the application computes. Only the personal data expires.

**Let the platform admin delete only pending admins.** Covers the invitation mistake, not the security case of an
accepted admin.

**Turn deregistered memberships back into pending ones.** Reuses the invitation flow unchanged, but erases the
acceptance instant and drops a current member from member counts.

## Consequences

**Positive**

- One meaning of "suspended", visible and reversible by the community that decided it, and explained to the person.
- A person registered by mistake disappears completely when the community removes them, if it was their only
  community.
- The platform admin can withdraw a community admin for good, for a mistake or for security.
- No audit foreign key can break a deletion, and audit records keep saying who acted after the account is gone.
- People can stop using Conluz without affecting the community's records, and get back in through their community.

**Negative**

- A member who leaves loses access to their own history in the application; the community answers data requests
  with the CSV export, one supply and one period at a time (at most 24 months per download).
- A suspended person can read one thing of the community, its contact; every access check for the contact must accept
  an accepted, disabled membership, and nothing else may reuse that exception.
- A suspended pending member needs a resend after reactivation.
- Showing a disabled supply to its community admin requires its leaving date to be applied to every period shown;
  this decides, for the community admin's view, what a disabled supply means in the member analysis.
- A community admin needs two steps to suspend another admin (demote, then suspend).
- Every flow that deletes a membership MUST run §5's check under the same user lock. Every new foreign key to `users`
  MUST be set to NULL on delete, be deleted with the account, or be added to §5's keep conditions; whoever adds it
  makes that choice.
- A community can be left without an active admin by the platform admin (§1, §6).
- Every audit attribution stores a person's full name and personal ID, kept until the retention job empties them
  (five years by default) and without limit until that job exists. This, and the retention period, must be reflected
  in Optimener's record of processing activities.
- Every new column that records who acted MUST follow §8; a plain foreign key to `users` without a copy is a defect.
- Correcting an account's name or personal ID, even by hand in the database, MUST also update the audit copies that
  reference it; the operator's runbook must say so.
- Deleting an account can make a pending platform-admin invitation disappear from the platform admins' list.
- A deregistered community admin counts as inactive for MEM-033, so other admins may then demote or remove them.
- The current user's response gains the suspended memberships, a second list next to the active ones that the client
  must not treat as access.

**Operational**

- The conversion of disabled accounts (§2) is a pre, required [upgrade action](../../upgrade-actions/README.md)
  registered in the operator's deployment repository, run once before the release that removes `disableUser` starts,
  with `docs/ops/convert-disabled-accounts.md` at that release's tag. It lists the disabled platform-admin accounts it
  leaves untouched.
- Procedures on the application's data live in `docs/ops/`, versioned with the schema they act on. The operator's
  deployment repository links them at the release tag and holds only the host command form (how to open a database
  session on the host), never a copy of their statements.
- The operator lock (§2), `docs/ops/lock-account.md`, is the only supported way to change `users.enabled`; the
  identity correction (§8), `docs/ops/correct-account-identity.md`, is the only supported way to change an account's
  full name or personal ID.
- Accounts left without memberships before this decision are not cleaned up (accepted exception in the accounts
  spec).
- The migration that adds the audit copies fills them from the referenced accounts before changing the foreign keys to
  `ON DELETE SET NULL`, in one changeset per table, with rollback.

## Revisit if

- A former member asks to keep seeing their history in the application: introduce the read-only former-member state.
- A security incident needs a platform-wide lock faster than the operator can apply it: add a platform-admin
  operation, with its own access model.
- A legal requirement or an erasure request asks to remove a person from audit records before the retention period
  ends: allow the operator to empty one person's copies.
- The retention period set by Optimener's record of processing activities differs from five years: change the
  default.
- Orphan accounts from before this decision become a measurable volume: add a one-off cleanup as an upgrade action.

## References

- `docs/specs/accounts.md` (ACC-002, ACC-008, ACC-009, ACC-013, ACC-020, new ACC-025, ACC-024),
  `docs/specs/memberships.md` (MEM-004, MEM-006, MEM-009, MEM-010, MEM-016, MEM-018, MEM-023, MEM-027, MEM-029,
  MEM-031, MEM-033, MEM-034, MEM-035, new MEM-040 to MEM-043), `docs/specs/supplies.md` (SUP-003, SUP-011),
  `docs/specs/contact.md` (who may read a community's contact)
- `conluz-web`: `docs/specs/historical-analysis.md` (UI-HIS-001, UI-HIS-023), `docs/specs/contact.md`
- `src/main/resources/db/liquibase/changelogs/create_supply_ownership_transfers_table.xml`, `create_table_sharing_agreement.xml`,
  `add_updated_at_and_updated_by_to_sharing_agreement.xml`, `create_table_sharing_agreement_file.xml`,
  `add_member_record_and_invitation_to_community_memberships.xml`, `create_platform_admin_invitation_table.xml`,
  `create_supply_status_changes_table.xml`, `create_supply_status_change_corrections_table.xml`
- `src/main/java/org/lucoenergia/conluz/infrastructure/admin/user/delete/`,
  `…/admin/user/enable/`, `…/admin/user/disable/`
- `src/main/java/org/lucoenergia/conluz/infrastructure/admin/community/membership/DeleteMembershipController.java`
- ADR-0003, ADR-0004, ADR-0007 (disabling a supply)
- lucoenergia/conluz#325 (superseded), #412, #415, #446, #585
