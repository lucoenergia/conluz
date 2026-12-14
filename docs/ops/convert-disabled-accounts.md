# Converting disabled accounts into per-community suspensions

The one-off procedure that turns the accounts disabled through the removed `disableUser` into suspensions of each of
their memberships (ADR-0009 §2), so that every community sees, and can lift, the suspension it holds.

> This document contains **no environment-specific values**. Hostnames, credentials, database names and the command
> that opens a database session on the host belong in the operator's private deployment configuration ([deployment
> boundary](../../AGENTS.md#deployment--infrastructure-boundary)) and in gitignored `.env` files on the host. The
> procedure needs no placeholder: it applies to every disabled account.

---

## 1. When it applies

- **What it is for:** since #667 no API operation enables or disables an account (ACC-024). An account disabled
  before that release is locked out of every community, and no community can see or lift the lock.
- **When:** once, as a **pre**, **required** upgrade action of the first release containing #667: at that release's
  tag, after the previous version stops and before the new version starts. The upgrade action is registered in
  the operator's upgrade tooling, which links this document at the release tag.
- **What it does,** in one transaction, for every account with `enabled = false` that is **not** a platform admin:
  1. disables every one of its memberships, as `disableMembership` and `disableCommunityAdmin` do (MEM-023, MEM-027);
  2. revokes the active invitation token of each of those memberships that is pending, exactly as disabling through
     the API does (MEM-043);
  3. enables the account, and leaves `disabled_at` as it is.
- **What it does not do:** a disabled **platform admin** is left as it is and listed (step 2). Whether to unlock it
  is decided apart, with `lock-account.md`.
- **Why `disabled_at` is kept:** `JwtAuthRepository` refuses every session issued before `disabled_at`
  (`ISSUED_BEFORE_DISABLE`). Clearing it would make the sessions the person held before the lock valid again once the
  account is enabled. Keeping it means the person logs in again.
- **Columns used:** only `users`, `community_memberships` and `one_time_token` columns that exist before this
  release's migrations, so the procedure runs against the schema of the previous release.

Every write is in step 4, inside one transaction, with a read-only preview before it and the checks of step 5 before
`COMMIT`.

---

## 2. Preview, read-only

```sql
-- Disabled platform admins: left untouched. Record this output.
SELECT id, personal_id, full_name, disabled_at
FROM users
WHERE enabled = false AND is_platform_admin = true
ORDER BY id;

-- Disabled accounts that will be converted, with how many memberships each holds.
SELECT u.id, u.disabled_at,
       count(m.id)                                           AS memberships,
       count(m.id) FILTER (WHERE m.enabled)                  AS enabled_memberships,
       count(m.id) FILTER (WHERE m.accepted_at IS NULL)      AS pending_memberships
FROM users u
LEFT JOIN community_memberships m ON m.user_id = u.id
WHERE u.enabled = false AND u.is_platform_admin = false
GROUP BY u.id, u.disabled_at
ORDER BY u.id;

-- Active invitation tokens that the conversion will revoke.
SELECT t.id, t.membership_id, t.expires_at
FROM one_time_token t
JOIN community_memberships m ON m.id = t.membership_id
JOIN users u ON u.id = m.user_id
WHERE u.enabled = false AND u.is_platform_admin = false
  AND m.accepted_at IS NULL
  AND t.purpose = 'INVITATION' AND t.used_at IS NULL AND t.revoked_at IS NULL
ORDER BY t.id;
```

If the second query returns no rows, there is nothing to convert: go to step 6.

---

## 3. Before writing

- The application is stopped, as the **pre** phase provides. The statements still take their locks in the
  application's order (ADR-0003 §11): the user rows, then the membership rows, then the token rows.
- Take a database backup with your deployment's backup tooling, and confirm it completed before continuing. For
  example:

  ```bash
  pg_dump -h <db host> -U <superuser> -d <app database> -Fc -f <backup file>
  ```

  Keep the output of step 2.

---

## 4. The conversion, in one transaction

```sql
BEGIN;

-- The accounts to convert, locked: disabled and not platform admins.
CREATE TEMP TABLE converted_accounts ON COMMIT DROP AS
SELECT id FROM users
WHERE enabled = false AND is_platform_admin = false
ORDER BY id
FOR UPDATE;

-- Their memberships, locked, remembering which ones are pending.
CREATE TEMP TABLE converted_memberships ON COMMIT DROP AS
SELECT m.id, (m.accepted_at IS NULL) AS pending
FROM community_memberships m
WHERE m.user_id IN (SELECT id FROM converted_accounts)
ORDER BY m.id
FOR UPDATE;

-- a. Disable every membership of those accounts.
UPDATE community_memberships SET enabled = false
WHERE id IN (SELECT id FROM converted_memberships) AND enabled = true;

-- b. Revoke the active invitation token of each pending one (MEM-043).
UPDATE one_time_token SET revoked_at = now()
WHERE membership_id IN (SELECT id FROM converted_memberships WHERE pending)
  AND purpose = 'INVITATION'
  AND used_at IS NULL
  AND revoked_at IS NULL;

-- c. Enable the accounts; disabled_at is left as it is.
UPDATE users SET enabled = true
WHERE id IN (SELECT id FROM converted_accounts);
```

Run the checks of step 5 in the same session, **before** `COMMIT`. If any of them returns a row, run `ROLLBACK;`
and investigate. Otherwise:

```sql
COMMIT;
```

---

## 5. Checks

Each query returns **no rows**.

```sql
-- 1. No disabled account is left other than the platform admins listed in step 2.
SELECT id FROM users WHERE enabled = false AND is_platform_admin = false;

-- 2. No membership of a converted account is enabled.
SELECT id FROM community_memberships
WHERE id IN (SELECT id FROM converted_memberships) AND enabled = true;

-- 3. No disabled membership of a converted account keeps an active invitation token.
SELECT t.id FROM one_time_token t
WHERE t.membership_id IN (SELECT id FROM converted_memberships)
  AND t.purpose = 'INVITATION' AND t.used_at IS NULL AND t.revoked_at IS NULL;
```

Checks 2 and 3 read the temporary tables, so they run before `COMMIT`. Check 1 can also be run afterwards, at any
time.

Check 3 is limited to the converted memberships on purpose. A membership disabled through `disableMembership` or
`disableCommunityAdmin` before this release may still hold an invitation link issued before it. MEM-015 refuses that
link, and it expires within 7 days (OTT-002). This is an accepted exception in `memberships.md`, and this procedure
does not touch those links. To see them:

```sql
SELECT t.id, t.membership_id, t.expires_at FROM one_time_token t
JOIN community_memberships m ON m.id = t.membership_id
WHERE m.enabled = false AND m.accepted_at IS NULL
  AND t.purpose = 'INVITATION' AND t.used_at IS NULL AND t.revoked_at IS NULL
  AND t.expires_at > now();
```

Record the platform-admin accounts that step 2 listed: they are the output the upgrade action asks for.

---

## 6. If it is already done

The second query of step 2 returns no rows, and check 1 of step 5 returns no rows. Nothing is left to convert. The
procedure can be run again safely: with nothing to convert, every statement of step 4 changes no row.

---

## 7. What follows

- Each community now sees the suspension among its memberships and can lift it (`enableMembership`,
  `enableCommunityAdmin`). A suspended person sees their suspended memberships and each community's contact
  (MEM-006, CTC-001).
- A pending membership whose link was revoked here gets a new one only when its community resends it (MEM-025).
- From this release on, `users.enabled` is changed only with `lock-account.md` (ACC-024).
