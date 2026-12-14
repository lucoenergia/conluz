# AGENTS.md

This file provides guidance to AI agents (e.g. Claude Code, opencode) when working with code in this repository.

## Testing

Tests use Testcontainers (PostgreSQL and InfluxDB), so Docker must be running for `./gradlew test`.

### Persisting test data

Integration and controller tests create the data they need the way production creates it: through the domain repositories (for example `CreateUserRepository`, `CreateMembershipRepository`, `CreateSupplyRepository`) or the services that use them, never by saving JPA entities directly.

- **Why:** repositories apply rules that a raw entity skips (normalisation, defaults, derived fields, audit columns). A test that saves an entity directly can pass against data production would never produce, and breaks every time the schema gains a required column.
- **When no repository method fits:** build the entity in the test, set every field the schema requires, and add a one-line comment saying why no repository method was used. Do not add a production repository method only to serve a test.
- **Migration tests are the exception.** Tests built on `LiquibaseTestSupport` seed raw rows on purpose, because they test the schema at a point where the application code does not apply.
- **Unit tests** do not persist anything: they mock the domain ports.
- **Existing tests:** this rule applies to new tests, and to any existing test you have to change anyway. Do not rewrite untouched tests only to follow it.

### Removing committed test data

A test that is not `@Transactional` commits what it creates, and nothing written to InfluxDB is ever rolled back,
whatever the test's annotations. That data stays in the PostgreSQL and InfluxDB containers shared by every later test
of the same Gradle fork, and tests count rows (`GetSupplyRepositoryDatabaseTest`) or create rows with fixed identities
(`GetAllUsersControllerTest`). Which tests share a fork depends on the machine's processor count, so a leak can pass
locally and fail in CI.

**Enforced by `CommittedDataGuard`** (registered on `BaseIntegrationTest`). After each test class it compares the row
count of every PostgreSQL table and the series count of every InfluxDB measurement with the counts before the class,
and fails that class, naming each table or measurement it left changed. The failure lands on the class that leaked,
whatever the fork order. Do not weaken or bypass it; a class it fails is fixed, never exempted.

- **Remove what you commit.** An `@AfterEach` deletes everything the test committed, in foreign-key order, through the
  domain delete ports (`DeleteSupplyRepository`, `DeletePlantRepository`, `DeleteSharingAgreementRepository`, …), and
  the InfluxDB points through the fixtures' `clear` (`SupplyTimeSeriesInfluxFixture`, `DatadisConsumptionInfluxFixture`,
  `HuaweiProductionInfluxFixture`, the loaders' `clearData`). `CommunityTestDataCleanup.deleteWhatTheyHold(communityIds)`
  deletes the agreements, plants, supplies and Datadis configuration of the communities a test created. A row with no
  delete port is deleted with `JdbcTemplate`, with a one-line comment saying why. Do not add a production delete method
  only to serve a test.
- **Isolate what cannot be counted.** Users, memberships and communities are the only rows a class may leave (the
  `loginAs*` helpers create them). Create a test's own rows in a community of its own, never in the default one, so a
  per-community count does not see them.
- **Never commit the default platform admin.** `loginAsDefaultPlatformAdmin()` creates a user with a fixed personal ID:
  only a `@Transactional` test may call it. A test that commits uses `loginAsNewPlatformAdmin()`, which creates a
  platform admin of its own and revokes it after the test.
- **Clear after, never before.** A loader's `clearData` goes in an `@AfterEach`. In a `@BeforeEach` next to `loadData`,
  their order is not defined.

## Deployment & infrastructure boundary

This repository is **public and world-readable**. Environment-specific values — real
hostnames, filesystem paths, real service/community names, CUPS codes, backup schedules, and
any credential (JWT keys, DB/InfluxDB/MQTT passwords, `PGPASSWORD`, tokens) — **must never
enter this repo**. Environment-specific values belong to the operator's private deployment
configuration and to gitignored `.env` files on the host. That configuration, not this repository,
is the single source of truth for production topology and operational tooling (backups, restores,
snapshots, monitoring, reverse proxy, host configuration).

- `deploy/` here is a **sanitized reference example, not a mirror of any production setup**:
  `docker-compose.example.yml` + `.env.example` use `${VAR}`/placeholder values only, plus the
  two generic DB init scripts.
