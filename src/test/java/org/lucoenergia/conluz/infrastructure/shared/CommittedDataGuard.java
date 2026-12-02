package org.lucoenergia.conluz.infrastructure.shared;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.lucoenergia.conluz.domain.admin.user.DefaultUserAdminMother;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Fails a test class that leaves committed data behind (AGENTS.md, "Removing committed test data").
 *
 * <p>Every test class of the same Gradle fork shares one PostgreSQL and one InfluxDB, and which classes share a fork
 * depends on the machine. A class that commits rows, or writes points, and does not remove them makes a later class
 * fail, here or only in CI. This guard counts, before and after each class, the rows of every PostgreSQL table and the
 * series of every InfluxDB measurement, and fails the class itself when a count changed, naming what it left.</p>
 *
 * <p>Two exceptions, both from AGENTS.md:</p>
 * <ul>
 *     <li>{@link #LEFT_IN_PLACE}: the users, memberships and communities the {@code loginAs*} helpers create are left
 *     in place, and a test isolates its rows in a community of its own;</li>
 *     <li>but the default platform admin, whose personal ID is fixed, must never be left committed: a later class that
 *     creates it fails with {@code UserAlreadyExistsException}. A non-transactional test creates a platform admin of
 *     its own and revokes it.</li>
 * </ul>
 */
public class CommittedDataGuard implements BeforeAllCallback, AfterAllCallback {

    /**
     * The tables a test class may leave grown: see the class comment.
     */
    static final Set<String> LEFT_IN_PLACE = Set.of("users", "community_memberships", "communities");

    static final String DEFAULT_PLATFORM_ADMIN = "default platform admin";

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(CommittedDataGuard.class);
    private static final String BEFORE = "before";

    @Override
    public void beforeAll(ExtensionContext context) {
        // Extension callbacks run before the class's @BeforeAll methods, which start the containers
        BaseIntegrationTest.setupOnce();
        context.getStore(NAMESPACE).put(BEFORE, snapshot(context));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void afterAll(ExtensionContext context) {
        Map<String, Long> before = (Map<String, Long>) context.getStore(NAMESPACE).get(BEFORE);
        if (before == null) {
            return;
        }
        List<String> leaks = leaks(before, snapshot(context));
        if (!leaks.isEmpty()) {
            fail(context.getRequiredTestClass().getName() + " left committed data behind: " + leaks + ". Remove what "
                    + "the class commits in an @AfterEach, through the domain delete ports, and its InfluxDB points "
                    + "through the fixtures' clear (AGENTS.md, \"Removing committed test data\").");
        }
    }

    /**
     * Every count that differs between the two snapshots, but those of {@link #LEFT_IN_PLACE}, as
     * {@code name: before -> after}, in name order.
     */
    static List<String> leaks(Map<String, Long> before, Map<String, Long> after) {
        Set<String> names = new TreeSet<>(before.keySet());
        names.addAll(after.keySet());
        List<String> leaks = new ArrayList<>();
        for (String name : names) {
            if (LEFT_IN_PLACE.contains(name)) {
                continue;
            }
            long was = before.getOrDefault(name, 0L);
            long is = after.getOrDefault(name, 0L);
            if (was != is) {
                leaks.add(name + ": " + was + " -> " + is);
            }
        }
        return leaks;
    }

    private static Map<String, Long> snapshot(ExtensionContext context) {
        ApplicationContext spring = SpringExtension.getApplicationContext(context);
        Map<String, Long> counts = new TreeMap<>();
        JdbcTemplate jdbc = spring.getBean(JdbcTemplate.class);
        String countEveryTable = jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE' "
                        + "AND table_name NOT LIKE 'databasechangelog%'", String.class).stream()
                .map(table -> "SELECT '" + table + "', count(*) FROM \"" + table + "\"")
                .collect(Collectors.joining(" UNION ALL "));
        jdbc.query(countEveryTable, row -> {
            counts.put(row.getString(1), row.getLong(2));
        });
        counts.put(DEFAULT_PLATFORM_ADMIN, jdbc.queryForObject("SELECT count(*) FROM users WHERE personal_id = ?",
                Long.class, DefaultUserAdminMother.PERSONAL_ID));
        try (InfluxDB influx = spring.getBean(InfluxDbConnectionManager.class).getConnection()) {
            QueryResult result = influx.query(new Query("SHOW SERIES EXACT CARDINALITY"));
            if (result.getResults() != null) {
                result.getResults().stream()
                        .filter(r -> r.getSeries() != null)
                        .flatMap(r -> r.getSeries().stream())
                        .forEach(series -> counts.put("influx " + series.getName(),
                                ((Number) series.getValues().get(0).get(0)).longValue()));
            }
        }
        return counts;
    }
}
