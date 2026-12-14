# Locking and unlocking an account

The procedure an operator follows to lock a person out of every community at once during a security incident, and
to lift that lock (ACC-024, ADR-0009 §2). It is the **only supported way** to change `users.enabled`: no API operation
does it.

> This document contains **no environment-specific values**. Hostnames, credentials, database names and the command
> that opens a database session on the host belong in the operator's private deployment configuration ([deployment
> boundary](../../AGENTS.md#deployment--infrastructure-boundary)) and in gitignored `.env` files on the host. Every
> query below takes the account's id as the placeholder `:user_id`.

---

## 1. When it applies

- **What it is for:** a security incident that must stop one account at once in every community it belongs to: a
  compromised password, a stolen session, an abusive use of a platform-admin account.
- **What it is not for:** suspending a person in a community. That is the community's decision, made through the API
  (`disableMembership`, `disableCommunityAdmin`; MEM-043), and the community sees it and can lift it. A lock is
  invisible to the communities, and none of them can lift it.
- **What a locked account loses,** from its next request (ACC-024):
  - login is refused, and every session it holds is refused;
  - no recovery email is sent, and an invitation link (MEM-015) or a recovery link it already holds is refused;
  - it no longer counts as an enabled platform admin (ACC-013), nor as an active admin of any community (MEM-033).
- **What it keeps:** its memberships, member records, supplies and everything they hold, unchanged. Its supplies keep
  being synchronised and counted.

Every write is done in one transaction, with a read-only preview before it and checks after it.

---

## 2. Preview, read-only

```sql
-- The account
SELECT id, personal_id, full_name, enabled, disabled_at, is_platform_admin FROM users WHERE id = :user_id;

-- Its memberships, and whether it is the only active admin of a community
SELECT m.community_id, c.name, m.role, m.enabled, m.accepted_at,
       (SELECT count(*) FROM community_memberships a JOIN users au ON au.id = a.user_id
        WHERE a.community_id = m.community_id AND a.role = 'COMMUNITY_ADMIN' AND a.enabled
          AND a.accepted_at IS NOT NULL AND au.enabled) AS active_admins
FROM community_memberships m JOIN communities c ON c.id = m.community_id
WHERE m.user_id = :user_id;

-- Enabled platform admins
SELECT count(*) FROM users WHERE is_platform_admin AND enabled;
```

- A community where the account is an active admin and `active_admins` is 1 is left without an active admin while
  the lock lasts. That is accepted in an incident; tell the platform admins, who can invite another admin (MEM-020).
- If the account is a platform admin, see step 3.

---

## 3. Lock

### 3.1 A platform admin keeps the platform administrable

A platform admin's account is not locked when it is the **only** enabled platform admin: the platform would be left
with nobody to administer it, as ACC-013 forbids for a revocation. The statement below applies that check under the
same lock the application takes on the platform-admin set (the advisory lock of `LockPlatformAdminsRepositoryDatabase`,
key `27988542751078913`), so a revocation or a deregistration running at the same time cannot make it wrong. If the
account is the only enabled platform admin, appoint another first (ACC-014) and wait until they accept.

### 3.2 The lock, in one transaction

The lock sets `enabled = false` and `disabled_at = now()`. `enabled = false` refuses every request at once;
`disabled_at` makes every session issued before the lock stay refused after it is lifted (`ISSUED_BEFORE_DISABLE` in
`JwtAuthRepository`).

```sql
BEGIN;

-- The platform-admin set, then the account row (ADR-0003 §11).
SELECT pg_advisory_xact_lock(27988542751078913);
SELECT id, enabled, is_platform_admin FROM users WHERE id = :user_id FOR UPDATE;

-- Locks the account, unless it is the only enabled platform admin (ACC-013).
UPDATE users SET enabled = false, disabled_at = now()
WHERE id = :user_id
  AND enabled = true
  AND (is_platform_admin = false
       OR (SELECT count(*) FROM users WHERE is_platform_admin AND enabled) > 1);
```

- `UPDATE 1`: run the checks of step 3.3, then `COMMIT;`.
- `UPDATE 0`: the account does not exist, is already locked, or is the only enabled platform admin. Run `ROLLBACK;`
  and look at the preview again.

Optional, only if the incident involves a leaked link: an unused invitation or recovery link stays refused while the
account is locked, but works again after the unlock until it expires. To withdraw them, in the same transaction
before `COMMIT`:

```sql
UPDATE one_time_token SET revoked_at = now()
WHERE user_id = :user_id AND used_at IS NULL AND revoked_at IS NULL;
```

A community then resends the invitation of a pending membership after the unlock (MEM-010).

### 3.3 Checks

```sql
-- 1. The account is locked, from now. Expect enabled = false and a disabled_at of the transaction's time.
SELECT enabled, disabled_at FROM users WHERE id = :user_id;

-- 2. At least one platform admin is still enabled. Expect a count of 1 or more.
SELECT count(*) FROM users WHERE is_platform_admin AND enabled;
```

### 3.4 If it is already done

Check 1 already shows `enabled = false`: the account is locked. Running the lock again changes nothing (`UPDATE 0`)
and keeps the first `disabled_at`.

---

## 4. Unlock

The unlock sets `enabled = true` and **keeps** `disabled_at`, so the sessions issued before the lock stay refused and
the person logs in again. Unlock only once the incident is resolved: for a compromised password, after the person has
reset it, or with a recovery link sent to them as part of the same resolution.

```sql
BEGIN;

SELECT id, enabled, disabled_at FROM users WHERE id = :user_id FOR UPDATE;

UPDATE users SET enabled = true
WHERE id = :user_id AND enabled = false;
```

- `UPDATE 1`: run the checks below, then `COMMIT;`.
- `UPDATE 0`: the account does not exist or is not locked. Run `ROLLBACK;`.

No platform-admin check is needed: unlocking can only add an enabled platform admin.

### Checks

```sql
-- 1. The account is unlocked, and disabled_at is the lock's. Expect enabled = true and disabled_at unchanged.
SELECT enabled, disabled_at FROM users WHERE id = :user_id;
```

### If it is already done

Check 1 already shows `enabled = true`. Running the unlock again changes nothing (`UPDATE 0`).

---

## 5. What this procedure does not change

- **Memberships.** A membership suspended by a community stays suspended after the unlock. A lock does not suspend
  any membership, and the unlock does not reactivate any.
- **The platform-admin role.** A locked platform admin keeps the role. Revoking it is a separate decision, through the
  API (ACC-013).
- **`disabled_at` on unlock.** It is never cleared: clearing it would make the sessions issued before the lock valid
  again.
