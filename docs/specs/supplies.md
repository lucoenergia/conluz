# Spec — Supplies

| | |
| --- | --- |
| **Prefix** | `SUP` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tag `Supplies`; operations `createSupply`, `importSupplies`, `deleteSupply`, `getSupply`, `getAllSupplies`, `getSuppliesByUserId`, `updateSupply`, `enableSupply`, `disableSupply`, `transferSupplyOwnership`, `correctSupplyStatusDate` |
| **Related ADRs** | ADR-0007 (`docs/architecture/adr/0007-disable-a-supply-as-a-dated-exit-from-its-community-and-count-it-only-while-active.md`), ADR-0008 (`docs/architecture/adr/0008-purge-a-deleted-supplys-time-series-after-commit.md`), ADR-0009 (`docs/architecture/adr/0009-suspend-people-per-community-only-and-delete-the-account-with-the-last-membership.md`) |
| **Last reviewed against code** | #667 |

## Purpose

A supply is a member's point of consumption (CUPS) in a community. This spec covers the rules that keep a supply
tied to a member of its community, what deleting one does, who reads one, how it references its plant, how
supplies are imported from a file, which codes a supply may have, how a supply is transferred to another owner, and
how its status changes are dated and recorded, and what happens to a deleted supply's time series. It covers only
the rules #412, #411, #532, #585, #647 and #656 touched.

## Glossary

| Term | Meaning |
| --- | --- |
| Supply | A point of consumption, identified by its CUPS code, owned by one user at a time and belonging to one community. |
| Transfer | A change of a supply's owner to another member of its community, made by a community admin from an effective date (`transferSupplyOwnership`), and recorded. |
| Status change | A disable or an enable of a supply, from an effective date: disabling records that the supply left its community, enabling that it rejoined it (ADR-0007). Recorded by `disableSupply` and `enableSupply`; the date of the last one may be corrected (`correctSupplyStatusDate`). |
| Plant | A generation installation attached to a supply. |
| Partition coefficient | The share of a plant's production a sharing agreement assigns to a supply. |
| CUPS | The code of a point of consumption, 22 characters long. It may be written with its first 20 characters only, which stand for the 22 obtained by adding `0F`. |

## Rules

### SUP-001 — A supply is deleted only when no plant or sharing agreement uses it

- **Status:** Active
- **Rule:** Deleting a supply (`deleteSupply`) MUST be refused with 409 `SUPPLY_HAS_PLANTS` when a plant is
  attached to it, and with 409 `SUPPLY_HAS_PARTITION_COEFFICIENTS` when a sharing agreement, in any status, holds a
  partition coefficient for it; nothing MUST be deleted. Otherwise the supply MUST be deleted with its contract,
  distributor and Shelly details, its transfer records (SUP-011), and its status changes and their corrections
  (SUP-013, SUP-015), and its owner and the owner's memberships MUST be kept. Only a community admin of
  the supply's community MAY delete it: anyone else who can see the supply MUST be refused with 403, and anyone who
  cannot, a platform admin included, MUST be answered 404. The deletion MUST lock the supply row exclusively before
  checking, so a plant or coefficient being inserted at the same time is waited for and then refuses it. Every
  writer of a plant or a partition coefficient that references a supply (creating a plant, moving a plant to another
  supply, writing an agreement's coefficients) MUST lock the supply against deletion before writing, and answer the
  supply's 404 when it is gone, so a writer that runs while the supply is being deleted waits for the deletion and is
  then answered 404, never a foreign-key error. After the deletion commits, the supply's time series MUST be purged
  (SUP-022); the purge is irreversible. A successful deletion MUST be answered 200 with the purge's result (SUP-023).
- **Rationale:** A plant carries the community's production and its sharing agreements, and the coefficients are the
  content of an agreement: deleting the supply must not remove or change them as a side effect. A supply that is
  still used is taken out of use by disabling it (`disableSupply`), which keeps the data. Deleting a supply is what
  lets its owner's membership (MEM-029), and with the last one the account (MEM-040), be deleted. The writer's lock
  conflicts only with the deletion's, so writers never wait for each other or for an update of the supply (ADR-0003
  §11). A supply a plant is attached to first has its plant moved or deleted (SUP-020).
