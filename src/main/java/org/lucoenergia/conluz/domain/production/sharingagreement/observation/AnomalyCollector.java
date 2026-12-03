package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Turns a supply's timeline into anomalies (OBS-004, OBS-017, OBS-022): sustained runs of anomalous days merged per
 * type, the coefficients not applied to the supply inside their agreement's applied window, the reverted
 * applications, and the applications before or after the agreement's legal activation date.
 */
final class AnomalyCollector {

    private final int consecutiveDays;

    AnomalyCollector(int consecutiveDays) {
        this.consecutiveDays = consecutiveDays;
    }

    /**
     * @param candidates the supply's candidates, one per agreement, built from the same order as {@code agreements}
     * @param agreements the agreements in scope, in registered order: an agreement's rank is its index
     * @param windows    each agreement's applied window, absent when it has none
     * @param rows       the supply's resolved rows
     * @param analysedTo the last day of the analysed range
     */
    List<SharingAnomaly> collect(ObservedSupply supply, SupplyTimeline timeline, List<Candidate> candidates,
                                 List<ObservedAgreement> agreements, Map<UUID, LocalDate[]> windows,
                                 SupplyRows rows, LocalDate analysedTo) {
        List<SharingAnomaly> anomalies = new ArrayList<>();
        SharingAnomalyType[] types = timeline.anomalousTypes().clone();
        Candidate[] attributed = timeline.currentBefore().clone();
        markNotApplied(timeline, candidates, windows, rows, types, attributed);
        collectStreaks(supply, timeline, types, attributed, anomalies);
        for (SupplyTimeline.Observation observation : timeline.observations()) {
            if (observation.reverted()) {
                anomalies.add(anomaly(supply, timeline, SharingAnomalyType.REVERTED, observation.date(),
                        lastDayCurrent(timeline, observation), observation.previous()));
            }
            if (observation.first()) {
                LocalDate legal = agreements.get(observation.candidate().rank()).legalActivationDate();
                if (legal != null && observation.date().to().isBefore(legal)) {
                    LocalDate end = earliest(lastDayCurrent(timeline, observation),
                            withinData(legal.minusDays(1), analysedTo));
                    // Attributed to the agreement applied early, not to the one applied before it.
                    anomalies.add(anomaly(supply, timeline, SharingAnomalyType.APPLIED_EARLY, observation.date(),
                            end, observation.candidate()));
                }
            }
        }
        collectLate(supply, timeline, candidates, agreements, windows, rows, analysedTo, anomalies);
        return anomalies;
    }

    /**
     * The rows applied after their agreement's legal activation date (OBS-022): a coefficient or leaving row first
     * observed on a day, or in a range, that starts after it, or not observed although the date has passed. Late from
     * the legal date to the earliest of the day before its observed date, the day before its days are not applied
     * (OBS-017) and the day before the next legal activation date in registered order; open when none applies within
     * the data. Kept when the supply has N valid days in it. A row without data, not observable or not
     * distinguishable has no date to be late with.
     */
    private void collectLate(ObservedSupply supply, SupplyTimeline timeline, List<Candidate> candidates,
                             List<ObservedAgreement> agreements, Map<UUID, LocalDate[]> windows, SupplyRows rows,
                             LocalDate analysedTo, List<SharingAnomaly> anomalies) {
        for (Candidate candidate : candidates) {
            ObservedAgreement agreement = agreements.get(candidate.rank());
            LocalDate legal = agreement.legalActivationDate();
            if (legal == null) {
                continue;
            }
            ObservationStatus status;
            ObservedDate observed;
            if (candidate.isImplicitZero()) {
                LeavingObservation leaving = rows.leavings().get(agreement.id());
                if (leaving == null) {
                    continue;
                }
                status = leaving.status();
                observed = leaving.observedLeavingDate();
            } else {
                CoefficientObservation row = rows.coefficients().get(agreement.id());
                status = row.status();
                observed = row.observedDate();
            }
            if (status == ObservationStatus.NO_DATA || status == ObservationStatus.NOT_OBSERVABLE
                    || status == ObservationStatus.NOT_DISTINGUISHABLE) {
                continue;
            }
            // Not late: observed on or before the legal date, or with an open date or a range that may hold it; or
            // not observed while the legal date is still after the data.
            if (observed != null ? observed.isOpen() || !observed.from().isAfter(legal) : legal.isAfter(analysedTo)) {
                continue;
            }
            LocalDate[] window = windows.get(agreement.id());
            LocalDate end = earliest(
                    observed == null ? null : observed.from().minusDays(1),
                    canBeNotApplied(candidate, window, timeline, rows) ? window[0].minusDays(1) : null,
                    nextLegalActivationDate(agreements, candidate.rank())
                            .map(next -> withinData(next.minusDays(1), analysedTo))
                            .orElse(null));
            if (end != null && end.isBefore(legal)) {
                continue;
            }
            SharingAnomaly late = anomaly(supply, timeline, SharingAnomalyType.APPLIED_LATE, ObservedDate.exact(legal),
                    end, candidate);
            if (late.observedBeta().validDays() >= consecutiveDays) {
                anomalies.add(late);
            }
        }
    }

    /**
     * The legal activation date of the first agreement after the given rank in registered order that has one.
     */
    private static Optional<LocalDate> nextLegalActivationDate(List<ObservedAgreement> agreements, int rank) {
        return agreements.subList(rank + 1, agreements.size()).stream()
                .map(ObservedAgreement::legalActivationDate)
                .filter(Objects::nonNull)
                .findFirst();
    }

