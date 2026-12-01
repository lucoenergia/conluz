package org.lucoenergia.conluz.infrastructure.admin.supply.disable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyStatusChanges;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Transactional
@Service
public class DisableSupplyServiceImpl implements DisableSupplyService {

    private final SupplyStatusChanges statusChanges;

    public DisableSupplyServiceImpl(SupplyStatusChanges statusChanges) {
        this.statusChanges = statusChanges;
    }

    @Override
    public Supply disable(SupplyId id, LocalDate effectiveDate, UserId changedBy) {
        return statusChanges.change(id, false, effectiveDate, changedBy);
    }
}
