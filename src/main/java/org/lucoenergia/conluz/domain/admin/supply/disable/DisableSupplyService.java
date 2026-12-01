package org.lucoenergia.conluz.domain.admin.supply.disable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.LocalDate;

public interface DisableSupplyService {

    /**
     * Records that the supply left its community from the effective date, and disables it (SUP-013).
     *
     * @throws org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException if there is no such supply
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyDisabledException if the supply is already disabled
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateInFutureException if the date is
     *                                                                                  after today
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateBeforePreviousException if the date
     *                                                       is before the effective date of the supply's last change
     * @throws SupplyWithPlantCannotBeDisabledException if a plant is attached to the supply (SUP-020)
     * @throws org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriodOverlapsPartitionCoefficientException if
     *         the supply would be out of its community during an activated partition coefficient above 0 of it (SUP-019)
     */
    Supply disable(SupplyId id, LocalDate effectiveDate, UserId changedBy);
}
