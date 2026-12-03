package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.UUID;

/**
 * Gathers each agreement's rows and anomalies into its observation (OBS-005): its observed dates, the counts,
 * the share of production no supply with data received while it was applied, and the recommendations.
 */
final class AgreementObservationSummarizer {

    static final Comparator<ObservedDate> CHRONOLOGICAL = Comparator.comparing(ObservedDate::to)
            .thenComparing(ObservedDate::from, Comparator.nullsFirst(Comparator.naturalOrder()));

    /**
     * @param agreements    the agreements in scope, in registered order
     * @param supplies      the supplies whose rows are listed, in that order: the analysed ones and the plant's own
     * @param rows          each listed supply's rows, keyed by supply id
     * @param anomalies     the anomalies of every analysed supply
     * @param plantValid    the plant's valid days and their production
     * @param energy        each analysed supply's energy on its valid days, keyed by supply id
     * @param betas         each analysed supply's observed β on its valid days, keyed by supply id
     * @param coefficients  the rows of the agreements in scope, not-computable supplies included
     * @param notCounted    the supplies whose energy is not counted, keyed by supply id: the not-computable ones and
     *                      the plant's own
     * @param applied       the agreements' observed dates and applied windows, from {@link #appliedWindows}
     */
    record Context(List<ObservedAgreement> agreements, List<ObservedSupply> supplies, Map<UUID, SupplyRows> rows,
                   List<SharingAnomaly> anomalies, NavigableMap<LocalDate, Double> plantValid,
                   Map<UUID, Map<LocalDate, Double>> energy, Map<UUID, NavigableMap<LocalDate, Double>> betas,
                   List<ObservedCoefficient> coefficients,
                   Map<UUID, ObservedSupply> notCounted, AppliedWindows applied) {
    }

    /**
     * Each agreement's observed dates and applied window, keyed by agreement id.
     *
     * @param datesByAgreement the earliest and the most frequent observed date of its rows, each null when none
     * @param windows          its first and last applied day; absent when it was never observed
     */
    record AppliedWindows(Map<UUID, ObservedDate[]> datesByAgreement, Map<UUID, LocalDate[]> windows) {
    }

    /**
     * The agreements' observed dates and applied windows, from the rows already resolved: they only rest on the
     * rows' observed dates, so they are known before any anomaly is collected.
     *
     * @param agreements the agreements in scope, in registered order
     * @param supplies   the supplies whose rows are listed
     * @param rows       each listed supply's rows, keyed by supply id
     */
    static AppliedWindows appliedWindows(List<ObservedAgreement> agreements, List<ObservedSupply> supplies,
                                         Map<UUID, SupplyRows> rows, LocalDate analysedTo) {
        Map<UUID, ObservedDate[]> datesByAgreement = new HashMap<>();
        for (ObservedAgreement agreement : agreements) {
            List<ObservedDate> observed = supplies.stream()
                    .map(supply -> rows.get(supply.id()).coefficients().get(agreement.id()))
                    .filter(Objects::nonNull)
                    .map(CoefficientObservation::observedDate)
                    .filter(Objects::nonNull)
                    .toList();
            datesByAgreement.put(agreement.id(), new ObservedDate[]{earliest(observed), mostFrequent(observed)});
        }
        return new AppliedWindows(datesByAgreement, windows(agreements, datesByAgreement, analysedTo));
    }

