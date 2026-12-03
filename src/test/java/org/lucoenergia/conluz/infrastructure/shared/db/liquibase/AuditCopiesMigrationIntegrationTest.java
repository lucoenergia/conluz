package org.lucoenergia.conluz.infrastructure.shared.db.liquibase;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.applyUpToChangeSet;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.continueUpToChangeSet;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.freshDatabase;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.plantPowerColumnsAndValues;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.rollbackToChangeSet;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.seed;

/**
 * The changesets that add the audit copies (#663, ACC-023): one per table, from
 * add_audit_copies_to_supply_ownership_transfers to add_audit_copies_to_supply_status_change_corrections.
 */
class AuditCopiesMigrationIntegrationTest {

    /** The last changeset before the ones under test. */
    private static final String BOUNDARY_CHANGESET_ID = "create_supply_status_change_corrections_table";
    private static final String TRANSFERS_CHANGESET_ID = "add_audit_copies_to_supply_ownership_transfers";
    private static final String AGREEMENTS_CHANGESET_ID = "add_audit_copies_to_sharing_agreement";
    private static final String LAST_CHANGESET_ID = "add_audit_copies_to_supply_status_change_corrections";

    /** Every copy column the changesets add, by table. */
    private static final List<String[]> COPY_COLUMNS = List.of(
            new String[]{"supply_ownership_transfers", "previous_user", "new_user", "transferred_by"},
            new String[]{"sharing_agreement", "created_by", "updated_by"},
            new String[]{"sharing_agreement_file", "uploaded_by"},
            new String[]{"community_memberships", "invited_by"},
            new String[]{"platform_admin_invitation", "invited_by"},
            new String[]{"supply_status_changes", "changed_by"},
            new String[]{"supply_status_change_corrections", "corrected_by"});

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16")
            .withUsername("luz")
            .withPassword("blank");

    @BeforeAll
    static void startContainer() {
        POSTGRES.start();
    }

