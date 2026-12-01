package org.lucoenergia.conluz.domain.admin.supply.enable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.LocalDate;

public interface EnableSupplyService {

    /**
     * Records that the supply rejoined its community from the effective date, and enables it (SUP-013).
     *
     * @throws org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException if there is no such supply
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyEnabledException if the supply is already enabled
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateInFutureException if the date is
     *                                                                                  after today
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateBeforePreviousException if the date
     *                                                       is before the effective date of the supply's last change
     */
    Supply enable(SupplyId id, LocalDate effectiveDate, UserId changedBy);
}
