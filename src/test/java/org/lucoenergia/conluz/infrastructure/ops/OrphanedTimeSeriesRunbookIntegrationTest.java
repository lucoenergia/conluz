package org.lucoenergia.conluz.infrastructure.ops;

import org.influxdb.InfluxDB;
import org.influxdb.dto.Query;
import org.influxdb.dto.QueryResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.CommunityRole;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.community.membership.CreateMembershipRepository;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.admin.supply.delete.DeleteSupplyRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.supply.delete.purge.SupplyTimeSeriesInfluxFixture;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.lucoenergia.conluz.infrastructure.shared.db.influxdb.InfluxDbConnectionManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the statements of {@code docs/ops/orphaned-time-series.md} as the document writes them, each read from the
 * block that follows its {@code <!-- runbook:… -->} marker, so the runbook cannot drift from the schema or from the
 * purge. The shared databases hold other tests' values too, so the listings are checked against the values this test
 * wrote.
 */
class OrphanedTimeSeriesRunbookIntegrationTest extends BaseIntegrationTest {

    private static final Path RUNBOOK = Path.of("docs/ops/orphaned-time-series.md");
    private static final String VALUES_PLACEHOLDER = "('<tag value>'), ('<tag value>')";

    @Autowired
    private InfluxDbConnectionManager influxDbConnectionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private SupplyTimeSeriesInfluxFixture series;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;
    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateMembershipRepository createMembershipRepository;
    @Autowired
    private CreateSupplyService createSupplyService;
    @Autowired
    private DeleteSupplyRepository deleteSupplyRepository;

    private Supply supply;

    @AfterEach
    void removeWhatTheTestCommitted() {
        if (supply != null) {
            deleteSupplyRepository.delete(SupplyId.of(supply.getId()));
        }
        series.clearAll();
    }

    @Test
    @DisplayName("SUP-022 the runbook lists exactly the orphaned cups value and the orphaned prefix, and its purge "
            + "removes them and nothing else")
    void theRunbookFindsAndPurgesTheOrphans() {
        supply = newSupply();
        String root = supply.getCode().substring(0, 20);
        String prefix = supply.getShelly().getMqttPrefix();
        String orphanCups = SupplyMother.randomCups();
        String orphanPrefix = "shelly-" + UUID.randomUUID();
        Set<String> cupsWritten = Set.of(supply.getCode(), root, root + "1P", root.toLowerCase(), orphanCups);
        Set<String> prefixesWritten = Set.of(prefix, orphanPrefix);
        cupsWritten.forEach(series::writeCupsEverywhere);
        prefixesWritten.forEach(series::writePrefixEverywhere);

        Set<String> listedCups = influxValues(block("list-cups-tag-values"));
        Set<String> listedPrefixes = influxValues(block("list-prefix-tag-values"));
        assertTrue(listedCups.containsAll(cupsWritten), listedCups::toString);
        assertTrue(listedPrefixes.containsAll(prefixesWritten), listedPrefixes::toString);

        assertEquals(List.of(orphanCups), orphans("orphaned-cups", cupsWritten));
        assertEquals(List.of(orphanPrefix), orphans("orphaned-prefixes", prefixesWritten));

        runInflux(block("purge-cups").replace("<ROOT>", orphanCups.substring(0, 20)));
        runInflux(block("purge-prefix").replace("<PREFIX>", orphanPrefix.replace("'", "\\'")));

        Set<String> cupsLeft = influxValues(block("list-cups-tag-values"));
        Set<String> prefixesLeft = influxValues(block("list-prefix-tag-values"));
        assertTrue(!cupsLeft.contains(orphanCups) && cupsLeft.containsAll(Set.of(supply.getCode(), root, root + "1P",
                root.toLowerCase())), cupsLeft::toString);
        assertTrue(!prefixesLeft.contains(orphanPrefix) && prefixesLeft.contains(prefix), prefixesLeft::toString);
        assertEquals(List.of(), orphans("orphaned-cups", intersection(cupsLeft, cupsWritten)));
        assertEquals(List.of(), orphans("orphaned-prefixes", intersection(prefixesLeft, prefixesWritten)));
    }

    private List<String> orphans(String marker, Set<String> values) {
        String list = values.stream()
                .map(value -> "('" + value.replace("'", "''") + "')")
                .collect(Collectors.joining(", "));
        String sql = block(marker);
        assertTrue(sql.contains(VALUES_PLACEHOLDER), marker);
        return jdbcTemplate.queryForList(sql.replace(VALUES_PLACEHOLDER, list), String.class);
    }

    private Set<String> influxValues(String statement) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            QueryResult result = connection.query(new Query(statement));
            assertTrue(!result.hasError() && result.getResults().stream().noneMatch(QueryResult.Result::hasError),
                    statement);
            Set<String> values = new HashSet<>();
            result.getResults().stream()
                    .filter(r -> r.getSeries() != null)
                    .flatMap(r -> r.getSeries().stream())
                    .flatMap(s -> s.getValues().stream())
                    .forEach(row -> values.add((String) row.get(1)));
            return values;
        }
    }

    private void runInflux(String statements) {
        try (InfluxDB connection = influxDbConnectionManager.getConnection()) {
            for (String statement : statements.lines().filter(line -> !line.isBlank()).toList()) {
                QueryResult result = connection.query(new Query(statement));
                assertTrue(!result.hasError()
                        && result.getResults().stream().noneMatch(QueryResult.Result::hasError), statement);
            }
        }
    }

    /**
     * The content of the fenced block that follows {@code <!-- runbook:marker -->}.
     */
    private static String block(String marker) {
        String document;
        try {
            document = Files.readString(RUNBOOK);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        String tag = "<!-- runbook:" + marker + " -->";
        int at = document.indexOf(tag);
        assertTrue(at >= 0, () -> "No block " + tag);
        int start = document.indexOf('\n', document.indexOf("```", at)) + 1;
        int end = document.indexOf("```", start);
        return document.substring(start, end).strip();
    }

    private static Set<String> intersection(Set<String> a, Set<String> b) {
        Set<String> both = new HashSet<>(a);
        both.retainAll(b);
        return both;
    }

    private Supply newSupply() {
        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User owner = UserMother.randomUser();
        owner.enable();
        createUserRepository.create(owner);
        createMembershipRepository.create(community.getId(), owner.getId(), CommunityRole.COMMUNITY_MEMBER);
        return createSupplyService.create(SupplyMother.random(owner).build(), UserPersonalId.of(owner.getPersonalId()),
                community.getId());
    }
}
