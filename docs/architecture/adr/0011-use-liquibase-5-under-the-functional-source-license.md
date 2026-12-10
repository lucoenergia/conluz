# ADR-0011 — Use Liquibase 5 under the Functional Source License

- **Status:** Accepted
- **Date:** 2026-12-10
- **Deciders:** Víctor Cañizares (product owner, tech lead)
- **Applies to:** `conluz`: the PostgreSQL schema migrations (`src/main/resources/db/liquibase/`), the Liquibase
  integration that runs them on startup, the migration tests built on `LiquibaseTestSupport`, and the Docker image
  that ships them

## Context

Conluz migrates its PostgreSQL schema with Liquibase. The changelog is
`src/main/resources/db/liquibase/db.changelog-main.xml`, with 118 changesets at the time of this decision. Spring
Boot runs it on every start (`spring.liquibase.change-log`), before anything uses the database, so an operator never
applies a migration by hand. The migration tests drive the same changelog through Liquibase's command API
(`LiquibaseTestSupport`), stopping at a given changeset to seed rows as they were at that point.

Until #679, `liquibase-core` was pinned to 4.28.0, the last version of the 4.x line the project had adopted.
Liquibase 4.x is licensed under Apache 2.0 but no longer receives fixes.

#679 moves the backend from Spring Boot 3.5, which no longer gets open-source fixes, to Spring Boot 4.2. Spring Boot
4.2 manages Liquibase 5.0.4, and its Liquibase integration (`spring-boot-liquibase`) is built and tested against the
5.x line.

Liquibase Community 5.x is licensed under the Functional Source License, version 1.1, with Apache 2.0 as the future
licence (FSL-1.1-ALv2), as the POM of `liquibase-core` 5.0.4 declares. Under the FSL, the source is available and the
software may be used, but not for a competing use. Each release converts to Apache 2.0 two years after it is made
available. The FSL is not an OSI-approved open-source licence.

Conluz is licensed under AGPL-3.0 and publishes a public Docker image that contains `liquibase-core`. Whether
shipping an FSL-licensed library inside an AGPL-3.0 distribution is acceptable is a legal question. It was not
settled when this decision was taken.

Two facts were checked when the change was made, on a database migrated by the released image (Liquibase 4.28.0):

- Liquibase 5 runs no changeset again, reports no checksum change, and leaves the structure of `DATABASECHANGELOG`
  and `DATABASECHANGELOGLOCK` unchanged.
- Liquibase 5 adds usage analytics that Liquibase 4.28 did not have. On every start it asks `config.liquibase.com`
  whether to send usage data, and sends it when told to.

## Decision

Use the Liquibase 5.x version that Spring Boot manages, through `spring-boot-starter-liquibase`, with no version pin.

- No existing changeset is changed. The changelog stays append-only, as `docs/db/migrations/liquibase-conventions.md`
  requires.
- Usage analytics are turned off (`spring.liquibase.analytics-enabled=false`), so the application contacts no
  Liquibase service. Liquibase 4.28 contacted none either.
- The Liquibase version follows Spring Boot's: it moves when Spring Boot is upgraded, and is never pinned below it.

## Alternatives considered

**Stay on Liquibase 4.x.** This keeps an Apache 2.0 dependency. It was rejected because 4.x no longer receives
fixes, so a vulnerability found in it would stay open. Pinning it also moves it away from the version Spring Boot
4.2's integration is built and tested against. That gap would grow with every Spring Boot upgrade.

**Move to Flyway.** Flyway's community edition is Apache 2.0 licensed. It was rejected for its cost:

- 118 changesets, several with backfills and rollbacks, would have to be rewritten or baselined;
- every installed database would need its migration history converted from `DATABASECHANGELOG`;
- the migration tests built on `LiquibaseTestSupport` would have to be rebuilt on another API.

That work buys only a licence change, with a new risk of breaking an upgrade path that works today. It stays the
option if the licence becomes a blocker (see Revisit if).

## Consequences

**Positive**

- Liquibase receives fixes again, at the version Spring Boot tests its integration with.
- Nothing changes for an operator: migrations still run on startup, and an existing database is taken over as it is.

**Negative**

- Conluz ships a component under a licence that is not OSI-approved. Until a legal review concludes otherwise, this
  is an open risk for the AGPL-3.0 distribution, and the release containing #679 depends on that review.
- Liquibase must stay a library of the application, used to migrate its own database. Conluz must never offer
  Liquibase's functionality as a product or service of its own, which would risk being a competing use under the
  FSL.
- `spring.liquibase.analytics-enabled=false` must not be removed. Without it, every start contacts a third-party
  service and may send it usage data.

**Operational**

- Going back to a release that uses Liquibase 4.28 after Liquibase 5 has run is supported only by restoring a backup
  taken before the upgrade. The check above found no change to the tracking tables, but Liquibase does not promise
  that a downgrade reads what a newer version wrote.

## Revisit if

- A legal review concludes that the FSL-1.1-ALv2 is incompatible with distributing Conluz under AGPL-3.0. Then move to
  Flyway, or to a Liquibase release that has converted to Apache 2.0, whichever the review allows.
- Liquibase changes the licence of a later 5.x or 6.x release, or the terms of its usage analytics.

## References

- #679
- `build.gradle` (`spring-boot-starter-liquibase`)
- `src/main/resources/application.properties` (`spring.liquibase.*`)
- `src/main/resources/db/liquibase/db.changelog-main.xml`
- `src/test/java/org/lucoenergia/conluz/infrastructure/shared/db/liquibase/LiquibaseStartupIntegrationTest.java`
- `src/test/java/org/lucoenergia/conluz/infrastructure/shared/db/liquibase/LiquibaseTestSupport.java`
- `docs/db/migrations/liquibase-conventions.md`
