# ADR-0008 — Purge a deleted supply's time series after commit, and keep deletion for supplies never used

- **Status:** Accepted
- **Date:** 2026-11-30
- **Amended:** 2026-12-02 by #656: §2 (the response reports the purge outcome)
- **Deciders:** Víctor Cañizares (product owner, tech lead)
- **Applies to:** `conluz` (supply deletion, `deleteSupply`; InfluxDB time series) and `conluz-web` (deletion
  dialog)

## Context

`DELETE /api/v1/supplies/{supplyId}` (`deleteSupply`) follows SUP-001. It is refused with 409 `SUPPLY_HAS_PLANTS`
when a plant is attached, and with 409 `SUPPLY_HAS_PARTITION_COEFFICIENTS` when any agreement, in any status, holds a
coefficient for the supply. Otherwise the supply row is deleted with its contract, distributor and Shelly details and
its transfer records (SUP-011). The owner and their memberships are kept.

The supply's measurements live in InfluxDB, outside the PostgreSQL transaction:

- tagged by `cups`: `datadis_consumption_kwh`, `datadis_consumption_kwh_month`, `datadis_consumption_kwh_year`,
  `datadis_production_kwh`, `datadis_production_kwh_month` and `datadis_production_kwh_year`;
- tagged by the supply's Shelly `prefix`: `shelly_consumption_kw` and `shelly_consumption_kwh`;
- `shelly_mqtt_power_messages` is tagged by `host` and `topic`, not by supply.

`supplies.md` records an accepted exception: a deleted supply's series stay in InfluxDB, and a supply created again
with the same CUPS shows them. The CUPS may be written with 20 or 22 characters (SUP-006, SUP-007), so the same
point can have series under both tag values.

Consequences of the exception as it stands:

- The consumption of a person who is no longer the holder of any supply in Conluz is kept with no owner and no
  purpose. Optimener is the data controller.
- If the CUPS is registered again, for example for a new holder, the previous holder's consumption appears in the
  new holder's figures.
- No log or query tells the operator which series are orphaned.

Since ADR-0007, a supply that was used is disabled, never deleted. Deletion is left for supplies that never entered
an agreement or held a plant: typically one registered by mistake, or one of a member who left before any agreement
included them.

## Decision

### 1. Keep SUP-001's conditions as the definition of "deletable"

A supply is deletable when no plant is attached and no agreement, in any status, holds a coefficient for it. It does
not need to be disabled first. Deletion stays irreversible, and only a community admin of the supply's community may
do it. A supply that was ever in an agreement is taken out of use with ADR-0007, never deleted, because its
coefficients are part of an agreement filed with the distributor.

### 2. Purge its series after the commit, best effort

After the deletion commits, Conluz MUST delete, for the deleted supply:

- every point tagged with its CUPS, in both the 20- and the 22-character form, in the six Datadis measurements;
- every point tagged with its Shelly prefix in `shelly_consumption_kw` and `shelly_consumption_kwh`, when it had one.

The purge MUST be skipped for any tag value still used by another supply after the commit. SUP-007 makes that
impossible, except under the concurrency exception it records. The purge is not retried. A failure MUST NOT undo
the deletion (it has committed), and the response MUST report the purge's outcome per data source (Datadis
consumption, Datadis production, Shelly), so the community admin learns whether the supply's data remains and which.
Each failed measurement MUST be logged at ERROR with the supply id and the measurement, never the CUPS. The operator
runbook gives the query that lists orphaned tag values, so they can be purged by hand.

### 3. Former members whose supplies were in an agreement

Their supplies cannot be deleted (§1), so their account cannot be deleted either (ACC-009). This is recorded as an
accepted exception until Optimener's lawyer decides whether keeping the sharing history justifies the retention.
Conluz has no real request today.

## Alternatives considered

**Keep the series (the current exception).** It costs nothing. It is rejected because it keeps personal consumption
data with no owner and no purpose. It also leaks the previous holder's data to a later holder of the same CUPS.

**Purge through a persisted queue with retries.** It is robust against InfluxDB being down. It is rejected for now
because Conluz has no pending-task mechanism. The failure is rare, and a manual runbook recovers it. This can be
revisited if purge failures appear in the logs.

**Report purge failures only in the log.** It keeps the deletion's response unchanged. It is rejected because the
community admin would not learn that the supply's data remains, and could not ask the operator to remove it.

**Purge before committing the deletion.** It avoids orphans if the purge succeeds and the commit then fails. It is
rejected because a failed commit after a successful purge loses data of a supply that still exists, and that loss is
worse and unrecoverable.

**Require the supply to be disabled before deleting it.** It adds a deliberate step. It is rejected because it adds
friction to the main legitimate case, a supply registered by mistake, and protects nothing: SUP-001 already blocks
every used supply.

**Allow deleting used supplies, cascading their coefficients.** It would let a former member's account be deleted.
It is rejected because it rewrites an agreement already filed with the distributor and breaks the community's history.

## Consequences

**Positive**

- No new orphaned consumption series. A re-registered CUPS starts empty.
- Deletion and deactivation have clearly separate purposes: mistakes are deleted, exits are disabled.

**Negative**

- The purge is irreversible and outside the transaction: a deletion made by mistake loses the measurements too. They
  can be synced again from Datadis only within its two-year window.
- **Obligation:** a new time-series measurement keyed by supply MUST be added to the purge list. Otherwise it silently
  reintroduces orphans.
- `shelly_mqtt_power_messages` is not purged, because it is keyed by topic. It is an accepted exception.
- Former members whose supplies were in an agreement cannot be erased (§3).

**Operational**

- Series orphaned by deletions made before this change are not purged automatically. The runbook query lists them, and
  purging them is an upgrade action.
- The deletion dialog in `conluz-web` must state that measurements are deleted too and cannot be recovered.

## Revisit if

- A purge failure is logged in production.
- A request to erase a former member's data arrives, or the lawyer's opinion on §3 is available.
- A new measurement keyed by supply is added.
- Raw Shelly messages need to be erasable per supply.

## References

- `src/main/java/org/lucoenergia/conluz/infrastructure/admin/supply/delete/` (`DeleteSupplyServiceImpl`,
  `DeleteSupplyRepositoryDatabase`).
- `docs/specs/supplies.md` (SUP-001, SUP-006, SUP-007, SUP-011 and the accepted exception on deleted series),
  `docs/specs/accounts.md` (ACC-009), `docs/db/timeseries/influxdb/influxdb_schema.md`.
- `conluz-web`: `src/components/Modals/DeleteSupplyConfirmationModal.tsx`,
  `src/pages/supply-points/SupplyDeletionDialog.tsx`.
- ADR-0007 (disable a supply as a dated exit). The epic: #646.
