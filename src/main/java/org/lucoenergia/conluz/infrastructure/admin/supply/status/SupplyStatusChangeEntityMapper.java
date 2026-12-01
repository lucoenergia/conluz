package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.stereotype.Component;

@Component
public class SupplyStatusChangeEntityMapper {

    public SupplyStatusChange map(SupplyStatusChangeEntity entity) {
        return new SupplyStatusChange.Builder()
                .withId(entity.getId())
                .withSupplyId(SupplyId.of(entity.getSupplyId()))
                .withEnabled(entity.isEnabled())
                .withEffectiveDate(entity.getEffectiveDate())
                .withChangedBy(entity.getChangedBy() != null ? UserId.of(entity.getChangedBy()) : null)
                .withChangedAt(entity.getChangedAt())
                .build();
    }

    public SupplyStatusChangeEntity map(SupplyStatusChange change) {
        SupplyStatusChangeEntity entity = new SupplyStatusChangeEntity();
        entity.setId(change.getId());
        entity.setSupplyId(change.getSupplyId().getId());
        entity.setEnabled(change.isEnabled());
        entity.setEffectiveDate(change.getEffectiveDate());
        entity.setChangedBy(change.getChangedBy().map(UserId::getId).orElse(null));
        entity.setChangedAt(change.getChangedAt());
        return entity;
    }
}
