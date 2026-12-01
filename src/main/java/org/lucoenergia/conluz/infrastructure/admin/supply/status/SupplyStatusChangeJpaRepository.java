package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SupplyStatusChangeJpaRepository extends JpaRepository<SupplyStatusChangeEntity, UUID> {

    /**
     * The supply's changes, newest first. Changes with the same effective date are ordered by the order they were
     * recorded (SUP-014).
     */
    @Query("SELECT c FROM supply_status_changes c WHERE c.supplyId = :supplyId "
            + "ORDER BY c.effectiveDate DESC, c.recordedSequence DESC")
    List<SupplyStatusChangeEntity> findLatestBySupplyId(@Param("supplyId") UUID supplyId, Pageable pageable);

    /**
     * The supply id and the effective date of the last change of each of the supplies that have one.
     */
    @Query(value = "SELECT DISTINCT ON (supply_id) supply_id, effective_date FROM supply_status_changes "
            + "WHERE supply_id IN (:supplyIds) ORDER BY supply_id, effective_date DESC, recorded_sequence DESC",
            nativeQuery = true)
    List<Object[]> findCurrentEffectiveDatesBySupplyIdIn(@Param("supplyIds") Collection<UUID> supplyIds);

    /**
     * The only update of a status change: the correction of its effective date (SUP-015). The entity is immutable, so
     * no save writes it. A bulk update, so it reaches the database when it is called; {@code flushAutomatically}
     * writes anything already pending first, and {@code clearAutomatically} then drops the change loaded with its
     * previous date from the persistence context.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE supply_status_changes SET effective_date = :effectiveDate WHERE id = :changeId",
            nativeQuery = true)
    int updateEffectiveDate(@Param("changeId") UUID changeId, @Param("effectiveDate") LocalDate effectiveDate);
}
