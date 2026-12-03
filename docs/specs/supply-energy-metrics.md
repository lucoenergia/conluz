# Spec — Supply energy metrics

| | |
| --- | --- |
| **Prefix** | `SEM` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tag `Supplies`; operation `getSupplyEnergyMetrics` |
| **Related ADRs** | ADR-0007, ADR-0009 |
| **Last reviewed against code** | #667 |

## Purpose

The energy figures of a single supply over a period: energy totals, the self-sufficiency and
self-consumption ratios, coverage and savings. This spec covers how the period is resolved when the
server resolves it, and the self-consumption ratio; the rest of the capability is specified lazily, as
issues touch it.

## Glossary

| Term | Meaning |
| --- | --- |
| Active hours (of a supply) | As defined in ENM: its hours outside every one of its out periods (SUP-013, SUP-016), in the supply's time zone. |
| Published month (of a supply) | As defined by ENM-001, in the supply's time zone, over its active hours. |
| Plant's own supply | The supply a plant is attached to, where its production is measured. A supply is the own supply of at most one plant (PLT-002). The Datadis sync and an hourly curve upload store its surplus as 0 (`PlantSupplyHourlyRecords`, HCU-001). |

## Rules

### SEM-001 — The latest published month is resolved from the supply's own records

- **Status:** Active
- **Rule:** Supply energy metrics MUST accept `period=LATEST_PUBLISHED_MONTH`, resolved with the
  criteria of ENM-001…005 applied to that supply's records alone, and those of ENM-009 for a plant's
  own supply: the latest of the 24 complete calendar months before the current one that is
  published for this supply over its active hours (SEM-005), read in the supply's
  time zone, and the current month never. A month without an active hour of the supply MUST NOT be
  resolved. A month published only for another supply, of the same
  owner or not, MUST NOT be resolved. When no month qualifies, the response MUST be the one returned
  when no period can be resolved, as for a supply without any stored record. The reference period
  MUST NOT be combined with explicit dates; a request combining them is a bad request.
- **Rationale:** The historical analysis page anchors every period to the latest published month. The
  membership resolution accepts a month published for any of the member's supplies (ENM-002), so
  reusing it for one supply could show that supply a month it has not published, with its
  self-consumed energy reported as a measured zero. Resolving from the supply alone keeps a zero
  inside the resolved month a measured zero. The same threshold, window and current-month exclusion
  as ENM-001…003 keep a supply and its membership agreeing on what "published" means. #652 judged the
  month over the supply's active hours, as ENM-010 does for its membership, so a month published only
  by records stored after the supply left its community is never resolved, and a supply whose
  published months all fall before its exit resolves the latest of them.
- **Source:** #408, #604; #652 judged the month over the supply's active hours

**Scenarios**

```gherkin
Given a supply that published August but only part of September
And another supply of the same owner that published September
When the latest published month is requested for the first supply
Then the period is August

Given a supply whose only published month is the current one
When the latest published month is requested for it
Then no period is resolved

Given a supply out of its community since 15 July, every hour of which is published, before and after its exit
When the latest published month is requested for it in December
Then the period is July
```

### SEM-002 — The self-consumption ratio is the supply's self-consumed energy over its assigned energy

- **Status:** Active
- **Rule:** The self-consumption ratio of a supply that is no plant's own supply MUST be its
  self-consumed energy divided by its assigned production (EVL-004) over the resolved period, both
  summed over every record before dividing once. When nothing was assigned, a period without any
  record included, the ratio MUST be null and reported as having nothing assigned, never as 0.
- **Rationale:** An hour consuming 100 kWh and an hour consuming 1 kWh must not weigh the same, so the
  ratio is a ratio of sums, never a mean of per-record ratios. Dividing by zero would produce a value
  that is not valid JSON.
- **Source:** #411

### SEM-003 — The self-consumption ratio does not apply to a plant's own supply

