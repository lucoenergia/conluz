# ADR-0003 — Separate person accounts from community member records, and model invitations as pending memberships

- **Status:** Accepted
- **Date:** 2026-10-09
- **Amended:** 2026-10-23 by #449: §10 (a community governs its own admins and keeps one who can act), §4 (lock order); 2026-10-23 by #466: §10 (a community's admins are told about every change to its admins); 2026-10-26 by #480: §4, §10 and §11 (the full lock order, with the platform-admin set and the supply and plant rows); 2026-10-26 by #482: §10 (a community admin's send and resend of a pending admin's invitation are told to the other admins), Consequences (an invitation link revoked when the contact email changes, and an accepted risk); 2026-11-17 by #582: §11 (coefficient date writes lock the plant row); 2026-11-19 by #601: §11 (replacing an agreement's coefficients locks the agreement row); 2026-12-01 by #647: §11 (status changes of a supply lock the supply row); 2026-12-01 by #649: §11 (coefficient date writes lock the supplies they check, after the plant row); 2026-12-03 by #667: §11 (only revoking the role takes the platform-admin set, and suspending a pending membership revokes its link after the membership row)
- **Deciders:** Víctor Cañizares
- **Applies to:** `lucoenergia/conluz`: users (`users`), memberships (`community_memberships`), access policies (`CallerMemberships` and every policy built on it), one-time tokens (`one_time_token`), member registration and invitation flows

## Context

Epic #329 moves onboarding from "the platform admin creates every user" to invitations:
- the platform admin invites a community's admins;
- each community admin registers and invites the community's members.

The goal is that the platform admin never sees members' personal data, and that each community, as the data controller, sees only the data it entered.

**How the system works today** (inventory of `main` at `eab839b6`):

- **One global row per person.** Each person is one row in `users`, shared by every community: `personal_id` (unique, normalised), `number`, `password`, `full_name`, `address`, `phone_number`, `email`, `enabled`. `number`, the member number, is global although its meaning is per community. `password` and `email` are NOT NULL; "no email" is stored as the empty string by the CSV import.
- **Memberships have no state beyond `enabled`.** `community_memberships` holds `user_id`, `community_id`, `role`, `enabled` and `investment_eur`, with no timestamps and no authorship. `enabled` is never written false by production code, so every "enabled" filter in the policies has never guarded a real state.
- **"Is this an active member?" is answered in ten places.** Six `CallerMemberships` predicates carry it, and it is re-spelled inline in `UserAccessPolicy.administersACommunityOf`, `UserScope.includes`, `UserRepository.findAllVisible` (JPQL) and, twice, `CommunityContextFilter`.
- **Responses ignore membership state.** `CurrentUserResponse.memberships`, `UserResponse.memberships`, `CommunityResponse.memberCount` and `CommunityResponse.adminNames` all include every membership.
- **Member data travels as the global user.** `MembershipResponse`, `SupplyResponse` and the user endpoints embed a full `UserResponse` (`personalId`, `number`, `fullName`, `address`, `email`, `phoneNumber`, `enabled`, `isPlatformAdmin`).
- **One-time tokens are scoped to the user.** The table from #361 enforces one active token per `(user_id, purpose)`, and revokes and counts on that pair.
- **A passwordless login would be a timing oracle.** With a NULL password hash, `BCryptPasswordEncoder.matches(raw, null)` returns without running BCrypt. A passwordless login would therefore answer faster than any other failed login.
- **The email queue is small.** `AfterCommitEmailSender` has a queue of 100, and drops on overflow with a WARN only.

