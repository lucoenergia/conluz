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
     * Each of the supplies, with its current status and every change recorded for it: one row per change, ordered by
     * supply, effective date and the order the changes were recorded (SUP-014), and a single row with no change for a
     * supply that has none. Native, so the status is read from the database, never from the persistence context, and
     * is the one the transaction sees after any lock it has taken.
     */
    @Query(value = "SELECT s.id, s.enabled, c.id AS change_id, c.enabled AS change_enabled, c.effective_date, "
            + "c.changed_by, c.changed_at "
            + "FROM supplies s LEFT JOIN supply_status_changes c ON c.supply_id = s.id "
            + "WHERE s.id IN (:supplyIds) ORDER BY s.id, c.effective_date, c.recorded_sequence",
            nativeQuery = true)
    List<Object[]> findHistoriesBySupplyIdIn(@Param("supplyIds") Collection<UUID> supplyIds);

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
