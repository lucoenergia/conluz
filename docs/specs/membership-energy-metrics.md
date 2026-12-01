# Spec — Membership energy metrics

| | |
| --- | --- |
| **Prefix** | `ENM` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tag `Memberships`; operations `getMembershipEnergyMetrics`, `getMembershipHourlyProfile` |
| **Related ADRs** | ADR-0007 |
| **Last reviewed against code** | #652 |

## Purpose

The energy figures of a member's supplies in one community, added up: the aggregated energy metrics
and the hourly profile the member home is built around. This spec covers how the reference month
those figures describe is resolved, and the self-consumption ratio of the aggregated energy metrics;
the rest of the capability is specified lazily, as issues touch it.

## Glossary

| Term | Meaning |
| --- | --- |
| Published record | An hourly record that carries self-consumed energy, zero included. Datadis sends a month's consumption and the surplus the meter measured as the days go by, but self-consumed energy only once it publishes the month. |
| Active hours (of a supply) | Its hours outside every one of its out periods (SUP-013, SUP-016): the hours it is in its community. An out period starts and ends at local midnight in the community's time zone (ENM-010). |
| Published month (of a supply) | A complete calendar month, in the community's time zone, in which the supply's published records cover at least 90 % of the hours it could have published, which are its active hours (ENM-001). |
| Reference month | The month `LATEST_PUBLISHED_MONTH` resolves to, and the only month the hourly profile reports on (ENM-002). |
| Coverage | The hourly consumption records found in each supply's active hours against those active hours, added up across the supplies of the membership: the hours the period spans times the supplies when none of them was out. It measures consumption records, not publication. |
| Plant's own supply | As defined in SEM: the supply a plant is attached to, whose Datadis surplus is stored as 0. |

## Rules

### ENM-001 — A month is published for a supply when 90 % of its possible hours are published

- **Status:** Active
- **Rule:** A month MUST count as published for a supply when its published records in its active
  hours number at least 90 % of its active hours from the later of the month's first hour and the
  supply's first published record in its active hours to the end of the month, counted in the
  community's time zone (ENM-010). A month without an active hour of the supply MUST NOT count as
  published for it. A record carrying surplus but no self-consumed energy MUST NOT count as
  published, however large the surplus.
- **Rationale:** Before #382 a month counted as published as soon as one record carried
  self-consumed or surplus energy above zero. Datadis sends the measured surplus from the first day,
  so a month holding 0.198 kWh of surplus over its first twelve days was resolved and the member home
  reported a 0 % share for it. Measured on the production dataset, published months have ≥ 99.9 % of
  each supply's hours carrying self-consumed energy and the unpublished month 0 %; 90 % tolerates
  about three days of distributor gaps while rejecting a month whose last days are still missing.
  Judging from the supply's first published record keeps a supply whose assigned production started
  mid-month from having its first month skipped for good. The threshold is a constant,
  `ReferenceMonthResolver.PUBLISHED_HOURS_MIN_PERCENT`, stated in both operation descriptions: a
  change in Datadis's publication rhythm changes when a month reaches it, not what it means. #652
  counted a supply only in its active hours (ENM-010): a supply that left mid-month is judged over the
  days it was in its community, and its records after the exit, an anomaly, publish nothing.
- **Source:** #382; #652 counted only the supply's active hours

**Scenarios**

```gherkin
Given August is published in full and September holds consumption and measured surplus but no self-consumption
When the reference month is resolved
Then August is resolved

Given a supply whose first published record is on 15 August and every later August hour is published
When the reference month is resolved
Then August is resolved, although 408 of its 744 hours are published

Given a supply out of its community since 15 July, every July hour of which is published
And another supply of the member whose last published month is June
When the reference month is resolved
Then July is resolved, the first supply's 336 active hours being published

Given the only supply with published records in November is out of its community since July
When the reference month is resolved
Then November is not resolved
```

### ENM-002 — The reference month is the latest month published for any supply in the window

