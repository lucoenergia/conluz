# Spec — Datadis consumption CSV exports

| | |
| --- | --- |
| **Prefix** | `DCX` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tags `Supplies`, `Consumption`; operations `getSupplyDatadisConsumptionHourlyCsv`, `getSupplyDatadisConsumptionHourlyMonths`, `getDatadisConsumptionHourlyCsvReport` |
| **Related ADRs** | — |
| **Last reviewed against code** | #637 |

## Purpose

A Datadis consumption CSV hands the hourly records Datadis delivered, as Conluz stored them, to a member or an admin
who analyses them outside Conluz, typically in a spreadsheet. It computes nothing from them. This spec covers the
per-supply monthly export (`getSupplyDatadisConsumptionHourlyCsv`), the listing of the months it can download with
content, and the community hourly report (`getDatadisConsumptionHourlyCsvReport`), which follows the export's rules.

## Glossary

| Term | Meaning |
| --- | --- |
| Datadis consumption CSV | The file `getSupplyDatadisConsumptionHourlyCsv` writes for one supply, or the file `getDatadisConsumptionHourlyCsvReport` writes for the supplies of one community. |
| Stored record | One point of a supply's hourly Datadis consumption, stored at the instant its hour starts (DHI-001). A field Datadis did not deliver is absent from it. |
| Datadis label | The local time Datadis gives a record: the end of its hour, `01:00` to `24:00`. It is not stored. |
| Local start of the hour | The local date and time, in the time zone the application is configured with, at which a stored record's hour starts: `00:00` to `23:00`. |

## Rules

### DCX-001 — The file is a Spanish-spreadsheet CSV of the values as stored

- **Status:** Active
- **Rule:** A Datadis consumption CSV MUST be UTF-8 with a byte order mark, `;` separated, with CRLF line ends, with
  the Datadis field names as header. Every value Datadis delivered MUST be written as stored: text unchanged, a
  number unrounded, as the shortest decimal that identifies the stored value, in plain notation with a decimal comma,
  and a null as an empty field. A text field holding `;`, `"`, CR or LF MUST be quoted, with its quotes doubled. The
  `date` and `time` columns MUST be the local start of the record's hour, not the Datadis label, which names the end
  of the hour (`01:00` is 00:00 to 01:00).
- **Rationale:** A spreadsheet in a Spanish locale opens the file as it is, without altering Datadis data. Datadis
  labels are not stored (DHI-001), so the hour can only be named by when it starts, as every hourly read names it.
- **Source:** #636; #637 extended it to the community report

### DCX-002 — Lines follow the stored instants and carry the hourly series' date and time

- **Status:** Active
- **Rule:** `date` and `time` MUST be the local date and start time of the record's hour, identical to those
  `getSupplyHourlyConsumption` returns for the same hour, and lines MUST be in chronological order of the stored
  instant; in the community report, within each supply's group (DCX-009). On the day the clocks go back, the repeated hour appears as two consecutive lines with the same `date` and
  `time`, earlier instant first. On the day the clocks go forward, the skipped hour has no line.
- **Rationale:** One derivation for the same hour across operations. Datadis's hour-ending labels are not stored
  (DHI-001), and on the day the clocks go back a local date and time names two hours: only the order tells them apart.
- **Source:** #636; #637 extended it to the community report

**Scenarios**

```gherkin
Given a supply with a record for every hour of 2026-10-25 in Europe/Madrid
When its 2026-10 CSV is downloaded
Then that day has 25 lines
And two consecutive lines carry 2026/10/25 and 02:00, the first with the values of the hour in summer time
```

### DCX-003 — One calendar month, the current one at the latest

- **Status:** Active
- **Rule:** A Datadis consumption CSV MUST cover exactly one calendar month, given as `month=YYYY-MM`: the records whose
  hour starts from the first day of the month at 00:00 up to, not including, the first day of the next month at
  00:00, in the application's time zone. A month after the current one in that zone MUST be rejected with
  `CONSUMPTION_CSV_MONTH_IN_FUTURE`. The current month MAY be requested. There is no earliest month.
