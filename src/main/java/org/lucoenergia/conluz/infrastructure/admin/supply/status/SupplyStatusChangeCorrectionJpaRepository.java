package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SupplyStatusChangeCorrectionJpaRepository
        extends JpaRepository<SupplyStatusChangeCorrectionEntity, UUID> {
}
