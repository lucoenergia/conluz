# Spec — Memberships

| | |
| --- | --- |
| **Prefix** | `MEM` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tags `Memberships`, `Users`, `Communities`; operations `registerMember`, `sendInvitation`, `resendInvitation`, `revokeInvitation`, `sendInvitations`, `inspectInvitation`, `acceptInvitation`, `acceptInvitationAsCurrentUser`, `inviteCommunityAdmin`, `getCommunityAdmins`, `resendCommunityAdminInvitation`, `revokeCommunityAdminInvitation`, `enableCommunityAdmin`, `disableCommunityAdmin`, `deleteCommunityAdmin`, `enableMembership`, `disableMembership`, `updateMemberRecord`, `updateMembershipRole`, `deleteMembership`, `importMembers`, `getAllUsers`, `getUserById`, `getSupply`, `getAllSupplies`, `getSuppliesByUserId`, `createSupply`, `updateSupply`, `enableSupply`, `disableSupply`, `getMemberships`, `getCurrentUser`, `getAllCommunities`, `getCommunityById`, `setMembershipInvestment`, `clearMembershipInvestment`, `getMembershipPayback`, `getMembershipMonthlyConsumption`, `getMembershipDailyConsumption`, `getMembershipHourlyConsumption`, `getMembershipEnergyMetrics`, `getMembershipHourlyProfile` |
| **Related ADRs** | ADR-0003 (`docs/architecture/adr/0003-separate-person-accounts-from-community-member-records.md`), ADR-0009 (`docs/architecture/adr/0009-suspend-people-per-community-only-and-delete-the-account-with-the-last-membership.md`) |
| **Last reviewed against code** | #674 |

## Purpose

A membership links a person's account to one community. It also holds that community's own record
of the member, and the state of the link: whether it has been accepted, and who invited it and
when. This spec covers how member registration fills the record and that state, how
a registered member is invited, re-invited and has an invitation withdrawn, how a member who closed their own access to the platform is invited back, how an invitation is inspected and accepted, how the platform admin invites, lists, re-invites, enables, disables and deletes a community's admins, when deleting a membership deletes the account, what a membership reports about its member's supplies, how a community admin enables and disables its members' memberships, edits member records and imports members from a CSV file, what giving a membership the admin role requires, how a community's admins manage each other and keep at least one active admin, how they are told about every change to the community's admins, which memberships grant access, what a platform admin reaches of a community's memberships, what investment a membership may record and who records it, and where responses read member data from; the rest of the capability is specified
lazily, as issues touch it.

## Glossary

| Term | Meaning |
| --- | --- |
| Member record | The data a community holds about one of its members: full name, member number, contact email, address and phone. It belongs to the membership, not to the account, so the same person can have a different record in each community (ADR-0003 §1). |
| Accepted membership | A membership with an acceptance instant. A membership without one is pending (ADR-0003 §2). |
| Disabled membership | A membership whose `enabled` flag is false. Independent of acceptance. |
| Active membership | A membership that is both accepted and enabled (ADR-0003 §2). |
| Suspended membership | A membership that is both accepted and disabled: the community has withdrawn its holder's access (MEM-043). A pending membership, disabled or not, is not suspended. |
| Active admin | A membership with the `COMMUNITY_ADMIN` role that is active and whose account is enabled and has a password: an admin who can act for the community (ADR-0003 §10, ACC-025). |
| Access-closed membership | An accepted membership whose account has no password: its member closed their own access to the platform (ACC-025) and still belongs to the community. A pending membership is never access-closed (MEM-044). |
| Inviter | The user recorded as having invited a membership. |
| Existing creation path | Adding a user to a community (`createMembership`), creating a user in a community (`createUser` with a community) and importing users into a community (`createUsersWithFile`). All three were removed in #447; the term is kept for MEM-001 and MEM-002. |
| Member registration | A community admin registering a member by personal ID and member record (`registerMember`). |
| Contact email | The email address in a member record. Distinct from the account's email. |
| Usable invitation token | A valid `INVITATION` token (OTT-008) whose membership is awaiting acceptance and whose account is enabled (MEM-015). |
| Awaiting acceptance | A membership that is enabled and either pending or access-closed: one a community still wants the member to accept (MEM-015). |
| Invitation link | The `INVITATION` token sent to a member, and the link that carries it. Its expiry is that of the membership's valid `INVITATION` token (OTT-002). |

## Rules

### MEM-001 — A membership created through an existing creation path is accepted on creation

- **Status:** Removed in #447
- **Rule:** A membership created through an existing creation path MUST be accepted at the instant it
  is created, and MUST record no inviter and no invitation instant.
- **Rationale:** No existing creation path is left: adding a user to a community, and creating or importing users
  into one, were removed. Every membership is now registered, imported or invited, created pending, and accepted by
  the member (MEM-007, MEM-016). The memberships these paths created stay accepted.
- **Source:** #447, #388, ADR-0003 §2

### MEM-002 — A membership created through an existing creation path holds a copy of the user's data

- **Status:** Removed in #447
- **Rule:** A membership created through an existing creation path MUST hold, as its member record,
  the full name, member number, address and phone the user has at creation time, and the user's
  email as its contact email. An empty or blank email MUST be recorded as no contact email.
- **Rationale:** No existing creation path is left (MEM-001). A community now enters its own record when it
  registers, imports or invites a member (MEM-007), so no record starts as a copy of the account's data. The records
  these paths copied stay as they are.
- **Source:** #447, #388, #389, ADR-0003 §1 and §8

### MEM-003 — Deleting the inviter keeps the membership

- **Status:** Active
- **Rule:** Deleting the user recorded as a membership's inviter MUST NOT delete the membership; the
  membership MUST then have its reference to the inviter emptied and keep the copy of who the inviter was (ACC-023),
  and keep its invitation instant.
- **Rationale:** Who sent an invitation is a historical detail of the membership; the membership
  itself, and the access it grants, belong to the member and the community. The copy keeps who it was once the
  account is gone.
- **Source:** #388, ADR-0003 §2. #663 kept the inviter as a copy, ADR-0009 §8.

### MEM-004 — Only an active membership grants access

- **Status:** Active
- **Rule:** A membership MUST grant its holder access to its community only while it is active.
  Every access decision that depends on the caller's membership MUST answer the holder of a pending
  or disabled membership exactly as it answers someone with no membership in that community. Being
  visible to a community admin through the user endpoints follows the same rule. Whether a membership is active
  MUST be decided only by `CommunityMembership.isActive()`, and in queries by
  `ActiveMembershipJpql.ACTIVE_MEMBERSHIP`. Owning a supply is not access: any membership in the
  supply's community counts for owning one, pending or disabled included, but reading it takes an
  active one (SUP-003).