- **Rationale:** A month bounds the size of the file. Half-open local bounds follow the period convention (EPR-001), so
  each hour belongs to exactly one month. No record can exist for a later month.
- **Source:** #636; #637 extended it to the community report

### DCX-004 — Only stored records are written

- **Status:** Active
- **Rule:** An hour without a stored record MUST NOT be written, and a supply without records in the month MUST NOT
  write any line. A file in which no record is written MUST be the header line only.
- **Rationale:** The export is raw: an absent hour is information, which a filled-in hour would hide.
- **Source:** #636; #637 extended it to the community report

### DCX-005 — The supply's export is read as its hourly series is

- **Status:** Active
- **Rule:** `getSupplyDatadisConsumptionHourlyCsv` MUST be readable exactly by the callers who can read the supply's
  hourly series (`getSupplyHourlyConsumption`), each answered with the same status. A disabled supply's records MUST
  still be written: the export MUST NOT drop any stored record of the month because the supply is disabled.
- **Rationale:** One authorisation rule for the same data. A supply's history stays its owner's after the supply is
  disabled.
- **Source:** #636

### DCX-006 — The months with records are listed, newest first, without bounds

- **Status:** Active
- **Rule:** `getSupplyDatadisConsumptionHourlyMonths` MUST return one entry per calendar month holding at least one
  stored record of the supply, the month bounded as in DCX-003, newest first, without a lower or upper bound, and an
  empty list when the supply has no stored record. A month without a stored record MUST NOT be listed. A disabled
  supply's months MUST still be listed.
- **Rationale:** The web offers only the months that can be downloaded with content. Every stored record belongs to
  exactly one listed month, however old, so no record is unreachable from the listing.
- **Source:** #640

### DCX-007 — A listed month counts the records its export writes, against the whole month

- **Status:** Active
- **Rule:** `hoursWithData` MUST equal the number of records `getSupplyDatadisConsumptionHourlyCsv` writes for that
  month, whatever fields each record carries. `expectedHours` MUST be the hours of the whole local calendar month,
  accounting for daylight saving transitions, from the same derivation as the energy metrics' expected hours
  (EVL glossary "Expected hours"); for the current month, the whole month, not its elapsed part.
- **Rationale:** One definition of a month's records across both operations, so the count announces the file the
  member downloads. Stating completeness against the whole month tells a month in progress or partly published apart
  from a complete one.
- **Source:** #640

**Scenarios**

```gherkin
Given a supply with a record for every hour of 2026-10 in Europe/Madrid, and 312 records in 2026-11
When its months are listed
Then 2026-11 comes first with 312 of 720 hours
And 2026-10 follows with 745 of 745 hours, the hour repeated on 2026-10-25 included
```

### DCX-008 — The listing is read as the export is

- **Status:** Active
- **Rule:** `getSupplyDatadisConsumptionHourlyMonths` MUST be readable exactly by the callers who can read the
  supply's hourly CSV export (`getSupplyDatadisConsumptionHourlyCsv`), each answered with the same status.
- **Rationale:** Same data, same authorisation: the listing reveals which months hold records, which the export
  already reveals to the same callers.
- **Source:** #640

### DCX-009 — The community report holds every supply of the community, grouped by CUPS

- **Status:** Active
- **Rule:** `getDatadisConsumptionHourlyCsvReport` MUST write the records of the same set of community supplies as
  before, every supply of the community, a disabled one included, grouped by supply in ascending CUPS order, in one
  file named `community-consumptions-{YYYY-MM}.csv`.
- **Rationale:** One deterministic file per community and month, comparable line by line with each supply's own
  export.
- **Source:** #637

## Impossible states

- Two stored records of one supply at the same instant: the measurement's only tag is the CUPS, so a record written
  again at the same instant is written to the same point. It overwrites the fields it carries and keeps the others.

## Accepted exceptions

None.
