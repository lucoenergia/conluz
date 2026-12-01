package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusDateService;
import org.lucoenergia.conluz.domain.admin.supply.status.GetSupplyStatusChangeRepository;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChange;
import org.lucoenergia.conluz.domain.admin.supply.status.SupplyStatusChangeNotFoundException;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Transactional
@Service
public class CorrectSupplyStatusDateServiceImpl implements CorrectSupplyStatusDateService {

    private final SupplyStatusChanges statusChanges;
    private final GetSupplyStatusChangeRepository getStatusChangeRepository;
    private final CorrectSupplyStatusChangeRepository correctStatusChangeRepository;
    private final Clock clock;

    public CorrectSupplyStatusDateServiceImpl(SupplyStatusChanges statusChanges,
                                              GetSupplyStatusChangeRepository getStatusChangeRepository,
                                              CorrectSupplyStatusChangeRepository correctStatusChangeRepository,
                                              Clock clock) {
        this.statusChanges = statusChanges;
        this.getStatusChangeRepository = getStatusChangeRepository;
        this.correctStatusChangeRepository = correctStatusChangeRepository;
        this.clock = clock;
    }

    @Override
    public Supply correct(SupplyId supplyId, LocalDate effectiveDate, UserId correctedBy) {
        Supply supply = statusChanges.lockAndGet(supplyId);
        // The last change and, when there is one, the change before it, which bounds the new date (SUP-015)
        List<SupplyStatusChange> latest = getStatusChangeRepository.findLatest(supplyId, 2);
        if (latest.isEmpty()) {
            throw new SupplyStatusChangeNotFoundException();
        }
        statusChanges.requireNotAfterToday(supply, effectiveDate);
        if (latest.size() > 1) {
            statusChanges.requireNotBefore(latest.get(1), effectiveDate);
        }

        SupplyStatusChange last = latest.get(0);
        if (!effectiveDate.equals(last.getEffectiveDate())) {
            statusChanges.requireNoCoefficientOverlap(
                    statusChanges.history(supplyId).withLastDateCorrected(effectiveDate));
            correctStatusChangeRepository.correct(last, effectiveDate, correctedBy, clock.instant());
        }
        return supply;
    }
}
