# Erasing a person's account by hand

The manual procedure an operator follows to handle a request to delete a person's account and data that the
application does not handle itself.

> This document contains **no environment-specific values**. Hostnames, credentials, database names and backup
> locations belong in the operator's private deployment configuration ([deployment
> boundary](../../AGENTS.md#deployment--infrastructure-boundary)) and in gitignored `.env` files on the host.
> Every query below takes the account's id as the placeholder `:user_id`, and a supply's or a plant's id as
> `:supply_id` and `:plant_id`.

---

## 1. When it applies

- **What it is for:** a person asks for their account and its data to be deleted.
- **Why it is manual:** no API caller can delete, disable or edit another person's account (ACC-008, ACC-020).
  An account is deleted by the application only with its last membership, when it is not a platform admin and owns
  no supply (MEM-040): when a community admin deletes the person's last membership, the account goes with it. A
  request the application does not cover that way, such as a platform admin's account or a person whose communities
  keep their memberships, is handled here (ADR-0009 §7).
- **Who decides:** each community the person belongs to is the controller of the member record it holds
  (ADR-0003 §1). Agree the erasure with the admins of every community listed in step 2 before going further.

Every step below either is done by a community admin through the API, or is checked with a read-only query.
The one write done by hand is step 6, and the foreign-key rules decide most of what it touches.

---

## 2. Identify the account and its communities

```sql
-- The account
SELECT id, personal_id, email, enabled, is_platform_admin FROM users WHERE id = :user_id;

-- Its memberships, in every community
SELECT m.community_id, c.name, m.role, m.enabled, m.accepted_at
FROM community_memberships m JOIN communities c ON c.id = m.community_id
WHERE m.user_id = :user_id;
```

Keep the list of communities: their admins carry out steps 4 and 5.

---

## 3. A platform admin keeps the platform administrable

If `is_platform_admin` is true, the role must be revoked first, which is refused while the account is an **enabled**
platform admin and no more than one platform admin is enabled (ACC-013).

```sql
SELECT count(*) FROM users WHERE is_platform_admin AND enabled;
```

If the account is the only enabled platform admin, appoint another first: invite one (ACC-014) and wait until they
accept. Otherwise, another platform admin revokes the role (`POST /api/v1/users/{userId}/revoke-platform-admin`).
Check that `is_platform_admin` is now false.

---

## 4. Supplies, and what refuses their deletion

An account that owns a supply, in any community and enabled or not, is not deleted (MEM-040).
`supplies_user_id_fk` has no `ON DELETE` rule, so the database refuses it as well.

```sql
SELECT id, code, community_id, enabled FROM supplies WHERE user_id = :user_id;
```

A community admin deletes each supply with `DELETE /api/v1/supplies/{supplyId}`. SUP-001 refuses the deletion when
something still uses the supply. Check each one first:

```sql
-- A plant attached to the supply: SUPPLY_HAS_PLANTS
SELECT id, name FROM plants WHERE supply_id = :supply_id;

-- A partition coefficient for the supply, in any sharing agreement and any status: SUPPLY_HAS_PARTITION_COEFFICIENTS
SELECT id, sharing_agreement_id, plant_id FROM supply_partition_coefficient WHERE supply_id = :supply_id;
```

- **A plant on the supply:** it is deleted with `DELETE /api/v1/plants/{plantId}` (PLT-001), together with its
  Huawei configuration.
- **What refuses a plant's deletion:** PLT-001 refuses it while a sharing agreement, in any status, or a partition
  coefficient references the plant:

  ```sql
  SELECT id, status FROM sharing_agreement WHERE plant_id = :plant_id;
  SELECT id FROM supply_partition_coefficient WHERE plant_id = :plant_id;
  ```

- **A plant that holds sharing agreements:** it is the community's record of how energy was shared. Whether to remove
  it is the community's decision, not part of erasing one person. Agree it with the community admins, and if the
  record must stay, the supply stays too. In that case, stop here and record why the request cannot be completed.
- **A supply's own details:** deleting a supply also deletes its contract, distributor and Shelly details
  (`supplies_contract`, `supplies_distributor` and `supplies_shelly`, which cascade).
- **A supply's time series:** once the deletion commits, its measurements are purged from InfluxDB (SUP-022), and
  the response reports the outcome. If it is `PARTIAL` or `FAILED`, purge what remains with
  `orphaned-time-series.md`.

After step 4, this must return 0:

```sql
SELECT count(*) FROM supplies WHERE user_id = :user_id;
```

---

## 5. Memberships

A community admin can delete each membership with
`DELETE /api/v1/communities/{communityId}/memberships/{userId}`. MEM-029 refuses it while the person owns a supply
in that community, which step 4 has cleared. Deleting a membership deletes its member record, which is a set of
columns on the membership, and its tokens (`one_time_token_membership_id_fk` cascades).

Deleting the last membership through the API also deletes the account, its tokens and its platform-admin
invitations, once it is not a platform admin and owns no supply (MEM-040): the write of step 6 is then done, and only
its final check remains. Otherwise step 6 deletes the remaining memberships in the same transaction as the account.
Either way, `community_memberships_user_id_fk` has no `ON DELETE` rule. The account can only be removed once no
membership references it.

```sql
SELECT count(*) FROM community_memberships WHERE user_id = :user_id;
```

---

## 6. The account, in one transaction

This is the one write done by hand. It mirrors MEM-040 and is done in **one transaction**, in this order:

1. Lock the account row, as MEM-040 does. Supply creation takes the same lock (SUP-002), so a supply created at the
   same time either makes the deletion stop or finds the account gone.
2. Check again, under the lock, that the account owns no supply (step 4) and is not a platform admin (step 3). If
   it does or is, roll back.
3. Delete the account's remaining rows in `community_memberships`. Their tokens go with them through
   `one_time_token_membership_id_fk`.
4. Delete the account's row in `users`.

The existing foreign keys then do the rest:

| Data | Rule | Effect |
| --- | --- | --- |
| The account's tokens (`one_time_token.user_id`) | `one_time_token_user_id_fk`, cascade | deleted |
| A platform-admin invitation of the account (`platform_admin_invitation.user_id`), and its tokens | `platform_admin_invitation_user_id_fk`, cascade | deleted |
| Memberships the account invited (`community_memberships.invited_by`) | `community_memberships_invited_by_fk`, `SET NULL` | kept, with the reference emptied and the copy of the inviter (MEM-003, ACC-023) |
| Platform-admin invitations the account sent (`platform_admin_invitation.invited_by`) | `platform_admin_invitation_invited_by_fk`, `SET NULL` | kept, with the reference emptied and the copy of the inviter (ACC-023) |
| Sharing agreements the account created or edited (`sharing_agreement.created_by`, `updated_by`) | `sharing_agreement_created_by_fk`, `sharing_agreement_updated_by_fk`, `SET NULL` | kept, with the references emptied and the copies of the creator and editor (ACC-023) |
| Distributor files the account uploaded (`sharing_agreement_file.uploaded_by`) | `sharing_agreement_file_uploaded_by_fk`, `SET NULL` | kept, with the reference emptied and the copy of the uploader (ACC-023) |
| Supply transfers naming the account (`supply_ownership_transfers.previous_user_id`, `new_user_id`, `transferred_by`) | `supply_ownership_transfers_previous_user_id_fk`, `…_new_user_id_fk`, `…_transferred_by_fk`, `SET NULL` | kept, with the references emptied and the copies of each person (SUP-011, ACC-023) |
| Supply status changes and their corrections the account made (`supply_status_changes.changed_by`, `supply_status_change_corrections.corrected_by`) | `supply_status_changes_changed_by_fk`, `supply_status_change_corrections_corrected_by_fk`, `SET NULL` | kept, with the references emptied and the copies of the author (SUP-013, SUP-015, ACC-023) |

Each audit attribution keeps a copy of the person's full name and personal ID (`<attribution>_full_name`,
`<attribution>_personal_id`), so the records still say who acted once the account is gone (ACC-023). The copies are
personal data this procedure does not remove: they are kept on purpose, until the retention job decided by ADR-0009
§8 exists. Emptying one person's copies before then is a decision to record outside this procedure (ADR-0009,
"Revisit if").

