# Spec — Observed sharing

| | |
| --- | --- |
| **Prefix** | `OBS` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tag `Sharing agreements`; operations `getPlantSharingObservation`, `getSharingAgreementObservation` |
| **Related ADRs** | ADR-0007 |
| **Last reviewed against code** | #664 |

## Purpose

The registered sharing agreements are the source of truth of how a plant's production is shared; Datadis is the
only independent evidence of what the distributor applies. Observed sharing compares the two, day by day, to tell
admins when the distributor started applying each registered coefficient, when a supply stopped receiving energy
because it left the distribution, and where the distributor applies something no agreement registers. It only
observes: it never writes, and never proposes a coefficient.

## Glossary

| Term | Meaning |
| --- | --- |
| E | A consumer supply's self-consumption plus surplus over a local day: the share of the plant's production it received. |
| Plant energy (G) | The plant supply's energy over a local day: the energy the distributor shares. Read from its production records on and after the local day of its first production record, and from its legacy surplus on the days before it; never from both for one day. |
| Legacy surplus | The plant supply's `surplus_energy_kwh` in the consumption measurement, where its production was stored before it was stored as production. The Datadis sync stores it as 0 from the first production record on. |
| Plant hours | The plant supply's records over a local day in that day's source of G, zeros included: production records, or legacy surplus records. On the local day of the first production record, its legacy surplus records before that record count as plant hours too; its G is still read from production alone. |
| Observed β | E / G on a valid day. |
| Observed β (median) | The median of a supply's observed β over a set of its valid days: the middle value of an odd count, the mean of the two middle values of an even one. |
| Expected hours | The hours of a local day or month in the application time zone, counted on the instant line: 23, 24 or 25 for a day. |
| Valid day | A local day on which the consumer supply's published records and the plant hours both cover every expected hour of the local day, and G ≥ max(0.5 kWh × the plant's peak power in kWp, 12 kWh). |
| Incomplete day | A local day whose records do not cover every expected hour, a day without any record included. |
| Agreements in scope | The plant's PUBLISHED and SUPERSEDED agreements. |
| Candidate | A value a supply's observed β may match: its coefficient row in an agreement in scope, or the implicit 0 of an agreement it has no row in. |
| Match | A candidate within ±0.1 pp of the observed β. |
| Run | N consecutive valid days matching one candidate and not the candidate observed applied immediately before. N is configured (`conluz.sharing-observation.consecutive-days`, default 3). |
| Ambiguous day | A valid day that matches both the candidate observed applied and another candidate of a different value. For that other candidate it counts as a gap: it neither extends nor breaks its run. |
| Observed date | The first day of a run: exact; a range when non-valid or ambiguous days precede it; or open ("on or before") when it is the supply's first valid day. Dates are local days of the application time zone. |
| Registered order | The agreements ordered by their distributor file's sent date, else the earliest stored start of their rows as a local day; then by creation instant; then by id. |
| Legal activation date | For an agreement that records a distributor file sent date: the 1st of the month after the sent local day when that day is the 1st to the 10th, else the 1st of the second month after it. None without a sent date. Set by Orden TED/1247/2021 (BOE-A-2021-18706), amending annex I of Real Decreto 244/2019: "La fecha de activación o utilización de los nuevos coeficientes será desde las 0 horas del primer día del mes siguiente a aquel en que la empresa distribuidora dispone de la información correcta y completa si este hecho sucede durante los primeros 10 días del mes en curso, o desde las 0 horas del primer día del segundo mes a aquel en que se dispone de esta información correcta y completa si se dispone de ésta a partir del día 11 del mes en curso." |
| Leaving row | A supply absent from an agreement, after the agreement observed applied before it gave the supply a non-zero value. |
| Leaving by zero | A coefficient row whose value is 0, when the supply holds a row greater than 0 in the agreement immediately before the row's own in registered order, among the agreements in scope (SHA-020). |
| Leaves the distribution | A supply leaves the distribution in an agreement when it has a leaving row in it (absent from it) or its coefficient row there is a leaving by zero. |
| Applied window | The days an agreement is taken as applied to the plant: from its most frequent observed application date to the day before the next agreement's in that order, or to the end of the analysed range. An agreement none of whose coefficient rows was observed has none, nor one whose window would end before it starts. 1 − Σβ is computed over it, and its first and last local day are reported with it (OBS-014). |
| Share without data | The share an agreement registers for the supplies without a valid day on each plant-valid day of its applied window, the plant's own supply always among them (OBS-011), weighted by G (`registeredShareWithoutData`). Set next to 1 − Σβ, it tells how much of the production no supply with data received is explained. |
| Unattributed production (1 − Σβ) | The share of G no analysed supply was observed to receive over the plant-valid days of an agreement's applied window: 1 − ΣE / ΣG, E summed over the valid days of every analysed supply, in the agreement or not (`unallocated`). |
| Deviation | A supply's Σ (E − registered β × G) over its valid days in an agreement's applied window, divided by ΣG over the window's plant-valid days. Its registered β is its row's value in the agreement, 0 when it holds none. Positive when it received more than registered. |
| Unregistered share | 1 − the β of the listed supplies: the part the agreement does not register, plus rows of supplies the analysis cannot observe (another plant's own supply in the same community). |
| Row window | The days a coefficient or leaving row is taken as applied to its supply: from the row's observed application or leaving date (the end of a range, or the day of an open date) to the end of its agreement's applied window; the whole applied window when the row has no observed date. None when the agreement has no applied window or the row's start falls after its end. Its first and last local day are reported with the row (OBS-013). |

## Rules

### OBS-001 — Observed β is computed on valid local days, and a coefficient is dated by its first run

- **Status:** Active
- **Rule:** G and the plant hours MUST come from the plant supply's production records, and from its legacy surplus
  records on the days before the local day of its first production record, never from both for one day. A day MUST
  be plant-valid only when its records in that day's source of G cover every expected hour of the day. The analysed
  range MUST run from the local day of the plant supply's first record in either source to the last day of the
  latest of the 24 complete months before the current one in which the plant hours cover every expected hour of the
  month, counted from the later of the month's start and the plant supply's first record, and at least one analysed
  consumer supply's published records cover every expected hour of it, counted from the later of the month's start
  and that supply's first published record. The plant's own supply and the not-computable supplies (OBS-006) MUST
  NOT count as that consumer. Consumers' energy and coverage MUST come from their consumption records. Observed β MUST be computed only on valid
  days, as E / G. A coefficient row's observed application date
  MUST be the first day of the first run of its candidate: a range spanning the non-valid and ambiguous days that
  precede the run, or open ("on or before") when the run starts on the supply's first valid day. Fewer than N
  matching valid days MUST NOT date anything. Stored dates MUST be compared with observed ones as local days of the
  application time zone, so a start stored at 00:00 UTC of the observed day is the same day. When several candidates
  complete a run on the same day, the one not yet observed for the supply MUST be chosen first, then the earliest in
  registered order.
- **Rationale:** A plant supply's records are production only: it never carries self-consumption, and its earlier
  production was stored as surplus in the consumption measurement (#604). The sync zeroes that surplus once it writes
  production, so the two sources never carry the same energy, and the cutover keeps a day on one source. Runs make the date robust to a day's noise and to Datadis revisions; ranges and open dates say
  exactly what the data cannot tell, rather than guessing a day inside a gap or before the history starts (Datadis
  serves only two years). Ambiguous days arise when two values are closer than twice the tolerance: they are
  evidence for neither. The 12 kWh floor keeps the rounding of a day's 24 three-decimal Datadis values within the
  ±0.1 pp tolerance on any plant: an 8 kWp plant would otherwise accept 4 kWh days, with up to 0.3 pp of rounding
  error. A supply holds at most one coefficient row per agreement (#601), so each agreement gives it one candidate.
  β is compared within ±0.1 pp, and a missing hour moves it more than that: a day missing two midday hours gives a
  low E and a low β, a false anomaly, a broken run or a moved date, so every hour is required rather than ENM-001's
  threshold, which other capabilities keep. A month the plant published and no consumer did is production no one
  can be shown to receive: counted, it showed as unallocated, explained only as share without data. One consumer is
  enough: the supplies late on that month count in the share without data, which explains them. On the cutover day
  the legacy surplus before the first production record and the production after it cover the day together, so
  that day does not leave its month incomplete; but its G is production alone, a part of the day's energy, so it is
  plant-valid only when production covers every hour.
- **Source:** #579, #604, #618, #657

### OBS-002 — A coefficient or leaving row is in one status

- **Status:** Active
- **Rule:** A coefficient row's stored date is its `validFrom`; a leaving row's is the `validTo` of the supply's
  row in the previous agreement. A coefficient row of the plant's own supply MUST be `NOT_OBSERVABLE` (OBS-011).
  Any other row MUST be:
  - `NO_DATA` when the supply has no valid day;
  - `APPLIED_SAME_DATE` when observed and its stored date, as a local day, is the observed day, lies within the
    observed range, or is on or before an open date;
  - `APPLIED_DIFFERENT_DATE` when observed and its stored date differs or is missing;
  - `NOT_DISTINGUISHABLE` as OBS-003 states;
  - `PENDING_APPLICATION` when not observed and the agreement records a sent date;
  - `NOT_OBSERVED` otherwise.
- **Rationale:** An admin needs each coefficient's state to know which dates to set and which agreements the
  distributor has not applied yet. The plant's own supply never has a valid day, but its row is not missing data:
  its share cannot be measured at all, so `NO_DATA` would suggest a gap that later data could fill.
- **Source:** #579, #607

### OBS-003 — A coefficient equal to the previously observed one is not distinguishable

- **Status:** Active
- **Rule:** A coefficient row not observed MUST be `NOT_DISTINGUISHABLE` when its value is within ±0.1 pp of the
  supply's observed value in the latest agreement before it in registered order that was observed applied for the
  supply; a leaving row not observed, when that previous value is itself within ±0.1 pp of 0. Its proposed date MUST
  be the most frequent observed application date of the agreement's coefficient rows, ties going to the earliest,
  and none when nothing of the agreement was observed.
- **Rationale:** A change to the same value is not observable in the data, so its date can only be proposed from
  the rows of the same agreement that changed. Registered order uses the sent date first because most agreements
  are published without stored dates: ordering them by start, then creation, would put a synthetic agreement first
  and the rest in import order.
- **Source:** #579

### OBS-004 — Anomalies are sustained, merged and attributed

- **Status:** Active
- **Rule:** A supply absent from an agreement MUST be matched against 0 in it. A valid day matching no candidate
  MUST be anomalous as `NO_ENERGY_IN_AGREEMENT` when β is within ±0.1 pp of 0, `UNKNOWN_COEFFICIENT` when the
  supply has a non-zero value in some agreement in scope, and `ENERGY_OUTSIDE_AGREEMENT` otherwise; but before the
  supply's first observation no day with β within ±0.1 pp of 0 is anomalous. Consecutive anomalous valid days of one
  supply and type MUST be one anomaly when they last N days, with a start (date, range or open) and an end (its last
  day, or open when it lasts until the end of the data). A run of an agreement after a later run of a different
  agreement whose first run started after this one's first run MUST be `REVERTED`. An application or leaving whose
  observed date (the end of its range, or the day of an open date) is before its agreement's legal activation date
  MUST be `APPLIED_EARLY`, from its observed date to the earlier of the day before the legal activation date and the
  last day the value stayed applied; its end MUST be open when that day falls after the analysed range.
  `APPLIED_EARLY` and `APPLIED_LATE` (OBS-022) MUST be attributed to the agreement applied early or late;
  `NOT_APPLIED` to the agreement of OBS-017; every other anomaly to the agreement observed applied for the supply when
  it starts, or to none. Days reported as
  `NOT_APPLIED` (OBS-017) MUST NOT also be `UNKNOWN_COEFFICIENT` or `NO_ENERGY_IN_AGREEMENT`: a streak of either
  crossing the start of that agreement's applied window MUST be cut there, keeping its first day, and its part before
  the window is an anomaly only when it lasts N days. A change to an agreement not yet observed for the supply MUST be
  an application or a leaving, never an anomaly. An anomaly's id MUST be derived from its supply, type and first day,
  so it is the same on every read of unchanged data.
- **Rationale:** The registered agreement is the source of truth: what departs from it is an anomaly, but a new
  agreement being applied is not. Merging prevents a flood of one-day anomalies, and stable ids let a client refer
  to one across reads. A supply is not yet in the distribution before it is first observed, so receiving nothing
  then is expected. Inside an agreement's applied window, a day the supply does not receive its value there is one
  period with one anomaly, expecting the value in force, not the previous agreement's. The law sets the day an
  agreement takes effect (OBS-021), not the day its file was sent: an application before that day is early, whatever
  the sent day, and an end after the data is not one the data shows.
- **Source:** #579, #625, #658

### OBS-005 — Recommendations never propose coefficients

- **Status:** Active
- **Rule:** Each agreement MUST receive, in this order, every recommendation that applies: `SET_DATES` when a
  coefficient or leaving row is `APPLIED_DIFFERENT_DATE` or `NOT_DISTINGUISHABLE`; `DEACTIVATE` when no coefficient
  and no leaving row was observed and it records no sent date; `REVIEW_ANOMALIES` when anomalies are attributed to
  it; `NONE` when none applies. The analysis MUST NOT propose coefficient values.
- **Rationale:** Datadis evidences dates and anomalies; it cannot tell which registered value is right, only that
  data and registration disagree. An agreement never observed and never sent, like the synthetic agreement of the
  pre-model coefficients, is not in force.
- **Source:** #579

### OBS-006 — Only agreements in force are analysed, and what cannot be computed is said

- **Status:** Active
- **Rule:** Only the plant's PUBLISHED and SUPERSEDED agreements MUST be analysed; `getSharingAgreementObservation`
  on a DRAFT agreement MUST be refused with 409 and nothing computed. The plant's own supply MUST NOT be analysed as
  a consumer, nor any plant supply of the community. When the plant supply has no record in either source of G, or
  none of the 24 candidate months qualifies under the month rule of OBS-001, the result MUST say the plant is not
  computable, with nothing observed. A supply holding
  coefficients in this plant and in another one MUST be reported as not computable and left out of Σβ. A supply
  holding coefficients only in another plant MUST be left out of the plant's analysis entirely: it is not listed and
  its energy is not counted.
- **Rationale:** Drafts are not in force. The energy of a supply shared by two plants cannot be attributed to one
  of them. A supply of another plant only is part of that plant's analysis; analysing it here would report the
  other plant's production as energy outside the agreements. A silent estimate would look like an observation. A plant
  supply is judged on where its production is stored (OBS-001), never on self-consumption it never carries. The
  month rule is OBS-001's, so the range's end and this condition never disagree.
- **Source:** #579, #604, #657, PLT-002

### OBS-007 — The analysis is read-only, admin-only, and one computation

- **Status:** Active
- **Rule:** Observed sharing MUST be computed on every read and MUST NOT write anything. Both operations MUST be
  readable only by community admins of the plant's community: a member gets 403, and a caller who cannot see the
  plant (an admin of another community, a platform admin who is not a member) gets 404. The result of
  `getSharingAgreementObservation` MUST be exactly the agreement's part of `getPlantSharingObservation`. For a plant
  of 32 supplies with data since 2024-02, the plant operation MUST answer in under 10 s.
- **Rationale:** The analysis exposes every supply's daily energy, which is admin-only data. One computation sliced
  per agreement keeps a single source of truth. Computing on read keeps it consistent with the latest Datadis data
  and stored dates without a persistence layer. The limit guards against a regression of the computation, not the
  speed of the machine: the operation takes about 2 s on a development machine and about 5 s on a shared CI runner,
  where 5 s failed on noise, and 10 s still fails a change that doubles its cost.
- **Source:** #579; #692 raised the limit from 5 s to 10 s

### OBS-008 — A supply absent from an agreement, after a non-zero value, is a leaving row

- **Status:** Active
- **Rule:** A supply absent from an agreement MUST have a leaving row in it when the agreement observed applied
  before it for the supply (or, when the leaving is not observed, the latest agreement before it in registered order
  observed for the supply) gave it a non-zero value. Its observed leaving date MUST be the first day of the first run
  of the agreement's implicit 0, with the range and open-date rules of OBS-001, and its status MUST compare it with
  the stored `validTo` of the supply's row in that previous agreement. A supply never observed with a non-zero value
  before MUST NOT have a leaving row.
- **Rationale:** A supply that left must stop receiving attributed production on the right date; the stored end of
  its last coefficient is what records it.
- **Source:** #579, #593

### OBS-009 — Every row and anomaly reports the observed β it rests on

- **Status:** Active
- **Rule:** Every coefficient row and every leaving row MUST report the observed β (median) of its supply over its
  valid days in its row window, and the number of those days. Every anomaly MUST report the observed β (median) of
  its supply over its own valid days, from the last day of its start (the end of a range) to its end, or to the
  supply's last valid day when it is open, and the number of those days. The value MUST be on the 0-1 scale of the
  coefficients, rounded half-up to 6 decimals. It MUST be null, over 0 days, when the row has no row window or the
  supply has no valid day in it. It MUST be computed from the days the analysis already read, in the
  same computation, and MUST NOT change any status, date, anomaly, recommendation or 1 − Σβ.
- **Rationale:** Admins must be able to verify every status and anomaly against the data before acting on it. A row
  observed on its own date starts there: over the whole applied window, a row applied late would report the previous
  coefficient's value whenever its delay exceeded half the window, which reads as a false mismatch. The window still
  ends where the agreement's does, and a row never observed keeps the whole applied window, since it has no date of
  its own. The median keeps a few noisy or revised days from moving the value.
- **Source:** #597

### OBS-010 — Every coefficient row reports its stored period

- **Status:** Active
- **Rule:** Every coefficient row MUST report its stored `validFrom` and its stored exclusive `validTo` as local
  days of the application time zone, each null when not stored (a pending start, an open end), so a value stored
  at 00:00 UTC is reported as that local day.
- **Rationale:** The registered period is shown next to the observation without a second request.
- **Source:** #597

### OBS-011 — A plant supply's coefficient is listed, never observed

- **Status:** Active
- **Rule:** Each coefficient row the plant's own supply holds in an agreement in scope MUST be listed among the
  agreement's coefficient rows as `NOT_OBSERVABLE`, with its stored period (OBS-010), no observed date, no proposed
  date, and an observed β of null over 0 days, and MUST be counted in the agreement's coefficient status counts. Its
  registered value MUST count in the agreement's share without data on every plant-valid day of the applied window,
  as for a supply without data: its row in the agreement, whatever its stored period. Such a row MUST NOT count as
  observed, MUST NOT trigger `SET_DATES` or any other recommendation, and MUST NOT change 1 − Σβ.
  The plant's own supply is still never analysed as a consumer (OBS-006): it has no β, no run, no anomaly and no
  leaving row. A plant that is not computable lists no row, this one included (OBS-006).
- **Rationale:** The plant's own supply can hold a coefficient, but its Datadis surplus is the plant's production
  and it has no self-consumption, so its share cannot be measured. Left out, its registered share appeared as
  production no one received, unexplained. Its application date is set by hand, from the distributor file. Its value
  counts on every plant-valid day of the applied window, whatever its stored period: stored dates are what observed
  sharing checks, so they must not narrow the window it checks them against. A supply holds at most one row per
  agreement (#601), so there is no other row to choose.
- **Source:** #607, #618, PLT-002

### OBS-012 — Every anomaly reports the expected β it departs from

- **Status:** Active
- **Rule:** Every anomaly MUST report its expected β: the supply's registered value in the agreement the anomaly is
  attributed to (OBS-004), or 0 when the supply holds no row in it. It MUST be null when the anomaly has no
  attributed agreement. For `APPLIED_EARLY` and `APPLIED_LATE` it MUST be the supply's value in the agreement applied
  early or late, 0 for a leaving row or a leaving by zero; for `NOT_APPLIED`, its value in the agreement applied to
  the plant (OBS-017). It MUST be on the 0-1 scale, rounded half-up to 6 decimals, and MUST NOT change any status, date,
  anomaly, recommendation, observed β or 1 − Σβ.
- **Rationale:** An admin must compare what the supply received with what it should have received before acting on
  an anomaly or claiming to the distributor; the expected β is read next to the observed β of OBS-009. It is the
  registered value, never a proposal (OBS-005). A `REVERTED` anomaly expects the later agreement's value, since the
  value it reverts to is what the supply received. `APPLIED_EARLY` and `APPLIED_LATE` anomalies are about a date:
  an early one's expected β matching its observed β shows that the value was right, and a late one's observed β
  shows what the supply received instead of the value in force by law, which is what a claim to the distributor
  quantifies. Nothing is expected of a supply when no agreement was in
  force for it, so an unattributed anomaly has none, rather than a 0 that no agreement states.
- **Source:** #611, #625, #658, OBS-004, OBS-009

### OBS-013 — Every row reports the plant-valid days and the dates of its row window

- **Status:** Active
- **Rule:** Every coefficient row and every leaving row MUST report the number of plant-valid days in its row window
  and the window's first and last local day; 0 days and no dates when it has none. A row without an observed date, a
  `NOT_OBSERVABLE` row (OBS-011) included, uses the whole applied window. It MUST NOT change anything else.
- **Rationale:** A supply's valid days (OBS-009) only show a data gap next to the days it could have had. The row
  window differs per row, so the agreement's window days are the wrong denominator for any row observed on another
  date than the agreement's, and only the analysis has the plant's valid days to count them. The days only mean
  something next to the period they were counted over: with its dates, a supply's data gap can be checked against its
  Datadis data, and two rows of one agreement with different window days can be told apart.
- **Source:** #611, #618, OBS-009, OBS-011

### OBS-014 — An agreement's unattributed production share reports its applied window

- **Status:** Active
- **Rule:** An agreement's unattributed production share MUST report the first and last local day of its applied
  window. It MUST NOT change anything else.
- **Rationale:** Its measurable days only mean something next to the period they cover. A client cannot compute the
  window: it would duplicate the window rules, and an agreement's page does not know the next agreement.
- **Source:** #618, OBS-013

### OBS-015 — A leaving by zero is reported in its coefficient row only

- **Status:** Active
- **Rule:** Every coefficient row MUST report whether it is a leaving by zero (SHA-020, `leavesDistribution`), the
  plant's own supply's rows (OBS-011) included. Such a row MUST stay among the agreement's coefficient rows, with
  its own status and dates, and MUST NOT be listed as a leaving row. It MUST NOT change any status, date, leaving
  row, anomaly, recommendation, observed β, window or 1 − Σβ.
- **Rationale:** Observed sharing must show the same leavings as the dates flow, without listing a supply twice:
  listed once, the status counts still add up to the agreement's rows. The rule is the registered data's, so it
  reads the registered order, not what was observed.
- **Source:** #621, SHA-020

### OBS-016 — Each agreement's summary counts its leavings by zero

- **Status:** Active
- **Rule:** Each agreement's summary MUST count its coefficient rows that leave the distribution by zero (OBS-015),
  each under its own status (`leavesDistributionStatusCounts`). They remain counted among the coefficient rows and
  MUST NOT be counted among the leaving rows. It MUST NOT change anything else.
- **Rationale:** The plant's view must count every supply that leaves, without one request per agreement and without
  the leaving rule on the client.
- **Source:** #623, OBS-015

### OBS-017 — A coefficient applied to the plant but not to its supply is not applied

- **Status:** Active
- **Rule:** A valid day of a supply MUST be `NOT_APPLIED` when it lies inside an agreement's applied window, the
  supply holds a coefficient row in that agreement, that row was never observed applied for the supply and is not
  `NOT_DISTINGUISHABLE` (OBS-003), and the supply's observed β does not match the row's value; except a day with β
  within ±0.1 pp of 0 before the supply's first observation (OBS-004). Days are split by the candidate they match, or
  none: the candidate observed applied for the supply when the day matches it, otherwise the matching candidate
  earliest in registered order. Consecutive `NOT_APPLIED` valid days of one supply, agreement and matched candidate
  (or none) MUST be one anomaly when they last N days, with a start, an end, an id and an observed β as every other
  anomaly (OBS-004, OBS-009); a shorter part is no anomaly and does not join the parts on either side of it. The
  anomaly MUST be attributed to that agreement, expecting the supply's value in it (OBS-012). A row observed applied
  later than the window starts, or observed and then reverted, MUST NOT give `NOT_APPLIED`. The row's status MUST NOT
  change, and the agreement MUST count these anomalies (`notApplied`).
- **Rationale:** An agreement applied to the plant but not to one of its supplies is a claim to the distributor, not
  a pending state. Split by what the supply receives, each anomaly states one fact: still its previous value, or a
  value it has no row for. A row applied late already reports its delay through its date (OBS-002), and a newcomer
  receiving nothing is not yet in the distribution. Within the ±0.1 pp tolerance two values are one candidate, so a
  value that close to the previous one is not split from it.
- **Source:** #625, OBS-003, OBS-004, OBS-012

### OBS-018 — Two supplies swapped in an agreement name each other

- **Status:** Active
- **Rule:** A `NOT_APPLIED` anomaly MUST report the supply it is swapped with when exactly one other supply has a
  `NOT_APPLIED` anomaly attributed to the same agreement that overlaps it on at least one valid day of both supplies,
  such that each anomaly's observed β matches, within ±0.1 pp, the other supply's value in that agreement. It MUST
  report none otherwise, when several supplies would qualify included, and every other anomaly type reports none.
- **Rationale:** A reciprocal match makes a swap of two coefficients explicit, the case a claim rests on. A match on
  one side only, or with several supplies, is a hint that would name a supply the data does not single out; swaps
  among more than two supplies are not detected.
- **Source:** #625, OBS-017

### OBS-019 — Every supply is analysed whatever its status, out periods included

- **Status:** Active
- **Rule:** The observed sharing MUST analyse every supply of the plant's agreements, whatever its status, out
  periods included. It MUST NOT use the activity of a supply to filter records.
- **Rationale:** A supply that left its community may still receive β, and that is the anomaly to detect
  (ADR-0007 §4–§5). The figures that count a supply only while it is in its community (ENM-010, CEM-002) ignore its
  records in out hours; the observed sharing is the one reader that must see them, so the distributor's error is
  visible and can be claimed.
- **Source:** #654, ADR-0007

**Scenarios**

```gherkin
Given a plant whose agreement B, applied from 1 November 2025, no longer includes supply S
And S left its community on 1 November 2025 and is disabled today
And S still receives 30 % of the plant's production after that day
When a community admin reads the plant's observed sharing
Then S is analysed and reported with an UNKNOWN_COEFFICIENT anomaly from 1 November 2025
And the answer is the same as before S's exit was recorded
```

### OBS-020 — Every supply's data gaps are reported

- **Status:** Active
- **Rule:** The analysis MUST report, for each analysed consumer supply with at least one incomplete day, and for
  the plant supply, its incomplete days and missing hours over the analysed range, from the later of `analysedFrom`
  and the supply's first published record (the whole range for a supply with none); the expected hours of the day
  of that record are counted from it. The plant supply's days are read in each day's source of G, as its plant
  hours (OBS-001). Consumer supplies MUST be ordered by missing hours, most first, then by CUPS. A plant that is not
  computable MUST report none. The report MUST NOT change any status, date, anomaly, observed β, recommendation or
  1 − Σβ.
- **Rationale:** The admin must see which supplies lack data and how much before reading the share without data,
  and before filling the gaps from another source, such as an e-distribución curve. Hours before a supply's first
  record are not missing: it was not yet published. Reported apart, the plant's own gaps tell a short plant from
  short consumers.
- **Source:** #657, OBS-001

### OBS-021 — Each agreement reports its legal activation date

- **Status:** Active
- **Rule:** Each agreement's summary, in both operations, MUST report its legal activation date, computed from its
  distributor file sent date as a local day, and none when it records no sent date. It MUST NOT change any status
  (OBS-002), proposed date, recommendation or 1 − Σβ.
- **Rationale:** Orden TED/1247/2021 sets the exact day new coefficients take effect, from the day the distributor
  has the correct and complete file (see the glossary). Early and late applications are judged against it
  (OBS-004, OBS-022), and a claim to the distributor cites it, so the admin must see it next to the observed dates.
  The recorded sent date stands for the day the distributor had the correct and complete file: several submissions or
  rejections of one file are not modelled, and a resent file must have its last accepted sent date recorded. The rule
  applies to every sent date, agreements sent before the order included. Computed here, a client does not repeat it.
- **Source:** #658

### OBS-022 — A row applied after its legal activation date is late

- **Status:** Active
- **Rule:** In an agreement with a legal activation date (OBS-021), a coefficient row or a leaving row, a leaving by
  zero included, MUST be `APPLIED_LATE` when its observed date is an exact day, or a range whose first day, is after
  the legal activation date; or when it is not observed and the legal activation date is on or before the end of the
  analysed range. An open date, or a range whose first day is on or before the legal activation date, MUST NOT be
  late. The anomaly MUST start on the legal activation date, as an exact day, and end on the earliest of:
  - the day before the first day of its observed date;
  - for a row whose days can be `NOT_APPLIED` (OBS-017), the day before its agreement's applied window starts;
  - the day before the legal activation date of the first later agreement in registered order that has one, when that
    day is within the analysed range.

  Its end MUST be open when none applies. It MUST NOT be reported when its supply has fewer than N valid days in it,
  or when its end is before its start. Rows `NO_DATA`, `NOT_OBSERVABLE` or `NOT_DISTINGUISHABLE`, and rows of an
  agreement without a sent date, MUST NOT be late. It MUST be attributed to the row's agreement, report the observed β
  of its supply over its valid days in it (OBS-009) and the expected β of OBS-012, and take its id from OBS-004. It
  MAY overlap anomalies of other types, and MUST NOT overlap a `NOT_APPLIED` anomaly of the same row.
- **Rationale:** The law sets an exact day (OBS-021): an application after it is the breach the community claims to
  the distributor, and its days carry the previous value, so they are one period about a date, not a value, which may
  overlap what other anomalies say about those days. Inside the agreement's applied window the same row is already
  `NOT_APPLIED`, which states the claim with the value in force, so the late period stops there. Once the next
  agreement is in force by law, this one is no longer the one the distributor had to apply; an agreement without a
  sent date has no such day and does not end the delay, which also keeps two late periods of one supply from starting
  on the same day and sharing an id. An end after the data is not one the data shows. A period with fewer than N
  valid days is not evidence, as for every anomaly. A row without data, not observable or not distinguishable has no
  date of its own to be late with.
- **Source:** #658, OBS-004, OBS-009, OBS-012, OBS-017

**Scenarios**

```gherkin
Given an agreement sent to the distributor on 12 November 2024, so in force by law from 1 January 2025
And a supply first observed receiving its value in it on 1 December 2025
When a community admin reads the plant's observed sharing
Then the agreement reports a legal activation date of 1 January 2025
And the supply's row is APPLIED_LATE from 1 January 2025 to 30 November 2025, attributed to that agreement
And a row of the agreement observed in a range from 1 January 2025 to 1 September 2025 is not late
```

### OBS-023 — An agreement's unattributed production is broken down per supply

- **Status:** Active
- **Rule:** An agreement's unattributed production MUST be broken down per supply, over the same plant-valid days of
  its applied window and the same ΣG: its registered β, its share without data (its registered β × G on the days it
  has no valid day, over ΣG), its deviation, and its days without data. The breakdown MUST list every supply whose row
  counts in the share without data, the plant's own supply (OBS-011) and the not-computable supplies (OBS-006)
  included, and every analysed supply with energy in the window and no row, which counts with β 0. It MUST report the
  unregistered share, so that the unattributed production equals the unregistered share plus Σ share without data
  minus Σ deviation, and Σ share without data equals the agreement's share without data. Supplies MUST be ordered by
  |share without data − deviation|, largest first, then by CUPS, then by id. An agreement without an unattributed
  production share MUST report no breakdown. It MUST NOT change any other figure, status, date, anomaly or
  recommendation.
- **Rationale:** The global figures hide which supplies they come from, and compensations cancel out: a swap nets to
  nothing and a reverted agreement shows only as a small negative rest. An exact identity lets the admin find the
  origin without recomputing it from Datadis. The same days and weights as the global figures make the parts add up
  to them; a supply with energy and no row is the energy no agreement registers, so all of it is a deviation. A
  supply with neither a row nor energy explains nothing and is left out. The registered β is given at the scale the
  rows are stored at, as the expected β (OBS-012), so it does not depend on how a row was read. A row the analysis
  cannot place in either part, held by another plant's own supply of the community (OBS-006), is not listed: its β
  falls in the unregistered share, which says so, so that the identity holds.
- **Source:** #664, OBS-006, OBS-011, OBS-012, OBS-014

**Scenarios**

```gherkin
Given an agreement registering 60 % for supply S1 and 40 % for supply S2
And two plant-valid days of equal production, on which S1 receives 60 %
And S2 receives 30 % on the first day and has no data on the second
When a community admin reads the plant's observed sharing
Then the agreement's unattributed production is 25 %
And S2 is listed first, with 20 % without data over 1 day and a deviation of −5 %
And S1 is listed with no share without data and a deviation of 0
And the unregistered share is 0, so that 25 % = 0 + 20 % − (−5 %)
```

## Impossible states

- An open leaving date — prevented by OBS-008: a leaving is observed only after a previous observation, so a valid
  day always precedes its run.
- A leaving row with status `NO_DATA` — prevented by OBS-008: it requires a previous observation, so the supply has
  valid days.
- An observed β on a plant that is not computable — prevented by OBS-006: such a result lists no coefficient row, no
  leaving row and no anomaly, and a supply that is not computable has none either, so nothing carries one.
- A leaving row with status `NOT_OBSERVABLE`, or a non-zero `notObservable` count among an agreement's leaving rows
  — prevented by OBS-006 and OBS-011: only the plant's own supply has `NOT_OBSERVABLE` rows, and it is never matched
  as a consumer, so it never leaves.
- A `NOT_OBSERVABLE` row with an observed date, a proposed date or an observed β — prevented by OBS-011: the plant's
  own supply has no timeline.
- An anomaly with a null observed β — prevented by OBS-004 and OBS-022: every anomaly but `APPLIED_LATE` starts on a
  valid day of its supply, which is one of its own valid days, and an `APPLIED_LATE` one is reported only with N of
  them.
- A row both `APPLIED_EARLY` and `APPLIED_LATE` — prevented by OBS-004 and OBS-022: early needs its observed date to
  end before the legal activation date, late needs it to start after.
- An `APPLIED_EARLY` or `APPLIED_LATE` anomaly attributed to an agreement without a sent date — prevented by OBS-021:
  such an agreement has no legal activation date.
- An `APPLIED_LATE` and a `NOT_APPLIED` anomaly of the same row on the same day — prevented by OBS-022: the late
  period ends before the applied window where the row's days are not applied.
- An unattributed anomaly with a non-null expected β — prevented by OBS-012.
- An unattributed `NOT_APPLIED` anomaly — prevented by OBS-017: it is always attributed to the agreement whose
  applied window holds its days.
- A `swappedWith` on an anomaly other than `NOT_APPLIED`, or naming the anomaly's own supply — prevented by OBS-018.
- A row whose observed valid days exceed its window days — prevented by OBS-001 and OBS-013: a supply's valid days
  are plant-valid days, and both are counted over the same row window.
- A data gap on a plant that is not computable — prevented by OBS-020: such a plant has no analysed range to count
  it over.
- A consumer supply listed in the data gaps with no incomplete day — prevented by OBS-020: only supplies with one
  are listed.
- A row reporting window dates with 0 window days, or window days without dates — prevented by OBS-001 and OBS-013:
  a row window starts on an observed day or on the agreement's most frequent one, both valid days of a supply and so
  plant-valid, and its days and dates are read from the same window.

## Accepted exceptions

None.
