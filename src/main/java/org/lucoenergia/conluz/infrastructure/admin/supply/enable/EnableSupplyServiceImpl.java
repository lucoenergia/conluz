package org.lucoenergia.conluz.infrastructure.admin.supply.enable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyStatusChanges;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Transactional
@Service
public class EnableSupplyServiceImpl implements EnableSupplyService {

    private final SupplyStatusChanges statusChanges;

    public EnableSupplyServiceImpl(SupplyStatusChanges statusChanges) {
        this.statusChanges = statusChanges;
    }

    @Override
    public Supply enable(SupplyId id, LocalDate effectiveDate, UserId changedBy) {
        return statusChanges.change(id, true, effectiveDate, changedBy);
    }
}
