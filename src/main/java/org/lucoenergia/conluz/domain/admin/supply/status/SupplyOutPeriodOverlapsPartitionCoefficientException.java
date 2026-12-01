package org.lucoenergia.conluz.domain.admin.supply.status;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A status action would leave the supply out of its community during the period of one of its activated partition
 * coefficients above 0 (SUP-019), so nothing is written. It names the earliest such coefficient.
 */
public class SupplyOutPeriodOverlapsPartitionCoefficientException extends RuntimeException {

    private final UUID sharingAgreementId;
    private final LocalDate validFrom;
    private final LocalDate validTo;

    /**
     * @param sharingAgreementId the agreement of the coefficient
     * @param validFrom          the first day of the coefficient's period
     * @param validTo            the day its period ends, or {@code null} when it is open
     */
    public SupplyOutPeriodOverlapsPartitionCoefficientException(UUID sharingAgreementId, LocalDate validFrom,
                                                                LocalDate validTo) {
        this.sharingAgreementId = sharingAgreementId;
        this.validFrom = validFrom;
        this.validTo = validTo;
    }

    public UUID getSharingAgreementId() {
        return sharingAgreementId;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    /**
     * @return the day the coefficient's period ends, or {@code null} when it is open
     */
    public LocalDate getValidTo() {
        return validTo;
    }
}