- **Source:** #412. #480 made the writers lock the supply, which removed the accepted exception for a writer racing
  the deletion. #647 deleted the status changes and their corrections with the supply, the same treatment as the
  transfer records (SUP-011). #649 added that a plant's supply is not disabled. #656 purged the time series after the
  deletion and answered 200 with the purge's result instead of an empty body, ADR-0008 §2. #663 replaced the deletion
  of the account (ACC-009) by MEM-040, ADR-0009 §7.

### SUP-002 — A supply is created only for a member of its community

- **Status:** Active
- **Rule:** Creating a supply (`createSupply`, `importSupplies`) MUST lock the owner's account row and then
  check that the owner has a membership in the supply's community, in any state. An owner without one, or whose
  account or membership is deleted while the supply is being created, MUST be answered exactly like an unknown
  owner, and no supply MUST be created.
- **Rationale:** The owner of a supply belongs to the supply's community (#341). Deleting the owner's membership
  (MEM-029), and with the last one their account (MEM-040), locks the same row first, so the creation and the
  deletion run one after the other: the deletion then sees the supply and is refused, or the creation finds the owner
  gone. Without the lock both could succeed and leave a supply whose owner is not a member, or the deletion could
  fail on a foreign key.
- **Source:** #341, #412. #532 replaced `createSuppliesWithFile` with `importSupplies`, which creates each row as
  `createSupply` does. #663 replaced the deletion of the owner's account (ACC-009) by MEM-040, ADR-0009 §7.

### SUP-003 — A supply's owner reads it only while their membership in its community is active

- **Status:** Active
- **Rule:** The owner of a supply MUST be able to read it, and everything read through it, only while their
  membership in the supply's community is active. An owner whose membership there is pending or disabled MUST be
  answered exactly as someone with no membership in that community: 404 on `getSupply`, `getSupplyEnergyMetrics`,
  the supply's consumption and production series, its partition coefficients and `createPlant`, and the supply left
  out of `getSuppliesByUserId`, even when they ask for their own supplies. A community admin's access is unchanged.
  Suspending the owner's membership changes nothing on the supply (MEM-043). A community admin's reads of a supply,
  disabled ones included, are unchanged: the supply's history up to its leaving date stays readable to them, with
  its figures cut to the periods it was in the community (SEM-005), and its stored records exported as stored
  (ADR-0007 §4).
