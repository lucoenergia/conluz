package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyNotFoundException;
import org.lucoenergia.conluz.domain.admin.supply.disable.DisableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.disable.SupplyWithPlantCannotBeDisabledException;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.get.GetSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.lock.LockSupplyRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.GetSupplyPartitionCoefficientRepository;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.status.CreateSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyDisabledException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyAlreadyEnabledException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriod;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriodOverlapsPartitionCoefficientException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyOutPeriods;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateBeforePreviousException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusDateInFutureException;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusHistory;
import org.lucoenergia.conluz.domain.production.plant.get.GetPlantRepository;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.domain.shared.time.ZoneResolver;
import org.lucoenergia.conluz.infrastructure.admin.user.lock.ActingAccountLock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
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
    private final GetPlantRepository getPlantRepository;
    private final GetSupplyPartitionCoefficientRepository getCoefficientRepository;
    private final ZoneResolver zoneResolver;
    private final Clock clock;
    private final ActingAccountLock actingAccountLock;

    public SupplyStatusChanges(LockSupplyRepository lockSupplyRepository,
                               GetSupplyRepository getSupplyRepository,
                               GetSupplyStatusChangeRepository getStatusChangeRepository,
                               CreateSupplyStatusChangeRepository createStatusChangeRepository,
                               DisableSupplyRepository disableSupplyRepository,
                               EnableSupplyRepository enableSupplyRepository,
                               GetPlantRepository getPlantRepository,
                               GetSupplyPartitionCoefficientRepository getCoefficientRepository,
                               ZoneResolver zoneResolver,
                               Clock clock,
                               ActingAccountLock actingAccountLock) {
        this.lockSupplyRepository = lockSupplyRepository;
        this.getSupplyRepository = getSupplyRepository;
        this.getStatusChangeRepository = getStatusChangeRepository;
        this.createStatusChangeRepository = createStatusChangeRepository;
        this.disableSupplyRepository = disableSupplyRepository;
        this.enableSupplyRepository = enableSupplyRepository;
        this.getPlantRepository = getPlantRepository;
        this.getCoefficientRepository = getCoefficientRepository;
        this.zoneResolver = zoneResolver;
        this.clock = clock;
        this.actingAccountLock = actingAccountLock;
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
     * @throws SupplyWithPlantCannotBeDisabledException if the supply is being disabled and a plant is attached to it
     * @throws SupplyOutPeriodOverlapsPartitionCoefficientException if the change would leave the supply out during
     *                                                             an activated coefficient above 0 of it
     */
    public Supply change(SupplyId supplyId, boolean enabled, LocalDate effectiveDate, UserId changedBy) {
        // The change names who made it (ACC-023); the user row comes before the supply in the lock order
        actingAccountLock.lock(changedBy);
        Supply supply = lockAndGet(supplyId);
        if (Boolean.TRUE.equals(supply.getEnabled()) == enabled) {
            throw enabled ? new SupplyAlreadyEnabledException() : new SupplyAlreadyDisabledException();
        }
        requireNotAfterToday(supply, effectiveDate);
        List<SupplyStatusChange> latest = getStatusChangeRepository.findLatest(supplyId, 1);
        if (!latest.isEmpty()) {
            requireNotBefore(latest.get(0), effectiveDate);
        }
        if (!enabled && getPlantRepository.existsBySupply(supplyId)) {
            throw new SupplyWithPlantCannotBeDisabledException(supplyId);
        }
        requireNoCoefficientOverlap(history(supplyId).withChange(enabled, effectiveDate));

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

    /**
     * The supply's current status and every change recorded for it, read after the lock of {@link #lockAndGet}.
     */
    public SupplyStatusHistory history(SupplyId supplyId) {
        SupplyStatusHistory history = getStatusChangeRepository.findHistories(Set.of(supplyId)).get(supplyId);
        if (history == null) {
            throw new SupplyNotFoundException(supplyId);
        }
        return history;
    }

    /**
     * Refuses a status write whose out periods, as {@code history} gives them, overlap an activated coefficient above 0
     * of the supply, in any plant and agreement (SUP-019). The coefficients are read after the supply's lock, which
     * their date writers take before reading its status (SUP-021), so none can change before this action commits.
     *
     * @param history the supply's history as the write would leave it
     * @throws SupplyOutPeriodOverlapsPartitionCoefficientException naming the earliest overlapping coefficient
     */
    public void requireNoCoefficientOverlap(SupplyStatusHistory history) {
        List<SupplyOutPeriod> outPeriods = history.outPeriods();
        if (outPeriods.isEmpty()) {
            return;
        }
        // The zone the coefficients' dates were written in
        ZoneId zone = zoneResolver.resolveApplicationZoneId();
        getCoefficientRepository.findAllBySupplyIdOrderByValidFromAsc(history.supplyId().getId()).stream()
                .filter(coefficient -> coefficient.getValidFrom() != null)
                .filter(coefficient -> coefficient.getCoefficient().signum() > 0)
                .filter(coefficient -> SupplyOutPeriods.firstOverlap(coefficient.getValidFrom(),
                        coefficient.getValidTo(), zone, outPeriods).isPresent())
                .min(Comparator.comparing(SupplyPartitionCoefficient::getValidFrom)
                        .thenComparing(coefficient -> coefficient.getSharingAgreementId().toString())
                        .thenComparing(coefficient -> coefficient.getId().toString()))
                .ifPresent(coefficient -> {
                    throw new SupplyOutPeriodOverlapsPartitionCoefficientException(
                            coefficient.getSharingAgreementId(), toDate(coefficient.getValidFrom(), zone),
                            coefficient.getValidTo() == null ? null : toDate(coefficient.getValidTo(), zone));
                });
    }

    private static LocalDate toDate(Instant instant, ZoneId zone) {
        return instant.atZone(zone).toLocalDate();
    }

    private Supply get(SupplyId supplyId) {
        return getSupplyRepository.findById(supplyId).orElseThrow(() -> new SupplyNotFoundException(supplyId));
    }
}
