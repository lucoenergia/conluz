package org.lucoenergia.conluz.infrastructure.shared.db.liquibase;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.applyRest;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.freshDatabase;
import static org.lucoenergia.conluz.infrastructure.shared.db.liquibase.LiquibaseTestSupport.seed;

/**
 * Every foreign key to {@code users} is either an access reference, which keeps an account from being deleted while it
 * exists or goes with the account, or an audit attribution, which outlives the account with its own copy of who it
 * was (ACC-023, ADR-0009 §8). A new foreign key to {@code users} fails this test until it is added to one of the two
 * lists; an attribution is added with its copy columns, {@code <attribution>_full_name} and
 * {@code <attribution>_personal_id}, and {@code ON DELETE SET NULL}.
 */
class ForeignKeysToUsersIntegrationTest {

    /**
     * The references that decide whether an account can be deleted (MEM-040), or that go with it.
     */
    private static final Set<String> ACCESS_REFERENCES = Set.of(
            "community_memberships.user_id",
            "supplies.user_id",
            "one_time_token.user_id",
            "platform_admin_invitation.user_id");

    /**
     * The audit attributions, each with the prefix of its copy columns.
     */
    private static final Map<String, String> AUDIT_ATTRIBUTIONS = Map.of(
            "supply_ownership_transfers.previous_user_id", "previous_user",
            "supply_ownership_transfers.new_user_id", "new_user",
            "supply_ownership_transfers.transferred_by", "transferred_by",
            "sharing_agreement.created_by", "created_by",
            "sharing_agreement.updated_by", "updated_by",
            "sharing_agreement_file.uploaded_by", "uploaded_by",
            "community_memberships.invited_by", "invited_by",
            "platform_admin_invitation.invited_by", "invited_by",
            "supply_status_changes.changed_by", "changed_by",
            "supply_status_change_corrections.corrected_by", "corrected_by");

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16")
            .withUsername("luz")
            .withPassword("blank");

    @BeforeAll
    static void startContainer() {
        POSTGRES.start();
    }

    @Test
    @DisplayName("ACC-023 every foreign key to users is an access reference or an attribution with its copies")
    void everyForeignKeyToUsersIsClassified() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "schema")) {
            applyRest(connection);

            assertEquals(List.of(), violations(connection));
            Set<String> expected = new TreeSet<>(ACCESS_REFERENCES);
            expected.addAll(AUDIT_ATTRIBUTIONS.keySet());
            assertEquals(expected, new TreeSet<>(foreignKeysToUsers(connection).keySet()),
                    "a listed foreign key no longer exists: remove it from its list");
        }
    }

    @Test
    @DisplayName("ACC-023 an unlisted foreign key to users is reported")
    void anUnlistedForeignKeyIsReported() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "unlisted")) {
            applyRest(connection);
            seed(connection, "CREATE TABLE scratch_notes (id UUID PRIMARY KEY, "
                    + "written_by UUID CONSTRAINT scratch_notes_written_by_fk REFERENCES users(id) ON DELETE SET NULL, "
                    + "written_by_full_name VARCHAR(250), written_by_personal_id VARCHAR(250))");

            assertEquals(List.of("scratch_notes.written_by is neither an access reference nor an audit attribution"),
                    violations(connection));
        }
    }

    @Test
    @DisplayName("ACC-023 an attribution without ON DELETE SET NULL or without its copies is reported")
    void anAttributionThatBreaksTheRuleIsReported() throws Exception {
        try (Connection connection = freshDatabase(POSTGRES, "broken")) {
            applyRest(connection);
            seed(connection, "ALTER TABLE supply_status_changes DROP CONSTRAINT supply_status_changes_changed_by_fk");
            seed(connection, "ALTER TABLE supply_status_changes ADD CONSTRAINT supply_status_changes_changed_by_fk "
                    + "FOREIGN KEY (changed_by) REFERENCES users(id)");
            seed(connection, "ALTER TABLE sharing_agreement_file DROP COLUMN uploaded_by_personal_id");

            assertEquals(List.of(
                    "sharing_agreement_file.uploaded_by has no column uploaded_by_personal_id",
                    "supply_status_changes.changed_by is not ON DELETE SET NULL"), violations(connection));
        }
    }

    private static List<String> violations(Connection connection) throws SQLException {
        List<String> violations = new ArrayList<>();
        for (Map.Entry<String, String> foreignKey : foreignKeysToUsers(connection).entrySet()) {
            String reference = foreignKey.getKey();
            if (ACCESS_REFERENCES.contains(reference)) {
                continue;
            }
            String prefix = AUDIT_ATTRIBUTIONS.get(reference);
            if (prefix == null) {
                violations.add(reference + " is neither an access reference nor an audit attribution");
                continue;
            }
            String table = reference.substring(0, reference.indexOf('.'));
            for (String copy : List.of(prefix + "_full_name", prefix + "_personal_id")) {
                if (!columnExists(connection, table, copy)) {
                    violations.add(reference + " has no column " + copy);
                }
            }
            if (!"n".equals(foreignKey.getValue())) {
                violations.add(reference + " is not ON DELETE SET NULL");
            }
        }
        return violations;
    }

    /**
     * @return each foreign key to {@code users} as {@code table.column}, sorted, with its {@code confdeltype}
     *         ({@code n} for SET NULL)
     */
    private static Map<String, String> foreignKeysToUsers(Connection connection) throws SQLException {
        Map<String, String> foreignKeys = new TreeMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT c.conrelid::regclass::text, a.attname, c.confdeltype "
                        + "FROM pg_constraint c "
                        + "JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = ANY (c.conkey) "
                        + "WHERE c.contype = 'f' AND c.confrelid = 'users'::regclass");
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                foreignKeys.put(resultSet.getString(1) + "." + resultSet.getString(2), resultSet.getString(3));
            }
        }
        return foreignKeys;
    }

    private static boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM information_schema.columns WHERE table_name = ? AND column_name = ?")) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1) > 0;
            }
        }
    }
}
