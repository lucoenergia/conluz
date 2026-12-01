package org.lucoenergia.conluz.domain.production.plant;

import org.lucoenergia.conluz.domain.shared.SupplyId;

/**
 * The supply a plant is being created on, or moved to, is disabled today, so the plant is not written (PLT-006): a
 * plant's production cannot belong to a supply outside the community.
 */
public class SupplyDisabledException extends RuntimeException {

    private final SupplyId supplyId;

    public SupplyDisabledException(SupplyId supplyId) {
        this.supplyId = supplyId;
    }

    public SupplyId getSupplyId() {
        return supplyId;
    }
}
