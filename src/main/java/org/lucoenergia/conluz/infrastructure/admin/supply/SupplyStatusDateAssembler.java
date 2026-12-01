package org.lucoenergia.conluz.infrastructure.admin.supply;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Resolves the date a supply response gives for the supply's current status (SUP-004): the effective date of its last
 * status change, or {@code null} when it has none. Every method issues <strong>one</strong> query, for a whole page
 * when given one, never one per supply.
 */
@Component
public class SupplyStatusDateAssembler {

    private final GetSupplyStatusChangeRepository getStatusChangeRepository;

    public SupplyStatusDateAssembler(GetSupplyStatusChangeRepository getStatusChangeRepository) {
        this.getStatusChangeRepository = getStatusChangeRepository;
    }

    /**
     * The effective date of the supply's current status, or {@code null} when it has no recorded change.
     */
    public LocalDate statusDateOf(Supply supply) {
        return statusDatesOf(List.of(supply)).apply(supply);
    }

    /**
     * The effective date of the current status of each of the supplies, read in one query for all of them. The
     * function answers {@code null} for a supply without recorded changes.
     */
    public Function<Supply, LocalDate> statusDatesOf(Collection<Supply> supplies) {
        Map<UUID, LocalDate> dates = getStatusChangeRepository.findCurrentEffectiveDates(
                supplies.stream().map(supply -> SupplyId.of(supply.getId())).toList());
        return supply -> dates.get(supply.getId());
    }
}
