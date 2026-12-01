package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.util.List;

public interface GetSupplyStatusChangeRepository {

    /**
     * The supply's most recent status changes, newest first: by effective date, and by the order they were recorded
     * among changes with the same effective date (SUP-014).
     *
     * @param count how many changes to return at most
     * @return up to {@code count} changes, empty if the supply has none
     */
    List<SupplyStatusChange> findLatest(SupplyId supplyId, int count);
}
