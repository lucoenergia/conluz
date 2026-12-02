package org.lucoenergia.conluz.domain.admin.supply.delete;

import org.lucoenergia.conluz.domain.shared.SupplyId;

public interface DeleteSupplyRecordService {

    /**
     * Deletes the supply with its contract, distributor and Shelly details, or refuses and deletes nothing
     * (SUP-001). Its time series are left in place: they are purged only once this deletion has committed.
     *
     * @return the tag values the supply's time series are stored under, read before the supply was deleted
     *
     * @throws org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException if the supply does not exist
     * @throws SupplyHasPlantsException if a plant is attached to the supply
     * @throws SupplyHasPartitionCoefficientsException if a sharing agreement holds a partition coefficient for the
     *         supply
     */
    SupplySeriesKeys delete(SupplyId id);
}