- **Rationale:** An invitation is a pending membership, so a person must not reach a community before
  accepting (ADR-0003 §2). One definition keeps every check in step; before #390, "is an active
  member" was written in ten places, each testing `enabled` alone. A community can operate a member
  who has not accepted yet, so supply ownership does not depend on the state (#341).
- **Source:** #390, #341, ADR-0003 §2, #478, #411

### MEM-005 — Pending and disabled are independent, and the roster shows both

- **Status:** Active
- **Rule:** Whether a membership has been accepted and whether it is enabled MUST be recorded and
  reported separately, never combined into one state. The roster (`getMemberships`) MUST
  list every membership of the community, pending and disabled included, with both its acceptance
  instant (null while pending) and its `enabled` flag.
- **Rationale:** A membership can be pending, disabled, both, or neither, and each combination means
  something different (ADR-0003, "What states mean"). A community admin needs to see who has not
  accepted yet and who has been suspended.
- **Source:** #390, ADR-0003 §2

### MEM-006 — Counts, admin names and the caller's own memberships include only active memberships, and the suspended ones are listed apart

- **Status:** Active
- **Rule:** A community's member count and its admin names MUST count and name only active
  memberships. The current user's memberships (`getCurrentUser`) MUST list only their active
  memberships. The current user's response MUST also list, apart from the active memberships, the caller's
  suspended memberships, each with the community's id and name only, and nothing that grants or implies access.
  Pending memberships MUST NOT be listed there, disabled or not.
- **Rationale:** These values describe who takes part in the community and where the caller has
  access. A pending or disabled membership does neither (MEM-004). A suspended person must learn that they are
  suspended, and where, to ask that community (MEM-043); a pending one has not joined the community yet, so there is
  nothing to tell them.
- **Source:** #390, ADR-0003 §2. ADR-0009 §1 and #667 added the suspended memberships.

### MEM-007 — Member registration creates a pending membership holding the record as entered

- **Status:** Active
- **Rule:** Only an active community admin of the community MAY register a member in it; a platform admin MUST NOT,
  unless they are one. Member registration MUST create a membership with the role `COMMUNITY_MEMBER`, enabled,
  pending, with the registering community admin as its inviter, and MUST issue no invitation token and send
  nothing: the invitation is a separate action (MEM-009). A personal ID that is empty once normalised (made
  only of whitespace, dots and hyphens) MUST be refused with 400 before any account is looked up or written; any
  other personal ID that is not a valid DNI, NIE or NIF once normalised MUST be refused as ACC-010 says. Its
  member record MUST be the values entered, untrimmed, with an empty or blank optional value recorded as none. If
  the person already has a membership in the community, pending, active or disabled, registration MUST answer 409
  `MEMBERSHIP_ALREADY_EXISTS` and change nothing.
- **Rationale:** The community enters its own record of the member (ADR-0003 §1), and the person accepts before
  the membership grants access (ADR-0003 §2, MEM-004). A platform admin administers the platform, not the personal
  data of a community's members. A 409 for someone already in the community reveals nothing the community admin
  cannot see in the roster (ADR-0003 §3). An existing account is found silently, so every registration of a
  personal ID that normalises to nothing would land on one shared account with an empty personal ID. Registering
  sends nothing so that a community can record its members and get ready before inviting them, as the CSV import
  already does (ADR-0003 §5).
- **Source:** #392, #398, ADR-0003 §1, §2 and §3

### MEM-008 — Member registration never reveals whether the person had an account

- **Status:** Active
- **Rule:** The response to member registration MUST be the same whether or not an account with the personal ID
  existed, and MUST carry only the membership, its state, its capabilities, the member record, the personal ID as
  entered, normalised, and a reference to the account holding only its id: never another field of the account.
  Two concurrent registrations of the same new personal ID MUST both succeed, with one account. Registration MUST
  log one line with the masked personal ID and the community, and nothing that tells whether the account existed
  or any email address.
- **Rationale:** Registering an existing personal ID finds its account silently (ADR-0003 §3); a different answer,
  account data or a distinct log line would tell a community admin that the person is registered elsewhere. A
  concurrent registration that lost the race to create the account must not answer differently either. The
  account's id is random, so it reads the same for a new and an existing account, and it is the `{userId}` the
  membership's endpoints take.
- **Source:** #392, ADR-0003 §1 and §3

### MEM-009 — Inviting a registered member sends one invitation to the member record's contact email

- **Status:** Active
- **Rule:** Only an active community admin of the community MAY invite one of its members; a platform admin MUST
  NOT, unless they are one. Inviting MUST issue an `INVITATION` token for the membership, record the invitation
  instant and, once the request commits, email the member record's contact email, never the account's email, a link
  `<public web URL>/accept-invitation#<token>` with the token only in the fragment. It MUST refuse, issuing and
  sending nothing: an accepted membership whose account has a password with 409 `MEMBERSHIP_ALREADY_EXISTS`; a
  pending membership already invited, or an access-closed one (MEM-044) with an active link, with 409
  `MEMBERSHIP_ALREADY_INVITED`; a member record without a contact email with 400
  `MEMBERSHIP_WITHOUT_CONTACT_EMAIL`; a disabled membership as MEM-025 says. When the server cannot send it, because
  the public web URL is not configured or email sending is disabled, it MUST refuse with 503 `MEMBERSHIP_INVITATION_UNAVAILABLE` before locking or
  issuing anything, leave the invitation instant empty, and log one warning naming only the email category. It
  MUST log one line with the user and the community, and no email address. An access-closed membership MAY be
  invited when it has no active link, whether or not it was invited before it was accepted, and its email MUST invite
  the person back to the platform, saying they are still a member, rather than invite them to join the community.
- **Rationale:** The contact email is the community's own way to reach the member (ADR-0003 §1, §8); the account's
  email may have been entered by another community. The fragment keeps the token out of every access log
  (ADR-0002). An accepted member is already a member, so there is nothing to invite them to. Sending again is a
  resend, limited per membership and day (ADR-0003 §5, MEM-010). Inviting exists only to send the email: an
  invitation recorded but never sent would tell the community admin the member was invited, and leave the
  membership "already invited" with nothing in the member's inbox. A member who closed their own access is still a
  member, and the community restores it by inviting them again (ADR-0009 §4); an invitation to join would mislead
  them. Their earlier invitation is history, so only a link they can still use makes them "already invited".
- **Source:** #392, #395, ADR-0003 §1, §5, §6 and §8, ADR-0002. #674 added access-closed memberships, ADR-0009 §4.

### MEM-010 — Resending an invitation sends a new link, at most 4 sends per membership in 24 hours

- **Status:** Active
- **Rule:** The callers allowed by MEM-009 MAY resend the invitation of a membership that has already been
  invited, whether its link is valid, expired or revoked. Resending MUST issue a new `INVITATION` token, which
  revokes the previous one, record the resend's instant as the invitation instant and, once the request commits,
  email the member record's current contact email the same text and link as MEM-009. It MUST refuse, issuing and
  sending nothing: an accepted membership whose account has a password with 409 `MEMBERSHIP_ALREADY_EXISTS`; a
  membership never invited with 409 `MEMBERSHIP_NOT_INVITED`; a member record without a contact email with 400
  `MEMBERSHIP_WITHOUT_CONTACT_EMAIL`; a disabled membership as MEM-025 says; and a membership with 4 or more
  `INVITATION` tokens issued in the last 24 hours, whatever their state, with 429
  `MEMBERSHIP_INVITATION_RESEND_LIMIT_REACHED` and a `Retry-After` header, also in the error's `retryAfterSeconds`
  parameter, of the whole seconds until the oldest of them is more than 24 hours old. The count MUST be taken under the membership's lock. When the server cannot send, it MUST refuse
  exactly as MEM-009 does, before locking or issuing anything. It MUST log one line with the user, the community
  and the outcome, and no email address. An access-closed membership (MEM-044) MUST be resent as a pending one, with
  the email of MEM-009 that invites the person back.
- **Rationale:** A link expires after 7 days (OTT-002) and an email can be lost after commit, so a member must be
  reachable again. ADR-0003 §5 allows one send plus 3 resends per membership and day, counted from the token store
  so the limit needs no column of its own (OTT-006); counting under the lock keeps two concurrent resends from
  both passing at the limit. A 429 with `Retry-After` is how the API already answers a limit (#332). A send stops
  counting only once it is more than 24 hours old, so a wait of a whole number of seconds is followed by one more.
  The current contact email is used because correcting a wrong address is a reason to resend. A membership never
  invited is invited with `sendInvitation`, which records the first send. An access-closed member is reached again
  the same way, under the same limit (ADR-0009 §4).
- **Source:** #393, #395, ADR-0003 §5. #674 added access-closed memberships, ADR-0009 §4.

### MEM-011 — Revoking an invitation withdraws its link and keeps the membership

- **Status:** Active
- **Rule:** The callers allowed by MEM-009 MAY revoke the invitation of a pending or access-closed (MEM-044)
  membership. Revoking MUST revoke the membership's active `INVITATION` token (OTT-007), and MUST leave the
  membership as it was, pending or accepted, with its invitation instant. With no active token, it MUST change
  nothing. In both cases it MUST answer the member. It MUST refuse an accepted membership whose account has a
  password with 409 `MEMBERSHIP_ALREADY_EXISTS`. It MUST NOT depend on whether the server can
  send. It MUST log one line with the user, the community and whether a token was revoked.
- **Rationale:** A link sent to a wrong address must be withdrawn without losing the member record; removing the
  membership is a separate action (ADR-0003 §5). The invitation instant records the last send, which revoking does
  not undo, so the membership can be resent (MEM-010) and counts toward its limit. Withdrawing a link sends
  nothing, so it must work when sending does not. A link sent to invite an access-closed member back can reach a
  wrong address too.
- **Source:** #393, ADR-0003 §5. #674 added access-closed memberships, ADR-0009 §4.

### MEM-012 — Bulk sending invites up to 50 members awaiting acceptance and never invited

- **Status:** Active
- **Rule:** The callers allowed by MEM-009 MAY send the first invitation to the memberships of a community that are
  pending and awaiting acceptance, have a contact email and have never been invited, in one request. An
  access-closed membership (MEM-044) MUST NOT be picked, nor counted as remaining. A request MUST invite at
  most 50 of them, chosen and locked in ascending user id, and MUST re-check each one under its lock, skipping it
  if it is no longer eligible, so that no membership is invited twice. Each one invited MUST be invited as MEM-009
  specifies, in a transaction of its own. Every other membership, including a disabled one, MUST be skipped, not
  refused. The request MUST answer how many it sent and how many eligible memberships remain. When the server
  cannot send, it MUST refuse exactly as MEM-009 does, before selecting or issuing anything. It MUST log one line
  with the community and the counts. Whether a membership is awaiting acceptance MUST be decided only by
  `CommunityMembership.isAwaitingAcceptance()`, and in queries by `ActiveMembershipJpql.AWAITING_ACCEPTANCE`, which
  spells only its pending half. This
  is the request without a body, and it MUST be kept as it is; a request with a selection of members follows
  MEM-037.
- **Rationale:** Members registered without an invitation, such as an import, are invited by an explicit action
  bounded at 50 per request, so it cannot overflow the email queue (ADR-0003 §5). A disabled membership grants
  nothing even once accepted (MEM-004), so inviting it in bulk would ask the member to accept something
  useless. One transaction per membership holds one lock pair at a time, starts each email once it is committed,
  and keeps the invitations already made when a later one fails; the next request continues where it stopped. A
  single order of locks keeps two concurrent requests from deadlocking. One spelling of "awaiting acceptance", as
  for "active" (MEM-004), keeps the code and the queries in step. The mode without a body is kept for the clients
  that use it, until none does (#527 D1). Inviting back a member who closed their own access is a decision about
  one person, so it is not made in bulk (#674).
- **Source:** #393, #527, ADR-0003 §5. #674 left access-closed memberships out, ADR-0009 §4.

### MEM-013 — A member shows when it was last invited and when its invitation link expires

- **Status:** Active
- **Rule:** Every response that shows a membership MUST show when it was last sent an invitation (`invitedAt`), or
  null if it never was, and when its invitation link expires: the expiry of its valid `INVITATION` token, or null
  when it has none, including after a revoke and once it has expired. A revoke or an expiry leaves `invitedAt` as it
  was; a resend sets it to the resend's instant. The roster MUST read the expiries of all its memberships in one
  query, and MUST NOT query once per membership for `invitedAt`.
- **Rationale:** A community admin decides from them which action applies: a membership never invited is sent its
  first invitation, and one whose link expired or was revoked is resent one. The link expiry alone is null in both
  cases. One query keeps the roster's cost independent of its size.
- **Source:** #393, #441

### MEM-014 — Inspecting an invitation tells what it is for and whether the person must log in, and writes nothing

- **Status:** Active
- **Rule:** Anyone holding a usable invitation token MAY inspect it without authentication (`inspectInvitation`).
  The answer MUST be 200 with `kind`, the invitation's community, `loginRequired` (true when the account has a
  password, false when it has none) and `confirmationCodeRequired`. For a community invitation, `kind` MUST be
  `COMMUNITY`, the community MUST be the membership's (id and name), and no code is required. For a platform-admin
  invitation (ADR-0004), `kind` MUST be `PLATFORM`, the community MUST be NULL, and a code is required. Inspecting
  MUST NOT use up the token and MUST NOT write anything.
- **Rationale:** The acceptance screen must know, before asking anything, whether to ask for a first password or
  to send the person to log in (ADR-0003 §6). Only the holder of the link learns the community and the account's
  password state; the token is the only credential. One acceptance screen serves both kinds (ADR-0004 §5).
- **Source:** #394, ADR-0003 §6. #452 added `kind`, `confirmationCodeRequired` and platform-admin invitations,
  ADR-0004 §5.

### MEM-015 — Every unusable invitation token is answered the same

- **Status:** Active
- **Rule:** On `inspectInvitation`, `acceptInvitation` and `acceptInvitationAsCurrentUser`, a token that is not a
  usable invitation token — unknown, malformed, expired, used or revoked; of a membership that is no longer awaiting
  acceptance, accepted by an account that has a password, or of a platform-admin invitation that is no longer
  pending; of a disabled membership; of a community invitation's disabled account; or, on
  `acceptInvitationAsCurrentUser`, of another account's membership or invitation — MUST be
  answered 400 `MEMBERSHIP_INVITATION_TOKEN_INVALID`, identically in every case and whatever the kind of
  invitation, with a message that names no community, and MUST change nothing. Each such
  answer MUST count as one failure against the client address (#332) and MUST be logged as one warning with the
  client address only. Over the address's limit, the three endpoints MUST answer 429 with `Retry-After` before the
  token is looked at.
- **Rationale:** The reason a link is unusable must not be learnt by trying tokens, and guessing tokens must be
  slowed down like guessing passwords (ADR-0002 §6). A token of someone else's membership proves nothing about
  the caller.
- **Source:** #394, ADR-0002 §6, ADR-0003 §6. #452 added platform-admin invitations, whose disabled account is not
  refused (ACC-014). #667 added the token of a disabled membership, which was accepted until then (MEM-018), so that
  nobody accepts an invitation only to find themselves suspended (ADR-0009 §1); it also covers a link issued before
  disabling revoked it (MEM-043). #674 made an access-closed membership's token usable (ADR-0009 §4): accepting it
  is how its member comes back.

### MEM-016 — Accepting an invitation without logging in sets the account's first password

- **Status:** Active
- **Rule:** `acceptInvitation` takes a token, a new password and an optional confirmation code, without
  authentication. With a usable invitation token, in this order:
  1. if the account has a password, it MUST answer 409 `MEMBERSHIP_INVITATION_LOGIN_REQUIRED`, without using up
     the token or touching the password;
  2. a new password that breaks the password policy (#330) MUST be refused as on a password change, without using
     up the token;
  3. otherwise it MUST use up the token, set the password (clearing the "must change password" flag, with the
     change instant from the clock session tokens are compared with), set the account's email to the member
     record's contact email when the account has no email and the record has one, mark the membership accepted,
     keeping the instant it was first accepted when it is access-closed (MEM-044), and answer 204 with no body and
     no session. Neither refusal counts against the client address.

  For a platform-admin invitation, the first refusal is answered 409 `PLATFORM_ADMIN_INVITATION_LOGIN_REQUIRED`
  instead, the code is checked after the first two steps (ACC-016), the invitation's destination email takes the
  place of the contact email, and accepting grants the role (ACC-014). A community invitation ignores the code.
- **Rationale:** An account without a password proves the person by choosing its first password through the link
  sent to the member record's contact email (ADR-0003 §6, §7). An account with a password proves the person by
  logging in, and the link never sets or changes an existing password. The policy is checked before the token is
  used up so that a rejected password does not cost the link (ADR-0002 §6). The contact email becomes the
  account's so that the person can recover the password they just chose. An access-closed membership was accepted
  before its member closed their access (ACC-025), so accepting again restores the access without rewriting when
  the person joined.
- **Source:** #394, ADR-0002 §6, ADR-0003 §6 and §7. #452 added the confirmation code and platform-admin
  invitations, ADR-0004 §4 and §5. #674 added access-closed memberships, ADR-0009 §4.

### MEM-017 — Accepting an invitation as the logged-in user accepts only the caller's own membership

- **Status:** Active
- **Rule:** `acceptInvitationAsCurrentUser` takes a token and an optional confirmation code from an authenticated
  caller. With a usable invitation token of one of the caller's own memberships, it MUST use up the token, mark the
  membership accepted, and answer 204. With a usable platform-admin invitation token of the caller's own account, it
  MUST check the code (ACC-016) and, when it is right, accept the invitation and grant the role (ACC-014). A
  community invitation ignores the code. It MUST NOT read or change the password. A caller who must change their password MUST be refused with 403
  `USER_PASSWORD_CHANGE_REQUIRED` before the token is looked at, so the link stays usable once the password has
  been changed.
- **Rationale:** Logging in proves the person; the token then only says which membership or invitation to accept
  (ADR-0003 §6). For the platform-admin role, the code proves more than control of the mailbox (ADR-0004 §4).
- **Source:** #394, ADR-0003 §6. #452 added platform-admin invitations, ADR-0004 §5.

### MEM-018 — A disabled membership can be accepted, and still grants nothing

- **Status:** Removed in #667
- **Rule:** Both acceptance endpoints MUST accept a pending membership whether or not it is enabled. A disabled
  membership, once accepted, MUST still grant no access until it is enabled (MEM-004).
- **Rationale:** A disabled membership has no usable invitation link: disabling revokes it (MEM-043) and none is
  issued while disabled (MEM-025). Accepting with a revoked link is answered as any unusable token (MEM-015).
- **Source:** #394, ADR-0003 §2. Removed by ADR-0009 §1, #667.

### MEM-019 — Accepting locks the user, then the membership, then the token, and is logged

- **Status:** Active
- **Rule:** An acceptance MUST find the token's membership without locking, lock the user row, then the membership
  row, read both again under the locks, and only then use up the token, continuing only if it belongs to the same
  membership (OTT-004). The acceptance of a platform-admin invitation MUST do the same with the invitation row in
  place of the membership row. The acceptance instant MUST come from the application clock. Each acceptance MUST be
  logged as one line with the user, the community and the endpoint, and no log line, response or exception MUST
  contain the token, its hash, a password or an email address.
- **Rationale:** Resending, revoking and issuing take the same locks in the same order, so an acceptance
  concurrent with any of them cannot deadlock, and its checks see the state the write will change.
- **Source:** #394, ADR-0003 §4, OTT-004. #452 added platform-admin invitations, ADR-0004 §3.

### MEM-020 — Inviting a community admin registers and invites in one operation

- **Status:** Active
- **Rule:** Only a platform admin MAY invite a community admin; a community admin MUST NOT, of this community or any
  other. The invitation takes a personal ID, a full name, a contact email, all required, and an optional phone. It
  MUST first check that the server can send, and refuse with 503 `MEMBERSHIP_INVITATION_UNAVAILABLE` before
  creating anything when it cannot, as MEM-009 does. It MUST then, in one transaction, register the person as
  MEM-007 and MEM-008 say, with the role `COMMUNITY_ADMIN`, the platform admin as the inviter and the record as
  entered (no member number, no address), and send the invitation as MEM-009 does. A person who already has a
  membership in the community, whatever its role or state, MUST be refused with 409 `MEMBERSHIP_ALREADY_EXISTS`,
  creating and sending nothing. The answer and the log MUST be the same whether or not the account existed. It MUST
  log one line with the user and the community, and no email address or unmasked personal ID.
- **Rationale:** ADR-0003 §3 gives members and community admins one flow, so the same registration creates both.
  A platform admin appoints a community's first admin, who has no one to send them the invitation later, so the
  invitation is part of the operation, and refusing before registering keeps an admin from being created who
  cannot be told. An admin is identified and contacted through the contact email (ADR-0003 §8), so it is required.
- **Source:** #395, ADR-0003 §3 and §8

### MEM-021 — The admin list shows each admin membership's record and the personal ID, and nothing else

- **Status:** Active
- **Rule:** Only a platform admin MAY list a community's admins. The list MUST hold every membership of the
  community with the role `COMMUNITY_ADMIN`, in every state, and no other. Each entry MUST show the full name,
  contact email and phone from that membership's member record, the personal ID from the account, whether the
  membership is accepted and enabled, when it was last invited and when its invitation link expires. It MUST NOT
  show anything else from the account, nor anything from any other membership of the same person. The link
  expiries MUST be read in one query for the whole list.
- **Rationale:** ADR-0003 §3 lets the platform admin identify and contact every community's admins, and its
  obligations limit that to admin memberships: a person who administers two communities appears in each with that
  community's record, and their membership elsewhere stays the other community's business. Reading the expiries
  per entry would cost a query per admin.
- **Source:** #395, ADR-0003 §3

### MEM-022 — The platform admin resends and revokes an admin's invitation with the member rules

- **Status:** Active
- **Rule:** Only a platform admin MAY resend or revoke the invitation of a community admin's membership through the
  admin endpoints. Resending MUST follow MEM-010 and revoking MUST follow MEM-011, with their refusals, limit and
  codes. A membership without the role `COMMUNITY_ADMIN` MUST be answered 404, as one that does not exist. Each
  MUST log one line with the user, the community and the outcome, and no email address.
- **Rationale:** An admin's invitation is a member's invitation sent by someone else, so the same rules apply. The
  admin endpoints are scoped to admin memberships, so they reveal nothing about the community's members.
- **Source:** #395, ADR-0003 §3 and §5

### MEM-023 — Enabling and disabling an admin membership writes only that membership

- **Status:** Active
- **Rule:** Only a platform admin MAY enable or disable a community admin's membership. It MUST write only that
  membership's `enabled` flag, and revoke its link as MEM-043 says, never the account, and MUST take the user, then
  the membership lock. Setting the
  state the membership already has MUST change nothing and succeed. A membership without the role
  `COMMUNITY_ADMIN` MUST be answered 404, as one that does not exist. Once disabled, the membership MUST grant
  nothing from the admin's next request (MEM-004), while their other memberships keep granting what they did. It
  MUST log one line with the user, the community and the operation. It applies MEM-043.
- **Rationale:** Suspending an admin of one community must not lock them out of the others (ADR-0003 §2); the
  account's flag would. Memberships are read again on every request (#390), so no session needs revoking. A
  member's membership is enabled and disabled by a community admin instead (MEM-027).
- **Source:** #395, #481, ADR-0003 §2 and §3. ADR-0009 §1 and #667 made it apply MEM-043.

### MEM-024 — Giving a membership the admin role requires a contact email

- **Status:** Active
- **Rule:** Changing a membership's role to `COMMUNITY_ADMIN` through `updateMembershipRole` MUST be refused with
  400 `MEMBERSHIP_WITHOUT_CONTACT_EMAIL`, changing nothing, when its member record has no contact email. A
  membership that already has the role is not refused.
- **Rationale:** ADR-0003 §8 makes the contact email required for admins: it is how the platform admin contacts
  them (MEM-021). An existing admin without one is left as it is, so the rule does not refuse a request that
  changes nothing.
- **Source:** #395, ADR-0003 §8

### MEM-025 — A disabled membership is not sent an invitation

- **Status:** Active
- **Rule:** Sending (MEM-009) or resending (MEM-010) the invitation of a pending membership that is disabled MUST be
  refused with 409 `MEMBERSHIP_DISABLED`, issuing and sending nothing, whatever the membership's role. The state
  MUST be read under the membership's lock. Revoking its invitation MUST still work (MEM-011). Bulk sending already
  skips it (MEM-012). A suspended membership reactivated while pending is reached by a resend (MEM-010): disabling
  revoked its link (MEM-043), and enabling issues none.
- **Rationale:** A disabled membership grants nothing (MEM-004), so an invitation would ask someone to join a
  community they cannot use. Reading the state under the lock keeps a membership disabled meanwhile from being sent
  a link. Withdrawing a link sends nothing, so it stays available.
- **Source:** #395, ADR-0003 §2. ADR-0009 §1 and #667 added the resend after reactivation.

### MEM-026 — Community responses, and user responses read by a community admin, show the member record

- **Status:** Active
- **Rule:** A membership in a response scoped to one community (`getMemberships`, `updateMembershipRole`) MUST
  carry the full name, number, contact email, address and phone of the member record in the path community at
  its top level, under the names `MemberResponse` gives them (`fullName`, `memberNumber`, `contactEmail`,
  `address`, `phoneNumber`), together with the member's `personalId`; its `user` MUST carry the account's id and
  nothing else. A supply (`getSupply`, `getAllSupplies`, `getSuppliesByUserId`, `createSupply`, `updateSupply`,
  `enableSupply`, `disableSupply`, `transferSupplyOwnership`, `correctSupplyStatusDate`) MUST carry its owner's
  member record in the supply's community as
  `ownerRecord`, under the same names, whoever the caller is; its `user` MUST carry the owner's id and nothing
  else, and be null when the supply has no owner. When the supply has no owner, or its owner has no membership
  in the supply's community, `ownerRecord` MUST be null, never filled from the account. A community's admin names
  (`getAllCommunities`, `getCommunityById`) MUST be the full names of the admins' member records in that
  community. A user read through `getAllUsers` or `getUserById` MUST show the account's data to the user
  themselves only; to any other caller, a platform admin included, the five fields MUST come from the user's
  member record in a community the caller administers through an active admin membership and, when there are
  several, in the one whose id is the lowest in the canonical text form of the id (the order PostgreSQL gives
  `uuid`). Every other field of such a user MUST keep coming from the account.
- **Rationale:** ADR-0003 §1 obliges every response built for a community admin to read member data from the
  member record, and to carry no account fields beyond the identity of the link. Since member registration
  finds an existing account silently (MEM-008), the account may hold what another community or the person
  entered: showing it would disclose that data and reveal that the person already had an account. Naming the
  record's fields as `MemberResponse` does keeps clients from mistaking them for the account's. Choosing one
  record deterministically keeps repeated reads consistent; both candidates belong to communities the caller
  administers, so the choice reveals nothing. A supply whose owner left its community has no record to show,
  and falling back to the account would leak it. Records of accounts with a single membership are copied again
  from the account once, so that edits made to the account since the copy of #388 still show.
- **Source:** #396, ADR-0003 §1. #446 withdrew the account view from the platform admin, which until then saw
  the account of any user it read. #447 removed `createMembership` and `updateUser`, which answered such a user
  too. #448 moved the record of a membership to its top level and the record of a supply's owner to
  `ownerRecord`, reduced their embedded user to its id, and replaced the blank fields of an owner without a
  record with a null `ownerRecord`. #647 added `transferSupplyOwnership` and `correctSupplyStatusDate` to the
  operations that answer a supply, which already carried the record.

### MEM-027 — A community admin enables and disables the memberships of their community's members

- **Status:** Active
- **Rule:** Only an active community admin of the community MAY enable or disable a membership in it; a platform
  admin who is not one MUST be refused with 403. Only a membership with the role `COMMUNITY_MEMBER`, pending or
  accepted, MAY be enabled or disabled this way: a membership with any other role MUST be answered 404, as one
  that does not exist, and is managed by the platform admin (MEM-023). It MUST write only that membership's
  `enabled` flag, and revoke its link as MEM-043 says, never the account, and MUST take the user, then the membership
  lock. Setting the state the
  membership already has MUST change nothing and succeed. Once disabled, the membership MUST grant nothing from
  the member's next request (MEM-004), while their other memberships keep granting what they did, and it is not
  sent an invitation (MEM-025). It MUST log one line with the user, the community and the operation. It applies
  MEM-043. An admin is suspended by a community admin only after being demoted (`updateMembershipRole`, MEM-033).
- **Rationale:** A community admin cannot enable or disable the account, which is shared by every community the
  person belongs to (ACC-008); suspending a member is a decision of one community, and its effect must stay in
  it (ADR-0003 §2). Admin memberships stay with the platform admin, who appoints and suspends admins (#395).
  Memberships are read again on every request (#390), so no session needs revoking.
- **Source:** #415, #395, ADR-0003 §1 and §2. ADR-0009 §1 and #667 made it apply MEM-043.

### MEM-028 — A community admin edits the member records of their community

- **Status:** Active
- **Rule:** Only an active community admin of the community MAY change a member record in it through
  `updateMemberRecord`; a platform admin who is not one MUST be refused with 403. Any membership of the community MAY
  be edited, whatever its role and state, the caller's own included; a user with no membership in it MUST be answered
  404. The request replaces the whole record: a contact email, address or phone number that is missing, empty or
  blank, and a missing member number, MUST be stored as none, and nothing is trimmed. A membership with the role
  `COMMUNITY_ADMIN` whose new record has no contact email MUST be refused with 400 `MEMBERSHIP_WITHOUT_CONTACT_EMAIL`,
  changing nothing. The change MUST write only the record's full name, member number, contact email, address and phone
  number, never the account, the role, the state or the invitation instant, and MUST take the user, then the
  membership lock. When the membership is pending or access-closed (MEM-044) and its contact email changes, its active
  invitation link MUST be revoked in the same transaction, taking the token rows after the membership lock: a link
  sent to the old address stops working, and the new address is reached by a send or a resend (MEM-009, MEM-010).
  Whether the address changed MUST be decided on both values trimmed and lower-cased, none and blank being equal, so a
  change only of case or of surrounding spaces keeps the link; the email is still stored as it is sent. Any other
  edit, and an edit of a membership accepted by an account that has a password, MUST revoke nothing. It MUST log one
  line with the user, the community and whether a link was revoked, and never an email address.
- **Rationale:** The account belongs to the person and is shared by every community they belong to; what a
  community knows about a member is its own record (ADR-0003 §1), so correcting it must not reach the account
  or another community (ACC-008). Admins need a contact email (ADR-0003 §8, MEM-024), so it cannot be removed
  from an admin's record. A blank email is "no email", as everywhere else (ACC-003). A link already sent to an
  address the community no longer uses for the person would otherwise keep working there; revoking it means the
  link always matches the record, and a resend to the new address, notified when the membership is an admin's
  (MEM-035), is needed to reach it. A change only of case or of surrounding spaces reaches the same mailbox in
  practice, so revoking for it would only force a pointless resend. The log line says whether a link was revoked,
  so support can tell a link revoked by a record edit apart from one revoked otherwise.
- **Source:** #416, #482, ADR-0003 §1 and §8. #674 extended the revocation to access-closed memberships.

### MEM-029 — The membership of a supply owner in the community is not deleted

- **Status:** Active
- **Rule:** Deleting a membership (`deleteMembership`) whose user owns a supply in that community, enabled or not,
  MUST be refused with 409 `MEMBERSHIP_OWNS_SUPPLIES`, and nothing MUST be deleted. Supplies the user owns in other
  communities MUST NOT prevent it. Otherwise the membership MUST be deleted with its member record and its tokens
  (OTT-005), and MEM-040 applied to the account. The deletion MUST lock the community, then the user, then the
  membership (MEM-033), before checking for supplies; supply creation locks the user too (SUP-002), so a supply
  created at the same time either refuses the deletion or finds the membership gone. When the deletion also breaks
  MEM-033, it MUST be refused with MEM-033's code instead. Who may delete a membership is MEM-034's, which refuses
  one's own membership, and the platform admin's deletion of a community admin's membership is MEM-041's, which
  applies this rule too.
- **Rationale:** The owner of a supply belongs to the supply's community (#341, SUP-002). Since #415, deleting the
  membership is how a community admin removes someone from their community, and it used to leave supplies whose
  owner was no longer a member. Suspending the member, by disabling the membership (MEM-027), withdraws their
  access and keeps their supplies and records; deleting the membership is possible once their supplies in the
  community are deleted (SUP-001).
- **Source:** #412, #341, #415. #449 added the community lock and MEM-033's precedence. #663 applied MEM-040 to the
  account and MEM-041 to the platform admin's deletion, ADR-0009 §5 and §6. #669 pointed to MEM-034's refusal of
  self-removal.

### MEM-030 — A community admin imports members from a CSV file through the registration, without sending

- **Status:** Active
- **Rule:** Only an active community admin of the community MAY import members into it (`importMembers`), as for
  registration (MEM-007). The file:
  - MUST be UTF-8 or Windows-1252, told by this rule and by no guess from the text: a file starting with a UTF-8
    byte order mark MUST be read as strict UTF-8, without the mark; a file starting with a UTF-16 byte order mark
    MUST be refused; any other file MUST be read as UTF-8 if it is valid UTF-8, and as strict Windows-1252
    otherwise. Invalid UTF-8 after a UTF-8 byte order mark, and a byte Windows-1252 does not define (`0x81`,
    `0x8D`, `0x8F`, `0x90`, `0x9D`), MUST refuse the file.
  - Its first line is the header. Its separator MUST be `;` if the header line holds a `;` and no `,`, and `,`
    otherwise; a header line holding both MUST be refused.
  - Its columns are named in the header, trimmed and case-sensitive, in any order: `personalId` and `fullName`
    are required; `memberNumber`, `contactEmail`, `address` and `phoneNumber` are optional. An unknown column, a
    column named twice or a missing required column MUST be refused, naming those headers.
  - MUST hold at most 1000 data rows. Rows whose cells are all blank MUST be skipped and not counted.

  A refused file MUST be answered 400 with one dedicated code (`MEMBERSHIP_IMPORT_INVALID_ENCODING`,
  `MEMBERSHIP_IMPORT_AMBIGUOUS_SEPARATOR`, `MEMBERSHIP_IMPORT_MALFORMED_FILE`, `MEMBERSHIP_IMPORT_UNKNOWN_HEADERS`,
  `MEMBERSHIP_IMPORT_DUPLICATED_HEADERS`, `MEMBERSHIP_IMPORT_MISSING_HEADERS` or `MEMBERSHIP_IMPORT_TOO_MANY_ROWS`),
  checked before any row is registered, so that nothing is registered.

  Otherwise each row MUST be bound and validated as a registration body is, with its cells untrimmed, and
  registered as MEM-007 and MEM-008 register a member, in a transaction of its own and in the order of the file.
  The response MUST be 200 with the counts of registered and failed rows, and one result per row: its line in the
  file, its outcome, for a failed row a code and a message, and a list of errors, empty unless the row is
  `MEMBERSHIP_IMPORT_ROW_INVALID` or `USER_PERSONAL_ID_INVALID`.
  - A row whose person already has a membership in the community, in any state and including from an earlier row
    of the same file, MUST fail with `MEMBERSHIP_ALREADY_EXISTS`.
  - A row breaking a rule of the registration MUST fail with `MEMBERSHIP_IMPORT_ROW_INVALID`, and list each rule
    broken, in the order of the columns, as an error with its column, a constraint code and the rule's parameters:
    `REQUIRED` (an empty or blank required value), `NOT_EMPTY_ONCE_NORMALISED` (a personal ID of only whitespace,
    dots and hyphens), `MIN` (with `min`), `EMAIL` or `NOT_AN_INTEGER`. Every constraint of the registration body
    MUST have a code.
  - A row that keeps every rule of the registration body but whose personal ID is not a valid DNI, NIE or NIF once
    normalised (ACC-010) MUST fail with `USER_PERSONAL_ID_INVALID`, and list one error: the constraint
    `INVALID_PERSONAL_ID` of the column `personalId`, without parameters.
  - A row without as many cells as the header MUST fail with `MEMBERSHIP_IMPORT_ROW_MALFORMED`.
  - A row whose person has an account but no membership here MUST be registered, and its result MUST be identical
    to a new person's.

  A row's message MUST be written wholly in the language of the request, from the codes, and never with the
  validator's own text. A row's result MUST contain no cell value and nothing the file did not hold, such as an
  account's id.

  The import MUST issue no invitation token and send nothing. It MUST log one line with the community, the
  counts and the encoding the file was read in (`UTF-8` or `WINDOWS-1252`), and, per registered row, only the registration's own line (MEM-008); a refusal MUST be logged with the
  community and its reason, but not with the headers.

  If an unexpected error stops an import midway, the rows before it stay registered while the response is an
  error. Importing the same file again MUST then be safe: the registered rows fail with `MEMBERSHIP_ALREADY_EXISTS`
  and the rest are registered.
- **Rationale:** A community records its members in bulk and gets ready before inviting them, as ADR-0003 §5 says
  the import does. Invitations are then sent at most 50 at a time (MEM-012), so a large import cannot overflow the
  email queue.

  The columns are the registration body's field names, so the import and the registration accept the same values
  and record them the same way. A column the import does not read is refused rather than ignored, so a file in
  the old import's format, with its password, community and role columns, is not half-imported.

  Spanish Excel saves "CSV UTF-8" separated by `;` and with a byte order mark, and its default "CSV" separated by
  `;` in Windows-1252, without one; both are read. Windows-1252 text with accents is practically never valid UTF-8,
  so the fixed rule tells the two apart without guessing. Decoding is strict, so a file in any other encoding is
  refused rather than imported with its accents corrupted; UTF-16, which Excel saves as "Unicode text", separated
  by tabs, is not a CSV file.

  The errors let a client write its own text in its own language. The validator's text is in the server's
  language, so a message mixing it with localised text would be in two languages.

  One transaction per row keeps one person's error from undoing the rest, and holds the locks for one row at a
  time. The limit keeps one request bounded, and any community fits within it.

  A headerless file puts a member's data where the headers go, which is why the headers are answered to the
  caller, who typed them, but never logged.
- **Source:** #397, ADR-0003 §3 and §5; reading Windows-1252 and the structured, localised row errors were
  decided by the maintainer in the review of #397; the identifier check, #398.

### MEM-031 — A platform admin reaches a community's memberships only through a membership of its own

- **Status:** Active
- **Rule:** Being a platform admin MUST NOT, by itself, let a caller reach a community's memberships or member
  records. A platform admin who is not an active community admin of the community MUST be refused with 403 the roster
  (`getMemberships`), re-roling (`updateMembershipRole`) and deleting (`deleteMembership`) its memberships, except
  deleting a community admin's membership through `deleteCommunityAdmin` (MEM-041), as registering, importing,
  inviting, enabling, disabling and editing records already are (MEM-007, MEM-009, MEM-027, MEM-028, MEM-030); it
  MUST be answered 404 on a membership's investment, payback, monthly, daily and hourly consumption, energy metrics
  and hourly profile, as anyone who is not one of the community's admins or the member themselves is. Every
  membership capability it receives in that community MUST be `false`, and the community's `canManageMemberships`
  too. The community itself, with its aggregated data (name, member count, supply count, admin names, MEM-006), MUST
  stay visible to it, and a community's admins MUST stay reachable through `…/admins` (MEM-021), the only place a
  platform admin without memberships reads someone else's personal data. A platform admin who is a member or admin of
  a community MUST get exactly what that membership gives, in that community only.
- **Rationale:** The roster carries every member's record and personal ID, which only the community's own
  administration reads (ADR-0003 §1 and §3). The platform admin needs to identify and contact a community's admins,
  and nothing more.
- **Source:** #446, ADR-0003 §3, #329; #410 added the daily consumption; #546 added the hourly consumption. #447 removed creating a membership (`createMembership`) and the community's
  `canCreateUsers`, so no caller can add an existing user to a community by id any more. #663 let the platform admin
  delete a community admin's membership (MEM-041), ADR-0009 §6.

### MEM-032 — The X-Community-Id header names a community the caller is a member of

- **Status:** Removed in #478
- **Rule:** A request carrying `X-Community-Id` MUST be refused with 403 unless the caller holds an active
  membership (MEM-004) in the community it names, whoever the caller is, a platform admin included. A value that is
  not a UUID MUST be refused with 400. A request without the header is not affected.
- **Rationale:** Nothing read the community the header selected: every community-scoped endpoint takes the community
  in its path, or derives it from the resource, and the web client never sends the header. The header is no longer
  read or validated, and a request carrying it is answered exactly as without it; the path is the only way to name a
  community.
- **Source:** #478, #446, #329

### MEM-033 — A community admin does not demote or remove the community's last active admin

- **Status:** Active
- **Rule:** A community admin MUST NOT demote the community's last active admin, themselves included, nor delete the
  membership of the community's last active admin. A role change to `COMMUNITY_MEMBER` (`updateMembershipRole`) or a
  deletion (`deleteMembership`) whose target is an active admin MUST be refused with 409
  `MEMBERSHIP_LAST_ACTIVE_ADMIN` when no other active admin of the community would remain, and nothing MUST change.
  Only active admins count: a pending admin, a suspended admin, an admin whose account is disabled or an admin whose
  account has no password (ACC-025) MUST NOT be counted, and demoting or deleting one of them MUST NOT be refused by
  this rule. When a deletion breaks both this rule and MEM-029, it MUST be refused with
  `MEMBERSHIP_LAST_ACTIVE_ADMIN`. Both operations MUST lock the community row, then the user, then the membership,
  before reading the target and counting, so that two of them in the same community run one after another and never
  both succeed in leaving it without an active admin. The platform admin's suspension of an admin
  (`disableCommunityAdmin`, MEM-023) MUST NOT be refused by this rule. Every membership in the roster
  (`getMemberships`) and in the role change's response MUST carry `lastActiveAdmin`, true exactly when this rule would
  refuse demoting or deleting it, computed by the same rule; the capabilities `canUpdateRole` and `canDelete` MUST NOT
  reflect it. A deregistration applies this rule to every community of the person (ACC-025).
- **Rationale:** A community governs its own admins (MEM-034), so a mistake or a misuse could otherwise leave it
  with no admin who can act for it, and only the operator could recover it by inviting a new one. An admin who
  cannot log in, or whose access is suspended, cannot act, so they do not keep the community administered. The rule
  is state, not authorization, so it is reported apart from the capabilities (capability inventory, rule 1).
  Deleting the supplies would not make the deletion of the last active admin possible, so that refusal answers
  first. The platform admin keeps suspension as a security tool, and can then invite another admin. Since an active
  admin can no longer remove their own membership (MEM-034), a deletion through `deleteMembership` is refused by this
  rule only when two admins remove each other at the same time; the rule stays because it guards that race.
- **Source:** #449, ADR-0003 §10. #669 left the caller's own membership to MEM-034 in the deletion case. #674 left
  out admins without a password, who cannot log in, ADR-0009 §4.

### MEM-034 — A community's admins manage each other; the platform admin suspends them

- **Status:** Active
- **Rule:** An active community admin MAY promote a member to admin (MEM-024), demote any admin of the community,
  themselves included, subject to MEM-033, and remove any **other** admin, subject to MEM-033 and MEM-029. Removing
  one's own membership through `deleteMembership` MUST be refused with 403, changing nothing; the membership
  capability `canDelete` MUST be `false` on the caller's own row. A caller who cannot see the community is answered
  404 as before, whatever the target. The platform admin's deletion through `…/admins` (MEM-041) is not affected by
  this refusal. The platform admin MUST NOT demote a community's admins (MEM-031), and MAY invite them, resend and
  revoke their invitations, suspend and reactivate them, and delete their memberships, through `…/admins` (MEM-020,
  MEM-022, MEM-023, MEM-041). An active community admin MAY send, resend and revoke the invitation of a pending admin
  of the community through the member endpoints (`sendInvitation`, `sendInvitations`, `resendInvitation`,
  `revokeInvitation`), as for any pending membership. A community admin MUST NOT suspend another admin (MEM-027,
  MEM-023).
- **Rationale:** Admins of the same community are peers, and the community decides who administers it. The
  platform admin appoints a community's first admins and keeps suspension as a security tool, for example for a
  compromised account, but does not take part in the community's own governance. A pending admin, invited by the
  platform admin or promoted while pending, is reached through the same invitation flow as a member: a community
  admin, a peer, may send it, and the send is told to the other admins (MEM-035). Removal cannot be undone and can
  delete the caller's account (MEM-040), and the community's peers decide who administers it, so a community admin
  does not remove themselves; demotion is reversible, so it stays open to oneself.
- **Source:** #449, #446, #415, #395, #482, ADR-0003 §10. #663 let the platform admin delete them (MEM-041),
  ADR-0009 §6. #669 refused self-removal, ADR-0009 §5.

### MEM-035 — Every change to a community's admins is told to its admins

- **Status:** Active
- **Rule:** Every change to a community's admins MUST be notified by email, after commit: an admin invitation sent or
  resent by the platform admin (`inviteCommunityAdmin`, `resendCommunityAdminInvitation`), a pending admin's
  invitation sent or resent by a community admin (`sendInvitation`, each admin's membership sent or resent by
  `sendInvitations`, `resendInvitation`), an admin invitation accepted (`acceptInvitation`,
  `acceptInvitationAsCurrentUser`), a member promoted to admin or an admin demoted (`updateMembershipRole`), an
  admin's membership deleted (`deleteMembership`, `deleteCommunityAdmin`), an admin suspended or reactivated
  (`disableCommunityAdmin`, `enableCommunityAdmin`), and an active admin's deregistration from the platform
  (`deregisterCurrentUser`, ACC-025), told to the other active admins only, saying the admin can no longer log in
  and can be invited back. An invitation sent, resent or accepted for an access-closed admin (MEM-044) MUST say that
  the admin is invited back, or has come back, to the platform, never that they become an admin. The email MUST go to every other active admin of the community
  with a contact email, active as MEM-033 counts them, and to the affected admin when the change makes them lose
  access (a demotion, deletion or suspension of an active admin) or regain it (the reactivation that makes them
  active again). It MUST NOT go to the person who made the change, nor to a new admin about their own invitation or
  acceptance, nor to anyone without a contact email. It MUST say who is affected and who made the change, by the full
  names of their member records or as the platform operator, what happened and when, and how to act if it was not
  expected: talk to the community's other admins, or contact the operator. A request refused by its own rules, a
  request that changes nothing (giving a membership the role it has, enabling an enabled admin or disabling a
  suspended one), a change to a member's membership and the revocation of an invitation, by the platform admin or a
  community admin (`revokeCommunityAdminInvitation`, `revokeInvitation`), MUST NOT be notified. The notification MUST
  NOT change the outcome of the request: a failure to build or hand over an email MUST be logged, without personal
  data, and the request MUST succeed. One line MUST be logged at INFO per notified change, after commit, with the
  community id, the affected user id, the change, the actor's user id and the number of emails.
- **Rationale:** The community is the controller of its members' data, and a change to its admins gives or takes
  away access to all of it. Its admins must be able to notice a change they did not make, including one made by
  the platform admin, who can invite its own account (#466 D1). The affected admin is told only when their real
  access changes: a pending admin never had it. An admin who cannot act is not told, as MEM-033 does not count them.
  A send or resend by a community admin is told like the platform admin's, since it can reach an address the
  sender chose (ADR-0003, accepted risk). A revocation gives no one access, so it is not told.
- **Source:** #466, #482, #527, ADR-0003 §10. #663 added `deleteCommunityAdmin` (MEM-041), ADR-0009 §6. #674
  added an active admin's deregistration, after which the community has one admin fewer who can act, and the
  wording of an admin invited back, who was already one, ADR-0009 §4.

### MEM-036 — A notification of a change to a community's admins carries no personal identifiers

- **Status:** Active
- **Rule:** An email notifying a change to a community's admins (MEM-035) MUST NOT contain a DNI, a contact email
  or a phone, in its subject or its body. People MUST be named by the full names of their member records, and only
  in the body. A log line about the notification MUST NOT contain a name, a DNI, a contact email or a phone.
- **Rationale:** The email lands in several people's mailboxes, where the platform no longer controls it, and the
  full name is enough for an admin to recognise the person. Identifiers and contact details are personal data the
  recipients do not need.
- **Source:** #466, ADR-0003, ADR-0002

### MEM-037 — Bulk sending to selected members sends or resends each one, with one result per selected user

- **Status:** Active
- **Rule:** The callers allowed by MEM-009 MAY send the invitations of a chosen list of memberships of a community
  in one request (`sendInvitations` with a body). The list MUST hold 1 to 50 distinct user ids; an empty list, a
  longer one, or one naming a user id twice MUST be refused with 400 and
  `MEMBERSHIP_INVITATION_SELECTION_EMPTY`, `MEMBERSHIP_INVITATION_SELECTION_TOO_LARGE` (with the limit in
  `maxUserIds`) or `MEMBERSHIP_INVITATION_SELECTION_DUPLICATED`, before anything else. When the server cannot send,
  the request MUST be refused exactly as MEM-009 does, once, before any membership is read. Each selected membership
  MUST be processed in a transaction of its own, in ascending user id, and locked before choosing what to do with
  it: one never invited MUST be sent its first invitation exactly as MEM-009 specifies, and one already invited MUST
  be resent it exactly as MEM-010 specifies, its limit included, each notified as MEM-035 specifies. A membership
  that either refuses MUST get a refusal with the code and parameters that endpoint answers: accepted by an account
  that has a password, disabled,
  without a contact email, or over the resend limit with the wait in `retryAfterSeconds`. A user id that is not a
  membership of the community MUST get `MEMBERSHIP_NOT_FOUND`, the same result whether or not the account exists or
  belongs to another community. An access-closed membership (MEM-044) is sent or resent as those endpoints say,
  inviting the person back. One membership's refusal MUST NOT stop the others. The request MUST answer one
  result per selected user id, in the order requested, each `SENT`, `RESENT` or `REFUSED`, with how many were sent
  their first invitation and how many memberships remain eligible for one, as MEM-012 counts them. It MUST log one
  line with the community and the counts, and no user id.
- **Rationale:** An admin chooses whom to invite, and the screen can say who will receive an email. Reusing the
  single send and resend keeps one set of rules, one limit and one notification for every way of inviting a member;
  choosing under the lock keeps a concurrent send from turning a resend into a refusal. A transaction per
  membership keeps one refusal, or one later failure, from undoing the invitations already made, as in MEM-012, and
  the limit of 50 keeps a request from overflowing the email queue. Answering every id outside the community alike
  tells a caller nothing about accounts that are not theirs to see.
- **Source:** #527, #393, #482, ADR-0003 §5. #674 let a selection invite access-closed memberships back, as a
  single send does, ADR-0009 §4.

### MEM-038 — A recorded investment is greater than zero, with at most ten integer digits and two decimals

- **Status:** Active
- **Rule:** The investment recorded on a membership (`setMembershipInvestment`) MUST be greater than zero, with at
  most two decimals and at most ten integer digits, so the largest amount is 9999999999.99. Any other amount MUST
  be refused with 400 and leave the stored investment unchanged. The contract MUST declare these bounds: zero as an
  exclusive lower bound and 9999999999.99 as the upper bound, as API-001 requires.
- **Rationale:** A contribution of nothing is not an investment: "no investment recorded" is expressed by clearing
  it, so a stored zero would be a second way of saying the same thing. The column stores euros with cents in ten
  integer digits, so a third decimal or an eleventh digit could not be stored as sent. Declaring the bounds lets a
  client generated from the contract refuse an amount before sending it, instead of learning it from a 400.
- **Source:** #549, #287

### MEM-039 — A community admin records the investment of a pending membership

- **Status:** Active
- **Rule:** An active community admin of a community MAY set and clear the investment of a membership of that
  community that has not been accepted yet, exactly as of an accepted one, and `canManageInvestment` MUST be `true`
  for that membership in the responses read by that admin. Who else is answered 404 does not depend on whether the
  membership is pending: a member who is not an admin of the community, and a platform admin who does not
  administer it (MEM-031), are refused alike.
- **Rationale:** A community onboards its members before they accept their invitation, and the contribution is part
  of that onboarding; waiting for the member to accept would leave the admin unable to record what was already
  paid. MEM-004 governs what the holder of a pending membership may reach, not what the community's admins may do
  with it.
- **Source:** #549

### MEM-040 — An account left with no membership is deleted, unless it is a platform admin or owns a supply

- **Status:** Active
- **Rule:** Every operation that deletes a membership (`deleteMembership`, `deleteCommunityAdmin`), and a
  deregistration (ACC-025), MUST, in the same transaction and under the user lock, delete the account when it then
  has no membership left in any state and community, is not a platform admin and owns no supply. Otherwise the
  account MUST be kept unchanged: a community deleting a platform admin's last membership keeps the account and the
  role; a platform admin's account is deleted only through their own deregistration, which first revokes the role
  unless they are the last enabled platform admin (ACC-025). Deleting it MUST delete its tokens and
  its pending platform-admin invitation, and empty the references of its audit attributions, whose copies stay
  (ACC-023). The response, the log lines and the notifications MUST be identical whether or not the account was
  deleted.
- **Rationale:** A person registered by mistake in their only community, or a former holder whose supplies changed
  hands, must not remain as an account nobody can see or remove. Audit records keep who acted through their own copy,
  so they no longer need the account. A community must not be able to take the platform-admin role away. Revealing
  the account's fate would tell the caller whether the person belongs to another community (ADR-0003 §3).
- **Source:** ADR-0009 §5, #663. #674 added deregistration, ADR-0009 §4.

### MEM-041 — The platform admin deletes any community admin's membership

- **Status:** Active
- **Rule:** Only a platform admin MAY delete a community admin's membership through `deleteCommunityAdmin`,
  pending or accepted, without a membership of their own; any other caller MUST be refused with 403. A membership
  without the role `COMMUNITY_ADMIN` MUST be answered 404, as one that does not exist. It MUST lock the community,
  then the user, then the membership, MUST be refused with 409 `MEMBERSHIP_OWNS_SUPPLIES` as MEM-029 says, and MUST
  NOT be refused by MEM-033. It deletes the membership with its member record and tokens, applies MEM-040, is
  notified as an admin deletion by the platform operator (MEM-035) and logs one line with the user, the community and
  the operation.
- **Rationale:** An admin invited by mistake, or whose access must be withdrawn for good, must be removable without
  the community's own admins. Suspension already ignores MEM-033 for the same reason; a community left without an
  active admin is given a new one by the platform admin's invitation.
- **Source:** ADR-0009 §6, #663

### MEM-042 — A membership reports whether its member owns supplies in the community

- **Status:** Active
- **Rule:** Every membership in the roster (`getMemberships`) and every admin in `getCommunityAdmins` MUST carry
  `ownsSupplies`, true exactly when MEM-029 would refuse deleting it, computed by the same rule. Capabilities
  (`canDelete`) MUST NOT reflect it.
- **Rationale:** State, not authorization, reported apart from the capabilities as `lastActiveAdmin` is (MEM-033), so
  the client can explain the block before the request instead of after it.
- **Source:** ADR-0009 §5, #663

### MEM-043 — Suspending a membership withdraws all access to its community and keeps everything

- **Status:** Active
- **Rule:** A disabled membership MUST grant nothing in its community, whatever its role (MEM-004, SUP-003), and MUST
  NOT change, by being disabled or enabled: the account, the person's other memberships, the member record, the
  investment, the supplies the person owns (which stay enabled, synchronised and counted in the community's figures
  and sharing agreements), or any coefficient or agreement. Disabling a pending or access-closed (MEM-044) membership
  MUST revoke its active invitation link in the same transaction, taking the token rows after the membership lock;
  enabling MUST NOT issue a new one. Accepting the token of a disabled membership is refused as any unusable token
  (MEM-015). A disabled, accepted membership MUST still let its holder read the community's contact (CTC-001),
  read-only, and nothing else of the community. Nobody MAY disable or enable their own membership: the request MUST be
  refused with 403 and change nothing. Disabling MUST NOT be refused because the person owns supplies or is pending,
  nor, when the platform admin does it, because the admin is the community's last active one (MEM-033).
- **Rationale:** Suspension is a community's reversible decision about one person's access (ADR-0003 §2); everything
  the community operates through that person, above all their supplies, must keep running so that reactivating loses
  nothing. A link left valid would let the person accept only to find themselves suspended. The contact is the one
  thing a suspended person needs from the community: whom to ask, without routing every case to the operator.
  Suspending oneself would be a lock-out only another admin can undo.
- **Source:** ADR-0009 §1, #667. #674 extended the revocation to access-closed memberships.

### MEM-044 — A membership reports whether its member closed their own access to the platform

- **Status:** Active
- **Rule:** Every membership in the roster (`getMemberships`) and in the role change's response MUST carry
  `accessClosed`, true exactly when the membership is accepted and its account has no password (ACC-025), enabled or
  not, and false for every pending membership, whether its account has a password or not. It MUST be read with the
  roster, without a query per membership. The capabilities MUST NOT reflect it.
- **Rationale:** The community must see which of its members left the platform, to invite them back (MEM-009). It
  is state, not authorization, so it is reported apart from the capabilities, as `lastActiveAdmin` is (MEM-033).
  Whether a pending member's account has a password would tell whether the person has an account through another
  community, which the roster must not reveal (ADR-0003 §3).
- **Source:** ADR-0009 §4, #674

## Impossible states

- A membership without a full name — prevented by the NOT NULL constraint on
  `community_memberships.full_name`.
- A membership whose `invited_by` refers to a user that no longer exists (a dangling reference)
  prevented by the foreign key `community_memberships_invited_by_fk`, 
  which sets `invited_by` to NULL when that user is deleted (MEM-003).
- A disabled membership with an active invitation link — prevented by MEM-043, which revokes the link when the
  membership is disabled, and MEM-025, which issues none while it is disabled, except for links issued before #667
  (accepted exception).
- A supply whose owner has no membership in the supply's community — prevented by SUP-002 when the supply is
  created and by MEM-029 when the membership is deleted, except for data written before them (see Accepted
  exceptions).

## Accepted exceptions

| Exception | Reason | Expires when | Source |
| --- | --- | --- | --- |
| Supplies whose owner has no membership in the supply's community, left by membership deletions before MEM-029 | They cannot be fixed automatically: whether to register the owner again or delete the supply is a decision for the community | The query in the pull request of #412 returns no rows in every deployment | #412 |
| Disabled memberships whose link was issued before #667 still hold an active invitation token | No backfill: MEM-015 refuses the token, so it cannot be used | The invitation lifetime (7 days, OTT-002) has passed since the release containing #667 | #667 |
