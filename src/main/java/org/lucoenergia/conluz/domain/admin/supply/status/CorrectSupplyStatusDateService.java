package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.LocalDate;

public interface CorrectSupplyStatusDateService {

    /**
     * Corrects the effective date of the supply's last status change, and records the correction (SUP-015). A date
     * equal to the change's current one changes nothing, and is not recorded.
     *
     * @throws org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException if there is no such supply
     * @throws SupplyStatusChangeNotFoundException      if the supply has no recorded status change
     * @throws SupplyStatusDateInFutureException        if the date is after today in the community's time zone
     * @throws SupplyStatusDateBeforePreviousException  if the date is before the effective date of the change before
     *                                                  the last one
     * @throws SupplyOutPeriodOverlapsPartitionCoefficientException if the corrected date would leave the supply out of
     *                                                             its community during an activated partition
     *                                                             coefficient above 0 of it (SUP-019)
     */
    Supply correct(SupplyId supplyId, LocalDate effectiveDate, UserId correctedBy);
}
