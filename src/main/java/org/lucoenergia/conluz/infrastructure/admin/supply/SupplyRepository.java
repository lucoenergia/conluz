package org.lucoenergia.conluz.infrastructure.admin.supply;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.*;

public interface SupplyRepository extends JpaRepository<SupplyEntity, UUID>, JpaSpecificationExecutor<SupplyEntity> {

    /*
     * The graph repeated on every finder below is everything SupplyEntityMapper dereferences.
     * Without it each finder returns proxies and the mapper resolves them one row at a time, which
     * is an N+1 on every supply listing. Every path is to-one, so fetch-joining them stays
     * compatible with Pageable: the database still does the paging, unlike a collection join.
     * `plants` is deliberately absent -- it is a @OneToMany, and the mapper never reads it. The list
     * is spelled out at each site because an annotation's attributePaths must be a constant
     * expression, so it cannot be shared through a field.
     */

    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    @Override
    Optional<SupplyEntity> findById(UUID id);

    /**
     * The associations {@code SupplyEntityMapper} traverses for every supply it maps. Without them a
     * query returning N supplies costs a further query per supply -- a cost the scheduled jobs that
     * iterate every supply pay in full. All five are to-one, so fetching them cannot multiply rows
     * and stays compatible with pagination.
     * <p>
     * Binds the aliases {@code c} (community) and {@code u} (user) for use in the where clause.
     */
    String MAPPED_ASSOCIATIONS = "LEFT JOIN FETCH s.community c LEFT JOIN FETCH s.user u " +
            "LEFT JOIN FETCH s.shelly LEFT JOIN FETCH s.distributor LEFT JOIN FETCH s.contract";

    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    Optional<SupplyEntity> findByCode(String code);

    /**
     * One row per supply that has the code {@code root}, or a code matching {@code pattern}, or the Shelly prefix
     * {@code prefix}: whether its code matches, and whether its prefix does. A null prefix matches no supply.
     */
    @Query("SELECT CASE WHEN UPPER(s.code) = :root OR UPPER(s.code) LIKE :pattern ESCAPE '\\' THEN true ELSE false END, "
            + "CASE WHEN sh.mqttPrefix = :prefix THEN true ELSE false END "
            + "FROM supplies s LEFT JOIN s.shelly sh "
            + "WHERE UPPER(s.code) = :root OR UPPER(s.code) LIKE :pattern ESCAPE '\\' OR sh.mqttPrefix = :prefix")
    List<Object[]> findCodeAndPrefixMatches(@Param("root") String root, @Param("pattern") String pattern,
                                            @Param("prefix") String prefix);

    @Query("SELECT DISTINCT s.community.id FROM supplies s WHERE UPPER(s.code) IN :codes")
    Set<UUID> findCommunityIdsByUpperCaseCodeIn(@Param("codes") Collection<String> codes);

    @Query("SELECT DISTINCT s.community.id FROM supplies s WHERE UPPER(s.code) IN :codes AND s.id <> :excludedId")
    Set<UUID> findCommunityIdsByUpperCaseCodeInExcluding(@Param("codes") Collection<String> codes,
                                                         @Param("excludedId") UUID excludedId);

    boolean existsByUserId(UUID userId);

    /**
     * The supplies a member owns in a community, enabled or not: the rule that keeps their membership there (MEM-029).
     * Shared by {@link #existsOwnedInCommunity} and {@link #findOwnerIdsInCommunity}, so that the check of one
     * membership and the state reported on a whole roster (MEM-042) cannot differ.
     */
    String OWNED_IN_COMMUNITY = "FROM supplies s WHERE s.community.id = :communityId AND s.user IS NOT NULL";

    @Query("SELECT COUNT(s) > 0 " + OWNED_IN_COMMUNITY + " AND s.user.id = :userId")
    boolean existsOwnedInCommunity(@Param("userId") UUID userId, @Param("communityId") UUID communityId);

    @Query("SELECT DISTINCT s.user.id " + OWNED_IN_COMMUNITY)
    Set<UUID> findOwnerIdsInCommunity(@Param("communityId") UUID communityId);

    @Query(value = "SELECT id FROM supplies WHERE id = :supplyId FOR UPDATE", nativeQuery = true)
    Optional<UUID> lockById(@Param("supplyId") UUID supplyId);

    /**
     * {@code FOR KEY SHARE} is the lock PostgreSQL's foreign-key check takes on a referenced row: it conflicts only
     * with the {@code FOR UPDATE} of {@link #lockById}, so it waits for a deletion and blocks one, and never blocks an
     * update of the supply.
     */
    @Query(value = "SELECT id FROM supplies WHERE id = :supplyId FOR KEY SHARE", nativeQuery = true)
    Optional<UUID> lockAsReferencedById(@Param("supplyId") UUID supplyId);

    /**
     * The {@code FOR KEY SHARE} of {@link #lockAsReferencedById} on several supplies in one statement. PostgreSQL locks
     * the rows after sorting them, so they are locked in ascending order of their ids, which for a {@code uuid} is the
     * order of their text.
     */
    @Query(value = "SELECT id FROM supplies WHERE id IN (:supplyIds) ORDER BY id FOR KEY SHARE", nativeQuery = true)
    List<UUID> lockAllAsReferencedByIdIn(@Param("supplyIds") Collection<UUID> supplyIds);