- Real secret values live only in gitignored `.env` files on the host; committed files use
  `${VAR}` interpolation and `*.env.example` templates. `.env`, `*.env`, `*.key`, `*.pem` are
  gitignored (but `*.env.example` is allowed).
- A **gitleaks `pre-commit` hook** is the backstop — install it once per clone
  (`pre-commit install`); see `docs/gitleaks.md`. If a real secret is ever found committed
  here, treat it as **compromised**: rotate it (a human decision), do not just delete the file
  (deletion does not remove it from history).

## InfluxDB Schema

The time-series database stores consumption, production and price data in the measurements described in
[`docs/db/timeseries/influxdb/influxdb_schema.md`](docs/db/timeseries/influxdb/influxdb_schema.md), with
`docs/db/timeseries/influxdb/influxdb_schema.txt` holding the complete schema with sample data.

## Database migrations

Before writing or changing a Liquibase changeset, read `docs/db/migrations/liquibase-conventions.md`.

Liquibase is the 5.x version Spring Boot manages, never pinned. Liquibase 5 is licensed under FSL-1.1-ALv2, not an
OSI-approved licence: the decision and its conditions are in ADR-0011. Keep `spring.liquibase.analytics-enabled=false`:
without it, every start contacts Liquibase and may send it usage data.

## JSON

All JSON goes through Jackson 3 (`tools.jackson`). Jackson 2 is not on the classpath, and `Jackson2ArchTest` fails on
any import of `com.fasterxml.jackson.core`, `.databind` or `.datatype`. `com.fasterxml.jackson.annotation` is shared by
both versions and stays.

- **`spring.jackson.use-jackson2-defaults=true` and `spring.jackson.mapper.detect-parameter-names=true` are set on
  purpose**, to keep the JSON the API wrote on Jackson 2: the order of a response's keys, null handling and date
  formats. `JsonBehaviourControllerTest` locks that JSON. Removing either property is an API change and needs its own
  issue.
- **A request body with a no-argument constructor and another constructor puts `@JsonCreator` on the no-argument
  one.** Detecting parameter names, Jackson 3 otherwise binds through the other constructor, which bypasses the
  setters and turns an absent property into `null`. `RequestBodyBindingTest` enforces it.
- **A third-party answer is read with the application's mapper**, which refuses unknown properties: a model read from
  a provider carries `@JsonIgnoreProperties(ignoreUnknown = true)`, or the answer is read as a tree.

## Dependency versions

A transitive dependency whose version has a known vulnerability, and that Spring Boot does not manage, is raised by
default with an entry in the `constraints` block of `build.gradle` (`version { require '…' }`). Its `because` names the
Dependabot alert, the issue and the condition for removing the entry. Exclude the package instead only when it is
proven unused and the issue decides so, with a comment naming the alert and the issue. Never use
`resolutionStrategy.force` or a redeclared direct dependency. An alert on the Gradle build plugin classpath
(`./gradlew buildEnvironment`) is not constrained, because nothing there is shipped. The maintainer dismisses it in
Dependabot, with a reason. An agent never dismisses an alert.

## Configuration

### Required Environment Variables

- `CONLUZ_JWT_SECRET_KEY`: JWT secret key (≥256 bits, HMAC-SHA compatible). Generate using `org.lucoenergia.conluz.infrastructure.shared.security.JwtSecretKeyGenerator`

### Database Setup

For new installations and existing databases (PostgreSQL and InfluxDB setup scripts), see
[`docs/db/setup.md`](docs/db/setup.md).

### Scheduled jobs

Background jobs (data syncs, aggregations, token cleanup) are Spring `@Scheduled` methods, enabled by
`SchedulingConfiguration` unless `conluz.scheduling.enabled=false`. The test configuration sets it to `false`, so tests
call a job directly instead of waiting for it.

### Creating accounts

There is no `POST /api/v1/users`. An account is created by `/api/v1/init` (the default admin), by registering or
importing members into a community (`…/memberships/register`, `…/memberships/import`), or by inviting a community
admin or a platform admin (`…/admins/invite`, `/api/v1/platform-admins/invite`).

## The OpenAPI snapshot

