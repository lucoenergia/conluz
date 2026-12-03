package org.lucoenergia.conluz.infrastructure.admin.user;

import org.lucoenergia.conluz.infrastructure.admin.community.ActiveMembershipJpql;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    Optional<UserEntity> findByPersonalId(String personalId);

    /**
     * Locks the user row until the end of the transaction. {@code NO KEY UPDATE} conflicts with itself, so
     * concurrent callers for the same user run one after another, but not with the {@code KEY SHARE} lock that
     * foreign key checks from other tables take. The one-time token store takes it too, before it writes a user's
     * tokens.
     *
     * @return the user's id, or empty if the user does not exist
     */
    @Query(value = "SELECT id FROM users WHERE id = :userId FOR NO KEY UPDATE", nativeQuery = true)
    Optional<UUID> lockById(@Param("userId") UUID userId);

    /**
     * {@code FOR KEY SHARE} is the lock PostgreSQL's foreign-key check takes on a referenced row: it conflicts only
     * with the {@code FOR UPDATE} a deletion takes, so it waits for a deletion and blocks one, and never blocks
     * {@link #lockById} or an update of the user.
     *
     * @return the user's id, or empty if the user does not exist
     */
    @Query(value = "SELECT id FROM users WHERE id = :userId FOR KEY SHARE", nativeQuery = true)
    Optional<UUID> lockAsReferencedById(@Param("userId") UUID userId);

    /**
     * Inserts an account without a password, without a number and without having to change its password,
     * unless the personal id is already taken. When a concurrent transaction is inserting the same personal id,
     * waits for it: if it commits, nothing is inserted.
     *
     * @return the id of the inserted account, or empty if the personal id was already taken
     */
    @Query(value = "INSERT INTO users (id, personal_id, number, password, full_name, address, phone_number, email, "
            + "enabled, is_platform_admin, must_change_password) "
            + "VALUES (:id, :personalId, NULL, NULL, :fullName, NULL, NULL, CAST(:email AS VARCHAR), true, false, false) "
            + "ON CONFLICT ON CONSTRAINT users_personal_id_uq DO NOTHING RETURNING id", nativeQuery = true)
    Optional<UUID> insertWithoutPasswordUnlessPersonalIdExists(@Param("id") UUID id,
                                                               @Param("personalId") String personalId,
                                                               @Param("fullName") String fullName,
                                                               @Param("email") String email);

    boolean existsByPersonalId(String personalId);

    /**
     * The values an audit attribution copies from the account (ACC-023).
     */
    @Query("SELECT u.fullName AS fullName, u.personalId AS personalId FROM users u WHERE u.id = :userId")
    Optional<AuditIdentityView> findAuditIdentityById(@Param("userId") UUID userId);

    interface AuditIdentityView {

        String getFullName();

        String getPersonalId();
    }

    long countByIsPlatformAdminTrueAndEnabledTrue();

    List<UserEntity> findAllByIsPlatformAdminTrueOrderByFullNameAscIdAsc();

    /**
     * The given user plus every user with an active membership in any of the given communities, in
     * one statement however many communities there are. A filter rather than a join, so each user
     * appears once and the given user sorts among the others. {@code communityIds} must not be empty:
     * {@code IN ()} is not valid SQL.
     */
    @Query("SELECT u FROM users u WHERE u.id = :selfId OR EXISTS (SELECT 1 FROM community_memberships m "
            + "WHERE m.user = u AND " + ActiveMembershipJpql.ACTIVE_MEMBERSHIP + " AND m.community.id IN :communityIds)")
    Page<UserEntity> findAllVisible(@Param("selfId") UUID selfId,
                                    @Param("communityIds") Collection<UUID> communityIds,
                                    Pageable pageable);

    Page<UserEntity> findByIdIn(Collection<UUID> ids, Pageable pageable);
}