    /**
     * The only write of a supply's owner: {@code SupplyEntity.user} is not updatable, so no save of the entity writes
     * it (#585). A bulk update, so it reaches the database when it is called; {@code flushAutomatically} writes anything
     * already pending first, and {@code clearAutomatically} then drops the supply loaded with its previous owner from
     * the persistence context.
     *
     * @return the number of supplies updated: 1, or 0 if there is no such supply
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE supplies SET user_id = :userId WHERE id = :supplyId", nativeQuery = true)
    int updateOwner(@Param("supplyId") UUID supplyId, @Param("userId") UUID userId);

    /**
     * The only write of a supply's status: {@code SupplyEntity.enabled} is not updatable, so no save of the entity
     * writes it (#647). A bulk update, so it reaches the database when it is called; {@code flushAutomatically} writes
     * anything already pending first, and {@code clearAutomatically} then drops the supply loaded with its previous
     * status from the persistence context.
     *
     * @return the number of supplies updated: 1, or 0 if there is no such supply
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE supplies SET enabled = :enabled WHERE id = :supplyId", nativeQuery = true)
    int updateEnabled(@Param("supplyId") UUID supplyId, @Param("enabled") boolean enabled);

    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    List<SupplyEntity> findByUserId(UUID userId);

    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    List<SupplyEntity> findByCommunityId(UUID communityId);

    /**
     * Every supply (paginated), with the mapped associations fetched.
     * <p>
     * The count query deliberately omits the fetch joins: Spring Data cannot derive a count from a
     * {@code JOIN FETCH} query.
     */
    @Query(value = "SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS,
            countQuery = "SELECT COUNT(s) FROM supplies s")
    Page<SupplyEntity> findAllWithAssociations(Pageable pageable);

    /**
     * Supplies belonging to the given community (paginated), with the mapped associations fetched.
     */
    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    Page<SupplyEntity> findByCommunityId(UUID communityId, Pageable pageable);

    /**
     * Supplies owned by the given user, with the mapped associations fetched.
     */
    @Query("SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE u.id = :userId")
    List<SupplyEntity> findByUserIdWithAssociations(@Param("userId") UUID userId);

    /**
     * Supplies owned by the given user within the given community (paginated), with the mapped
     * associations fetched.
     */
    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    Page<SupplyEntity> findByUserIdAndCommunityId(UUID userId, UUID communityId, Pageable pageable);

    /**
     * Supplies belonging to the given community, with the mapped associations fetched.
     */
    @Query("SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE c.id = :communityId")
    List<SupplyEntity> findByCommunityIdWithAssociations(@Param("communityId") UUID communityId);

    /**
     * Supplies owned by the given user within the given community, with the mapped associations
     * fetched.
     */
    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    List<SupplyEntity> findByUserIdAndCommunityId(UUID userId, UUID communityId);

    @Query(value = "SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE c.id = :communityId",
            countQuery = "SELECT COUNT(s) FROM supplies s WHERE s.community.id = :communityId")
    Page<SupplyEntity> findByCommunityIdWithAssociations(@Param("communityId") UUID communityId, Pageable pageable);

    /**
     * Supplies owned by the given user within the given community, with the mapped associations
     * fetched.
     */
    @Query("SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE u.id = :userId AND c.id = :communityId")
    List<SupplyEntity> findByUserIdAndCommunityIdWithAssociations(@Param("userId") UUID userId,
                                                                  @Param("communityId") UUID communityId);

    /**
     * Supplies owned by the given user within any of the given communities, with the mapped
     * associations fetched. One statement however many communities there are. {@code communityIds}
     * must not be empty: {@code IN ()} is not valid SQL.
     */
    @Query("SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE u.id = :userId AND c.id IN :communityIds")
    List<SupplyEntity> findByUserIdAndCommunityIdInWithAssociations(@Param("userId") UUID userId,
                                                                    @Param("communityIds") Collection<UUID> communityIds);

    /**
     * Supplies owned by the given user within the given community (paginated), with the mapped
     * associations fetched.
     */
    @Query(value = "SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE u.id = :userId AND c.id = :communityId",
            countQuery = "SELECT COUNT(s) FROM supplies s WHERE s.user.id = :userId AND s.community.id = :communityId")
    Page<SupplyEntity> findByUserIdAndCommunityIdWithAssociations(@Param("userId") UUID userId,
                                                                  @Param("communityId") UUID communityId,
                                                                  Pageable pageable);

    /**
     * Supplies with any of the given ids, with the mapped associations fetched.
     */
    @Query("SELECT s FROM supplies s " + MAPPED_ASSOCIATIONS + " WHERE s.id IN :ids")
    List<SupplyEntity> findByIdInWithAssociations(@Param("ids") Collection<UUID> ids);

    /**
     * Supplies owned by the given user OR belonging to any of the given communities.
     * An empty {@code communityIds} collection effectively restricts the result to owned supplies.
     */
    @EntityGraph(attributePaths = {"user", "community", "contract", "distributor", "shelly"})
    @Query("SELECT s FROM supplies s WHERE s.user.id = :ownerId OR s.community.id IN :communityIds")
    Page<SupplyEntity> findByOwnerOrCommunityIdIn(@Param("ownerId") UUID ownerId,
                                                  @Param("communityIds") Collection<UUID> communityIds,
                                                  Pageable pageable);

    @Query("SELECT s.community.id, COUNT(s) FROM supplies s WHERE s.community.id IN :ids GROUP BY s.community.id")
    List<Object[]> countSuppliesByCommunityIds(@Param("ids") Set<UUID> ids);
}