`src/main/resources/api/docs/api-docs.json` is a committed, normalised copy of the whole generated
document, checked by `OpenApiSnapshotTest`. Its diff in a pull request **is** the API diff a
reviewer needs — so any commit that changes the API must update it in the same commit, and a commit
that was not meant to change the API will fail the test. `lucoenergia/conluz-web` downloads this
file by git ref to generate its API client, so its path is a cross-repository contract and must not
change without a coordinated change there.

When it fails, the actual document is written to `build/openapi/api-docs.actual.json`. Review the
difference first; if the change is intended, accept it with:

```bash
cp build/openapi/api-docs.actual.json src/main/resources/api/docs/api-docs.json
```

There is deliberately **no** flag or task that rewrites the snapshot in place: CI could run it, and
an API change would then land unreviewed.

### Numeric bounds

The numeric bean validation constraints on request body properties (`@Min`, `@Max`, `@DecimalMin`,
`@DecimalMax`, `@Positive`, `@PositiveOrZero`, `@Negative`, `@NegativeOrZero`, `@Digits`) reach the
contract through `NumericBoundsModelConverter` (`infrastructure/shared/web/apidocs`), which publishes
the strictest bound on each side, exclusive bounds as `exclusiveMinimum`/`exclusiveMaximum` (#549).

- **Never repeat a constraint with `@Schema(minimum/maximum/exclusiveMinimum/exclusiveMaximum)`**: the
  constraint is the single source, and a hand-written copy can only drift from it.
- **After upgrading springdoc or swagger-core**, review the `OpenApiSnapshotTest` diff for bounds that
  are duplicated, conflicting or written in the OpenAPI 3.0 form: the converter corrects what
  swagger-core writes, so a change in swagger-core changes what it has to correct. swagger-core 3 runs
  on Jackson 3. `SchemaMapperConfiguration` keeps constructor parameters out of its schemas, and
  `EmailFormatModelConverter` keeps `@Email` from publishing `"format": "email"`, which bodies that
  accept a blank address would contradict (#679).
- **Operation parameters are not covered.** The converter only sees model properties. Whether
  springdoc publishes numeric constraints on a `@RequestParam`, `@PathVariable` or `@RequestHeader`
  correctly has not been verified; no operation parameter carries one today. When you add one, check
  its bounds in the snapshot by hand, and open an issue if they are wrong.

## Specs

`docs/specs/` holds the living specification of the domain: one document per capability, written as
normative rules with stable IDs (`SUP-001`). Conventions and workflow: `docs/specs/README.md`.
In this repository, **spec** always means one of these documents; test files are called tests.

- Before changing behaviour, read the spec of the affected capability.
- Update it in the same PR, in a separate commit: add, change or tombstone rules, each with
  Rationale and Source.
- If the spec and the code disagree, stop and report. Never fix either side silently.
- Tests covering a rule start their name or display name with the rule ID.
- Never reuse or renumber an ID.
- Specs are created lazily, covering only the rules the task touches. No backfill.

## Git Workflow

- Main branch: `main`
- Feature branches: `feature/conluz-XXX` (where XXX is the issue number)
- Commit format: `[conluz-XXX] Your commit message`
- Merge strategy: Squash and merge to main
- Direct pushes to `main` are not allowed

## Code Standards

- Code and comments must be in English
- **URL path parameter naming**: All REST API URL path segments that identify a resource MUST use the
  `{resourceId}` convention (e.g. `{supplyId}`, `{userId}`, `{plantId}`, `{communityId}`,
  `{sharingAgreementId}`). The bare `{id}` pattern is never used. The same name MUST be used
  consistently for the `@PathVariable` annotation value and the Java method parameter name. This
  ensures OpenAPI specs are self-documenting and eliminates ambiguity when multiple IDs appear in
  the same URL.
- All new code must have automated tests
- Architecture tests are enforced via ArchUnit (see `src/test/java/org/lucoenergia/conluz/architecture/`)
- When injecting beans, always use the interface. This also applies to integration tests
- When creating tests over services that has an interface, always use the name of the interface + "Test" for naming them
- **Never use `findAll().stream().findFirst()` in production code** to retrieve a single entity. This loads all rows into memory. Use a Spring Data derived query method that produces a `LIMIT 1` query instead — e.g., `findFirstBy()` or `findFirstByOrderByIdAsc()` in the JPA repository interface. This anti-pattern is only acceptable in test code where it avoids adding repository methods purely for test purposes.
- **JPA repositories and entities are internal infrastructure details and must never leak across layers.** Spring Data JPA repository interfaces (extending `JpaRepository`) and JPA entity classes (annotated with `@Entity`) may only be referenced within `infrastructure/` package tree. Repository implementation classes in `infrastructure/` are the sole layer where JPA/ORM types reside. Services and controllers must never receive or return JPA entities — entity mappers must convert between JPA entities and domain objects before crossing layer boundaries. Architecture tests (see `src/test/java/org/lucoenergia/conluz/architecture/JpaUsageArchTest.java`) enforce this via ArchUnit.
- **Entity associations never delete rows as a side effect.** No `@OneToMany`, `@OneToOne`, `@ManyToOne` or `@ManyToMany` may cascade `CascadeType.ALL` or `CascadeType.REMOVE`, or set `orphanRemoval = true`: deletions are decided by a service, behind its checks, and guarded by the foreign keys. Map the inverse side of an association (a parent's collection of children) only when production code reads it; a writer saves the child through its own repository with the parent set. The only exceptions are the supply's contract, distributor and Shelly details, listed with their reason in the allow-list of `src/test/java/org/lucoenergia/conluz/architecture/JpaCascadeArchTest.java`, which enforces this via ArchUnit (#438).
- **All `RepositoryDatabase` classes must be annotated with `@Transactional`.** Both read and write operations should declare intent explicitly: use `@Transactional(readOnly = true)` for read-only queries and `@Transactional` for write operations. This ensures consistent transaction boundaries across all database access. Architecture tests (see `src/test/java/org/lucoenergia/conluz/architecture/RepositoryTransactionalArchTest.java`) enforce this via ArchUnit.
- **`RepositoryDatabase` and `@Service` classes must not mix read-only and write operations.** A read-only transaction is cheaper than a writable one, so an operation that only reads must never run in a writable transaction just because it shares a class with operations that write. A class's transactional mode is declared once, at the class level: `@Transactional(readOnly = true)` on a class whose methods only read, or plain `@Transactional` on a class whose methods all write (a write method may read as part of its write). A class that has both kinds of operation — for example a `findOwner` or a `count` next to an `issue` — must be split by responsibility, following the existing `Get*`/`Create*`/`Update*`/`Delete*`/`Enable*`/`Disable*` naming convention (e.g. `GetSupplyService` vs `CreateSupplyService`, `GetSupplyRepositoryDatabase` vs `CreateSupplyRepositoryDatabase`): the reads go to the `Get*` class, annotated `readOnly = true`. A method-level `@Transactional` is only allowed when it configures something other than `readOnly` (e.g. `propagation`, `isolation`, `timeout`, `rollbackFor`) — an override whose only effect is toggling `readOnly` away from the class default (including a bare `@Transactional` used to flip back to writable) is not allowed. Architecture tests (see `RepositoryTransactionalArchTest.java` and `ServiceTransactionalArchTest.java`) enforce the annotation half of this rule via ArchUnit; whether a method in a writable class only reads cannot be detected from its annotations, so that half is checked in review.
- **Locks follow one order.** A flow takes only the locks it needs, and never one after a lock that comes later in
  this order: platform-admin set (an advisory lock, `LockPlatformAdminsRepository`), community row, user row,
  membership or platform-admin invitation row, token rows, plant row, supply row, their child rows. A flow that can
  remove an enabled platform admin takes the platform-admin set first; a writer of a row that references a supply or
  a plant locks it with `lockAsReferenced` (`FOR KEY SHARE`) before writing, and answers the parent's 404 when it is
  gone. A new lock gets a place in this order, recorded in ADR-0003 §11, and a test with `LockWaitTestSupport`.
- **`spring.jpa.open-in-view` is disabled.** No persistence context outlives a service call: whatever a response
  needs is loaded inside the repository's transaction (a fetch join, an entity graph, or mapping to the domain object
  there), never by reopening a session or adding a transaction to a controller. A controller test that is
  `@Transactional` keeps a session open through the request and hides a lazy load outside a transaction.
- **A class that uses JPA is named `*RepositoryDatabase`**, so the transaction rules above apply to it; the `Impl`
  suffix is not accepted for one (`JpaUsageArchTest`). An `*EntityMapper` is never `@Transactional` and is called only
  by a `*RepositoryDatabase` or another mapper, so it always runs in the transaction that loaded the entity
  (`EntityMapperTransactionArchTest`).
- **All authorization logic must live in the controller layer.** Access decisions are expressed via `@PreAuthorize` on controllers (delegating to the `@communityAccessGuard` bean); services and repositories must contain no access-control logic and must never call `CommunityAccessGuard` or throw `AccessDeniedException`. The only non-controller class allowed to reference `AccessDeniedException` is `ConluzAccessDeniedHandler` (the component that maps it to a 403 response). Architecture tests (see `src/test/java/org/lucoenergia/conluz/architecture/AuthorizationLocationArchTest.java`) enforce this via ArchUnit.
- **Access rules live in pure policies; guards are adapters over them.** The rules themselves are written once in `domain/admin/community/access/policy`, as classes that take the caller plus an already-resolved target (`null` meaning "the lookup found nothing") and return an `AccessDecision` — `NOT_VISIBLE`, `FORBIDDEN` or `ALLOWED`. A policy has no Spring annotations, no repository, no `AuthService`, and throws nothing; `CallerMemberships` is the single spelling of the caller's standing ("enabled community admin of X", "can see community X"). The `*AccessGuardImpl` classes in `infrastructure/admin/community/access` resolve the caller, load the target, call the policy, and translate: `NOT_VISIBLE` → the aggregate's `*NotFoundException` (404), `FORBIDDEN` → `false` (403), absent caller → `false` (401). **No access rule may be written outside `..access.policy..`** — the split exists so the same rule can be evaluated both in front of one request and over a page of already-loaded entities, where a repository call per item would be an N+1 and an exception would be the wrong answer shape. Enforced by `AccessPolicyPurityArchTest`.
- **Every `@PreAuthorize` is `isAuthenticated()` or exactly one `@communityAccessGuard.<method>(...)` call.** Composite expressions (`and`, `or`, `!`) and `hasRole(...)` are not permitted — platform-wide actions use the `PlatformAccessGuard` methods (`canCreateCommunity`, `canUpdateCommunity`, …), and self-service exclusions are absorbed into the guard method (`canRevokePlatformAdmin`, `canChangeMemberState`, `canChangeCommunityAdminState`). An endpoint's decision must have a single name so it can be reported to a client as a capability. Every handler method must carry one, apart from the `permitAll()` endpoints. Enforced by `PreAuthorizeShapeArchTest` and `PreAuthorizePresenceArchTest`.
- **Controllers must be thin: no domain logic and no calls to the repository layer.** A controller may only (1) enforce authorization via `@PreAuthorize`, (2) bind and validate the request (path variables, `@Valid @RequestBody`), (3) delegate to a single domain service call, and (4) map the service result to the HTTP response. All business logic — conditional dispatch/branching, precondition checks (e.g. "is Datadis enabled for this community?"), iteration, orchestration, and any repository access — must live in a service (`domain/**` interface with its `infrastructure/**` `*Impl`). Controllers must never inject or call a repository (`*Repository`, `RepositoryDatabase`, `*RepositoryInflux`) directly; they depend only on service interfaces. If a controller needs data or a guard condition, add a service method for it rather than reaching into a repository or embedding an `if` that encodes a business rule. The repository-access half of this rule is enforced via ArchUnit (see `src/test/java/org/lucoenergia/conluz/architecture/ControllerRepositoryAccessArchTest.java`).
- **Response schema annotations: every `*Response` field must declare required-ness, and nullable fields use `types`, never `nullable`.** Jackson's default null-inclusion in this app is `ALWAYS` (verified empirically on Jackson 3 and locked by `JsonBehaviourControllerTest` — no `spring.jackson.default-property-inclusion`, no `@JsonInclude`, no custom `ObjectMapper` bean), so every response field's JSON key is always present; declare every field in the class-level `@Schema(requiredProperties = {...})`, mirroring the convention `*Body` request DTOs already use. If a field's *value* can be `null`, additionally annotate it `@Schema(types = {"<T>", "null"})` (e.g. `types = {"string", "null"}`) — restate the base type explicitly, never `types = {"null"}` alone. **Never use `@Schema(nullable = true)`**: springdoc/swagger-core generates OpenAPI 3.1, under which `nullable` is silently dropped (verified — it never appears anywhere in the generated document, even on fields that carry it) with no compiler or runtime warning. A response DTO nesting a nullable `$ref` object additionally needs the `conluz-web` Orval `input.override.transformer` (rewrites `{$ref, type:[...,"null"]}` into `{anyOf:[{$ref},{type:"null"}]}`) to type correctly client-side — Orval otherwise silently drops nullability when a `$ref` sibling is present. Also never write a `@Schema(example = "...")` string that starts with a bare number/boolean/null token followed by whitespace or end-of-string (e.g. `"2024 winter distribution"`) — springdoc's Jackson-based example resolution renders it as that scalar, not the intended string (e.g. the number `2024`). Both conventions are enforced via ArchUnit (see `ResponseSchemaNullabilityArchTest.java` and `SchemaExampleArchTest.java`).
- **Entity references in responses are nested objects, not flat ids.** A reference from one entity to another (e.g. a plant's owning community) is serialised in responses as a nested object carrying at least an `id`, never as a flat `<entity>Id` scalar, so fields can be added to it additively later instead of requiring an incompatible flat-to-nested restructure. This applies to entity references only (not scalar attributes) and to responses only (request bodies keep flat identifiers); existing flat references are not retrofitted, since that retrofit would itself be the incompatible restructure this convention exists to avoid.
- **Action endpoints:** a `POST` that performs an action, rather than creating the resource its path names, ends in a present-tense verb (for example `…/memberships/register`, `…/memberships/{userId}/invite`, `…/admins/{userId}/disable`, `/api/v1/users/password/reset`).
- **A new endpoint needs a guard, an inventory entry and — if it acts on a resource — a capability.**
  The guard is one `@PreAuthorize` delegating to `@communityAccessGuard`; the entry maps that guard
  to the capability reporting it in `CapabilityInventory` (test code), or records why nothing
  reports it; the capability is a required boolean on the resource's `*CapabilitiesResponse`,
  assembled in `infrastructure/admin/community/access/capability` from the same policy the guard
  uses. A capability expresses **authorization only** — never the resource's state — and a listing
  must never assemble one with a query per item. `CapabilityCoverageArchTest` fails the build while
  a guard is unclassified, and `CapabilityGuardEquivalenceTest` fails if a capability and its guard
  disagree. Full reference and a checklist: [`docs/security/capability-inventory.md`](docs/security/capability-inventory.md).
- **Log a refusal at the level of what it means, not at ERROR.** ERROR, with the stack trace, is only for an
  unexpected failure: an unhandled exception, a 5xx. WARN, one line without a stack trace, is for a security
  refusal: authentication, authorization, a rejected token, throttling (401, 403, 429). INFO, one line without a
  stack trace, is for a refusal of the request's data or of a business rule: 400, 404, 409, 413, and the import and
  invitation refusals. `ErrorBuilder.build` applies this from the status, so a handler never picks a level itself; a
  refusal already logged where it happens (a failed login, a rejected token) is answered with
  `buildWithoutLogging`. The one documented exception is `IllegalArgumentException`: it still answers 400 but is
  logged at ERROR with the stack trace (`buildForBrokenInvariant`), because here it means a broken invariant, a
  programming error; a refusal of the request's data gets its own exception instead. No log line, response or
  exception message contains a personal ID, an email address, a phone number, a password or a token; below 500
  `ErrorBuilder` logs only the type of an exception, never its message.

## Security & Authorization Policy

This policy is MANDATORY. Every REST controller endpoint MUST enforce it via a `@PreAuthorize` clause (delegating to the `@communityAccessGuard` bean when community/object scope is required). **All authorization lives in the controller layer** — services and repositories must contain no access-control logic. See the full policy (roles, role privileges, enforcement rules, 401/403/404 error mapping, and 409 state conflicts) in [`docs/security/authorization-policy.md`](docs/security/authorization-policy.md).

Login and password change are throttled per account and per client address against password guessing: failed attempts are counted in memory, a slot is reserved before any password is checked, and an attempt over the limit is answered 429 with `Retry-After`. Any change to those endpoints, to how a password is verified, or to how the client address is resolved (`CONLUZ_TRUSTED_PROXIES`) must keep that behaviour. How it works, with flow diagrams: [`docs/security/authentication-throttling.md`](docs/security/authentication-throttling.md).

## GitHub CLI

`gh` is authenticated with a **read-only** credential and is available for reading. Use it whenever
it saves a guess: checking an issue number before referencing it, reading a pull request's review
comments, looking at why a workflow run failed, listing releases, labels or tags.

**Never perform a write.** That covers creating, editing, closing, commenting on, reviewing or
merging issues and pull requests; labels, releases and milestones; running, re-running or cancelling
workflows; changing repository or organisation settings; and any `gh api` call with a method other
than GET, GraphQL mutations included. `gh auth login`, `gh auth refresh`, `gh alias set` and
`gh extension install` are equally off limits — they are ways to change what the tool can do.

Writes fail because the credential has no write permission. A contributor may also block the
commands with `permissions.deny` rules in their own untracked `.claude/settings.local.json`; the
repository commits none. Do not work around either. If a command is refused, report it; do not look
for a spelling that gets through, and never propose changing the deny rules or the credential.

When a task appears to need a write — "open an issue for this", "comment on that PR", "merge it" —
produce the content and say exactly where it goes (repository, issue or PR number, and the label or
milestone if relevant), so a human can post it in one paste. Do not treat the restriction as a
blocker to report and stop at: the deliverable is the text, not the API call.

`git push` is likewise not yours to run. Commit locally, and leave pushing and opening pull requests
to a human.

### Referring to issues in code

When a comment, a suppression justification, a `TODO` or a test name refers to work, use an issue
number (`#412`) or its URL — never an epic's internal ordering ("epic PR 5"), a branch name, a
milestone or a date. Branches are deleted after merge and plans are not in the repository; an issue
number resolves years later from a fresh clone.

`gh issue list` and `gh issue view` are there precisely so the number can be checked rather than
invented. If the issue does not exist yet, ask for it: a temporary exemption with no issue behind it
is a permanent one.

### Never create a branch

**Do not run `git checkout -b`, `git branch`, `git switch -c` or `git worktree add`.** Branches are
created by a human, usually from the right remote base and often before the work is handed over.

Work on the branch that is already checked out. If the task needs a branch that is not there:
**stop and ask for it by name**, saying which base it should come from. Do not create it "to
unblock yourself" — that is the slowest option available, not the fastest.

The same staleness rule applies to reading git facts at all: establish them from `git fetch` plus
`git ls-remote` or `origin/<branch>`, never from a local branch ref that may not have moved in
weeks.

## PR description
Once every work finishes on a branch, generate a PR description in english and markdown format ready to be pasted in GitHub. Generate it in a file on /tmp folder and give me the full path to the file.

### Upgrade actions

Every PR description has an `## Upgrade actions` section (see `.github/pull_request_template.md`). It says
`None`, optionally followed by a short reason on the same line, or names the file of every upgrade-action entry
the PR adds under `docs/upgrade-actions/`, one per action. An upgrade action is a manual step an operator takes
when upgrading: a new, renamed, removed or newly mandatory environment variable, a data step that Liquibase does
not do, or a deployment-order constraint; a Liquibase migration that runs on startup is not one. The format of an
entry, how its version is derived from Git, constraints with `conluz-web`, and the guard action required when a
change breaks the current `conluz-web` releases are in [`docs/upgrade-actions/README.md`](docs/upgrade-actions/README.md).
Entries are never removed or renamed, and never hold operator-specific content.

The **Upgrade actions declared** check (`.github/workflows/pr-upgrade-actions.yml`) fails a PR whose section is
missing or empty, is `None` while the PR adds an entry, is not `None` while it adds none, or does not name an
entry it adds; it also fails a PR that removes or renames an entry, or adds or changes one that the validator
(`.github/scripts/upgrade-actions/validate.sh`) refuses. Editing the description re-runs it. A PR that adds an
entry gets the `breaking` label automatically (`pr-upgrade-actions-label.yml`). Dependabot PRs are exempt from
the check, because their descriptions are generated. A dependency bump that does need an operator step must
still declare it, and review is what catches one that does not.