- **Status:** Active
- **Rule:** The reference month MUST be the latest of the 24 complete calendar months before the
  current one that is published for at least one of the member's supplies in the community. The
  current month MUST NOT be a candidate. A month that qualifies MUST be resolved as soon as it does.
- **Rationale:** "Any supply" rather than "every supply" or a pooled share: a member may hold a supply
  that never publishes self-consumed energy (a plant's own supply, or one that left the sharing), and
  requiring it would leave that member without any month. This is a watched assumption, recorded
  under *Accepted exceptions*.
- **Source:** #382

### ENM-003 — No published month resolves no period

- **Status:** Active
- **Rule:** When no month in the search window is published for any of the member's supplies,
  including when the membership has no supplies, no reference month MUST be resolved: both
  operations answer successfully with null period bounds.
- **Rationale:** Falling back to the best partly published month would bring back the defect of
  #382 under another name, and would break the hourly profile's premise that a stored zero inside the
  resolved month is a measured zero.
- **Source:** #382

### ENM-004 — Both operations resolve the same month

- **Status:** Active
- **Rule:** For the same membership at the same instant, `getMembershipHourlyProfile` MUST resolve
  the same month as `getMembershipEnergyMetrics` with `period=LATEST_PUBLISHED_MONTH`.
- **Rationale:** The member home shows both side by side; one resolver serves both, so they agree by
  construction.
- **Source:** #382

### ENM-005 — Coverage is still reported for the resolved month

- **Status:** Active
- **Rule:** Coverage MUST still be reported for the resolved month, including the hours without a
  record of a month that qualified under ENM-001. The hours a supply is expected to have recorded
  MUST be its active hours, and only its records in them MUST count (ENM-010).
- **Rationale:** ENM-001 chooses the month; it does not replace the signal of scattered gaps within
  it. #652: an hour the supply was out of its community is not a gap; counting it would show a supply
  that left as incomplete for good.
- **Source:** #382; #652 expected only the supply's active hours

### ENM-006 — The membership self-consumption ratio is computed once over its regular supplies

- **Status:** Active
- **Rule:** The self-consumption ratio of a membership's energy metrics MUST be the self-consumed
  energy of its supplies that are no plant's own supply, summed, divided once by their summed
  assigned production; it MUST NOT be an average of per-supply ratios. When nothing was assigned to
  those supplies, a period without data and a reference month that does not resolve included, the
  ratio MUST be null and reported as having nothing assigned.
- **Rationale:** A supply consuming 100 kWh and one consuming 1 kWh must not weigh the same.
- **Source:** #411

### ENM-007 — Plant's own supplies are left out of the membership self-consumption ratio

- **Status:** Active
- **Rule:** A plant's own supply, identified by the plant–supply link alone, MUST be left out of both
  the numerator and the denominator of the membership self-consumption ratio, under every resolution.
  When every supply of the membership is a plant's own supply, the ratio MUST be null and reported as
  not applicable, which takes precedence over having nothing assigned. Plant's own supplies MUST keep
  counting in the energy totals, the self-sufficiency ratio, coverage and savings.
- **Rationale:** A plant's own supply has its Datadis surplus stored as 0, so its ratio is always 1
  and counting it inflates the ratio of any member who owns one: 100 of 200 kWh on a regular supply
  and 50 of 50 on a plant's supply would read 0.6 instead of 0.5. The other figures describe energy
  the member really consumed or saved, so they keep it.
- **Source:** #411

### ENM-008 — Membership energy metrics expose the basis of the self-consumption ratio

- **Status:** Active
- **Rule:** Membership energy metrics MUST report the summed self-consumed and assigned energy the
  self-consumption ratio was computed from, rounded as every other kWh figure (EVL-001), and the
  number of plant's own supplies it leaves out. When the ratio is not applicable, both figures MUST be
  0 and the count MUST be the number of plant's own supplies. Without plant's own supplies the basis
  equals the energy totals.
- **Rationale:** The member home shows the ratio with its "X of Y kWh assigned" line; once supplies
  are left out, the totals no longer are that line, and the client must not recompute a ratio.
- **Source:** #411

**Scenarios**

```gherkin
Given a member with a regular supply that self-consumed 100 of 200 kWh assigned
And a plant's own supply that self-consumed 50 of 50 kWh assigned
When the membership energy metrics are read
Then the self-consumption ratio is 0.5
And its basis is 100 kWh of 200 kWh, with 1 plant supply left out
And the self-consumed energy total is 150 kWh

Given a member whose only supplies are two plant's own supplies
When the membership energy metrics are read
Then the self-consumption ratio is null and not applicable, with 2 plant supplies left out
```

### ENM-009 — A plant's own supply's month is published from its production

- **Status:** Active
- **Rule:** When the latest published month is resolved for a plant's own supply alone, its hours in a
  month MUST be its production records, and its legacy surplus records (`surplus_energy_kwh`, zero
  included) on the local days before the local day of its first production record, never both for one
  day. The month MUST count as published under ENM-001's threshold, counted from the earlier of its
  first production record and its first surplus record, with ENM-002's window and current-month
  exclusion. A resolution over several supplies (ENM-002) is unchanged.
- **Rationale:** A plant's own supply never carries self-consumption, so under ENM-001's published
  records no month was ever published for it, and the supply's latest published month was always
  empty. Its production is what Datadis publishes for it; before production was stored apart it was
  stored as the supply's surplus, which the sync zeroes once it writes production, so the two sources
  never carry the same hour. Resolutions over several supplies keep ENM-001's records: counting
  production there could move a community's or a member's reference month.
- **Source:** #604, ENM-001, SEM-001

**Scenarios**

```gherkin
Given a plant's own supply with production records for every hour of September and none of self-consumption
When its latest published month is resolved in October
Then September is resolved

Given a plant's own supply with surplus records for every hour of November and ten days of production in December
And its December surplus stored as 0 for every hour
When its latest published month is resolved in January
Then November is resolved
```

### ENM-010 — A membership figure counts each supply only in its active hours

- **Status:** Active
- **Rule:** Every membership figure (`getMembershipEnergyMetrics`, `getMembershipHourlyProfile`, the
  three membership series, the reference month, `getMembershipPayback`) MUST count each supply only
  in its active hours: the hours outside its out periods (SUP-013, SUP-016). Records in out hours MUST
  be ignored. A supply's possible hours in a bucket or period, for the publication threshold and the
  coverage, MUST be its active hours. A supply MUST count in a bucket or period only when it has an
  active hour there; a supply with no active hour in the whole period MUST be left out of the figure,
  as if the member did not own it. When no period resolves, the supplies counted MUST be those with an
  active hour in the range searched for one.
- **Rationale:** ADR-0007 §4. A supply that left its community kept counting in every month after
  its exit, as "1 de 2 puntos con datos", and weighed on the ratios, the coverage, the reference month
  and the payback; data stored after an exit is a sharing anomaly and was added to the member's
  figures.
- **Source:** #652, ADR-0007

**Scenarios**

```gherkin
Given a member with supply A, always in its community, and supply B, out since 15 July 2026
When the membership energy metrics are read for July
Then both supplies count and have data, and B contributes and is expected only from 1 to 14 July

Given the same member
When the membership energy metrics are read for August
Then only A counts: one supply with data out of one, and coverage over A alone

Given B stored records after 15 July
When any membership figure is read
Then none of those records adds energy, savings, coverage or publication

Given a supply disabled before status changes were dated, with no recorded change
When any membership figure is read
Then the supply is left out of it
```

## Impossible states

- A reference month equal to the current month — prevented by ENM-002 (the search window ends before
  the current month).

## Accepted exceptions

| Exception | Reason | Expires when | Source |
| --- | --- | --- | --- |
| A month published for one of a member's supplies is resolved while another of them is still unpublished; its assigned production is then missing from the figures and coverage, which counts consumption records, does not show it. | Datadis publishes a distributor's month in one batch, so a member's supplies normally publish together; requiring every supply would leave members holding a never-publishing supply without any month. | A member's supplies are seen publishing a month at different times, for example because they belong to different distributors. | #382 |