Before committing, and again after, check that nothing still references the account:

```sql
SELECT
  (SELECT count(*) FROM users WHERE id = :user_id)                                AS account,
  (SELECT count(*) FROM community_memberships WHERE user_id = :user_id)           AS memberships,
  (SELECT count(*) FROM supplies WHERE user_id = :user_id)                        AS supplies,
  (SELECT count(*) FROM one_time_token WHERE user_id = :user_id)                  AS tokens,
  (SELECT count(*) FROM platform_admin_invitation WHERE user_id = :user_id)       AS invitations,
  (SELECT count(*) FROM community_memberships WHERE invited_by = :user_id)        AS invited,
  (SELECT count(*) FROM sharing_agreement WHERE created_by = :user_id OR updated_by = :user_id) AS agreements,
  (SELECT count(*) FROM sharing_agreement_file WHERE uploaded_by = :user_id)      AS files,
  (SELECT count(*) FROM supply_ownership_transfers WHERE :user_id IN (previous_user_id, new_user_id, transferred_by)) AS transfers,
  (SELECT count(*) FROM supply_status_changes WHERE changed_by = :user_id)        AS status_changes,
  (SELECT count(*) FROM supply_status_change_corrections WHERE corrected_by = :user_id) AS corrections;
```

Before the deletion, `account` is 1 and `supplies` is 0. After the commit, every column is 0.

---

## 7. What this procedure does not reach

- **The time series in InfluxDB.** A supply's Datadis and Shelly series are purged on supply deletion (SUP-001,
  SUP-022), once the deletion of step 4 commits. See `orphaned-time-series.md` for what remains: a purge that the
  deletion reported as `PARTIAL` or `FAILED`, the series of supplies deleted before #656, and
  `shelly_mqtt_power_messages`, which is not keyed by supply.
- **Backups.** Database and InfluxDB backups taken before the erasure still hold the account and its data until
  they expire under the backup retention policy of your deployment. Record the date of the erasure, so that a
  restore from an older backup is followed by repeating this procedure.
- **Emails already sent** to the person, and anything outside this system.
