package org.lucoenergia.conluz.domain.admin.supply.delete;

import org.lucoenergia.conluz.domain.shared.SupplyId;

public interface DeleteSupplyService {

    /**
     * Deletes the supply, or refuses and deletes nothing (SUP-001), then, once the deletion has committed, purges its
     * time series (SUP-022). A purge failure does not undo the deletion, is not retried and is not thrown: it is
     * reported in the result (SUP-023).
     *
     * <p>Must not be called inside a transaction: the purge relies on the deletion having committed when the
     * deletion's own transaction ends.</p>
     *
     * @throws org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException if the supply does not exist
     * @throws SupplyHasPlantsException if a plant is attached to the supply
     * @throws SupplyHasPartitionCoefficientsException if a sharing agreement holds a partition coefficient for the
     *         supply
     */
    SupplyDeletion delete(SupplyId id);
}