    /**
     * Marks the days that show a row not applied to the supply (OBS-017): inside its agreement's applied window, the
     * supply holds a row there, never observed applied and distinguishable from its previous value, and its β does
     * not match it. Such a day replaces whatever the day showed and is attributed to that agreement. Before the
     * supply's first observation a day without energy is no anomaly (OBS-004). Windows do not overlap, so a day is
     * marked for one agreement at most.
     */
    private static void markNotApplied(SupplyTimeline timeline, List<Candidate> candidates,
                                       Map<UUID, LocalDate[]> windows, SupplyRows rows, SharingAnomalyType[] types,
                                       Candidate[] attributed) {
        List<ValidDay> days = timeline.days();
        for (Candidate candidate : candidates) {
            LocalDate[] window = windows.get(candidate.sharingAgreementId());
            if (!canBeNotApplied(candidate, window, timeline, rows)) {
                continue;
            }
            for (int i = 0; i < days.size(); i++) {
                ValidDay day = days.get(i);
                if (day.day().isBefore(window[0]) || day.day().isAfter(window[1]) || candidate.matches(day.beta())
                        || (timeline.currentBefore()[i] == null && Candidate.sameValue(day.beta(), 0))) {
                    continue;
                }
                types[i] = SharingAnomalyType.NOT_APPLIED;
                attributed[i] = candidate;
            }
        }
    }

    /**
     * Whether a row's days inside its agreement's applied window can be not applied (OBS-017): it is a coefficient
     * row, its agreement has a window, it was never observed applied and it is distinguishable from its previous
     * value.
     *
     * @param window its agreement's applied window, or null when it has none
     */
    private static boolean canBeNotApplied(Candidate candidate, LocalDate[] window, SupplyTimeline timeline,
                                           SupplyRows rows) {
        return !candidate.isImplicitZero() && window != null && !window[1].isBefore(window[0])
                && timeline.firstObservation(candidate).isEmpty()
                && rows.coefficients().get(candidate.sharingAgreementId()).status()
                != ObservationStatus.NOT_DISTINGUISHABLE;
    }

    /**
     * Consecutive valid days of one anomalous type, attributed to the same agreement and read as the same candidate
     * (or none), kept when they last N days. A shorter part breaks the days on either side of it.
     */
    private void collectStreaks(ObservedSupply supply, SupplyTimeline timeline, SharingAnomalyType[] types,
                                Candidate[] attributed, List<SharingAnomaly> anomalies) {
        Candidate[] matched = timeline.matchedCandidates();
        List<ValidDay> days = timeline.days();
        int i = 0;
        while (i < types.length) {
            SharingAnomalyType type = types[i];
            if (type == null) {
                i++;
                continue;
            }
            int last = i;
            while (last + 1 < types.length && types[last + 1] == type
                    && Objects.equals(attributed[last + 1], attributed[i])
                    && Objects.equals(matched[last + 1], matched[i])) {
                last++;
            }
            if (last - i + 1 >= consecutiveDays) {
                ObservedDate start = i == 0
                        ? ObservedDate.onOrBefore(days.get(i).day())
                        : new ObservedDate(days.get(i - 1).day().plusDays(1), days.get(i).day());
                LocalDate end = last == types.length - 1 ? null : days.get(last).day();
                anomalies.add(anomaly(supply, timeline, type, start, end, attributed[i]));
            }
            i = last + 1;
        }
    }

    /**
     * The earliest of the given days, ignoring the absent ones; null when all are absent.
     */
    private static LocalDate earliest(LocalDate... days) {
        LocalDate earliest = null;
        for (LocalDate day : days) {
            if (day != null && (earliest == null || day.isBefore(earliest))) {
                earliest = day;
            }
        }
        return earliest;
    }

    /**
     * An anomaly's last day when it falls within the analysed data; null otherwise, so the anomaly is open rather
     * than ending on a day the data does not reach.
     */
    private static LocalDate withinData(LocalDate day, LocalDate analysedTo) {
        return day.isAfter(analysedTo) ? null : day;
    }

    /**
     * The last valid day an observed candidate stayed applied: the day before the next observation's run, or
     * null when it is still applied at the end of the data.
     */
    private static LocalDate lastDayCurrent(SupplyTimeline timeline, SupplyTimeline.Observation observation) {
        return timeline.next(observation)
                .map(next -> timeline.days().get(next.runStartIndex() - 1).day())
                .orElse(null);
    }

    /**
     * @param attributed the supply's candidate in the agreement the anomaly is attributed to, or null
     */
    private static SharingAnomaly anomaly(ObservedSupply supply, SupplyTimeline timeline, SharingAnomalyType type,
                                          ObservedDate start, LocalDate end, Candidate attributed) {
        return new SharingAnomaly(idOf(supply.id(), type, start.to()), supply, type, start, end,
                attributed == null ? null : attributed.sharingAgreementId(), observedBeta(timeline, start.to(), end),
                attributed == null ? null : attributed.registeredValue(), null);
    }

    /**
     * What the supply received over the anomaly's valid days (OBS-009): from its first day (the end of a start
     * range) to its last, or to the supply's last valid day when it is open. For a streak these are exactly the
     * anomalous days.
     */
    private static ObservedBeta observedBeta(SupplyTimeline timeline, LocalDate first, LocalDate last) {
        return ObservedBeta.of(timeline.days().stream()
                .filter(day -> !day.day().isBefore(first) && (last == null || !day.day().isAfter(last)))
                .map(ValidDay::beta)
                .toList());
    }

    /**
     * Derived from the supply, the type and the first anomalous day, so an unchanged anomaly keeps its id from
     * one call to the next.
     */
    static UUID idOf(UUID supplyId, SharingAnomalyType type, LocalDate startDay) {
        return UUID.nameUUIDFromBytes((supplyId + "|" + type.name() + "|" + startDay)
                .getBytes(StandardCharsets.UTF_8));
    }
}
