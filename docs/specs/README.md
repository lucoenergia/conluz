# Specs

Living specifications: the **current** behaviour of the system, written as normative rules.
Issues describe a change (the delta); specs describe the consolidated state after it.

- Domain rules live in `lucoenergia/conluz` → `docs/specs/<capability>.md`
- UI rules live in `lucoenergia/conluz-web` → `docs/specs/<screen-or-flow>.md`

## What a spec is not

- **Not the API contract.** The OpenAPI snapshot (`src/main/resources/api/docs/api-docs.json`, see
  `AGENTS.md` → "The OpenAPI snapshot") is authoritative for fields, types and status codes.
  Specs reference operations by `operationId`; they never restate schemas.
- **Not an ADR.** ADRs (`docs/architecture/adr/`) record architectural decisions. A rule may link to the ADR that motivates it.
- **Not a changelog.** History lives in git and in the issues referenced by each rule.
- **Not a backlog.** Open questions and future work belong in GitHub issues.

## Rule IDs

- Format: `<PREFIX>-<NNN>` for domain rules (`SUP-001`), `UI-<PREFIX>-<NNN>` for UI rules (`UI-SUP-001`).
- One prefix per capability, registered in the table below.
- IDs are **never reused and never renumbered**. A retired rule stays in the file with status
  `Removed` so its ID cannot be taken again.
- Tests reference the ID in their name or display name, e.g.
  `@DisplayName("SUP-001 supply cannot be moved to another community")` or
  `test('UI-SUP-002 blocking reason is rendered as text', ...)`.
  Java method names cannot contain `-`, so JUnit tests carry the ID in `@DisplayName`.
- Traceability is checked with `rg`, never by listing test names inside the spec:
  `rg -n "SUP-001"`.

## Rule statuses

| Status | Meaning |
| --- | --- |
| `Active` | Enforced by the current code |
| `Deprecated` | Still enforced, scheduled for removal (link the issue) |
| `Removed` | No longer enforced; kept as a tombstone (link the issue that removed it) |

## Maintenance

- Every PR that changes behaviour updates the affected spec in a separate commit, following the
  repository commit format (`[conluz-XXX] …`).
- Specs are created lazily: a capability gets its spec the first time an issue touches it.
  No bulk backfill.

## Workflow (spec-driven development)

1. **Issue.** Describes the change (the delta) and fills in *Spec impact*: which rules are
   added, changed or removed, with their rationale. New rules use placeholders (`NEW-1`).
2. **Plan.** The agent reads the affected spec during reconnaissance and confirms it matches
   the code. If spec and code disagree, it stops and reports; it never fixes either side silently.
3. **Implementation.** Code and tests. Each added or changed rule is covered by at least one test
   whose name starts with the rule ID.
4. **Spec update.** In the same PR, in a separate commit: rules added, changed or tombstoned,
   with Rationale and Source. New IDs take the next free number.
5. **PR.** The *Spec changes* section lists each rule touched and the tests that cover it.
6. **Review.** The maintainer checks the spec delta against the issue's *Spec impact*.
7. **Merge.** The spec on `main` is the current truth; the issue can close without losing the why.

## Terminology

In this documentation, **spec** means a specification document under `docs/specs/`. Test files
are always called **tests**, never specs.

## Prefix registry

| Prefix | Capability | File |
| --- | --- | --- |
| `ENM` | Membership energy metrics | [`membership-energy-metrics.md`](membership-energy-metrics.md) |
| `DCA` | Datadis consumption and production pre-aggregation | [`datadis-pre-aggregation.md`](datadis-pre-aggregation.md) |
| `HPA` | Huawei production pre-aggregation | [`huawei-production-pre-aggregation.md`](huawei-production-pre-aggregation.md) |
| `HCF` | Huawei configuration | [`huawei-configuration.md`](huawei-configuration.md) |
| `DCF` | Datadis configuration | [`datadis-configuration.md`](datadis-configuration.md) |
| `MEM` | Memberships | [`memberships.md`](memberships.md) |
| `ACC` | Accounts | [`accounts.md`](accounts.md) |
| `OTT` | One-time tokens | [`one-time-tokens.md`](one-time-tokens.md) |
| `SUP` | Supplies | [`supplies.md`](supplies.md) |
| `PLT` | Plants | [`plants.md`](plants.md) |
| `EVL` | Energy values in consumption and energy metrics responses | [`energy-values.md`](energy-values.md) |
| `CTC` | Contact channels | [`contact.md`](contact.md) |
| `CEM` | Community energy metrics and series | [`community-energy-metrics.md`](community-energy-metrics.md) |
| `CPR` | Community production reads | [`community-production.md`](community-production.md) |
| `EPR` | Periods of energy metrics and consumption series | [`energy-periods.md`](energy-periods.md) |
| `SEM` | Supply energy metrics | [`supply-energy-metrics.md`](supply-energy-metrics.md) |
| `PRC` | OMIE prices | [`omie-prices.md`](omie-prices.md) |
| `MCS` | Membership consumption series | [`membership-consumption-series.md`](membership-consumption-series.md) |
| `DHI` | Datadis hourly ingestion | [`datadis-hourly-ingestion.md`](datadis-hourly-ingestion.md) |
| `SCS` | Supply consumption series | [`supply-consumption-series.md`](supply-consumption-series.md) |
| `API` | API contract | [`api-contract.md`](api-contract.md) |
| `PEM` | Plant energy metrics and series | [`plant-energy-metrics.md`](plant-energy-metrics.md) |
| `DSS` | Datadis supply sync | [`datadis-supply-sync.md`](datadis-supply-sync.md) |
| `PIP` | Inverter production of today (plant and supply) | [`plant-inverter-production.md`](plant-inverter-production.md) |
| `SHA` | Sharing agreements | [`sharing-agreements.md`](sharing-agreements.md) |
| `OBS` | Observed sharing of a plant's agreements | [`observed-sharing.md`](observed-sharing.md) |
| `TRF` | Estimated tariff and its taxes | [`estimated-tariff.md`](estimated-tariff.md) |
| `SCL` | Surplus claim of a plant | [`surplus-claim.md`](surplus-claim.md) |
| `DCX` | Datadis consumption CSV exports | [`datadis-consumption-csv.md`](datadis-consumption-csv.md) |
| `HCU` | Hourly curve upload from distributor files | [`hourly-curve-upload.md`](hourly-curve-upload.md) |
| `EML` | Email structure, layout and headers | [`email.md`](email.md) |
