package org.lucoenergia.conluz.infrastructure.production.sharingagreement.dates;

import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationError;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationException;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.CoefficientDatesOutcome;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.CoefficientDatesRequest;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.PreviewCoefficientDatesService;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.activation.CoefficientOutPeriodCheck;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Transactional(readOnly = true)
@Service
public class PreviewCoefficientDatesServiceImpl implements PreviewCoefficientDatesService {

    private final CoefficientDatesPlanner planner;
    private final CoefficientOutPeriodCheck outPeriodCheck;

    public PreviewCoefficientDatesServiceImpl(CoefficientDatesPlanner planner,
                                              CoefficientOutPeriodCheck outPeriodCheck) {
        this.planner = planner;
        this.outPeriodCheck = outPeriodCheck;
    }

    /**
     * Takes no lock: a write that runs meanwhile may change the timeline, and the write re-validates everything.
     */
    @Override
    public CoefficientDatesOutcome previewDates(UUID plantId, UUID sharingAgreementId, CoefficientDatesRequest request) {
        CoefficientDatesPlanner.Prepared prepared = planner.plan(plantId, sharingAgreementId, request);
        // The write's own check, without its locks, so the preview refuses what the write refuses (SHA-014, SHA-021)
        List<CoefficientActivationError> outOfCommunity = outPeriodCheck.check(prepared.before(),
                prepared.planned().writes());
        if (!outOfCommunity.isEmpty()) {
            throw new CoefficientActivationException(outOfCommunity);
        }
        return planner.outcome(prepared.planned().effects(), prepared.agreements());
    }
}
