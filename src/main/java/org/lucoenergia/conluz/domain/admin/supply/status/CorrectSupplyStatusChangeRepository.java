package org.lucoenergia.conluz.domain.admin.supply.status;

import org.lucoenergia.conluz.domain.shared.UserId;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Corrects the effective date of a supply's last status change, and records the correction (SUP-015). It checks no
 * rule: only the correction action calls it, after checking them.
 */
public interface CorrectSupplyStatusChangeRepository {

    void correct(SupplyStatusChange change, LocalDate newEffectiveDate, UserId correctedBy, Instant correctedAt);
}