**What made the problem hard to see.** Registering a member whose DNI already exists must not reveal that the person existed (#329), so the existing account is found silently and only a membership is created. But with one global row, the registering community would then see the data another community entered: the creation response, `GET /users/{userId}` and the roster all return the stored row. Silent find and "each community sees only its own data" cannot both hold while member data lives on the person.

## Decision

### 1. An account belongs to the person; a member record belongs to the community

- **`users` becomes the account:** `personal_id`, `password` (nullable), an account email (nullable), `enabled`, `is_platform_admin`, `must_change_password`, `password_changed_at`, `disabled_at`.
- **Each membership carries the community's member record:** full name, member number (optional), contact email (optional), address and phone, exactly as that community entered them.
- **A community admin reads member data only from member records** of their own community. No response built for a community admin carries account fields beyond the identity of the link itself.
- **The same person in two communities has two member records,** which may differ, and neither community sees the other's.
- **Existing data:** the migration copies each user's current data into every membership they hold, so behaviour is unchanged on day one.

**Why both parts.** Silent find without the split leaks another community's data; the split without silent find would have to reveal existing DNIs. Only together do they meet #329.

### 2. An invitation is a pending membership

- **New membership columns:** `accepted_at` (NULL = pending), `invited_by` and `invited_at`. There is **no invitation table.**
- **Pending and disabled are independent.** "Active" means accepted **and** enabled. Only active memberships grant access.
- **One predicate decides "active":** `CommunityMembership.isActive()`. The access rules in `CallerMemberships`, together with every re-spelling listed in the Context, use it.
- **Counts and names filter on it:** `memberCount`, `adminNames` and the current user's memberships count only active memberships.
- **The community admin sees pending members** in their roster, with the state visible.
- **A pending member can own supplies** (#341: any membership counts), so a community can operate a member who has not accepted yet, or never will.
- **Existing memberships** are marked accepted at the migration instant.

### 3. One flow for members and community admins

- **A community admin registers a member** with their DNI and member record. **A platform admin invites a community admin** with their DNI, name and email.
- **In both cases** the account is created, or the existing one is found silently, and a pending membership is created with the entered member record.
- **Registering someone already in the same community** answers 409 `MEMBERSHIP_ALREADY_EXISTS`. It reveals nothing: the community admin already sees that member.
- **The platform admin can identify and contact each community's admins.** For every membership with the admin role, and only for those, it sees:
  - the full name, contact email and phone from that community's member record;
  - the DNI, from the account.

  A person who administers two communities appears once per community, each entry with that community's member record. If the same person is a plain member elsewhere, the platform admin sees nothing of that other membership.

### 4. Invitation tokens are bound to the membership

- **The one-time token store gains a membership reference,** with a cascade on delete. Invitation tokens are unique per active membership, so inviting the same person to two communities revokes nothing.
- **`PASSWORD_RESET` tokens keep their per-user invariant** unchanged.
- **New purpose `INVITATION`,** valid for 7 days. Expiry removes only the token: the account and the pending membership remain, and can be invited again.
- **Lock order:** user row, then membership row, then token rows, extending ADR-0002's rule. A flow that changes a community's admins takes the community row before them (§10). The full order is in §11.

### 5. Sending is bounded per membership

- **Per membership and day:** one initial send plus at most 3 resends.
- **Revoking an invitation** revokes its token; the pending membership remains. Removing the membership is a separate action.
- **The CSV import registers members without sending.** Invitations are then sent by an explicit action that handles at most 50 memberships per request, so a large import cannot overflow the email queue.
- **There is no per-community daily cap** (accepted risk, below).

### 6. Accepting proves the person, never the link alone

- **The link** is `<CONLUZ_PUBLIC_WEB_URL>/accept-invitation#<token>`, with the token in the fragment, as in ADR-0002.
- **An account without a password** accepts through a public endpoint that sets its first password (the #330 policy) and marks the membership accepted.
- **An account with a password** accepts through an authenticated endpoint, after logging in. The link never sets or changes an existing password.
- **An account with `must_change_password`** changes its password first, then opens the link again: it remains valid.

### 7. Accounts without a password

- **They cannot log in.** Login compares against a dummy hash, so that a passwordless account costs the same as any other failed login.
- **Password recovery refuses them.** The same 202 is returned, with its own outcome in the log. Their first password is set only by accepting an invitation.

### 8. Email and member numbers

- **Email is optional for members and required for admins.** The contact email in the member record is optional; giving a membership the admin role requires one.
- **Empty strings become NULL** in the migration. "No email" is NULL.
- **The member number is optional:** a platform admin inviting a community admin does not know it.

### 9. Transition

The change is introduced additively. The remaining steps are tracked in #329:
- **Existing endpoints stay as they are.** `POST /api/v1/users` and the current CSV import keep creating active memberships until they are retired, and the new flows live on new endpoints. They were retired in #447, together with `PUT /api/v1/users/{userId}` and `POST /api/v1/communities/{communityId}/memberships`.
- **The embedded user carries the member record's data** in responses scoped to a community, and in user responses read by a community admin, until the web client reads member records (#396). Its shape is unchanged, so the client keeps working.
- **The embedded user is then removed** from community-admin responses, together with the platform admin's access to users and memberships. It was removed from community responses in #448, which show the member record under its own names.
- **The `X-Community-Id` header and its filter were retired in #478**; the path is the only way to name a community.

### 10. A community governs its own admins, and keeps one who can act (#449)

- **D1 — Admins of a community are peers.** Any active admin of the community may promote a member to admin, and demote or remove another admin, or themselves (`PATCH` and `DELETE /api/v1/communities/{communityId}/memberships/{userId}`).
- **The platform admin does not demote or remove admins.** It invites them, resends and revokes their invitations, and suspends and reactivates them, through `/api/v1/communities/{communityId}/admins`: suspension is its security tool, for example for a compromised account. A community admin cannot suspend another admin (#415).
- **D2 — A community keeps at least one active admin.** A community admin may not demote, or delete the membership of, the community's last active admin, themselves included: the request is answered 409 `MEMBERSHIP_LAST_ACTIVE_ADMIN`, and nothing changes.
- **An active admin can act for the community:** the membership has the admin role and is active (§2: accepted and enabled), and the account is enabled. A pending invitation, a suspended admin and an admin whose account is disabled do not count, so demoting or removing one of them is never refused.
- **When a deletion breaks both D2 and the supply-owner rule** (MEM-029), D2 answers: deleting the supplies would not make the deletion possible.
- **The platform admin is exempt.** It may suspend the last active admin, and then invite another one.
- **Lock order:** community row, then user row, then membership row, then token rows. The role change and the membership deletion lock the community row first, so two of them in the same community run one after another, and the second counts the active admins the first left. No flow takes the community row after a user or membership row. The full order, with the platform-admin set before the community row, is in §11.
- **Clients learn it in advance:** each membership of the roster carries `lastActiveAdmin`, computed by the same rule. The capabilities `canUpdateRole` and `canDelete` stay authorization only.
- **A community's admins are told about every change to its admins (#466).** The community is the controller of its members' data, and a change to its admins gives or takes away access to all of it, so it must be able to notice a change it did not make, the platform admin's included. Every invitation, resend, acceptance, promotion, demotion, removal, suspension and reactivation of an admin is emailed after commit to the community's other active admins, by the same predicate as D2, and to the affected admin when they lose or regain access; never to the person who made it. The email names people from their member records, and never carries a DNI, a contact email or a phone (MEM-035, MEM-036).
- **A community admin may send, resend and revoke a pending admin's invitation through the member endpoints (#482),** as for any pending membership: admins are peers (D1). The send and the resend are told to the other admins like the platform admin's, naming the community admin who made them; no revocation is told, the platform admin's included, since it gives no one access (MEM-034, MEM-035).
- **Changing the contact email of a pending membership revokes its active invitation link (#482),** in the member-record edit's transaction, after the user and membership locks: a link sent to the old address stops working, and reaching the new one takes a send or a resend, which is told when the membership is an admin's. A change only of case or of surrounding spaces keeps the link (MEM-028).

### 11. The full lock order (#480)

- **Order:** platform-admin set, then community row, then user row, then membership or platform-admin invitation row, then token rows, then plant row, then supply row, then their child rows (such as a plant's Huawei configuration). A flow takes only the locks it needs, but never one after a lock that comes later in this order.
- **The platform-admin set** is a PostgreSQL transaction-level advisory lock (`LockPlatformAdminsRepository`). The last-platform-admin rule (ACC-013) depends on every platform admin, not on one row, so no row lock can protect it, and locking every platform admin's row would take a varying set of user rows. Revoking the role takes it first, before reading its target, so two revokes run one after another, and the second counts the enabled platform admins the first left. No operation of the API disables an account any more (ACC-024, #667), so the flows that take it are revoking and a deregistration (ACC-025, #674), which revokes the caller's role. Deleting an account with its last membership (MEM-040, #663) does not take it: it never deletes a platform admin, so it leaves the number of enabled platform admins as it is. An advisory lock conflicts only with itself, and it is always the first lock its transaction takes, so it cannot be part of a deadlock. Flows that can only add an enabled platform admin, such as accepting a platform-admin invitation, do not take it: a count that misses one of them is lower than the real one, never higher. The cost is that revokes and deregistrations run one at a time; they are rare, human-driven actions.
- **Suspending a pending membership (#667).** Disabling a pending membership, a member's or an admin's, revokes its active invitation link in the same transaction (MEM-043): after the user and membership rows it already locks, it takes the token rows, as the member-record edit does when the contact email changes. Enabling it issues no link. Since #674 the same applies to an access-closed membership: accepted, held by an account without a password, and so able to hold a link that invites its member back (MEM-044).
- **Deregistration (#674).** A person deregistering (ACC-025) checks their password before the transaction, so a wrong one takes no lock. The transaction then takes the platform-admin set, because the role is revoked under ACC-013's rule; then the row of every community the person holds a membership in, whatever its role and state, in ascending order of the ids as text, which is how PostgreSQL orders uuids; then the user row. The communities are read as ids only, before any membership is read, so the memberships read after the user lock cannot be stale. Every community is locked, not only those the person administers: a promotion committed between reading the communities and taking the user lock would otherwise leave a community they administer unlocked, and its last-active-admin check (MEM-033) open to a concurrent demotion; a membership created meanwhile is pending, and never an active admin. A role change or a deletion in one of those communities, which takes the community row first, waits for the deregistration or the deregistration waits for it. After the checks it takes the person's pending platform-admin invitation row, deletes it, then deletes every token row of the account, and runs the account deletion of MEM-040 under the user lock it holds. Two deregistrations never deadlock: both take the platform-admin set first, so they run one after another.
- **Supply and plant rows.** A deletion locks its row `FOR UPDATE`; a writer of a row that references a supply or a plant (a plant, a sharing agreement, a partition coefficient, a Huawei configuration) locks it `FOR KEY SHARE` first, the lock PostgreSQL's foreign-key check takes, which conflicts only with `FOR UPDATE` (SUP-001, PLT-001). A writer that comes second finds the parent gone and answers its 404; a deletion that comes second sees the new row and is refused. Writers never conflict with each other or with updates of the parent. A deletion takes a single parent row and then only its own child rows, so a writer that holds a plant and waits for a supply cannot be waited for in return. A writer of a Huawei configuration takes the plant before the configuration row, in the order the plant's deletion takes them. None of these flows takes a community, user, membership or token row.
- **The acting account and the deletion of an account (#663).** An account is deleted with its last membership (MEM-040), under the user lock the membership deletion already holds, after the membership row: the deletion takes the user row `FOR UPDATE`, and its foreign keys then delete the account's token and platform-admin invitation rows and set to NULL the audit attributions that name it (ACC-023), all after the user row, as child rows. A flow that writes an audit attribution naming the person making the request locks that account `FOR KEY SHARE` (`ActingAccountLock`) at the user's place in this order: after the community row, before any membership, token, plant, supply, agreement or child row it writes. The lock is the one the foreign-key check takes, so it conflicts only with the deletion: a deletion that comes first makes the request find the account gone and answer as for a token naming no account, with nothing written; a deletion that comes second waits for the request, and then empties the reference it wrote. Taking it before the rows the request writes means a deletion waiting on it holds nothing the request needs, so no cycle can form; taken after an agreement row, the request would wait for a deletion that, setting that agreement's reference to NULL, waits for the request. A flow that finds an account by personal ID and then writes a membership or an invitation for it (registering a member, inviting a community admin or a platform admin) locks it `FOR NO KEY UPDATE` and, when the row is gone, finds or creates the account again.
- **Coefficient date writes (#582).** Activating, correcting, deactivating, closing and reopening partition coefficients lock the plant row `FOR NO KEY UPDATE` before reading anything, so two of them on the same plant run one after another, and the second reads the timeline the first left (SHA-007). The exclusion constraint on coefficient periods (ADR-0001) does not protect this: two writes can each leave a timeline without overlaps and still undo each other's cascade. The lock conflicts with itself, with a plant deletion's `FOR UPDATE` and with an update of the plant, and not with the `FOR KEY SHARE` of the writers above, so creating an agreement or materialising its coefficients is never held up by it. After the plant row it locks only the supply rows of the "Supply locks of coefficient date writes" bullet below (#649), then writes only coefficient rows and then the agreement rows whose status it recomputes, which no flow locks before a plant row.
- **Coefficient replacement (#601).** Replacing a sharing agreement's partition coefficients (the manual replacement and the distributor-file upload) locks the agreement row `FOR NO KEY UPDATE` after the plant and supply `FOR KEY SHARE` locks and before deleting and inserting its coefficient rows, so two replacements of one agreement run one after another and the second replaces the first one's set (SHA-019). The lock conflicts with itself and with an update or deletion of the agreement (publish, update, revert to draft, status recompute, delete), which each write the agreement row as their last lock and take no plant or supply lock after it. It does not conflict with the `FOR KEY SHARE` the foreign-key check of a new distributor file takes on the agreement, nor with the plant locks of coefficient date writes: those recompute the status only of PUBLISHED or SUPERSEDED agreements, and a replacement goes ahead only on an agreement that is DRAFT under its lock. Replacements of different agreements never wait for each other.
- **Supply status changes (#647).** Disabling and enabling a supply, and correcting the date of its last status change, lock the supply row `FOR UPDATE` before reading the supply or its status changes, the same lock its deletion takes. Two of them on the same supply therefore run one after another, and the second reads the status and the last change the first left (SUP-018); a deletion either waits for them and deletes the supply with its changes, or runs first and they find the supply gone and answer its 404. The flow takes no other row lock: after the supply row it writes only the supply's own row, which it already holds, and the change and correction rows. Their foreign-key checks take `FOR KEY SHARE` on the author's user row, which conflicts only with that user's deletion, and a user's deletion locks no supply row, so no cycle can form. While the lock is held, the writers that lock the supply `FOR KEY SHARE` (a plant, a sharing agreement, a partition coefficient, a transfer) wait for it; they take the supply as their last lock, so they cannot be waited for in return. The lock is `FOR UPDATE`, not `FOR NO KEY UPDATE`, because it must also exclude the coefficient writers' `FOR KEY SHARE`: disabling a supply refuses an exit date before the end of an activated coefficient > 0 %, and activating or dating such a coefficient refuses an overlap with an out period, so the two must run one after the other on the supply row, or both checks could pass concurrently and create the state ADR-0007 declares impossible.
- **Supply locks of coefficient date writes (#649).** A coefficient date write (activating, correcting, deactivating, closing, reopening, and setting the dates of an agreement's coefficients) plans its effects under the plant lock, then locks `FOR KEY SHARE` (`lockAsReferenced`), in ascending order of their ids as text, every supply whose coefficient above 0 % the write places or extends, and only then reads those supplies' status changes to refuse an overlap with an out period (SHA-021). The order is plant row, then those supply rows, then coefficient rows, then agreement rows. Planning before the supply locks is safe: the plan reads only the plant's coefficient timeline, its agreements and today's date, which the plant lock already serialises, and never a supply's status, so the set of supplies to lock cannot change once it is planned. A plant write (`createPlant`, `updatePlant` moving a plant) keeps its single `FOR KEY SHARE` on the target supply and reads the supply's status after it (PLT-006). The status actions take only the supply row `FOR UPDATE`, and after it read the supply's plants and coefficients without locking them, so they never wait for a plant or coefficient row: a date write or plant write may wait for a status action, never the reverse, and no cycle can form. `FOR KEY SHARE` locks never conflict with each other, so two date writes on different plants that lock the same supplies never wait for each other; the ascending order only keeps the set of locks a date write holds while waiting predictable. A status action and a date write or plant write on the same supply therefore run one after the other, and the second reads what the first left (SUP-021).

## What states mean after this decision

- **A pending membership** (`accepted_at` NULL): the community has registered the person. It may manage their supplies and data, but the person has no access to that community yet. Normal for any member who never opened an invitation.
- **An accepted, disabled membership:** the person accepted, and the community or the platform admin has since suspended their access. Their supplies remain theirs.
- **An account without a password:** a person registered by a community who has never accepted any invitation, or one who deregistered and keeps their memberships (ACC-025, #674). "Cannot log in" and "cannot recover the password" are expected for them, not defects.
- **Different data for the same person in two communities:** expected. Each community's member record is independent; the account holds only identity and credentials.
- **A failed login, or a recovery request answering 202,** does not distinguish a passwordless account from any other case, by design.

## Alternatives considered

**Keep one global user and accept the leak.** This is the smallest change. It was rejected because a community admin would read data another community entered, which is the failure #329 exists to remove.

**A separate invitation table with its own token.** It was rejected because it would be a second source of truth for "is this person invited to this community", able to drift from the membership that actually grants access, and it would duplicate the token store from #361. Once the platform admin enters the DNI, the pending membership already holds everything an invitation needs.

**A placeholder account for invitees without a DNI.** It would have kept the original "name and email only" invitation. It was rejected because a placeholder would need merging with an existing account when the invitee's DNI turned out to exist, which is error-prone and can itself reveal existence.

**One invitation token per user.** It is the existing per-user invariant of the token store. It was rejected because inviting a person to a second community would silently revoke the first invitation's link.

**An unusable password hash instead of a NULL password.** It would avoid a schema change and keep BCrypt on every path. It was rejected because it hides a real state ("never accepted") inside a credential, which every flow would have to recognise by convention.

**Member records in their own table.** It would allow a member record without a membership. It was rejected for now: every member record belongs to exactly one membership, so columns on the membership are simpler. This is revisited below.

**A per-community daily cap on invitations.** It would limit a misused community admin account. It was rejected for now, because each community has a single trusted admin and the per-membership limit already applies.

**A last-community-admin rule.** It would prevent a community from being left without an admin. It was rejected at first, because the platform admin can always invite another one. #449 adopted it (§10): with several peer admins, a community could be left without one by mistake or on purpose, and only the operator could then recover it.

## Consequences

**Positive**

- A community sees only the data it entered, and registering an existing person reveals nothing.
- Communities can operate members who never accept (supplies, Datadis, sharing agreements).
- One predicate decides access, replacing ten. The "disabled" state, which existed only in tests, becomes a real, tested one.
- Invitations to several communities are independent of each other.
- The platform admin can identify and contact every community's admins, while its remaining paths to members' personal data are reduced to those that #329 removes.

**Negative**

- A large refactor: member data moves out of `UserResponse` into member records, which touches many responses, services and hundreds of tests.
- The same person can carry inconsistent data across communities, by design.
- The platform admin sees community admins' identification and contact data, DNI included. #329 originally limited it to names and emails.
- **Accepted risk:** without a per-community cap, a misused community admin account could exhaust the shared email quota (about 500 a day), delaying other emails such as password recovery for everyone.
- **Accepted risk:** whoever first accepts an invitation for a passwordless account takes that account over. They choose its password, and when the account has no email, its email becomes the accepting record's contact email, where password recovery sends its link. For example, a person registered in community A who has not accepted yet can be registered by the admin of community B with a contact email that admin controls, by mistake or on purpose; accepting B's invitation gives them the person's identity on the platform. The person can then neither accept A's invitation, since the account has a password and must log in, nor recover the password. A's data stays out of reach, because A's link goes to A's contact email. Only accounts that have never accepted an invitation are exposed: the public acceptance refuses an account with a password. Acceptable while each community has a single trusted admin.
- **Accepted risk:** a community admin can change the contact email of a pending admin's member record to an address of their own and resend the invitation there; when the pending admin's account has no password, accepting that link takes the account over, as in the risk above. The other active admins are told of the resend (MEM-035), but the notification does not show the address (MEM-036), so they see a resend, not where it went. Changing the address revokes the link already sent, so the original invitee's link stops working, which they may report. Acceptable while admins of a community are peers who already hold the same powers over its data (§10 D1). (#482)
- **Obligation:** every check of "is an active member" goes through the single predicate. No new code may test `enabled` or `accepted_at` inline.
- **Obligation:** responses built for a community admin read member data from the member record, never from the account.
- **Obligation:** every flow that touches an account, a membership and tokens takes the locks in the order user → membership → token. A flow that also locks the community row takes it first: community → user → membership → token. A flow that can remove an enabled platform admin takes the platform-admin set before everything else, and a writer of a row that references a supply or a plant locks the plant, then the supply, after any of those (§11).
- **Obligation:** demoting an admin or deleting a membership applies the last-active-admin rule (§10) under the community row lock. A new path that can remove a community's last active admin, such as a user deletion (#325), must apply it too, unless it is the platform admin's.
- **Obligation:** giving a membership the admin role requires a contact email on its member record.
- **Obligation:** every change to a community's admins is notified through `CommunityAdminChangeNotifier`, inside its transaction and after its checks and writes, and a failure to notify never changes the outcome of the change (MEM-035). A new path that writes a membership's role or state must call it, or be classified in `CommunityAdminChangeNotificationArchTest` with the reason it changes no admin. The notification never contains a DNI, a contact email or a phone (MEM-036).
- **Obligation:** the platform admin sees personal data only for memberships with the admin role: name, contact email and phone from that membership's member record, and the DNI from the account. Nothing from members, and nothing from any other membership of the same person.

**Operational**

- The migration copies user data into every membership, marks existing memberships accepted, and turns empty emails into NULL. It must run before any new flow is used.
- The web client keeps reading the embedded user, and the platform admin keeps its existing access, until the steps tracked in #329 are done.
- The invitation email depends on `CONLUZ_PUBLIC_WEB_URL` and on email sending being enabled (ADR-0002).

## Revisit if

- Data must belong to the person across communities (for example, a person-level contact address). Reconsider which fields live on the account.
- A member record needs to exist without a membership. Move member records into their own table.
- Invitation sending is misused, or the shared email quota is reached because of invitations. Add a per-community daily cap.
- The platform admin needs to remove an admin's membership, rather than suspend it. Reconsider its exemption from the last-active-admin rule (§10).
- A second backend instance is deployed: the email queue and throttling counters are per instance.
- A passwordless account is taken over through another community's invitation.
- A community admin redirects a pending admin's invitation to an address of their own (#482). Tell the other admins that the contact email changed, or require a second admin to approve the change for a pending admin.

## References

- `lucoenergia/conluz`:
  - Epic #329; #331 (normalised `personalId`), #341 (supply owners must be members), #361 (one-time tokens), #362 (password recovery).
  - ADR-0002 (tokens and transactional email).
  - `users`, `community_memberships` and `one_time_token`, with their changesets.
  - `CallerMemberships`, `UserAccessPolicy`, `UserScope`, `UserRepository.findAllVisible`, `CommunityContextFilter`, `MembershipAccessPolicy`, `CommunityAccessGuardHelper`.
  - `MembershipResponse`, `UserResponse`, `CurrentUserResponse`, `CommunityResponse`.
  - `CreateUserServiceImpl`, `CreateMembershipService` (removed in #447), `CreateOneTimeTokenService`, `GetOneTimeTokenService`, `ConsumeOneTimeTokenService`, `LockUserRepository`.
  - `docs/security/authorization-policy.md`, `docs/security/authentication-throttling.md`.
- `lucoenergia/conluz-web`: the screens that move to member records and the invitation acceptance screen (`/accept-invitation`), tracked in #329.