- **Rationale:** Owning a supply is not access (MEM-004). Before #411 ownership alone opened every supply read, so a
  suspended or not yet accepted member kept reading their community's supply data through the supplies they own, and
  a response gaining community data (such as the supply's plant) would have reached them too. The listing applies the
  same rule as a single read, so it never carries a supply whose own read answers 404. A member who leaves the
  community is suspended and their supplies disabled from the date they left; a request for their data is answered by
  the community, which must still read it (ADR-0009 §3).
- **Source:** #411, MEM-004. ADR-0009 §3 and #667 added the community admin's reads of a disabled supply.

### SUP-004 — A supply references its plant when it is a plant's own supply

- **Status:** Active
- **Rule:** Every operation that answers a supply (`getSupply`, `getAllSupplies`,
  `getSuppliesByUserId`, `createSupply`, `updateSupply`, `enableSupply`, `disableSupply`,
  `transferSupplyOwnership`, `correctSupplyStatusDate`) MUST reference the plant whose own supply it
  is, and MUST answer no plant for any other supply. Every one of them MUST also carry the effective
  date of the supply's current status, the date of its last status change (SUP-013), and no date for a
  supply without recorded changes. A listing MUST read those plants, and those dates, with one query
  each for the whole page, never one per supply. The plant is shown to whoever may read the supply
  (SUP-003).
- **Rationale:** Only a plant pointed at its supply, so a client could not label a supply as a plant's
  supply, nor explain why its self-consumption ratio does not apply (SEM-003). A supply is the supply
  of at most one plant (PLT-002), so the reference is a single plant. Every caller who may read a
  supply is an active member of its community, who may also read its plants. The status date tells a
  client since when a supply is out of its community, or back in it (ADR-0007). The list is kept
  exhaustive, so that no operation answering a supply is left without either.
- **Source:** #411. #647 added `transferSupplyOwnership` and `correctSupplyStatusDate` to the list, and the status
  date.

### SUP-005 — A community admin imports supplies from a CSV file, each row created as `createSupply` does

- **Status:** Active
- **Rule:** Only an active community admin of the community MAY import supplies into it (`importSupplies`). The file
  MUST follow the same encoding, separator, header, row-limit and empty-row rules as MEM-030, with its own
  `SUPPLY_IMPORT_*` codes. Columns: `code`, `address`, `personalId` required; `addressRef`, `name` optional; no other.
  Each row MUST be created as `createSupply` does, in a transaction of its own, and MUST get one result with its line,
  outcome, code and the broken rules by column and constraint, never echoing the values.
- **Rationale:** Same onboarding task as the member import, same files from Excel; one client implementation. Row
  isolation keeps a large file usable when a few rows fail.
- **Source:** #532

### SUP-006 — A supply code written to a supply is a CUPS, stored upper-cased

- **Status:** Active
- **Rule:** A supply code MUST be upper-cased, MUST contain no whitespace and MUST be 20 or 22 characters long, on
  `createSupply`, `importSupplies`, and `updateSupply` when the code changes. Codes stored before this rule are not
  revalidated.
- **Rationale:** Reuses the only CUPS rule the distributor file already enforces, so a code accepted at creation can
  be filed. Validating on unchanged updates would lock legacy supplies out of editing.
- **Source:** #532

### SUP-007 — No two supplies have the same CUPS, in either length or case

- **Status:** Active
- **Rule:** A supply MUST NOT be created, or its code changed, if another supply has the same CUPS once both are
  completed to 22 characters (`0F`) and compared case-insensitively. Same community → `SUPPLY_ALREADY_EXISTS`; another
  community → `SUPPLY_REGISTERED_IN_ANOTHER_COMMUNITY`, naming neither the community nor the owner. Accepted risk: the
  second code reveals that the CUPS is registered on the platform.
- **Rationale:** A supply belongs to one community and never moves; a duplicate across lengths breaks the distributor
  file. The admin needs to know the CUPS cannot be registered here, and the creation would fail anyway.
- **Source:** #532

### SUP-008 — A community admin transfers a supply to another member

- **Status:** Active
- **Rule:** A community admin of a supply's community MAY transfer the supply to another user
  (`transferSupplyOwnership`). The supply's owner MUST be answered 403. Any caller who cannot see the supply
  (SUP-003), a platform admin included, MUST be answered 404.
- **Rationale:** The holder of a supply changes in real life (a death, a sale), and the supply must follow without
  being deleted and created again, which SUP-001 refuses for a supply in use and which would lose its coefficient
  history. Changing the owner is a community-management act, like editing the supply, so it has the same access.
- **Source:** #585

### SUP-009 — A supply is transferred only to a member of its community, under the owners' locks

- **Status:** Active
- **Rule:** A transfer MUST lock the community, then the previous and the new owner's account rows in ascending id
  order, then the supply, and MUST check that the new owner has a membership in the supply's community, in any state.
  A new owner without one, or whose account or membership is deleted while the supply is being transferred, MUST be
  answered exactly like an unknown owner (404 `SUPPLY_OWNER_NOT_FOUND`). Transferring the supply to its current owner
  MUST be refused with 409 `SUPPLY_ALREADY_OWNED_BY_USER`. A refused transfer MUST change nothing.
- **Rationale:** The same invariant and race protection as SUP-002 and MEM-029, applied to both owners: deleting an
  owner or their membership locks the same user row first, so the deletion and the transfer run one after the other,
  and the deletion then sees the supply or the transfer finds the membership gone. The community lock makes two
  transfers of the same community run one after the other, so the previous owner a transfer reads cannot change
  before it writes. The ascending order keeps two transfers between the same users from waiting for each other.
- **Source:** #585, SUP-002, MEM-029, ADR-0003 §11

### SUP-010 — A transfer's effective date is not in the future and follows the previous transfer's

- **Status:** Active
- **Rule:** A transfer's effective date MUST NOT be after today in the community's time zone (400
  `SUPPLY_TRANSFER_DATE_IN_FUTURE`), and MUST be strictly after the effective date of the supply's previous transfer
  (409 `SUPPLY_TRANSFER_DATE_NOT_AFTER_PREVIOUS`). Only the transfers of the same supply count.
- **Rationale:** The date records when the holder changed at the distributor, which has already happened. Strictly
  ordered dates keep a supply's transfers usable as consecutive half-open ownership periods (EPR-001), each starting
  on its effective date.
- **Source:** #585, EPR-001

### SUP-011 — Every transfer is recorded, and the records are never changed

- **Status:** Active
- **Rule:** Every transfer MUST be recorded with the supply, the previous owner (none if the supply had no owner),
  the new owner, the effective date, whether the history was included, who made it and when. Each person in a record
  is kept as a copy of their full name and personal ID (ACC-023), so the record names who held the supply after their
  account is deleted. Records MUST NOT be updated, except that a reference to a deleted account is emptied and a
  correction of the account's identity is copied (ACC-023). They MUST be deleted only with their supply, when SUP-001
  allows deleting it. A supply without an owner MAY be transferred.
- **Rationale:** The record is the audit trail: there is no other record of who owned a supply when, or of who
  changed it. Supplies left without an owner by deletions before #412 need a way to get one.
- **Source:** #585. #663 kept each person as a copy and let a record outlive the accounts it names, ADR-0009 §8.

### SUP-012 — After a transfer, everything read through the supply follows the new owner

- **Status:** Active
- **Rule:** After a transfer, every read through the supply (SUP-003) and every figure of a membership MUST follow
  the new owner for the supply's whole history, including the periods before the effective date. Every later write
  of the supply MUST keep the new owner.
- **Rationale:** The transfer carries the supply's history to the new owner, which is the right outcome when the
  supply stays in the same household. A write of a supply loaded before the transfer, such as the Datadis supply
  sync's, must not undo it.
- **Source:** #585

### SUP-013 — Disabling a supply records that it left its community from a date, and enabling it that it rejoined

- **Status:** Active
- **Rule:** Disabling a supply (`disableSupply`) MUST record that it left its community from an effective date, and
  enabling it (`enableSupply`) MUST record that it rejoined. Every change MUST be recorded with the supply, the new
  status, the effective date, who made it, kept as a copy that outlives their account (ACC-023), and when, and MUST
  update the supply's status in the same transaction. A change to the status the supply already has MUST be refused
  with 409 (`SUPPLY_ALREADY_DISABLED` / `SUPPLY_ALREADY_ENABLED`), and nothing MUST be recorded or changed. Changes
  MUST be deleted only with their supply. Only a community admin of the supply's community MAY change its status: its
  owner MUST be refused with 403, and anyone who cannot see the supply, a platform admin included, MUST be answered
  404.
- **Rationale:** A disabled supply is one that left its community from a date, and every later figure depends on
  that date (ADR-0007 §1–§2). With a date, an idempotent repeat would be ambiguous: the same action with a
  different date could mean a correction or a mistake.
- **Source:** #647, ADR-0007. #663 kept who made it as a copy, ADR-0009 §8.

### SUP-014 — A status change's effective date is given, not in the future, and not before the previous change's

- **Status:** Active
- **Rule:** The effective date MUST be given (400 when it is missing). It MUST NOT be after today in the community's
  time zone (400 `SUPPLY_STATUS_DATE_IN_FUTURE`). It MUST NOT be before the effective date of the supply's previous
  change (409 `SUPPLY_STATUS_DATE_BEFORE_PREVIOUS`); it MAY be equal to it. Only the changes of the same supply
  count. Changes with the same effective date MUST be ordered by when they were recorded.
- **Rationale:** Same shape as SUP-010, except that an equal date is allowed. A silent default would write a false
  history, because the exit is usually recorded days or weeks after it happened. An equal date lets an admin undo a
  mistaken change the same day without leaving a day out: the half-open period between two changes with the same
  date is empty (EPR-001).
- **Source:** #647, ADR-0007 §2, EPR-001

### SUP-015 — Only the date of a supply's last status change may be corrected, and every correction is recorded

- **Status:** Active
- **Rule:** Only the effective date of a supply's last status change MAY be corrected
  (`correctSupplyStatusDate`), under SUP-014 against the change before it, if any. Correcting a supply with no
  change MUST be refused with 409 `SUPPLY_STATUS_CHANGE_NOT_FOUND`. Every correction MUST be recorded with the
  previous date, the new one, who made it, kept as a copy that outlives their account (ACC-023), and when; the change
  keeps its original author. A correction to the
  change's current date is a no-op and is not recorded. Correction records MUST NOT be updated; the corrected date
  is the only update ever made to a change. Who may correct is SUP-013's.
- **Rationale:** It fixes the typical mistake, a wrong day, without losing the audit trail of what was recorded
  (ADR-0007 §2). Earlier changes are bounded by the ones after them, so only the last one can move without
  reordering the history.
- **Source:** #647, ADR-0007. #663 kept who made it as a copy, ADR-0009 §8.

### SUP-016 — A supply with no recorded status change keeps its current status for its whole history

- **Status:** Active
- **Rule:** A supply with no recorded status change MUST be treated as having its current status for its whole
  history, and has no status date (SUP-004). A legacy disabled supply MAY be enabled with any date allowed by
  SUP-014 that is on or before the start of its first activated coefficient above 0 (SUP-019), and then disabled with
  its real exit date.
- **Rationale:** No reliable date exists to backfill the supplies disabled before #647 (ADR-0007 §1). Enabling one
  with a past date and disabling it with its real exit date gives it a history. Until it is enabled, the supply is out
  for its whole history, so an enable date after its first coefficient above 0 would leave it out while it received
  energy (SUP-019).
- **Source:** #647, ADR-0007; #649 bounded the enable date by the supply's coefficients

### SUP-017 — Only the status actions write a supply's status

- **Status:** Active
- **Rule:** Only the status actions (`disableSupply`, `enableSupply`) MAY write a supply's status. Any other writer of
  a supply (`updateSupply`, the Datadis supply sync, `transferSupplyOwnership`) MUST leave it as stored.
- **Rationale:** A write of a supply loaded before a status change must not undo it, for the same reason as SUP-012.
- **Source:** #647, ADR-0007

### SUP-018 — The status actions on a supply run one after the other, and with its deletion

- **Status:** Active
- **Rule:** Disabling, enabling and correcting the status date of a supply MUST lock it before reading it or its
  status changes, so that they run one after the other and wait for, or are waited for by, its deletion, in the lock
  order of ADR-0003 §11. An action that comes after the deletion MUST be answered the supply's 404, never a
  foreign-key error; a deletion that comes after an action MUST delete the supply with its changes.
- **Rationale:** Two actions reading the same last change could both pass SUP-013 and SUP-014, and record a duplicate
  change or one dated before the change recorded before it.
- **Source:** #647, ADR-0003 §11

### SUP-019 — A status write never leaves a supply out of its community while it holds a coefficient above 0

- **Status:** Active
- **Rule:** A status write (`disableSupply`, `enableSupply`, `correctSupplyStatusDate`) MUST be refused with 409
  `SUPPLY_OUT_PERIOD_OVERLAPS_PARTITION_COEFFICIENT`, and nothing written, when an out period of the supply, as the
  write leaves them, overlaps the period of an activated coefficient of the supply above 0, in any plant and
  agreement. The error MUST name the earliest such coefficient (smallest `validFrom`) by its agreement
  (`sharingAgreementId`) and period (`validFrom`, and `validTo`, null when it is open). Out periods are half-open, and
  derived from the supply's status changes, ordered by effective date and then by the order they were recorded, and
  from its current status when it has none (SUP-016); a period left empty by a change undone the same day is none.
  The check runs after the checks of SUP-013 to SUP-015 and SUP-020. A correction to the date the change already has
  writes nothing and is not checked.
- **Rationale:** ADR-0007 §3: the distributor still assigns that energy, so the supply has not left. Checking the out
  periods the write leaves covers a disable before a coefficient ends, a disable date corrected earlier, an enable
  date corrected later and a legacy supply enabled after its first coefficient.
- **Source:** #649, ADR-0007

### SUP-020 — A supply a plant is attached to is not disabled

- **Status:** Active
- **Rule:** Disabling a supply a plant is attached to (`disableSupply`) MUST be refused with 409 `SUPPLY_HAS_PLANTS`,
  with a message about disabling and `supplyId` in its params, and nothing written. It is checked after the checks of
  SUP-013 and SUP-014, and before SUP-019.
- **Rationale:** A plant's production cannot belong to a supply outside the community. The admin moves the plant to
  another supply or deletes it first.
- **Source:** #649, ADR-0007

### SUP-021 — A status write and a coefficient date write or a plant write on a supply run one after the other

- **Status:** Active
- **Rule:** A coefficient date write (SHA-021) and a plant write (PLT-006) MUST lock, after the plant lock and in
  ascending order of their ids, every supply whose check they run, `FOR KEY SHARE`, and MUST read its status only
  after that lock. Since a status write locks the supply `FOR UPDATE` before reading anything (SUP-018), a status
  write and such a write on the same supply MUST run one after the other, the second reading what the first left, so
  that exactly one of them succeeds when both would break SUP-019, SHA-021 or PLT-006 together; neither MAY deadlock.
  A supply gone when it is locked is answered as its coefficient gone (`COEFFICIENT_NOT_IN_AGREEMENT`), or as the
  supply's 404 for a plant write.
- **Rationale:** Without it, both checks pass concurrently and create the state ADR-0007 declares impossible (ADR-0003
  §11, amended by #647 and #649).
- **Source:** #649, ADR-0003 §11

### SUP-022 — A deleted supply's time series are purged after its deletion commits

- **Status:** Active
- **Rule:** After a supply's deletion (`deleteSupply`) commits, its points MUST be deleted from the six Datadis
  measurements (`datadis_consumption_kwh`, `datadis_consumption_kwh_month`, `datadis_consumption_kwh_year`,
  `datadis_production_kwh`, `datadis_production_kwh_month`, `datadis_production_kwh_year`) under every tag value of the
  same point: the stored code, its 20-character form, and every 22-character form that starts with it, in any case. A
  code of another length, stored before SUP-006, is purged under itself only, in any case. Its points MUST also be
  deleted from the two Shelly measurements (`shelly_consumption_kw`, `shelly_consumption_kwh`) under its prefix,
  exactly, when it had one. A tag value another supply uses after the commit MUST NOT be purged: Datadis is skipped
  when any supply's code is the deleted code's 20-character form or that form followed by two characters, in any case
  (or, for a code of another length, the same code), and Shelly when any supply has the same prefix. Nothing MUST be
  purged when the deletion does not commit, and the deletion MUST NOT run inside a caller's transaction.
- **Rationale:** Personal data with no owner must not stay, and a CUPS registered again must start empty. Another
  supply that shares the 20-character form reads the same point, so its tag values are left in place.
- **Source:** #656, ADR-0008 §2

### SUP-023 — A purge failure is reported to the caller, never undoes the deletion, and is not retried

- **Status:** Active
- **Rule:** A purge failure MUST NOT undo the deletion and MUST NOT be retried. `deleteSupply` MUST answer 200 with
  the purge's `outcome` and `failedSources`. `failedSources` names the data sources with a measurement that could not
  be purged: `DATADIS_CONSUMPTION` (the three consumption measurements), `DATADIS_PRODUCTION` (the three production
  measurements), `SHELLY` (the two Shelly measurements). `outcome` is `COMPLETE` when no source failed, which includes
  sources skipped by SUP-022 and a supply without a prefix; `PARTIAL` when some sources failed and at least one was
  purged; `FAILED` when every source that had something to purge failed. When the check of SUP-022 for the tag values
  in use fails, nothing is purged and every source that had something to purge is reported as failed. Each failed
  measurement MUST be logged at ERROR with the supply id and the measurement, never the CUPS, the prefix or an
  exception's message.
- **Rationale:** The community admin learns whether the supply's data remains, and which, and can tell the operator,
  who recovers it with `docs/ops/orphaned-time-series.md`. DHI-002 keeps CUPS codes out of logs.
- **Source:** #656, ADR-0008 §2 (amended by #656)

## Impossible states

- A supply whose owner has no membership in its community, created or transferred after #412 — prevented by
  SUP-002, SUP-009 and MEM-029.
- A supply whose status differs from that of its last recorded status change — prevented by SUP-013 and SUP-017.
- Two status changes of a supply recorded out of date order — prevented by SUP-014, SUP-015 and SUP-018.
- An out period of a supply overlapping an activated coefficient above 0 of it, written after #649 — prevented by
  SUP-019, SHA-021 and SUP-021. Data written before is only detected, by the upgrade check of #649.
- A supply disabled today with a plant attached, written after #649 — prevented by SUP-020, PLT-006 and SUP-021.

## Accepted exceptions

| Exception | Reason | Expires when | Source |
| --- | --- | --- | --- |
| `shelly_mqtt_power_messages` is not purged on supply deletion (SUP-022) | It is keyed by MQTT host and topic, not by supply | Raw Shelly messages must be erasable per supply | ADR-0008, #656 |
| A purge that fails leaves the series until the operator purges them with `docs/ops/orphaned-time-series.md` (SUP-023) | There is no persisted retry | A purge failure is logged in production | ADR-0008, #656 |
| The previous owner's membership figures lose a transferred supply for every period, including the months they owned it (SUP-012) | Ownership is a single column read when the request runs; the transfer records are shaped as periods so this can be lifted without a backfill | Figures per owner and period are needed | #585 |
| Two supplies with the same CUPS across lengths or case can be written after #532, by two creations or code changes running at the same time | SUP-007 is checked by the application before the write, without a lock or a database constraint, so two concurrent writes can both pass the check | A database constraint or a lock makes SUP-007 hold for concurrent writes | #532 |
