package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.shared.SupplyId;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface GetSupplyStatusChangeRepository {

    /**
     * The supply's most recent status changes, newest first: by effective date, and by the order they were recorded
     * among changes with the same effective date (SUP-014).
     *
     * @param count how many changes to return at most
     * @return up to {@code count} changes, empty if the supply has none
     */
    List<SupplyStatusChange> findLatest(SupplyId supplyId, int count);

    /**
     * The effective date of the last status change of each of the supplies, read in one query for all of them.
     *
     * @return the date by supply id; a supply without recorded changes has no entry
     */
    Map<UUID, LocalDate> findCurrentEffectiveDates(Collection<SupplyId> supplyIds);

    /**
     * The current status and every recorded status change of each of the supplies, read in one query for all of them
     * and from the database, so a caller that has locked the supplies reads what the last writer left.
     *
     * @return the history by supply id; a supply that does not exist has no entry
     */
    Map<SupplyId, SupplyStatusHistory> findHistories(Collection<SupplyId> supplyIds);
}
