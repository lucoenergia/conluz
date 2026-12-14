# Correcting an account's full name or personal ID

The procedure an operator follows to correct the full name or the personal ID of a person's account, together with
the audit copies that must follow it (ACC-023, ADR-0009 §8). It is the **only supported way** to change them: no API
operation does it (ACC-008; `updateProfile` changes only the person's account email, address and phone number).

> This document contains **no environment-specific values**. Hostnames, credentials, database names and the command
> that opens a database session on the host belong in the operator's private deployment configuration ([deployment
> boundary](../../AGENTS.md#deployment--infrastructure-boundary)) and in gitignored `.env` files on the host. Every
> query below takes the account's id as the placeholder `:user_id`, the corrected full name as `:new_full_name` and
> the corrected personal ID, as the person gives it, as `:new_personal_id`. Replace each placeholder with a quoted
> SQL literal.

---

## 1. When it applies

- **What it is for:** the account's full name or personal ID is wrong: a typo at registration, a change of name, a
  personal ID registered with the wrong document.
- **What it changes:** the account (`users.full_name`, `users.personal_id`) and, in the same transaction, the copy of
  the person kept by every audit attribution that **still references the account** (ACC-023). A correction of the
  identity does not change who acted, so the copies follow it.
- **What it never changes:**
  - the copies of an attribution whose reference is empty (NULL): they record an account that no longer exists, and
    are never updated (ACC-023);
  - the member records (`community_memberships.full_name` and the other member-record columns). Each community owns
    its record of the person, and corrects it with `updateMemberRecord` (MEM-028);
  - the full name typed by the inviter on a platform-admin invitation (`platform_admin_invitation.full_name`), which
    is what the inviter wrote, not an attribution.
- **The personal ID is the login username.** After a correction, the person logs in with the new one. Their
  sessions keep working: a session names the account by its id, not by its personal ID.
- **Who decides:** the person asks for it, and the operator checks the evidence (the identity document) before
  writing anything. Tell the communities the person belongs to (step 2), so that each can correct its member record.

Every write is in step 4, inside one transaction, with a read-only preview before it and the checks of step 5 before
`COMMIT`.

---

## 2. Preview, read-only

```sql
-- The account
SELECT id, personal_id, full_name FROM users WHERE id = :user_id;

-- The corrected personal ID, normalised as the application normalises it (UserPersonalId.normalize, and the
-- Liquibase changeset normalize_users_personal_id): whitespace, no-break spaces, dots and hyphens removed, then
-- upper-cased.
SELECT upper(regexp_replace(:new_personal_id, '[ \t\n\r\f\v .-]', '', 'g')) AS normalised_personal_id;

-- It must not be taken by another account: expect no rows.
SELECT id FROM users
WHERE personal_id = upper(regexp_replace(:new_personal_id, '[ \t\n\r\f\v .-]', '', 'g'))
  AND id <> :user_id;

-- The communities the person belongs to, to tell them.
SELECT m.community_id, c.name, m.role, m.enabled
FROM community_memberships m JOIN communities c ON c.id = m.community_id
WHERE m.user_id = :user_id;

-- The audit copies that reference the account, per attribution.
SELECT
  (SELECT count(*) FROM community_memberships WHERE invited_by = :user_id)                    AS membership_invited_by,
  (SELECT count(*) FROM platform_admin_invitation WHERE invited_by = :user_id)                AS platform_admin_invited_by,
  (SELECT count(*) FROM sharing_agreement WHERE created_by = :user_id)                        AS agreement_created_by,
  (SELECT count(*) FROM sharing_agreement WHERE updated_by = :user_id)                        AS agreement_updated_by,
  (SELECT count(*) FROM sharing_agreement_file WHERE uploaded_by = :user_id)                  AS file_uploaded_by,
  (SELECT count(*) FROM supply_ownership_transfers WHERE previous_user_id = :user_id)         AS transfer_previous_user,
  (SELECT count(*) FROM supply_ownership_transfers WHERE new_user_id = :user_id)              AS transfer_new_user,
  (SELECT count(*) FROM supply_ownership_transfers WHERE transferred_by = :user_id)           AS transfer_transferred_by,
  (SELECT count(*) FROM supply_status_changes WHERE changed_by = :user_id)                    AS status_changed_by,
  (SELECT count(*) FROM supply_status_change_corrections WHERE corrected_by = :user_id)       AS correction_corrected_by;
```

- The normalised personal ID must not be empty. If it is, or if another account already holds it, stop: two accounts
  of the same person are not merged by this procedure.
- Keep the output: step 5 compares against it.

---

## 3. Before writing

- Take a database backup with your deployment's backup tooling, and confirm it completed before continuing. For
  example:

  ```bash
  pg_dump -h <db host> -U <superuser> -d <app database> -Fc -f <backup file>
  ```
- The procedure can run while the application is running. It locks the account row first, as every request that
  writes an attribution naming the person does (ACC-023), so no attribution is written with the old identity while
  the correction runs.

---

## 4. The correction, in one transaction

To correct only one of the two attributes, pass the current value of the other: the copies are always written from
the account, after it is corrected.

```sql
BEGIN;

-- The account row first (ADR-0003 §11).
SELECT id, personal_id, full_name FROM users WHERE id = :user_id FOR UPDATE;

-- a. The account.
UPDATE users
SET full_name = :new_full_name,
    personal_id = upper(regexp_replace(:new_personal_id, '[ \t\n\r\f\v .-]', '', 'g'))
WHERE id = :user_id;

-- b. Every audit copy whose reference still points to the account. Copies whose reference is NULL are not touched.
UPDATE community_memberships m
SET invited_by_full_name = u.full_name, invited_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND m.invited_by = u.id;

UPDATE platform_admin_invitation i
SET invited_by_full_name = u.full_name, invited_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND i.invited_by = u.id;

UPDATE sharing_agreement a
SET created_by_full_name = u.full_name, created_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND a.created_by = u.id;

UPDATE sharing_agreement a
SET updated_by_full_name = u.full_name, updated_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND a.updated_by = u.id;

UPDATE sharing_agreement_file f
SET uploaded_by_full_name = u.full_name, uploaded_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND f.uploaded_by = u.id;

UPDATE supply_ownership_transfers t
SET previous_user_full_name = u.full_name, previous_user_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND t.previous_user_id = u.id;

UPDATE supply_ownership_transfers t
SET new_user_full_name = u.full_name, new_user_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND t.new_user_id = u.id;

UPDATE supply_ownership_transfers t
SET transferred_by_full_name = u.full_name, transferred_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND t.transferred_by = u.id;

UPDATE supply_status_changes s
SET changed_by_full_name = u.full_name, changed_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND s.changed_by = u.id;

UPDATE supply_status_change_corrections c
SET corrected_by_full_name = u.full_name, corrected_by_personal_id = u.personal_id
FROM users u WHERE u.id = :user_id AND c.corrected_by = u.id;
```

- Statement a fails on `users_personal_id_uq` if another account holds the personal ID: run `ROLLBACK;`.
- Each statement of b reports as many rows as the matching column of the preview's last query.

Run the checks of step 5 in the same session, **before** `COMMIT`. If any of them is wrong, run `ROLLBACK;` and
investigate. Otherwise:

```sql
COMMIT;
```

---

## 5. Checks

```sql
-- 1. The account holds the corrected identity. Expect the new full name and the normalised personal ID.
SELECT personal_id, full_name FROM users WHERE id = :user_id;

-- 2. No audit copy that references the account differs from it. Expect every column to be 0.
SELECT
  (SELECT count(*) FROM community_memberships x WHERE x.invited_by = u.id
     AND (x.invited_by_full_name, x.invited_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM platform_admin_invitation x WHERE x.invited_by = u.id
     AND (x.invited_by_full_name, x.invited_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM sharing_agreement x WHERE x.created_by = u.id
     AND (x.created_by_full_name, x.created_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM sharing_agreement x WHERE x.updated_by = u.id
     AND (x.updated_by_full_name, x.updated_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM sharing_agreement_file x WHERE x.uploaded_by = u.id
     AND (x.uploaded_by_full_name, x.uploaded_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM supply_ownership_transfers x WHERE x.previous_user_id = u.id
     AND (x.previous_user_full_name, x.previous_user_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM supply_ownership_transfers x WHERE x.new_user_id = u.id
     AND (x.new_user_full_name, x.new_user_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM supply_ownership_transfers x WHERE x.transferred_by = u.id
     AND (x.transferred_by_full_name, x.transferred_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM supply_status_changes x WHERE x.changed_by = u.id
     AND (x.changed_by_full_name, x.changed_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id)),
  (SELECT count(*) FROM supply_status_change_corrections x WHERE x.corrected_by = u.id
     AND (x.corrected_by_full_name, x.corrected_by_personal_id) IS DISTINCT FROM (u.full_name, u.personal_id))
FROM users u WHERE u.id = :user_id;

-- 3. Exactly one account holds the personal ID. Expect one row, the account's id.
SELECT id FROM users WHERE personal_id = (SELECT personal_id FROM users WHERE id = :user_id);
```

The counts of step 2's last query are unchanged: the procedure changes copies, never references.

---

## 6. If it is already done

Check 1 already shows the corrected identity and check 2 returns only zeros. Running the procedure again with the
same values changes nothing that matters: it writes the same values again.

---

## 7. What follows

- Tell the person that they now log in with the corrected personal ID, if it changed.
- Tell each community listed in step 2 that the account's identity was corrected, so that it corrects its member
  record if it holds the same mistake (MEM-028).