    List<AgreementObservation> summarize(Context context) {
        Map<UUID, ObservedDate[]> datesByAgreement = context.applied().datesByAgreement();
        Map<UUID, LocalDate[]> windows = context.applied().windows();

        // Every supply the breakdown may list: the analysed ones, the plant's own and the not-computable ones.
        Map<UUID, ObservedSupply> references = new HashMap<>(context.notCounted());
        context.supplies().forEach(supply -> references.put(supply.id(), supply));

        List<AgreementObservation> observations = new ArrayList<>();
        for (ObservedAgreement agreement : context.agreements()) {
            ObservedDate mostFrequent = datesByAgreement.get(agreement.id())[1];
            LocalDate[] window = windows.get(agreement.id());
            List<CoefficientObservation> coefficients = new ArrayList<>();
            List<LeavingObservation> leavings = new ArrayList<>();
            for (ObservedSupply supply : context.supplies()) {
                SupplyRows rows = context.rows().get(supply.id());
                NavigableMap<LocalDate, Double> betas = context.betas().get(supply.id());
                CoefficientObservation row = rows.coefficients().get(agreement.id());
                if (row != null) {
                    // A row without an observed date, a not observable one included, keeps the whole window.
                    LocalDate[] rowWindow = rowWindow(row.observedDate(), window);
                    if (row.status() == ObservationStatus.NOT_OBSERVABLE) {
                        // Never observed: it has no date and no observed β to set (OBS-011).
                        coefficients.add(new CoefficientObservation(row.coefficientId(), row.supply(),
                                row.coefficient(), row.storedValidFrom(), row.storedValidTo(), row.status(), null,
                                null, row.observedBeta(), windowDays(context.plantValid(), rowWindow),
                                firstDay(rowWindow), lastDay(rowWindow), row.leavesDistribution()));
                    } else {
                        coefficients.add(new CoefficientObservation(row.coefficientId(), row.supply(),
                                row.coefficient(), row.storedValidFrom(), row.storedValidTo(), row.status(),
                                row.observedDate(),
                                row.status() == ObservationStatus.NOT_DISTINGUISHABLE
                                        ? mostFrequent : row.proposedDate(),
                                observedBeta(betas, rowWindow), windowDays(context.plantValid(), rowWindow),
                                firstDay(rowWindow), lastDay(rowWindow), row.leavesDistribution()));
                    }
                }
                LeavingObservation leaving = rows.leavings().get(agreement.id());
                if (leaving != null) {
                    LocalDate[] rowWindow = rowWindow(leaving.observedLeavingDate(), window);
                    leavings.add(new LeavingObservation(leaving.supply(), leaving.previousAgreement(),
                            leaving.previousCoefficientId(), leaving.previousCoefficient(),
                            leaving.observedLeavingDate(), leaving.storedValidTo(), leaving.status(),
                            leaving.status() == ObservationStatus.NOT_DISTINGUISHABLE
                                    ? mostFrequent : leaving.proposedDate(),
                            observedBeta(betas, rowWindow), windowDays(context.plantValid(), rowWindow),
                            firstDay(rowWindow), lastDay(rowWindow)));
                }
            }
            List<SharingAnomaly> anomalies = context.anomalies().stream()
                    .filter(anomaly -> agreement.id().equals(anomaly.attributedAgreementId()))
                    .toList();
            observations.add(new AgreementObservation(agreement, datesByAgreement.get(agreement.id())[0],
                    mostFrequent, countStatuses(coefficients.stream().map(CoefficientObservation::status).toList()),
                    countStatuses(leavings.stream().map(LeavingObservation::status).toList()),
                    countStatuses(coefficients.stream()
                            .filter(CoefficientObservation::leavesDistribution)
                            .map(CoefficientObservation::status)
                            .toList()), anomalies,
                    countTypes(anomalies), unallocatedShare(context, references, agreement, window),
                    recommendations(agreement, coefficients, leavings, anomalies), coefficients, leavings));
        }
        return observations;
    }

    /**
     * The days each agreement is taken as applied to the plant: from its most frequent observed date to the day
     * before the next agreement's, or to the end of the analysed range. None when it was never observed.
     */
    private static Map<UUID, LocalDate[]> windows(List<ObservedAgreement> agreements,
                                                  Map<UUID, ObservedDate[]> datesByAgreement, LocalDate analysedTo) {
        List<ObservedAgreement> observed = agreements.stream()
                .filter(agreement -> datesByAgreement.get(agreement.id())[1] != null)
                .sorted(Comparator.comparing(agreement -> datesByAgreement.get(agreement.id())[1].to()))
                .toList();
        Map<UUID, LocalDate[]> windows = new HashMap<>();
        for (int i = 0; i < observed.size(); i++) {
            LocalDate from = datesByAgreement.get(observed.get(i).id())[1].to();
            LocalDate to = i + 1 < observed.size()
                    ? datesByAgreement.get(observed.get(i + 1).id())[1].to().minusDays(1)
                    : analysedTo;
            windows.put(observed.get(i).id(), new LocalDate[]{from, to});
        }
        return windows;
    }

    /**
     * What a supply received under a row (OBS-009): the median of its observed β on its valid days in the row's
     * window. {@link ObservedBeta#NONE} when the row has no window or the supply has no valid day in it.
     */
    private static ObservedBeta observedBeta(NavigableMap<LocalDate, Double> betas, LocalDate[] rowWindow) {
        if (rowWindow == null) {
            return ObservedBeta.NONE;
        }
        return ObservedBeta.of(betas.subMap(rowWindow[0], true, rowWindow[1], true).values());
    }

