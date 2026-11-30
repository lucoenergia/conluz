# Spec — Hourly curve upload

| | |
| --- | --- |
| **Prefix** | `HCU` |
| **Status** | Active |
| **Contract** | OpenAPI snapshot → tag `Supplies`; operation `importSupplyHourlyCurve`; capability `canImportHourlyCurve` of a supply |
| **Related ADRs** | — |
| **Last reviewed against code** | #643 |

## Purpose

How a community admin loads into a supply's hourly consumption the hours Datadis does not serve: older than the 24
months it keeps, or never returned. The hours come from a file downloaded from the distributor's private area, are
stored in the same series the Datadis sync writes (`datadis-hourly-ingestion.md`), and the pre-aggregates of the
periods they touch are recomputed (`datadis-pre-aggregation.md`).

## Glossary

| Term | Meaning |
| --- | --- |
| Hourly curve file | A file a distributor serves with one row per hour of a supply's consumption. Its format is declared by whoever uploads it, never recognised from its content. |
| e-distribución format (`EDISTRIBUCION`) | The hourly CSV of e-distribución's private area ("Datos horarios", "Todas las magnitudes de energía"): one row per hour with the CUPS, the local date, the position of the hour in its local day from 1, the energy taken from the grid, the surplus and the self-consumption, and whether the reading is real or estimated. It has no generation. |
| Complete day | A local day of the supply's zone with exactly one row for each of its hours (23, 24 or 25), numbered from 1 with no gap or repetition. |
| Touched month, touched year | A local month or year of the supply's zone holding at least one day of the file. |

## Rules

### HCU-001 — A community admin uploads a file in its declared format, placed by position

- **Status:** Active
- **Rule:** A community admin of a supply's community MAY upload a distributor's hourly curve file for the supply
  (`importSupplyHourlyCurve`), declaring its format. The file MUST be validated only against the declared format,
  and every row MUST carry the supply's CUPS, in either of its length forms. Each day of the file MUST be a complete
  day that has ended, and its n-th hour MUST be stored at the start of that day plus (n − 1) hours in the supply's
  zone, as DHI-001 places a complete Datadis day, under the supply's stored code. The days need not be consecutive:
  the period answered runs from local midnight starting the first day to local midnight ending the last, half-open
  (EPR-001), and may hold days the file does not have, so the number of hours stored may be lower than the hours of
  the period. The supply's owner MUST be answered 403 and any caller who cannot see the supply, a platform admin
  included, 404, as SUP-008 answers them.
- **Rationale:** Datadis refuses data older than 24 months (DHI-007), and some communities need older hours: Luco
  Energía cannot validate its observed sharing (`observed-sharing.md`) without 2023. Distributors serve any range
  in their private areas, each in its own format, and the same columns can mean different things in two formats,
  so a format recognised from the content could be misread silently; the caller declares it. The file labels each
  hour by its position in the local day, which only placement by position resolves on the days the clocks change.
  The stored code, not the file's, tags the hours, because every reader filters on it. Loading data into a supply is
  a community-management act, so it has the access editing the supply has.
- **Source:** #643, #639

**Scenarios**

```gherkin
Given a community admin and a valid e-distribución file for October 2026 of a supply in Europe/Madrid
When it is uploaded declaring EDISTRIBUCION
Then 745 hours are stored, from 2026-09-30T22:00Z to 2026-10-31T22:00Z, the 25th hour of 25 October at its own instant
And the period answered is 2026-10-01T00:00+02:00 to 2026-11-01T00:00+01:00, with 745 hours

Given a file with 1 and 3 October 2026, and no row for the 2nd
When it is uploaded
Then 48 hours are stored and the period answered is 2026-10-01T00:00+02:00 to 2026-10-04T00:00+02:00
```

### HCU-002 — A file that fails validation stores nothing

