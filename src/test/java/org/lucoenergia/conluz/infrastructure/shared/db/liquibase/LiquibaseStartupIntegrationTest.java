package org.lucoenergia.conluz.infrastructure.shared.db.liquibase;

import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The application migrates its own database when it starts: Spring Boot runs Liquibase over the whole changelog
 * before anything uses the database. Every other integration test would also fail without it, but only because a
 * table is missing; this one fails by name if the Liquibase integration is ever left out of the build or disabled,
 * or if it stops applying a changeset.
 */
class LiquibaseStartupIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void liquibaseRunsWhenTheApplicationStarts() {
        assertFalse(context.getBeansOfType(SpringLiquibase.class).isEmpty(),
                "The application context has no SpringLiquibase bean: Liquibase does not run on startup");
    }

    @Test
    void liquibaseSendsNoUsageDataToLiquibase() {
        assertThat(context.getBeansOfType(SpringLiquibase.class).values())
                .isNotEmpty()
                .allSatisfy(liquibase -> assertThat(liquibase.getAnalyticsEnabled()).isFalse());
    }

    @Test
    void everyChangesetOfTheChangelogIsAppliedOnStartup() throws Exception {
        Set<String> applied = new TreeSet<>(jdbcTemplate.queryForList(
                "SELECT id || ' by ' || author FROM databasechangelog", String.class));

        assertEquals(LiquibaseTestSupport.changeSetIdsAndAuthors(), applied);
    }
}
