# ADR-0007 — Disable a supply as a dated exit from its community, and count it only in the periods it was active

- **Status:** Accepted
- **Date:** 2026-11-30
- **Deciders:** Víctor Cañizares (product owner, tech lead)
- **Applies to:** `conluz` (supply domain, `enableSupply`/`disableSupply`, sharing-agreement coefficient dates, plants,
  membership and community energy figures, payback, observed sharing) and `conluz-web` (supply list and
  detail, supply selectors, enable/disable dialogs)

## Context

`supplies.enabled` (`BOOLEAN NOT NULL`) has existed since the initial schema (`init.xml`, changeset
`create_supplies`). `POST /api/v1/supplies/{supplyId}/disable` and `/enable` (`disableSupply`, `enableSupply`,
community admin only, idempotent, no request body) were added in #109. #109 only says that disabling prevents the
supply "from being used while preserving its data". It never says what "being used" means.

The implementation at `05e7613` acts on the flag in only two places:

- **Community figures.** `CommunityEnergyScopeResolverImpl` filters `Supply::getEnabled`, so CEM-002 counts the
  supplies enabled *today* in every bucket and period. A supply disabled today disappears from every past month. The
  spec records the gap as an accepted exception (`community-energy-metrics.md`: "`supplyCount` is the number of
  supplies in scope today…").
- **Datadis supply sync.** `DatadisSuppliesSyncServiceImpl` neither matches nor reports a disabled supply (DSS-006).

Everything else ignores the flag:

- **Hourly sync.** `DatadisSyncServiceImpl.synchronizeCommunity` iterates `findAllByCommunityId`.
- **Member figures.** Membership energy metrics, the daily, hourly and monthly series, the hourly profile,
  reference-month resolution and payback read `GetSupplyRepository.findAllByOwnerAndCommunityId`, which has no
  filter. `membership-consumption-series.md` records this as an accepted exception, pending "a decision on what a
  disabled supply means for a member's figures".
- **Sharing.** Partition coefficients, coefficient activation and the distributor file.
- **Plants.** Plants can be created on or moved to a disabled supply.
- **Access.** `SupplyAccessPolicy` and `SupplyCapabilitiesAssembler`.

No date is stored, and there is no record of who changed the flag or when. The confirmation dialog in `conluz-web`
(`DisableConfirmationModal.tsx`) promises that the supply's data "no se mostrarán en la plataforma ni se
contabilizarán para los cálculos". The backend does neither. The flag is therefore a label that clients and
the community figures interpret differently.

The real situation that needs a meaning: in Luco Energía, members whose supplies left the sharing agreement are still
members, but their data no longer arrives from Datadis. They keep counting as supplies "without data" in the coverage
shown to them ("1 de 2 puntos con datos"). With the planned community enlargements, supplies will also be registered
before the agreement that includes them is in force. Absence of a coefficient therefore does not mean that a supply
has left. A supply can also hold coefficients in several plants (multi-plant is allowed by the regulation), so
leaving one plant's agreement does not mean leaving the community.

Related facts that frame the decision:

- A supply belongs to exactly one community and never moves (SUP-007).
- Ownership changes are already dated and audited (SUP-008..SUP-012), with half-open periods (EPR-001) and "today"
  resolved in the community's time zone (`ZoneResolver`).
- Coefficients are half-open `[validFrom, validTo)`. The sharing agreement's TXT accepted by the distributor is the
  source of truth for who receives energy and when.
- Deleting a supply is refused once it holds a coefficient or a plant (SUP-001). Taking a used supply out of use is
  what disabling is for.

## Decision

The parts below only work together. A dated exit without the coefficient guard (§3) lets Conluz show energy reaching a
supply that has left. The guard without period-aware figures (§4) records dates that change no figure.

### 1. A disabled supply has left its community from an effective date

Disabling a supply means that it **left its community** from an effective date: the first day it is out, as with
`validTo`. Before that date its history is still its owner's, and it counts in every figure, payback included. It is
a decision the community admin records explicitly. It is not derived from coefficients: being **out of the sharing**
is modelled only by coefficients, and stays independent.

Enabling a supply again means that it **rejoined** from an effective date. A supply therefore has alternating *active*
and *out* periods. A supply with no recorded change keeps its current status for its whole history:

- an enabled one has always been active;
- a legacy one, disabled before this ADR without a date, has always been out, which is what the old dialog
  promised.

A legacy disabled supply gets a dated history by being enabled with any past date and then disabled with its real
exit date.

### 2. Status changes are dated, recorded and correctable only at the tip

- Every change is recorded with the supply, the new status, the effective date, who made it and when. If the
  author's account is deleted, the author becomes unknown, as for the agreements' authors (ACC-009). This is the
  source of truth. `supplies.enabled` is kept as the status today and is written in the same transaction.
- The effective date is **required** in the request. The client pre-fills it with today. It MUST NOT be after today in
  the community's time zone. It MUST NOT be before the previous change of the same supply. Unlike SUP-010, an equal date is allowed, and changes
  with the same date are ordered by when they were recorded. A mistaken disable can therefore be undone with an enable
  of the same date. The resulting period is empty under half-open intervals, so it leaves no day out and no figure
  changes.
- Disabling a disabled supply, or enabling an enabled one, is refused. The actions are no longer idempotent, because
  the same action with a different date would be ambiguous.
- Only the **last** change's date MAY be corrected, under the same validations and the guards of §3. The correction
  is audited with the previous date, who made it and when. Earlier changes are immutable.
- Only a community admin of the supply's community MAY change or correct the status, as today.

### 3. An out period cannot overlap energy that the supply receives

- A supply MUST NOT be disabled, or have its exit date corrected, at a date before the end of an activated coefficient
  > 0 % of the supply. That includes a coefficient in force with no `validTo`. The admin first takes the supply out of
  the sharing with a new agreement accepted by the distributor. A β of 0 % never blocks.
- Activating a coefficient > 0 %, or writing any of its dates (activate, correct, close, reopen), MUST be refused when
  the resulting `[validFrom, validTo)` overlaps an out period of the supply. The check uses dates, not today's status.
  A historical agreement can therefore still be recorded for a supply that left later. Writing coefficients in a
  draft is never refused for this reason.
- A plant's own supply MUST NOT be disabled while a plant is attached to it. A plant MUST NOT be created on, or moved
  to, a supply that is disabled today.
- Editing a disabled supply's data and transferring its ownership remain allowed.

### 4. Figures count a supply only in the part of the period it was active

- Every figure built from hourly or daily data cuts at the effective date: membership and community daily and hourly
  series, the hourly profile, and metrics over a day-level range.
- Every figure built from monthly pre-aggregates counts the supply in each month in which it was active for at least
  one day. Data after an exit is usually absent, because the former member revokes the authorisation, so this
  usually matches the day-level cut. When data does arrive after the exit (a sharing anomaly, see below), the month
  of the exit may include a few days of it. That is accepted.
- `supplyCount` and coverage are per bucket and per period: the supplies active in it. This replaces CEM-002's "enabled
  today" and closes the accepted exceptions of `community-energy-metrics.md` and `membership-consumption-series.md`
  that cite the missing dates.
- Reference-month resolution ignores a supply for any month in which it was out for the whole month. Payback counts
  savings only from active periods.
- The out periods are excluded even when data is stored for them.
- **The observed sharing is not a figure of the community's composition, and MUST NOT filter by status or by
  activity period.** It MUST analyse every supply of the plant's agreements, out periods included. The same applies to
  the anomaly claim text built from it. A supply that left, excluded from the new agreement, may still receive β if
  the distributor has not applied the new TXT, and that anomaly is precisely what must be visible.
- Exports of stored records (the supply's and the community's CSV of Datadis records) are unchanged. They still write
  every stored record, because their purpose is the raw data.

### 5. Syncs do not depend on a supply's status

The Datadis consumption sync MUST keep syncing a disabled supply, out periods included, as it does today. Without
that data, the observed sharing cannot detect β still assigned after the exit (§4). The figures of §4 ignore that data;
only the observed sharing uses it. The Datadis supply sync keeps skipping supplies disabled today (DSS-006): it only
refreshes supply metadata, which a supply that left no longer needs.

Huawei is unaffected, because a plant's supply cannot be disabled (§3). Shelly pushes over MQTT. Its data in out
periods is stored and ignored by §4.

### 6. Leaving the community is not leaving the membership

Disabling a supply does not change its owner's membership, and suspending a membership does not disable supplies.
A member who leaves in real life has their supplies disabled (or transferred) and their membership suspended. These
are two explicit actions.

### 7. A disabled supply stays visible

Access is unchanged (SUP-003): an owner with an active membership still reads a disabled supply and its history. The
web shows "De baja desde {fecha}" in a neutral colour, never alert colours, because it is a normal state. The admin's
list has a status filter. Member selectors list a supply only when it was active in the selected period. "Datos de
hoy" leaves out supplies disabled today.

## What "disabled" now means when you see it

- **"De baja desde 1 jul 2026" on a supply** means that the community admin recorded that the supply left the
  community on that day. Its figures up to 30 June still count for its owner. It does not mean that the distributor
  stopped assigning energy: §3 guarantees that the sharing had already stopped at that date.
- **A supply that does not appear in a member's figures for a month** is out for the whole month, not missing data.
  A supply that is active and has no data is still reported as missing ("1 de 2 puntos con datos").
- **β observed on a supply after its exit** is a sharing anomaly: the distributor is still applying an agreement in
  which the supply had β > 0. It is not a data error, and the exit date is not wrong because of it. It is reported in
  the observed sharing and claimed from the distributor.
- **A 409 when disabling** means that an activated coefficient > 0 % ends after the requested date, or that a plant is
  attached. The fix is a new sharing agreement or moving the plant, not a different date.
- **A 409 when activating coefficients** in an agreement means that one of its supplies was out during part of the
  coefficient's validity. Either the exit date is wrong (correct it) or the supply should not be in that agreement.
- **"1 de 2 puntos con datos" for a member whose supply left** is a missing exit in Conluz. Disabling the supply with
  its real exit date removes it.

## Alternatives considered

**Derive "out of the community" from coefficients and drop the flag.** It needs no admin action. It is rejected
because a supply without a coefficient in force is not necessarily out. It may be waiting for the next agreement, or
belong to the sharing of another plant. Deriving it would mark these as gone and hide their data.

**Keep a boolean with no date (the status quo).** It is the cheapest option. It is rejected because it cannot answer
"was this supply part of the community in March?", which every period figure needs. Disabling today would rewrite
every past month. That is exactly the CEM-002 exception.

**A single validity interval on `supplies` (`active_from`, `active_to`).** It is simpler than a history. It is
rejected because a member who leaves and comes back could not be represented: the CUPS cannot be registered again
(SUP-007). It also records no audit.

**Close the supply's open coefficients automatically on disable.** It saves the admin a step. It is rejected because
the agreement accepted by the distributor is the source of truth. Closing coefficients in Conluz without a new TXT
would make Conluz disagree with the energy actually assigned. It would also conflict with the observed-sharing rule
that the admin records agreements and their dates.

**Stop syncing a supply's consumption from its exit.** It saves Datadis calls to an authorisation that is usually
revoked. It is rejected because the data after the exit is the only evidence that the distributor still assigns β to a
supply that left. Without it, the observed sharing cannot show that anomaly. The calls are few: there are only a few
disabled supplies.

**Allow disabling with a warning when a coefficient > 0 % is still in force.** It is more flexible. It is rejected
because it lets a supply out of the community keep receiving production in Conluz's figures. Community sums, the
surplus claim and the observed sharing would each need a special case.

**Block coefficients on a supply disabled today, instead of by dates.** It is simpler to check. It is rejected because
it prevents recording historical agreements (the TXT already filed) for supplies that left afterwards, which is
precisely the Luco import.

**Count by month everywhere (the October draft).** It is cheapest, because only pre-aggregates are read. It is rejected
because daily and hourly series now exist for members and communities. They would show a supply as active for up to
a month after its exit.

**Default the effective date to today.** It keeps the current request valid. It is rejected because the admin usually
records the exit days or weeks later, and a silent default writes a false history. A required field forces the
date to be seen. The only client of the bare request is the maintainer's Postman.

**Undo the last change instead of correcting its date.** It is equally cheap. It is rejected because it loses the
audit trail of what was recorded, unless a separate log is kept.

## Consequences

**Positive**

- "Disabled" has one meaning across backend, web and specs. The dialog's promise becomes true.
- Members whose supplies left stop seeing false "missing data" warnings once their exit is recorded.
- Community and member coverage become correct per period, which closes two accepted exceptions.
- The coefficient and plant guards make "out of the community and still receiving energy" an impossible state.

**Negative**

- **Obligation:** every new figure, series, selector or job that iterates a community's or a member's supplies MUST
  resolve the supplies active in its period through the shared activity-period resolver. It MUST NOT filter on
  `supplies.enabled`, which only means "status today". `supplies.enabled` is allowed only for "today" questions
  (today's selector, the supply sync).
- **Obligation:** the detection of sharing anomalies (the observed sharing and anything built on it) MUST NOT filter
  supplies by status or activity period. It MUST NOT use the shared activity-period resolver.
- **Obligation:** every writer of a supply row (`updateSupply`, the Datadis supply sync, the transfer) MUST NOT
  write `supplies.enabled`. Only the status actions write it, under the supply lock. Otherwise a write loaded before
  a status change would silently undo it.
- **Obligation:** every writer of a coefficient date or of a plant's supply MUST apply §3. A new coefficient date
  action that skips it reintroduces the impossible state.
- Coverage queries depend on the period, and the resolver adds a read per request. This is the most expensive part.
- The figures are only as right as the admin's recorded exits. A forgotten exit brings back the false "missing data"
  warning. That is a manual-process risk, not a defect.
- `disableSupply` and `enableSupply` change contract: a required body, and 409 instead of idempotent 200.

**Operational**

- Disabled supplies keep being synced. After an exit the authorisation is usually revoked. A Datadis error for a
  supply disabled today is therefore expected, and MUST be logged at DEBUG, not ERROR. Otherwise it would be nightly
  noise that hides real failures.

- No automatic backfill. An [upgrade action](../../upgrade-actions/README.md) in the operator's deployment repository
  lists each supply with an activated coefficient > 0 % in the past and none in force today, with a suggested exit date:
  the `validTo` of its last coefficient > 0 %. The maintainer confirms each one through the disable action. Until then,
  those members keep seeing the current warning.
- The status-history table is append-only, except for the audited date correction of its last row per supply.

## Revisit if

- Figures per owner and period are implemented (the SUP-012 exception), because owner periods and activity periods
  should then be resolved together.
- Data after a recorded exit is common (authorisation not revoked, anomalies), which would make the month-level
  rule in §4 overcount.
- A community needs a supply to be out of the community while it still receives energy (e.g. a distributor delay
  longer than a billing cycle), which §3 forbids.
- Correcting a status change other than the last one is requested in a real case.
- Shelly data must be stopped at the source rather than ignored.

## References

- #109 (enable/disable endpoints). The epic that implements this ADR: #646.
- `src/main/java/org/lucoenergia/conluz/infrastructure/admin/supply/disable/`, `.../supply/enable/`,
  `.../admin/community/energy/CommunityEnergyScopeResolverImpl.java`,
  `.../community/membership/energymetrics/MembershipEnergyMetricsScopeResolverImpl.java`,
  `.../community/membership/payback/GetMembershipPaybackServiceImpl.java`,
  `.../datadis/sync/DatadisSyncServiceImpl.java`, `.../supply/sync/DatadisSuppliesSyncServiceImpl.java`.
- Specs: `docs/specs/supplies.md` (SUP-001, SUP-003, SUP-010), `community-energy-metrics.md` (CEM-002 and its
  accepted exception), `membership-consumption-series.md` (accepted exception), `membership-energy-metrics.md`,
  `datadis-supply-sync.md` (DSS-006), `energy-periods.md` (EPR-001), `sharing-agreements.md`.
- `conluz-web`: `src/components/Modals/DisableConfirmationModal.tsx`, `EnableConfirmationModal.tsx`,
  `src/pages/supply-points/`.
- ADR-0001 (coefficient period constraint), ADR-0003 §11 (locking order).