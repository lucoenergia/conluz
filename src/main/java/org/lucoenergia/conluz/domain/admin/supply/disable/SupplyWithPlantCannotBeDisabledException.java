package org.lucoenergia.conluz.domain.admin.supply.disable;

import org.lucoenergia.conluz.domain.shared.SupplyId;

/**
 * A plant is attached to the supply, so the supply is not disabled (SUP-020): a plant's production cannot belong to a
 * supply outside the community. The plant is moved to another supply or deleted first.
 */
public class SupplyWithPlantCannotBeDisabledException extends RuntimeException {

    private final SupplyId supplyId;

    public SupplyWithPlantCannotBeDisabledException(SupplyId supplyId) {
        this.supplyId = supplyId;
    }

    public SupplyId getSupplyId() {
        return supplyId;
    }
}
