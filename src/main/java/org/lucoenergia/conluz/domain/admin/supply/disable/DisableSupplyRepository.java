package org.lucoenergia.conluz.domain.admin.supply.disable;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.shared.SupplyId;

public interface DisableSupplyRepository {

    /**
     * Writes the supply's status, and nothing else. It checks no rule and records no change: only the status actions
     * call it, after doing both (SUP-017).
     *
     * @throws org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException if there is no such supply
     */
    Supply disable(SupplyId id);
}
