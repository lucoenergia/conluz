package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
}