    @Test
    @DisplayName("ACC-023 fills each copy from the account the row references, and leaves it empty without one")
    void fillsTheCopiesOfTheRowsWrittenBefore() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "fill")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            Seeded rows = seedEveryAttribution(connection);

            continueUpToChangeSet(connection, LAST_CHANGESET_ID);

            assertCopy(connection, "supply_ownership_transfers", "previous_user", rows.transfer, ANA);
            assertCopy(connection, "supply_ownership_transfers", "new_user", rows.transfer, BEA);
            assertCopy(connection, "supply_ownership_transfers", "transferred_by", rows.transfer, ANA);
            assertCopy(connection, "supply_ownership_transfers", "previous_user", rows.ownerlessTransfer, null);
            assertCopy(connection, "supply_ownership_transfers", "new_user", rows.ownerlessTransfer, ANA);
            assertCopy(connection, "supply_ownership_transfers", "transferred_by", rows.ownerlessTransfer, BEA);
            assertCopy(connection, "sharing_agreement", "created_by", rows.agreement, ANA);
            assertCopy(connection, "sharing_agreement", "updated_by", rows.agreement, BEA);
            assertCopy(connection, "sharing_agreement", "created_by", rows.systemAgreement, null);
            assertCopy(connection, "sharing_agreement", "updated_by", rows.systemAgreement, null);
            assertCopy(connection, "sharing_agreement_file", "uploaded_by", rows.file, ANA);
            assertCopy(connection, "sharing_agreement_file", "uploaded_by", rows.uploaderlessFile, null);
            assertCopy(connection, "community_memberships", "invited_by", rows.invitedMembership, BEA);
            assertCopy(connection, "community_memberships", "invited_by", rows.uninvitedMembership, null);
            assertCopy(connection, "platform_admin_invitation", "invited_by", rows.invitation, ANA);
            assertCopy(connection, "platform_admin_invitation", "invited_by", rows.inviterlessInvitation, null);
            assertCopy(connection, "supply_status_changes", "changed_by", rows.change, ANA);
            assertCopy(connection, "supply_status_changes", "changed_by", rows.authorlessChange, null);
            assertCopy(connection, "supply_status_change_corrections", "corrected_by", rows.correction, BEA);
            assertCopy(connection, "supply_status_change_corrections", "corrected_by", rows.authorlessCorrection,
                    null);
        }
    }

    @Test
    @DisplayName("ACC-023 a transfer outlives the accounts it names, which keep their copy")
    void theTransferReferencesAreSetToNullOnDelete() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "set_null")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            Seeded rows = seedEveryAttribution(connection);
            continueUpToChangeSet(connection, LAST_CHANGESET_ID);

            for (String column : new String[]{"previous_user_id", "new_user_id", "transferred_by"}) {
                assertEquals("SET NULL", deleteRule(connection, "supply_ownership_transfers_" + column + "_fk"));
                assertEquals("YES", nullable(connection, "supply_ownership_transfers", column), column);
            }
            assertEquals("FOREIGN KEY (new_user_id) REFERENCES users(id) ON DELETE SET NULL",
                    constraintDefinition(connection, "supply_ownership_transfers_new_user_id_fk"));

            seed(connection, "DELETE FROM community_memberships");
            seed(connection, "DELETE FROM platform_admin_invitation");
            seed(connection, "UPDATE supplies SET user_id = NULL");
            seed(connection, "DELETE FROM users WHERE id IN ('" + rows.ana + "', '" + rows.bea + "')");

            assertEquals("1", scalar(connection, "SELECT count(*) FROM supply_ownership_transfers WHERE id = '"
                    + rows.transfer + "' AND previous_user_id IS NULL AND new_user_id IS NULL "
                    + "AND transferred_by IS NULL"));
            assertCopy(connection, "supply_ownership_transfers", "previous_user", rows.transfer, ANA);
            assertCopy(connection, "supply_ownership_transfers", "new_user", rows.transfer, BEA);
            assertCopy(connection, "supply_ownership_transfers", "transferred_by", rows.transfer, ANA);
        }
    }

    @Test
    void halts_whenACopyColumnAlreadyExists_andAppliesNothingOfThatTable() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "halts_column")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            seed(connection, "ALTER TABLE sharing_agreement ADD COLUMN updated_by_full_name VARCHAR(250)");
            connection.commit();

            Exception failure = assertThrows(Exception.class,
                    () -> continueUpToChangeSet(connection, LAST_CHANGESET_ID));

            assertTrue(fullMessage(failure).contains("Cannot add the audit copies to sharing_agreement"),
                    fullMessage(failure));
            assertTrue(changesetApplied(connection, TRANSFERS_CHANGESET_ID));
            assertFalse(changesetApplied(connection, AGREEMENTS_CHANGESET_ID));
            assertFalse(columnExists(connection, "sharing_agreement", "created_by_full_name"));
        }
    }

    @Test
    void rollingBack_dropsTheCopies_restoresTheConstraints_andCanBeAppliedAgain() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "rollback")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            seedEveryAttribution(connection);
            continueUpToChangeSet(connection, LAST_CHANGESET_ID);

            rollbackToChangeSet(connection, BOUNDARY_CHANGESET_ID);

            for (String[] table : COPY_COLUMNS) {
                for (String prefix : Arrays.copyOfRange(table, 1, table.length)) {
                    assertFalse(columnExists(connection, table[0], prefix + "_full_name"), prefix);
                    assertFalse(columnExists(connection, table[0], prefix + "_personal_id"), prefix);
                }
            }
            for (String column : new String[]{"previous_user_id", "new_user_id", "transferred_by"}) {
                assertEquals("NO ACTION", deleteRule(connection, "supply_ownership_transfers_" + column + "_fk"));
            }
            assertEquals("NO", nullable(connection, "supply_ownership_transfers", "new_user_id"));
            assertEquals("NO", nullable(connection, "supply_ownership_transfers", "transferred_by"));
            assertEquals("The owner after the transfer.", columnRemark(connection, "new_user_id"));

            continueUpToChangeSet(connection, LAST_CHANGESET_ID);

            assertTrue(changesetApplied(connection, LAST_CHANGESET_ID));
            assertTrue(columnExists(connection, "supply_ownership_transfers", "new_user_full_name"));
        }
    }

    @Test
    void rollingBack_halts_whenATransferNamesADeletedAccount() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "rollback_halts")) {
            applyUpToChangeSet(connection, BOUNDARY_CHANGESET_ID);
            Seeded rows = seedEveryAttribution(connection);
            continueUpToChangeSet(connection, LAST_CHANGESET_ID);
            seed(connection, "DELETE FROM community_memberships WHERE user_id = '" + rows.bea + "'");
            seed(connection, "UPDATE supplies SET user_id = NULL");
            seed(connection, "DELETE FROM users WHERE id = '" + rows.bea + "'");
            connection.commit();

            Exception failure = assertThrows(Exception.class,
                    () -> rollbackToChangeSet(connection, BOUNDARY_CHANGESET_ID));

            assertTrue(fullMessage(failure).contains(rows.transfer.toString()), fullMessage(failure));
            connection.rollback();
            assertTrue(changesetApplied(connection, TRANSFERS_CHANGESET_ID));
            assertTrue(columnExists(connection, "supply_ownership_transfers", "new_user_full_name"));
            assertEquals("SET NULL", deleteRule(connection, "supply_ownership_transfers_new_user_id_fk"));
        }
    }

    private static final Person ANA = new Person("Ana Uno", "11111111H");
    private static final Person BEA = new Person("Bea Dos", "22222222J");

    private record Person(String fullName, String personalId) {
    }

    private record Seeded(UUID ana, UUID bea, UUID transfer, UUID ownerlessTransfer, UUID agreement,
                          UUID systemAgreement, UUID file, UUID uploaderlessFile, UUID invitedMembership,
                          UUID uninvitedMembership, UUID invitation, UUID inviterlessInvitation, UUID change,
                          UUID authorlessChange, UUID correction, UUID authorlessCorrection) {
    }

    /**
     * One row of every attribution naming a person, and one naming none, written as the schema before the copies
     * allows.
     */
    private static Seeded seedEveryAttribution(Connection connection) throws SQLException {
        UUID ana = insert(connection, "INSERT INTO users (id, personal_id, full_name, enabled) VALUES (?, ?, ?, true)",
                ANA.personalId(), ANA.fullName());
        UUID bea = insert(connection, "INSERT INTO users (id, personal_id, full_name, enabled) VALUES (?, ?, ?, true)",
                BEA.personalId(), BEA.fullName());
        UUID community = insert(connection, "INSERT INTO communities (id, name, code, enabled) "
                + "VALUES (?, 'Community', 'COMMUNITY', true)");
        UUID supply = insert(connection, "INSERT INTO supplies (id, code, user_id, address, enabled, community_id) "
                + "VALUES (?, 'ES0000000000000000010F', ?, 'Address', true, ?)", bea, community);
        String[] power = plantPowerColumnsAndValues(connection, "10");
        UUID plant = insert(connection, "INSERT INTO plants (id, name, provider_code, address, inverter_provider, "
                + power[0] + ", supply_id) VALUES (?, 'Plant', 'code', 'Address', 'HUAWEI', " + power[1] + ", ?)",
                supply);

        UUID transfer = insert(connection, "INSERT INTO supply_ownership_transfers (id, supply_id, previous_user_id, "
                + "new_user_id, effective_date, history_included, transferred_by, transferred_at) "
                + "VALUES (?, ?, ?, ?, DATE '2026-01-01', true, ?, now())", supply, ana, bea, ana);
        UUID ownerlessTransfer = insert(connection, "INSERT INTO supply_ownership_transfers (id, supply_id, "
                + "previous_user_id, new_user_id, effective_date, history_included, transferred_by, transferred_at) "
                + "VALUES (?, ?, NULL, ?, DATE '2025-01-01', true, ?, now())", supply, ana, bea);

        UUID agreement = insert(connection, "INSERT INTO sharing_agreement (id, plant_id, name, status, created_at, "
                + "created_by, updated_at, updated_by) VALUES (?, ?, 'Agreement', 'DRAFT', now(), ?, now(), ?)",
                plant, ana, bea);
        UUID systemAgreement = insert(connection, "INSERT INTO sharing_agreement (id, plant_id, name, status, "
                + "created_at) VALUES (?, ?, 'System agreement', 'DRAFT', now())", plant);
        UUID file = insert(connection, "INSERT INTO sharing_agreement_file (id, sharing_agreement_id, filename, "
                + "content, content_hash, uploaded_at, uploaded_by) VALUES (?, ?, 'file.txt', '\\x00', 'hash', now(), ?)",
                agreement, ana);
        UUID uploaderlessFile = insert(connection, "INSERT INTO sharing_agreement_file (id, sharing_agreement_id, "
                + "filename, content, content_hash, uploaded_at) VALUES (?, ?, 'other.txt', '\\x00', 'hash2', now())",
                agreement);

        UUID invitedMembership = insert(connection, "INSERT INTO community_memberships (id, user_id, community_id, "
                + "role, enabled, full_name, invited_by, invited_at) "
                + "VALUES (?, ?, ?, 'COMMUNITY_MEMBER', true, 'Ana', ?, now())", ana, community, bea);
        UUID uninvitedMembership = insert(connection, "INSERT INTO community_memberships (id, user_id, community_id, "
                + "role, enabled, full_name) VALUES (?, ?, ?, 'COMMUNITY_ADMIN', true, 'Bea')", bea, community);

        UUID invitation = insert(connection, "INSERT INTO platform_admin_invitation (id, user_id, email, full_name, "
                + "invited_by, invited_at, confirmation_code_hash) "
                + "VALUES (?, ?, 'bea@example.org', 'Bea', ?, now(), '" + "f".repeat(64) + "')", bea, ana);
        UUID inviterlessInvitation = insert(connection, "INSERT INTO platform_admin_invitation (id, user_id, email, "
                + "full_name, invited_at, accepted_at, confirmation_code_hash) "
                + "VALUES (?, ?, 'ana@example.org', 'Ana', now(), now(), '" + "e".repeat(64) + "')", ana);

        UUID change = insert(connection, "INSERT INTO supply_status_changes (id, supply_id, enabled, effective_date, "
                + "changed_by, changed_at) VALUES (?, ?, false, DATE '2026-07-01', ?, now())", supply, ana);
        UUID authorlessChange = insert(connection, "INSERT INTO supply_status_changes (id, supply_id, enabled, "
                + "effective_date, changed_at) VALUES (?, ?, true, DATE '2026-08-01', now())", supply);
        UUID correction = insert(connection, "INSERT INTO supply_status_change_corrections (id, status_change_id, "
                + "previous_effective_date, new_effective_date, corrected_by, corrected_at) "
                + "VALUES (?, ?, DATE '2026-07-02', DATE '2026-07-01', ?, now())", change, bea);
        UUID authorlessCorrection = insert(connection, "INSERT INTO supply_status_change_corrections (id, "
                + "status_change_id, previous_effective_date, new_effective_date, corrected_at) "
                + "VALUES (?, ?, DATE '2026-08-02', DATE '2026-08-01', now())", authorlessChange);

        return new Seeded(ana, bea, transfer, ownerlessTransfer, agreement, systemAgreement, file, uploaderlessFile,
                invitedMembership, uninvitedMembership, invitation, inviterlessInvitation, change, authorlessChange,
                correction, authorlessCorrection);
    }

    private static void assertCopy(Connection connection, String table, String prefix, UUID rowId, Person expected)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT " + prefix + "_full_name, " + prefix
                + "_personal_id FROM " + table + " WHERE id = ?")) {
            statement.setObject(1, rowId);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next(), table + " " + rowId);
                if (expected == null) {
                    assertNull(resultSet.getString(1), table + "." + prefix);
                    assertNull(resultSet.getString(2), table + "." + prefix);
                } else {
                    assertEquals(expected.fullName(), resultSet.getString(1), table + "." + prefix);
                    assertEquals(expected.personalId(), resultSet.getString(2), table + "." + prefix);
                }
            }
        }
    }

    /**
     * Runs an {@code INSERT} whose first parameter is the new row's id, and returns that id.
     */
    private static UUID insert(Connection connection, String sql, Object... parameters) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 2, parameters[i]);
            }
            statement.executeUpdate();
        }
        return id;
    }

    private static String deleteRule(Connection connection, String constraint) throws SQLException {
        return scalar(connection, "SELECT delete_rule FROM information_schema.referential_constraints "
                + "WHERE constraint_name = '" + constraint + "'");
    }

    private static String nullable(Connection connection, String table, String column) throws SQLException {
        return scalar(connection, "SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_name = '" + table + "' AND column_name = '" + column + "'");
    }

    private static String constraintDefinition(Connection connection, String constraint) throws SQLException {
        return scalar(connection, "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = '"
                + constraint + "'");
    }

    private static String columnRemark(Connection connection, String column) throws SQLException {
        return scalar(connection, "SELECT col_description('supply_ownership_transfers'::regclass, attnum) "
                + "FROM pg_attribute WHERE attrelid = 'supply_ownership_transfers'::regclass AND attname = '"
                + column + "'");
    }

    private static boolean columnExists(Connection connection, String table, String column) throws SQLException {
        return !"0".equals(scalar(connection, "SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name = '" + table + "' AND column_name = '" + column + "'"));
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

    private static String fullMessage(Throwable failure) {
        StringBuilder message = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            message.append(cause.getMessage()).append(" | ");
        }
        return message.toString();
    }
}
