package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyDisabledException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyEnabledException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateBeforePreviousException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateInFutureException;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The rules shared by the status actions of a supply: disabling and enabling it, and correcting the date of its last
 * status change. It runs inside the action's transaction, which it must hold until the change is written.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class SupplyStatusChanges {

    private final LockSupplyRepository lockSupplyRepository;
    private final GetSupplyRepository getSupplyRepository;
    private final GetSupplyStatusChangeRepository getStatusChangeRepository;
    private final CreateSupplyStatusChangeRepository createStatusChangeRepository;
    private final DisableSupplyRepository disableSupplyRepository;
    private final EnableSupplyRepository enableSupplyRepository;
    private final ZoneResolver zoneResolver;
    private final Clock clock;

    public SupplyStatusChanges(LockSupplyRepository lockSupplyRepository,
                               GetSupplyRepository getSupplyRepository,
                               GetSupplyStatusChangeRepository getStatusChangeRepository,
                               CreateSupplyStatusChangeRepository createStatusChangeRepository,
                               DisableSupplyRepository disableSupplyRepository,
                               EnableSupplyRepository enableSupplyRepository,
                               ZoneResolver zoneResolver,
                               Clock clock) {
        this.lockSupplyRepository = lockSupplyRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.getStatusChangeRepository = getStatusChangeRepository;
        this.createStatusChangeRepository = createStatusChangeRepository;
        this.disableSupplyRepository = disableSupplyRepository;
        this.enableSupplyRepository = enableSupplyRepository;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
    }

    /**
     * Records that the supply left its community ({@code enabled} false) or rejoined it ({@code enabled} true) from
     * the effective date, and writes its status (SUP-013, SUP-014).
     *
     * @throws SupplyNotFoundException                  if there is no such supply
     * @throws SupplyAlreadyDisabledException           if the supply is already disabled and is being disabled
     * @throws SupplyAlreadyEnabledException            if the supply is already enabled and is being enabled
     * @throws SupplyStatusDateInFutureException        if the date is after today in the community's time zone
     * @throws SupplyStatusDateBeforePreviousException  if the date is before the supply's last change's
     */
    public Supply change(SupplyId supplyId, boolean enabled, LocalDate effectiveDate, UserId changedBy) {
        Supply supply = lockAndGet(supplyId);
        if (Boolean.TRUE.equals(supply.getEnabled()) == enabled) {
            throw enabled ? new SupplyAlreadyEnabledException() : new SupplyAlreadyDisabledException();
        }
        requireNotAfterToday(supply, effectiveDate);
        List<SupplyStatusChange> latest = getStatusChangeRepository.findLatest(supplyId, 1);
        if (!latest.isEmpty()) {
            requireNotBefore(latest.get(0), effectiveDate);
        }

        if (enabled) {
            enableSupplyRepository.enable(supplyId);
        } else {
            disableSupplyRepository.disable(supplyId);
        }
        createStatusChangeRepository.create(new SupplyStatusChange.Builder()
                .withId(UUID.randomUUID())
                .withSupplyId(supplyId)
                .withEnabled(enabled)
                .withEffectiveDate(effectiveDate)
                .withChangedBy(changedBy)
                .withChangedAt(clock.instant())
                .build());
        return get(supplyId);
    }

    /**
     * Locks the supply against every other status action and its deletion (SUP-018), then reads it. The lock is the
     * first access to the supply in the transaction, so the supply is read as the action that held the lock before
     * left it, never from an earlier read.
     *
     * @throws SupplyNotFoundException if there is no such supply
     */
    public Supply lockAndGet(SupplyId supplyId) {
        if (!lockSupplyRepository.lock(supplyId)) {
            throw new SupplyNotFoundException(supplyId);
        }
        return get(supplyId);
    }

    /**
     * @throws SupplyStatusDateInFutureException if the date is after today in the supply's community's time zone
     */
    public void requireNotAfterToday(Supply supply, LocalDate effectiveDate) {
        LocalDate today = LocalDate.now(clock.withZone(
                zoneResolver.resolveZoneIdForCommunity(supply.getCommunity().getId())));
        if (effectiveDate.isAfter(today)) {
            throw new SupplyStatusDateInFutureException();
        }
    }

    /**
     * An equal date is allowed: the changes are then ordered by when they were recorded (SUP-014).
     *
     * @throws SupplyStatusDateBeforePreviousException if the date is before the previous change's
     */
    public void requireNotBefore(SupplyStatusChange previous, LocalDate effectiveDate) {
        if (effectiveDate.isBefore(previous.getEffectiveDate())) {
            throw new SupplyStatusDateBeforePreviousException();
        }
    }

    private Supply get(SupplyId supplyId) {
        return getSupplyRepository.findById(supplyId).orElseThrow(() -> new SupplyNotFoundException(supplyId));
    }
}
