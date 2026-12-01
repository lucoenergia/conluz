package org.lucoenergia.conluz.infrastructure.shared.db.liquibase;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.applyRest;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.applyUpToChangeSet;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.freshDatabase;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.rollbackToChangeSet;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.seed;

/**
 * The changeset of supply status change corrections (#647): create_supply_status_change_corrections_table.
 */
class SupplyStatusChangeCorrectionsMigrationIntegrationTest {

    /** The last changeset before the one under test. */
    private static final String BOUNDARY_CHANGESET_ID = "create_supply_status_changes_table";
    private static final String TABLE_CHANGESET_ID = "create_supply_status_change_corrections_table";

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16")
            .withUsername("luz")
            .withPassword("blank");

    @BeforeAll
    static void startContainer() {
        POSTGRES.start();
    }

    @Test
    void theConstraintsHaveTheirExactDefinitions() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "applied")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            applyRest(connection);

            assertEquals("FOREIGN KEY (status_change_id) REFERENCES supply_status_changes(id) ON DELETE CASCADE",
                    constraintDefinition(connection, "supply_status_change_corrections_status_change_id_fk"));
            assertEquals("FOREIGN KEY (corrected_by) REFERENCES users(id) ON DELETE SET NULL",
                    constraintDefinition(connection, "supply_status_change_corrections_corrected_by_fk"));
            assertEquals("PRIMARY KEY (id)",
                    constraintDefinition(connection, "supply_status_change_corrections_id_pk"));
            assertEquals("CREATE INDEX supply_status_change_corrections_status_change_id_idx ON "
                    + "public.supply_status_change_corrections USING btree (status_change_id)", scalar(connection,
                    "SELECT indexdef FROM pg_indexes "
                            + "WHERE indexname = 'supply_status_change_corrections_status_change_id_idx'"));
            assertEquals("YES", nullable(connection, "corrected_by"));
            for (String column : new String[]{"status_change_id", "previous_effective_date", "new_effective_date",
                    "corrected_at"}) {
                assertEquals("NO", nullable(connection, column), column);
            }
            assertEquals("timestamp with time zone", dataType(connection, "corrected_at"));
            assertEquals("date", dataType(connection, "previous_effective_date"));
            assertEquals("date", dataType(connection, "new_effective_date"));
        }
    }

    @Test
    void deletingASupplyDeletesItsChangesAndTheirCorrections_andOnlyThem() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "cascade")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            applyRest(connection);
            UUID community = insertCommunity(connection);
            UUID user = insertUser(connection, "11111111H");
            UUID deleted = insertSupply(connection, community, user, "ES0000000000000000010F");
            UUID kept = insertSupply(connection, community, user, "ES0000000000000000020F");
            UUID deletedChange = insertChange(connection, deleted, user);
            insertCorrection(connection, deletedChange, user);
            insertCorrection(connection, deletedChange, user);
            UUID keptChange = insertChange(connection, kept, user);
            insertCorrection(connection, keptChange, user);

            seed(connection, "DELETE FROM supplies WHERE id = '" + deleted + "'");

            assertEquals("0", scalar(connection, "SELECT count(*) FROM supply_status_change_corrections "
                    + "WHERE status_change_id = '" + deletedChange + "'"));
            assertEquals("1", scalar(connection, "SELECT count(*) FROM supply_status_change_corrections "
                    + "WHERE status_change_id = '" + keptChange + "'"));
        }
    }

    @Test
    void deletingTheAuthorKeepsTheCorrections_withNoAuthor() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "set_null")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            applyRest(connection);
            UUID owner = insertUser(connection, "11111111H");
            UUID author = insertUser(connection, "22222222J");
            UUID supply = insertSupply(connection, insertCommunity(connection), owner, "ES0000000000000000010F");
            UUID change = insertChange(connection, supply, owner);
            UUID correction = insertCorrection(connection, change, author);
            UUID other = insertCorrection(connection, change, owner);

            seed(connection, "DELETE FROM users WHERE id = '" + author + "'");

            assertEquals("1", scalar(connection, "SELECT count(*) FROM supply_status_change_corrections "
                    + "WHERE id = '" + correction + "' AND corrected_by IS NULL"));
            assertEquals(owner.toString(), scalar(connection, "SELECT corrected_by FROM "
                    + "supply_status_change_corrections WHERE id = '" + other + "'"));
        }
    }

    @Test
    void halts_whenTheTableAlreadyExists_andAppliesNothing() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "halts_table")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            seed(connection, "CREATE TABLE supply_status_change_corrections (id UUID PRIMARY KEY)");
            commit(connection);

            Exception failure = assertThrows(Exception.class, () -> applyRest(connection));

            rollback(connection);
            assertTrue(messageChainContains(failure, "Cannot create supply_status_change_corrections"));
            assertFalse(changesetApplied(connection, TABLE_CHANGESET_ID));
            assertEquals("1", scalar(connection, "SELECT count(*) FROM information_schema.columns "
                    + "WHERE table_name = 'supply_status_change_corrections'"));
        }
    }

    @Test
    void rollingBack_dropsTheTable_andCanBeAppliedAgain() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "rollback")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            applyRest(connection);
            UUID user = insertUser(connection, "11111111H");
            UUID change = insertChange(connection, insertSupply(connection, insertCommunity(connection), user,
                    "ES0000000000000000010F"), user);
            insertCorrection(connection, change, user);
            commit(connection);

            rollbackToChangeSet(connection, BOUNDARY_CHANGESET_ID);

            assertEquals("0", scalar(connection, "SELECT count(*) FROM information_schema.tables "
                    + "WHERE table_name = 'supply_status_change_corrections'"));
            assertFalse(changesetApplied(connection, TABLE_CHANGESET_ID));
            assertEquals("1", scalar(connection, "SELECT count(*) FROM supply_status_changes"));

            applyRest(connection);

            assertTrue(changesetApplied(connection, TABLE_CHANGESET_ID));
            assertEquals("0", scalar(connection, "SELECT count(*) FROM supply_status_change_corrections"));
        }
    }

    // --- Helpers ---

    private static UUID insertCommunity(Connection connection) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO communities (id, name, code, enabled) VALUES (?, ?, ?, true)")) {
            statement.setObject(1, id);
            statement.setString(2, "Community " + id);
            statement.setString(3, "CODE-" + id);
            statement.executeUpdate();
        }
        return id;
    }

    private static UUID insertUser(Connection connection, String personalId) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO users (id, personal_id, full_name, enabled) VALUES (?, ?, 'Name', true)")) {
            statement.setObject(1, id);
            statement.setString(2, personalId);
            statement.executeUpdate();
        }
        return id;
    }

    private static UUID insertSupply(Connection connection, UUID communityId, UUID userId, String code)
            throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO supplies (id, code, user_id, address, enabled, community_id) "
                        + "VALUES (?, ?, ?, 'Address', true, ?)")) {
            statement.setObject(1, id);
            statement.setString(2, code);
            statement.setObject(3, userId);
            statement.setObject(4, communityId);
            statement.executeUpdate();
        }
        return id;
    }

    private static UUID insertChange(Connection connection, UUID supplyId, UUID changedBy) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO supply_status_changes (id, supply_id, enabled, effective_date, changed_by, changed_at) "
                        + "VALUES (?, ?, false, DATE '2026-07-01', ?, now())")) {
            statement.setObject(1, id);
            statement.setObject(2, supplyId);
            statement.setObject(3, changedBy);
            statement.executeUpdate();
        }
        return id;
    }

    private static UUID insertCorrection(Connection connection, UUID changeId, UUID correctedBy)
            throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO supply_status_change_corrections (id, status_change_id, previous_effective_date, "
                        + "new_effective_date, corrected_by, corrected_at) "
                        + "VALUES (?, ?, DATE '2026-07-01', DATE '2026-06-15', ?, now())")) {
            statement.setObject(1, id);
            statement.setObject(2, changeId);
            statement.setObject(3, correctedBy);
            statement.executeUpdate();
        }
        return id;
    }

    private static String dataType(Connection connection, String column) throws SQLException {
        return scalar(connection, "SELECT data_type FROM information_schema.columns "
                + "WHERE table_name = 'supply_status_change_corrections' AND column_name = '" + column + "'");
    }

    private static String deleteRule(Connection connection, String constraint) throws SQLException {
        return scalar(connection, "SELECT delete_rule FROM information_schema.referential_constraints "
                + "WHERE constraint_name = '" + constraint + "'");
    }

    private static String nullable(Connection connection, String column) throws SQLException {
        return scalar(connection, "SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_name = 'supply_status_change_corrections' AND column_name = '" + column + "'");
    }

    private static String constraintDefinition(Connection connection, String constraint) throws SQLException {
        return scalar(connection, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = '"
                + constraint + "'");
    }

    private static String scalar(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
            assertTrue(resultSet.next());
            return resultSet.getString(1);
        }
    }

    private static boolean changesetApplied(Connection connection, String changesetId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM databasechangelog WHERE id = ?")) {
            statement.setString(1, changesetId);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1) > 0;
            }
        }
    }

    private static void commit(Connection connection) throws SQLException {
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }

    private static void rollback(Connection connection) throws SQLException {
        if (!connection.getAutoCommit()) {
            connection.rollback();
        }
    }

    private static boolean messageChainContains(Throwable throwable, String text) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause.getMessage() != null && cause.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }
}