    /**
     * The plant-valid days in a row's window, 0 when it has none (OBS-013). Never fewer than its supply's valid days
     * there, since those are plant-valid days too.
     */
    private static int windowDays(NavigableMap<LocalDate, Double> plantValid, LocalDate[] rowWindow) {
        return rowWindow == null ? 0 : plantValid.subMap(rowWindow[0], true, rowWindow[1], true).size();
    }

    private static LocalDate firstDay(LocalDate[] rowWindow) {
        return rowWindow == null ? null : rowWindow[0];
    }

    private static LocalDate lastDay(LocalDate[] rowWindow) {
        return rowWindow == null ? null : rowWindow[1];
    }

    /**
     * The days a row is taken as applied to its supply: from its observed date (the last day it may have started)
     * to the end of the agreement's window, or the whole window when the row has no observed date. Null when the
     * agreement has no window or the row starts after it ends.
     */
    private static LocalDate[] rowWindow(ObservedDate observed, LocalDate[] window) {
        if (window == null || window[1].isBefore(window[0])) {
            return null;
        }
        LocalDate from = observed == null ? window[0] : observed.to();
        if (from.isAfter(window[1])) {
            return null;
        }
        return new LocalDate[]{from, window[1]};
    }

    /**
     * 1 − ΣE / ΣG over the plant's valid days in the agreement's window, and the share it registers for the
     * supplies without a valid day, the not-computable ones and the plant's own supply included (OBS-011), both
     * weighted by production. Broken down per supply over the same days and weights (OBS-023): each row counted in
     * the share without data, and each supply with energy in the window and no row, at β 0. Null when no valid day
     * falls in the window.
     */
    private static UnallocatedShare unallocatedShare(Context context, Map<UUID, ObservedSupply> references,
                                                     ObservedAgreement agreement, LocalDate[] window) {
        if (window == null || window[1].isBefore(window[0])) {
            return null;
        }
        // A supply holds at most one row in the agreement (#601): its value counts on every day it has no data.
        List<ObservedCoefficient> rows = new ArrayList<>();
        for (ObservedCoefficient coefficient : context.coefficients()) {
            if (coefficient.sharingAgreementId().equals(agreement.id())
                    && (context.energy().containsKey(coefficient.supplyId())
                    || context.notCounted().containsKey(coefficient.supplyId()))) {
                rows.add(coefficient);
            }
        }
        Map<UUID, SupplyPart> parts = new LinkedHashMap<>();
        // At the stored scale, as the expected β (OBS-012), so the value does not depend on how the row was read.
        rows.forEach(row -> parts.put(row.supplyId(), new SupplyPart(row.supplyId(),
                row.coefficient().setScale(ObservedBeta.SCALE, RoundingMode.HALF_UP), true)));
        context.energy().keySet().forEach(supplyId -> parts.putIfAbsent(supplyId,
                new SupplyPart(supplyId, BigDecimal.ZERO.setScale(ObservedBeta.SCALE), false)));
        double production = 0;
        double energy = 0;
        double weightedShareWithoutData = 0;
        int days = 0;
        for (Map.Entry<LocalDate, Double> day : context.plantValid().subMap(window[0], true, window[1], true).entrySet()) {
            double g = day.getValue();
            production += g;
            days++;
            for (Map<LocalDate, Double> supplyEnergy : context.energy().values()) {
                energy += supplyEnergy.getOrDefault(day.getKey(), 0d);
            }
            double shareWithoutData = 0;
            for (ObservedCoefficient row : rows) {
                Map<LocalDate, Double> supplyEnergy = context.energy().get(row.supplyId());
                if (supplyEnergy == null || !supplyEnergy.containsKey(day.getKey())) {
                    shareWithoutData += row.coefficient().doubleValue();
                }
            }
            weightedShareWithoutData += g * shareWithoutData;
            for (SupplyPart part : parts.values()) {
                part.add(context.energy().get(part.supplyId), day.getKey(), g);
            }
        }
        if (days == 0) {
            return null;
        }
        List<UnallocatedSupplyShare> supplies = new ArrayList<>();
        BigDecimal listedBeta = BigDecimal.ZERO;
        for (SupplyPart part : parts.values()) {
            // A supply without a row is listed only for the energy it received.
            if (part.hasRow || part.energy > 0) {
                supplies.add(new UnallocatedSupplyShare(references.get(part.supplyId), part.registeredBeta,
                        part.weightedWithoutData / production, part.weightedDeviation / production,
                        part.daysWithoutData));
                listedBeta = listedBeta.add(part.registeredBeta);
            }
        }
        supplies.sort(UnallocatedSupplyShare.ORDER);
        return new UnallocatedShare(1 - energy / production, weightedShareWithoutData / production,
                BigDecimal.ONE.subtract(listedBeta).doubleValue(), List.copyOf(supplies), days, window[0], window[1]);
    }