- **Status:** Active
- **Rule:** For a plant's own supply, whatever the resolution (explicit dates, the recorded span or
  `LATEST_PUBLISHED_MONTH`, a period resolved or not), the self-consumption ratio MUST be null and
  reported as not applicable, distinguishable from having nothing assigned. Whether a supply is a
  plant's own supply MUST be decided by the plant–supply link alone, never by its figures: a regular
  supply whose surplus is zero keeps its ratio. Every other figure (the energy totals, the
  self-sufficiency ratio, coverage and savings) MUST be reported exactly as for any other supply.
- **Rationale:** A plant's own supply has its Datadis surplus stored as 0, so its ratio would always
  be 1, which says nothing about how its assigned energy was used. A zero surplus is also what a regular supply that used everything reports, so only the
  link can tell the two apart. The other figures are still meaningful for that supply.
- **Source:** #411

### SEM-004 — Supply energy metrics expose the basis of the self-consumption ratio

- **Status:** Active
- **Rule:** Supply energy metrics MUST report the self-consumed and assigned energy the
  self-consumption ratio was computed from, rounded as every other kWh figure (EVL-001), and the
  number of plant's own supplies it leaves out: 0 for a regular supply, whose basis equals its
  totals, and 1 for a plant's own supply, whose basis energy is then 0.
- **Rationale:** A client shows the ratio together with the energy it divides ("X of Y kWh assigned")
  and must never recompute a ratio itself; the count tells it why the ratio is missing.
- **Source:** #411

**Scenarios**

```gherkin
Given a plant's own supply that self-consumed 4 kWh and stored no surplus over a day
When its energy metrics are read for that day
Then its self-consumption ratio is null and not applicable
And its basis is 0 kWh of 0 kWh, with 1 plant supply left out
And its self-consumed energy is still 4 kWh

Given a supply no plant uses that self-consumed 4 kWh and stored no surplus over a day
When its energy metrics are read for that day
Then its self-consumption ratio is 1
```

### SEM-005 — Supply energy metrics and series count the supply only in its active hours

- **Status:** Active
- **Rule:** `getSupplyEnergyMetrics` and the supply consumption series (`getSupplyHourlyConsumption`,
  `getSupplyDailyConsumption`, `getSupplyMonthlyConsumption`) MUST apply ENM-010's cut to the
  supply: its out hours are gaps, not missing data, and their records are ignored. The coverage's
  expected hours, and the publication threshold of a day or a month, MUST be its active hours. A
  supply with no active hour in the period MUST report zero energy, savings of zero and no expected
  hour; one that stored records only in out hours MUST resolve no period from them. The yearly series
  (`getSupplyYearlyConsumption`) MUST return a year the supply spent wholly in its community as its stored yearly
  point; a year it spent partly out of it as the sum of its records in its active hours, every energy field summed
  and the obtain method of its last record; and no point for a year it spent wholly out of it, or with no record in
  an active hour, as a year with no record gets none.
- **Rationale:** A supply gives the same figures alone and inside its member's figures. The stored yearly point sums
  every record of its year, so it can only be kept when no hour of the year is out; a community admin exporting the
  history of a member who left reads the yearly series too (ADR-0009 §3).
- **Source:** #652, ADR-0007, ENM-010. #667 added the yearly series, by the maintainer's decision.

**Scenarios**

```gherkin
Given a supply out of its community since 15 July 2026 that stored a record at every hour, before and after
When its energy metrics are read for July
Then they count, expect and price only its 336 hours from 1 to 14 July

Given the same supply
When its energy metrics are read for August
Then it expects no hour, finds none and saves 0.00

Given the same supply and its owner's other supply, always in its community
When the supply's figures and the membership's are read for July
Then the supply's figures are the membership's minus the other supply's
```

## Impossible states

- A resolved month equal to the current month — prevented by SEM-001 (the search window ends before
  the current month).

## Accepted exceptions

| Exception | Reason | Expires when | Source |
| --- | --- | --- | --- |
| The supply's out periods, dated in its community's time zone, are cut at midnight in the supply's time zone. | Both zones resolve to the application zone today, so the midnights agree, and every day of the supply is wholly in or out of its community. | Supply or community time zones become configurable separately. | #652 |