- **Status:** Active
- **Rule:** A file with any invalid row or day MUST be refused as a whole, and nothing of it MUST be stored. The
  refusal MUST list each invalid row or day with its own reason and line, at most 20, and count them all; a row MUST
  be listed once, and a day only when none of its rows is. A file whose header is not the declared format's, and an
  empty file, MUST each be refused with a single reason of its own. No reason MUST carry the CUPS.
- **Rationale:** A partly stored file leaves days half filled with no trace of which, and the admin cannot tell
  what to upload again. Listing every reason at once lets the file be fixed in one pass; 20 are enough to show the
  pattern of what is wrong. A row whose value is wrong would otherwise also make its day incomplete, and be counted
  twice against the 20. A header of another format means the rows cannot be read at all, so they are not. The CUPS
  identifies a point of supply and stays out of responses.
- **Source:** #643

### HCU-003 — The pre-aggregates of every touched month and year are recomputed

- **Status:** Active
- **Rule:** After an upload stores its hours, the monthly consumption pre-aggregate of every touched month, then the
  yearly one of every touched year, MUST be recomputed from the stored records, wherever they fall relative to the
  full re-sync window and whether or not the community has Datadis enabled. For a plant's own supply the production
  pre-aggregates MUST be recomputed in the same way.
- **Rationale:** The daily aggregation run only recomputes the full re-sync window (DCA-001..003), and the upload is
  mostly for older months, whose totals would otherwise never reflect what was loaded. The yearly totals are summed
  from the monthly ones, so they follow them.
- **Source:** #643

### HCU-004 — Uploaded hours carry no precedence over Datadis

- **Status:** Active
- **Rule:** An uploaded hour MUST be stored as a Datadis hour is, with nothing marking it as uploaded, and a later
  Datadis synchronisation that returns the same hour MAY overwrite it.
- **Rationale:** Datadis serves the distributor's own data, which is the reference; the upload fills what Datadis
  does not serve. Inside the re-sync window, a later sync corrects an uploaded file that disagrees with the
  distributor.
- **Source:** #643, #639

### HCU-005 — A failed re-aggregation does not fail the upload

- **Status:** Active
- **Rule:** A failure to recompute a pre-aggregate after an upload MUST NOT fail the upload, nor stop the other
  pre-aggregates being recomputed. It MUST be logged at ERROR with the supply id, the pre-aggregate and period that
  failed, the touched months and years, and the class of the failure. The log MUST NOT carry the CUPS, neither in its
  message nor in an exception attached to it.
- **Rationale:** The hours are stored, and the admin can do nothing about a failed recomputation; operations repair
  it with `docs/ops/recompute-consumption-pre-aggregates.md`. The time-series store's errors can quote the query,
  which filters on the CUPS, so the failure is logged by its class rather than with the exception.
- **Source:** #643

## Impossible states

- An uploaded hour tagged with the file's CUPS rather than the supply's stored code — prevented by HCU-001: the
  parser gives every record the stored code.
- An uploaded hour without an obtain method — prevented by HCU-002: a row whose reading kind is neither real nor
  estimated is refused.

## Accepted exceptions

| Exception | Reason | Expires when | Source |
| --- | --- | --- | --- |
| HCU-AE-1 — An uploaded hour does not write generation, and a generation value stored earlier for that hour survives beside the uploaded values. | The file has no generation. InfluxDB 1.x merges the fields written to the same point, and deleting the point first would leave the hour empty if the write that follows failed. | Generation is used by any metric, or a format with generation is added. | #643 |
| HCU-AE-2 — A storage failure while a valid file is written may leave part of it stored. The upload is answered 500, saying that uploading the same file again is safe. No pre-aggregate is recomputed after a failed write, so the monthly and yearly pre-aggregates of the months already stored stay stale until the same file is uploaded again. | InfluxDB has no transactions. Every hour is written to the same point each time, so uploading the file again completes it, and its re-aggregation (HCU-003) then recomputes every touched month and year. Recomputing after a failed write would only fix the pre-aggregates of a file the admin has to upload again anyway. | The time series moves to a transactional store. | #643 |