    /**
     * One supply's sums over the agreement's window, before they are divided by ΣG (OBS-023).
     */
    private static final class SupplyPart {

        private final UUID supplyId;
        private final BigDecimal registeredBeta;
        private final boolean hasRow;
        private double weightedWithoutData;
        private double weightedDeviation;
        private double energy;
        private int daysWithoutData;

        private SupplyPart(UUID supplyId, BigDecimal registeredBeta, boolean hasRow) {
            this.supplyId = supplyId;
            this.registeredBeta = registeredBeta;
            this.hasRow = hasRow;
        }

        /**
         * Adds a plant-valid day of production {@code g}: the registered share when the supply has no data that day,
         * else what it received beyond it.
         */
        private void add(Map<LocalDate, Double> supplyEnergy, LocalDate day, double g) {
            Double e = supplyEnergy == null ? null : supplyEnergy.get(day);
            if (e == null) {
                weightedWithoutData += registeredBeta.doubleValue() * g;
                daysWithoutData++;
            } else {
                weightedDeviation += e - registeredBeta.doubleValue() * g;
                energy += e;
            }
        }
    }

    private static List<SharingRecommendation> recommendations(ObservedAgreement agreement,
                                                               List<CoefficientObservation> coefficients,
                                                               List<LeavingObservation> leavings,
                                                               List<SharingAnomaly> anomalies) {
        List<ObservationStatus> statuses = new ArrayList<>();
        coefficients.forEach(row -> statuses.add(row.status()));
        leavings.forEach(row -> statuses.add(row.status()));

        List<SharingRecommendation> recommendations = new ArrayList<>();
        if (statuses.contains(ObservationStatus.APPLIED_DIFFERENT_DATE)
                || statuses.contains(ObservationStatus.NOT_DISTINGUISHABLE)) {
            recommendations.add(SharingRecommendation.SET_DATES);
        }
        boolean anyObserved = statuses.contains(ObservationStatus.APPLIED_SAME_DATE)
                || statuses.contains(ObservationStatus.APPLIED_DIFFERENT_DATE);
        if (!anyObserved && agreement.distributorFileSentOn() == null) {
            recommendations.add(SharingRecommendation.DEACTIVATE);
        }
        if (!anomalies.isEmpty()) {
            recommendations.add(SharingRecommendation.REVIEW_ANOMALIES);
        }
        if (recommendations.isEmpty()) {
            recommendations.add(SharingRecommendation.NONE);
        }
        return recommendations;
    }

    private static ObservedDate earliest(List<ObservedDate> dates) {
        return dates.stream().min(CHRONOLOGICAL).orElse(null);
    }

    /**
     * The date observed most often; a tie goes to the earliest.
     */
    private static ObservedDate mostFrequent(List<ObservedDate> dates) {
        Map<ObservedDate, Integer> counts = new HashMap<>();
        dates.forEach(date -> counts.merge(date, 1, Integer::sum));
        return counts.entrySet().stream()
                .min(Comparator.<Map.Entry<ObservedDate, Integer>>comparingInt(entry -> -entry.getValue())
                        .thenComparing(Map.Entry::getKey, CHRONOLOGICAL))
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    static Map<ObservationStatus, Integer> countStatuses(List<ObservationStatus> statuses) {
        Map<ObservationStatus, Integer> counts = new EnumMap<>(ObservationStatus.class);
        for (ObservationStatus status : ObservationStatus.values()) {
            counts.put(status, 0);
        }
        statuses.forEach(status -> counts.merge(status, 1, Integer::sum));
        return counts;
    }

    static Map<SharingAnomalyType, Integer> countTypes(List<SharingAnomaly> anomalies) {
        Map<SharingAnomalyType, Integer> counts = new EnumMap<>(SharingAnomalyType.class);
        for (SharingAnomalyType type : SharingAnomalyType.values()) {
            counts.put(type, 0);
        }
        anomalies.forEach(anomaly -> counts.merge(anomaly.type(), 1, Integer::sum));
        return counts;
    }
}
