package org.lucoenergia.conluz.domain.production.sharingagreement.observation;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.production.sharingagreement.SharingAgreementStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.lucoenergia.conluz.domain.production.sharingagreement.observation.ObservationFixture.agreementOf;
import static org.lucoenergia.conluz.domain.production.sharingagreement.observation.ObservationFixture.anomaliesOf;
import static org.lucoenergia.conluz.domain.production.sharingagreement.observation.ObservationFixture.day;
import static org.lucoenergia.conluz.domain.production.sharingagreement.observation.ObservationFixture.leavingsOf;
import static org.lucoenergia.conluz.domain.production.sharingagreement.observation.ObservationFixture.rowOf;

/**
 * Unit tests of the observed sharing computation, written from the rules of {@code docs/specs/observed-sharing.md}
 * and the acceptance criteria of #579. Every fixture holds more than one supply and more than one agreement.
 */
class ObservedSharingCalculatorTest {

    private static final LocalDate FROM = day("2024-04-01");
    private static final LocalDate TO = day("2024-06-30");
    private static final LocalDate REGRESSION_CHANGE = day("2024-05-10");

    @Nested
    class ApplicationDates {

        @Test
        @DisplayName("OBS-001 a run of N matching valid days dates the coefficient on the run's first day")
        void runOfNDaysDatesTheCoefficient() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-10"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-10"));
            ObservedCoefficient firstInB = fixture.row(first, b, "0.04", day("2024-05-10"), null);
            ObservedCoefficient secondInB = fixture.row(second, b, "0.05", day("2024-05-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, day("2024-05-10"), TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
            assertThat(rowOf(result, secondInB).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
            assertThat(rowOf(result, firstInB).status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
        }

        @Test
        @DisplayName("OBS-001 fewer than N matching valid days observe nothing")
        void fewerThanNDaysObserveNothing() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            ObservedCoefficient firstInB = fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-05-10"), day("2024-05-11"), 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).observedDate()).isNull();
            assertThat(rowOf(result, firstInB).status()).isEqualTo(ObservationStatus.NOT_OBSERVED);
        }

        @Test
        @DisplayName("OBS-001 a gap before the run yields a range spanning it")
        void gapBeforeTheRunYieldsARange() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            ObservedCoefficient firstInB = fixture.row(first, b, "0.04", day("2024-05-09"), null);
            fixture.row(second, b, "0.02", day("2024-05-09"), null);
            fixture.beta(first, FROM, day("2024-05-07"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);
            fixture.noPlantData(day("2024-05-08"), day("2024-05-09"));

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).observedDate())
                    .isEqualTo(new ObservedDate(day("2024-05-08"), day("2024-05-10")));
            assertThat(rowOf(result, firstInB).status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
        }

        @Test
        @DisplayName("OBS-001 a run starting on the supply's first valid day is open: on or before that day")
        void runOnTheFirstValidDayIsOpen() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2023-01-10"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedCoefficient firstInA = fixture.row(first, a, "0.03", day("2023-01-15"), day("2024-05-10"));
            fixture.row(second, a, "0.02", day("2023-01-15"), day("2024-05-10"));
            fixture.row(first, b, "0.04", day("2024-05-10"), null);
            fixture.row(second, b, "0.05", day("2024-05-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, day("2024-05-10"), TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInA).observedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
        }

        @Test
        @DisplayName("OBS-001 ambiguous days, matching both the current and the new value, widen the new value's range")
        void ambiguousDaysWidenTheRange() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement c = fixture.agreement("C", null);
            fixture.row(first, a, "0.0300", day("2024-03-01"), day("2024-05-10"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-10"));
            ObservedCoefficient firstInC = fixture.row(first, c, "0.0315", day("2024-05-10"), null);
            fixture.row(second, c, "0.02", day("2024-05-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.0300);
            // β around 3.08 %: within 0.1 pp of both 3.00 % and 3.15 %.
            fixture.beta(first, day("2024-05-10"), day("2024-05-10"), 0.0307)
                    .beta(first, day("2024-05-11"), day("2024-05-11"), 0.0309)
                    .beta(first, day("2024-05-12"), day("2024-05-12"), 0.0308)
                    .beta(first, day("2024-05-13"), day("2024-05-13"), 0.0307);
            fixture.beta(first, day("2024-05-14"), TO, 0.0315);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInC).observedDate())
                    .isEqualTo(new ObservedDate(day("2024-05-10"), day("2024-05-14")));
            assertThat(rowOf(result, firstInC).status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
            assertThat(anomaliesOf(result, first)).isEmpty();
        }

        @Test
        @DisplayName("OBS-001 a stored start at 00:00 UTC of the observed local day is the same date")
        void storedStartAtUtcMidnightIsTheSameLocalDay() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            ObservedCoefficient firstInB = fixture.rowAt(first, b, "0.04",
                    day("2024-05-10").atStartOfDay(ZoneOffset.UTC).toInstant(), null);
            fixture.rowAt(second, b, "0.02", day("2024-05-10").atStartOfDay(ZoneOffset.UTC).toInstant(), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).storedValidFrom()).isEqualTo(day("2024-05-10"));
            assertThat(rowOf(result, firstInB).status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
        }
    }

    @Nested
    class ValidDays {

        @Test
        @DisplayName("OBS-001 days one hour short of every expected hour are not used, the 23 hours of a daylight saving day included")
        void daysBelowCoverageAreNotUsed() {
            LocalDate from = day("2024-03-25");
            ObservationFixture fixture = new ObservationFixture(from, day("2024-04-30"));
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-03-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            ObservedCoefficient firstInB = fixture.row(first, b, "0.04", (LocalDate) null, null);
            ObservedCoefficient secondInB = fixture.row(second, b, "0.05", (LocalDate) null, null);
            // S1 moves to B on 30 March: its first day there is published for 23 of 24 hours.
            fixture.beta(first, from, day("2024-03-29"), 0.03).beta(first, day("2024-03-30"), day("2024-04-30"), 0.04)
                    .supplyPublishedHours(first, day("2024-03-30"), 23);
            // S2 moves to B on 31 March, a 23-hour day published for 22 of them.
            fixture.beta(second, from, day("2024-03-30"), 0.02).beta(second, day("2024-03-31"), day("2024-04-30"), 0.05)
                    .supplyPublishedHours(second, day("2024-03-31"), 22);
            // On 4 April the plant supply itself is published for 23 hours only.
            fixture.plantPublishedHours(day("2024-04-04"), 23);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).observedDate())
                    .isEqualTo(new ObservedDate(day("2024-03-30"), day("2024-03-31")));
            assertThat(rowOf(result, secondInB).observedDate())
                    .isEqualTo(new ObservedDate(day("2024-03-31"), day("2024-04-01")));
            // B is applied from 31 March to 30 April: 31 days, less 4 April, when the plant supply is not published.
            assertThat(agreementOf(result, b).unallocatedShare().days()).isEqualTo(30);
        }

        @Test
        @DisplayName("OBS-001 on a large plant the peak power term decides: under 0.5 kWh/kWp the day is not used")
        void largePlantUsesThePeakPowerTerm() {
            // 200 kWp: the threshold is 100 kWh, above the 12 kWh floor.
            assertThat(observedWithProductionOnTheRunsFirstDay(200, 99.99)).isNull();
            assertThat(observedWithProductionOnTheRunsFirstDay(200, 100.0))
                    .isEqualTo(ObservedDate.exact(day("2024-05-10")));
        }

        @Test
        @DisplayName("OBS-001 on an 8 kWp plant the 12 kWh floor decides: under 12 kWh the day is not used")
        void smallPlantUsesTheFloor() {
            // 8 kWp: 0.5 kWh/kWp would accept 4 kWh; the floor requires 12 kWh.
            assertThat(observedWithProductionOnTheRunsFirstDay(8, 11.99)).isNull();
            assertThat(observedWithProductionOnTheRunsFirstDay(8, 12.0))
                    .isEqualTo(ObservedDate.exact(day("2024-05-10")));
        }

        /**
         * B's date when the run of N = 3 days starting on 10 May has the given production on its first day, the
         * other days producing well over the threshold: a run that loses a day is not observed.
         */
        private ObservedDate observedWithProductionOnTheRunsFirstDay(double peakPowerKWp, double productionKWh) {
            ObservationFixture fixture = new ObservationFixture(FROM, TO).peakPowerKWp(peakPowerKWp);
            for (LocalDate day = FROM; !day.isAfter(TO); day = day.plusDays(1)) {
                fixture.production(day, 300);
            }
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            ObservedCoefficient firstInB = fixture.row(first, b, "0.04", day("2024-05-10"), null);
            fixture.row(second, b, "0.02", day("2024-05-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03)
                    .beta(first, day("2024-05-10"), day("2024-05-12"), 0.04)
                    .beta(first, day("2024-05-13"), TO, 0.03);
            fixture.beta(second, FROM, TO, 0.02);
            fixture.production(day("2024-05-10"), productionKWh);
            return rowOf(fixture.calculate(), firstInB).observedDate();
        }
    }

    @Nested
    class Statuses {

        @Test
        @DisplayName("OBS-002 an observed coefficient without a stored start is applied on a different date")
        void undatedObservedCoefficientIsDifferent() {
            ObservationFixture fixture = twoAgreementsWithChangeOn(day("2024-05-10"), null);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, changed).status()).isEqualTo(ObservationStatus.APPLIED_DIFFERENT_DATE);
            assertThat(rowOf(result, changed).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
        }

        @Test
        @DisplayName("OBS-002 an observed coefficient stored on another day is applied on a different date")
        void observedCoefficientStoredOnAnotherDayIsDifferent() {
            ObservationFixture fixture = twoAgreementsWithChangeOn(day("2024-05-10"), day("2024-05-01"));

            assertThat(rowOf(fixture.calculate(), changed).status())
                    .isEqualTo(ObservationStatus.APPLIED_DIFFERENT_DATE);
        }

        @Test
        @DisplayName("OBS-002 an unobserved coefficient of a sent agreement is pending application, of an unsent one not observed")
        void unobservedCoefficientIsPendingOrNotObserved() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement sent = fixture.agreement("Sent", day("2024-06-20"));
            ObservedAgreement unsent = fixture.agreement("Unsent", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            ObservedCoefficient firstInSent = fixture.row(first, sent, "0.04", (LocalDate) null, null);
            fixture.row(second, sent, "0.01", (LocalDate) null, null);
            ObservedCoefficient firstInUnsent = fixture.row(first, unsent, "0.05", (LocalDate) null, null);
            fixture.row(second, unsent, "0.01", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInSent).status()).isEqualTo(ObservationStatus.PENDING_APPLICATION);
            assertThat(rowOf(result, firstInUnsent).status()).isEqualTo(ObservationStatus.NOT_OBSERVED);
        }

        @Test
        @DisplayName("OBS-002 an open date admits a stored date on or before it, and no later one")
        void openDateAdmitsAnEarlierStoredDate() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2023-01-10"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedCoefficient before = fixture.row(first, a, "0.03", day("2023-06-01"), null);
            ObservedCoefficient after = fixture.row(second, a, "0.02", day("2024-04-15"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.05", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, before).status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
            assertThat(rowOf(result, after).status()).isEqualTo(ObservationStatus.APPLIED_DIFFERENT_DATE);
        }

        @Test
        @DisplayName("OBS-002 a supply without any valid day has no data")
        void supplyWithoutValidDayHasNoData() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply silent = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            ObservedCoefficient silentInA = fixture.row(silent, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            ObservedCoefficient silentInB = fixture.row(silent, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, silentInA).status()).isEqualTo(ObservationStatus.NO_DATA);
            assertThat(rowOf(result, silentInB).status()).isEqualTo(ObservationStatus.NO_DATA);
            assertThat(result.analysis().suppliesWithoutData()).containsExactly(silent);
            assertThat(result.analysis().suppliesWithData()).containsExactly(first);
        }

        private ObservedCoefficient changed;

        private ObservationFixture twoAgreementsWithChangeOn(LocalDate change, LocalDate storedValidFrom) {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            changed = fixture.row(first, b, "0.04", storedValidFrom, null);
            fixture.row(second, b, "0.02", storedValidFrom, null);
            fixture.beta(first, FROM, change.minusDays(1), 0.03).beta(first, change, TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);
            return fixture;
        }
    }

    @Nested
    class NotDistinguishable {

        @Test
        @DisplayName("OBS-003 a coefficient equal to the previous observed one is not distinguishable, proposed the agreement's most frequent date")
        void sameValueAsPreviousIsNotDistinguishable() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply third = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(third, a, "0.01", day("2024-03-01"), null);
            ObservedCoefficient unchanged = fixture.row(first, b, "0.0305", (LocalDate) null, null);
            fixture.row(second, b, "0.05", (LocalDate) null, null);
            fixture.row(third, b, "0.04", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, day("2024-05-10"), TO, 0.05);
            fixture.beta(third, FROM, day("2024-05-09"), 0.01).beta(third, day("2024-05-10"), TO, 0.04);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, unchanged).status()).isEqualTo(ObservationStatus.NOT_DISTINGUISHABLE);
            assertThat(rowOf(result, unchanged).proposedDate()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
            assertThat(agreementOf(result, b).mostFrequentObservedDate())
                    .isEqualTo(ObservedDate.exact(day("2024-05-10")));
        }

        @Test
        @DisplayName("OBS-003 undated agreements created out of order are ordered by their sent dates: tie, previous agreement and leaving row")
        void sentDatesOrderUndatedAgreements() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            // Created first, but sent after the other one.
            ObservedAgreement late = fixture.agreement("Late", day("2024-06-15"));
            ObservedAgreement early = fixture.agreement("Early", day("2024-02-01"));
            ObservedCoefficient firstInEarly = fixture.row(first, early, "0.03", (LocalDate) null, null);
            ObservedCoefficient firstInLate = fixture.row(first, late, "0.03", (LocalDate) null, null);
            ObservedCoefficient leavingInEarly = fixture.row(leaving, early, "0.05", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(leaving, FROM, TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            // The tie between two unobserved agreements of the same value goes to the earlier sent one.
            assertThat(rowOf(result, firstInEarly).observedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
            // The later one has Early as previous agreement, with the same value.
            assertThat(rowOf(result, firstInLate).status()).isEqualTo(ObservationStatus.NOT_DISTINGUISHABLE);
            // S2 is absent from Late, which comes after Early: a leaving row, pending since Late was sent.
            assertThat(leavingsOf(result, late, leaving)).singleElement().satisfies(row -> {
                assertThat(row.previousAgreement().id()).isEqualTo(early.id());
                assertThat(row.previousCoefficientId()).isEqualTo(leavingInEarly.id());
                assertThat(row.status()).isEqualTo(ObservationStatus.PENDING_APPLICATION);
            });
        }
    }

    @Nested
    class Anomalies {

        @Test
        @DisplayName("OBS-004 leaving the distribution is matched against the implicit 0 and produces no anomaly")
        void leavingProducesNoAnomaly() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(staying, a, "0.95", day("2024-03-01"), null);
            fixture.row(leaving, a, "0.05", day("2024-03-01"), day("2024-05-10"));
            fixture.row(staying, b, "1", day("2024-05-10"), null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.95).beta(staying, day("2024-05-10"), TO, 1.0);
            fixture.beta(leaving, FROM, day("2024-05-09"), 0.05).beta(leaving, day("2024-05-10"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, leaving)).isEmpty();
            assertThat(anomaliesOf(result, staying)).isEmpty();
        }

        @Test
        @DisplayName("OBS-004 days without energy before a supply's first observation produce no anomaly")
        void noEnergyBeforeTheFirstObservationIsNoAnomaly() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply joining = fixture.supply("S1");
            ObservedSupply other = fixture.supply("S2");
            // No sent date fits S1's application on 15 May, and B is in force by law only after the data.
            ObservedAgreement a = fixture.agreement("A", null);
            ObservedAgreement b = fixture.agreement("B", day("2024-06-15"));
            ObservedCoefficient joiningInA = fixture.row(joining, a, "0.03", day("2024-03-01"), null);
            fixture.row(other, a, "0.02", day("2024-03-01"), null);
            fixture.row(joining, b, "0.04", (LocalDate) null, null);
            fixture.row(other, b, "0.02", (LocalDate) null, null);
            // S1 is in every agreement with a non-zero value, yet receives nothing until 15 May.
            fixture.beta(joining, FROM, day("2024-05-14"), 0.0).beta(joining, day("2024-05-15"), TO, 0.03);
            fixture.beta(other, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, joining)).isEmpty();
            assertThat(rowOf(result, joiningInA).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-15")));
        }

        @Test
        @DisplayName("OBS-004 an unknown coefficient is reported and attributed to the agreement applied before it")
        void unknownCoefficient() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-05-10"), day("2024-05-14"), 0.05);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.UNKNOWN_COEFFICIENT);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
                assertThat(anomaly.end()).isEqualTo(day("2024-05-14"));
                assertThat(anomaly.attributedAgreementId()).isEqualTo(a.id());
            });
        }

        @Test
        @DisplayName("OBS-004 energy received by a supply in no agreement is reported, attributed to none")
        void energyOutsideAgreement() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply member = fixture.supply("S1");
            ObservedSupply outsider = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(member, a, "1", day("2024-03-01"), null);
            fixture.row(member, b, "1", (LocalDate) null, null);
            fixture.beta(member, FROM, TO, 1.0).beta(outsider, day("2024-05-01"), day("2024-05-20"), 0.02);
            fixture.beta(outsider, FROM, day("2024-04-30"), 0.0).beta(outsider, day("2024-05-21"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.unattributedAnomalies()).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.ENERGY_OUTSIDE_AGREEMENT);
                assertThat(anomaly.supply()).isEqualTo(outsider);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-05-01")));
                assertThat(anomaly.end()).isEqualTo(day("2024-05-20"));
            });
        }

        @Test
        @DisplayName("OBS-004 no energy for a supply every agreement gives some is reported after its first observation")
        void noEnergyInAgreement() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-06-25"), TO, 0.0);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.NO_ENERGY_IN_AGREEMENT);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-06-25")));
                // Still going at the end of the data.
                assertThat(anomaly.end()).isNull();
                assertThat(anomaly.attributedAgreementId()).isEqualTo(a.id());
            });
        }

        @Test
        @DisplayName("OBS-004 re-applying a coefficient after a later-started one is reverted, attributed to the later one")
        void reverted() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-04-10"));
            fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-01"));
            fixture.row(first, b, "0.04", day("2024-05-01"), null);
            fixture.row(second, b, "0.02", day("2024-05-01"), null);
            fixture.beta(first, FROM, day("2024-04-30"), 0.03)
                    .beta(first, day("2024-05-01"), day("2024-05-31"), 0.04)
                    .beta(first, day("2024-06-01"), day("2024-06-10"), 0.03)
                    .beta(first, day("2024-06-11"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.REVERTED);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-06-01")));
                assertThat(anomaly.end()).isEqualTo(day("2024-06-10"));
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
            });
        }

        @Test
        @DisplayName("OBS-004 an application before the legal activation date is early, attributed to the agreement applied early")
        void appliedEarly() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-05"));
            fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-10"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-10"));
            fixture.row(first, b, "0.04", day("2024-05-10"), null);
            fixture.row(second, b, "0.02", day("2024-05-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_EARLY);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
                // Sent on 5 May: in force by law from 1 June.
                assertThat(anomaly.end()).isEqualTo(day("2024-05-31"));
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
            });
            assertThat(agreementOf(result, b).anomalies()).hasSize(1);
            assertThat(agreementOf(result, a).anomalies()).isEmpty();
        }

        @Test
        @DisplayName("OBS-004 a change to an agreement not yet observed for the supply is an application, never an anomaly")
        void changeToANotYetObservedAgreementIsNoAnomaly() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            // B is in force by law only after the data, so skipping it is not late.
            ObservedAgreement b = fixture.agreement("B", day("2024-06-15"));
            ObservedAgreement c = fixture.agreement("C", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            ObservedCoefficient firstInC = fixture.row(first, c, "0.05", (LocalDate) null, null);
            fixture.row(second, c, "0.02", (LocalDate) null, null);
            // B is skipped: the supply goes from A straight to C.
            fixture.beta(first, FROM, day("2024-06-09"), 0.03).beta(first, day("2024-06-10"), TO, 0.05);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).isEmpty();
            assertThat(rowOf(result, firstInC).observedDate()).isEqualTo(ObservedDate.exact(day("2024-06-10")));
        }

        @Test
        @DisplayName("OBS-004 ten consecutive anomalous days are one anomaly, two runs separated by matching days are two, with stable ids")
        void anomalousDaysAreMerged() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-05-01"), day("2024-05-10"), 0.06);
            fixture.beta(second, FROM, TO, 0.02)
                    .beta(second, day("2024-05-01"), day("2024-05-04"), 0.07)
                    .beta(second, day("2024-05-07"), day("2024-05-10"), 0.07);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.start().to()).isEqualTo(day("2024-05-01"));
                assertThat(anomaly.end()).isEqualTo(day("2024-05-10"));
            });
            assertThat(anomaliesOf(result, second)).extracting(anomaly -> anomaly.start().to())
                    .containsExactly(day("2024-05-01"), day("2024-05-07"));
            List<SharingAnomaly> again = anomaliesOf(fixture.calculate(), second);
            assertThat(again).extracting(SharingAnomaly::id)
                    .containsExactlyElementsOf(anomaliesOf(result, second).stream().map(SharingAnomaly::id).toList());
        }
    }

    @Nested
    class Recommendations {

        @Test
        @DisplayName("OBS-005 recommendations: set dates, deactivate the synthetic agreement, review anomalies, or none")
        void recommendations() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            // Never sent, with every row before the data.
            ObservedAgreement synthetic = fixture.agreement("Synthetic", null);
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            ObservedAgreement c = fixture.agreement("C", null);
            fixture.row(first, synthetic, "0.01", day("2022-01-01"), day("2023-01-01"));
            fixture.row(second, synthetic, "0.01", day("2022-01-01"), day("2023-01-01"));
            fixture.row(first, a, "0.03", day("2023-01-01"), day("2024-05-10"));
            fixture.row(second, a, "0.02", day("2023-01-01"), day("2024-05-10"));
            // B's change is observed on 10 May but stored on 1 May; S2's unchanged values in B and C are not
            // distinguishable from A's.
            fixture.row(first, b, "0.04", day("2024-05-01"), day("2024-06-10"));
            fixture.row(second, b, "0.02", day("2024-05-01"), day("2024-06-10"));
            fixture.row(first, c, "0.05", day("2024-06-10"), null);
            fixture.row(second, c, "0.02", day("2024-06-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03)
                    .beta(first, day("2024-05-10"), day("2024-06-09"), 0.04)
                    .beta(first, day("2024-06-10"), TO, 0.05);
            fixture.beta(second, FROM, TO, 0.02)
                    .beta(second, day("2024-04-10"), day("2024-04-15"), 0.08);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, synthetic).recommendations())
                    .containsExactly(SharingRecommendation.DEACTIVATE);
            // S2's anomaly in April is attributed to A, applied before it.
            assertThat(agreementOf(result, a).recommendations())
                    .containsExactly(SharingRecommendation.REVIEW_ANOMALIES);
            assertThat(agreementOf(result, b).recommendations())
                    .containsExactly(SharingRecommendation.SET_DATES);
            assertThat(agreementOf(result, c).recommendations())
                    .containsExactly(SharingRecommendation.SET_DATES);
        }

        @Test
        @DisplayName("OBS-005 an agreement whose rows are all observed on their stored dates gets none; several apply in order")
        void noneAndSeveralInOrder() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            ObservedAgreement c = fixture.agreement("C", day("2024-06-15"));
            fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-10"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-10"));
            fixture.row(first, b, "0.04", day("2024-05-10"), day("2024-06-10"));
            fixture.row(second, b, "0.05", day("2024-05-10"), day("2024-06-10"));
            // C is applied on 10 June, before its file was sent, and stored nowhere.
            fixture.row(first, c, "0.06", (LocalDate) null, null);
            fixture.row(second, c, "0.05", (LocalDate) null, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03)
                    .beta(first, day("2024-05-10"), day("2024-06-09"), 0.04)
                    .beta(first, day("2024-06-10"), TO, 0.06);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, day("2024-05-10"), TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, b).recommendations()).containsExactly(SharingRecommendation.NONE);
            assertThat(agreementOf(result, c).recommendations())
                    .containsExactly(SharingRecommendation.SET_DATES, SharingRecommendation.REVIEW_ANOMALIES);
        }
    }

    @Nested
    class Scope {

        @Test
        @DisplayName("OBS-006 draft agreements are ignored")
        void draftAgreementsAreIgnored() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement draft = fixture.agreement("Draft", SharingAgreementStatus.DRAFT, null);
            ObservedAgreement superseded = fixture.agreement("Old", SharingAgreementStatus.SUPERSEDED,
                    day("2023-03-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, draft, "0.05", (LocalDate) null, null);
            fixture.row(second, draft, "0.02", (LocalDate) null, null);
            fixture.row(first, superseded, "0.01", day("2023-03-01"), day("2024-03-01"));
            fixture.row(second, superseded, "0.01", day("2023-03-01"), day("2024-03-01"));
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-05-10"), day("2024-05-14"), 0.05);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.agreements()).extracting(observation -> observation.agreement().name())
                    .containsExactly("Old", "A");
            // Matching only the draft's value is matching nothing.
            assertThat(anomaliesOf(result, first)).extracting(SharingAnomaly::type)
                    .containsExactly(SharingAnomalyType.UNKNOWN_COEFFICIENT);
        }

        @Test
        @DisplayName("OBS-006 the plant supply is never analysed as a consumer")
        void plantSupplyIsNeverAConsumer() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            fixture.agreement("B", null);
            fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, a, "0.5", day("2024-03-01"), null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.5).beta(plant, FROM, TO, 0.3);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.analysis().suppliesWithData()).containsExactly(first, second);
            assertThat(result.analysis().suppliesWithoutData()).isEmpty();
            assertThat(anomaliesOf(result, plant)).isEmpty();
        }

        @Test
        @DisplayName("OBS-006 without data from the plant supply the plant is not computable")
        void plantSupplyWithoutDataIsNotComputable() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO).plantWithoutData();
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, b, "0.5", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.5);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.analysis().computable()).isFalse();
            assertThat(result.analysis().notComputableReason())
                    .isEqualTo(NotComputableReason.PLANT_SUPPLY_WITHOUT_DATA);
            assertThat(result.agreements()).hasSize(2)
                    .allSatisfy(observation -> {
                        assertThat(observation.coefficients()).isEmpty();
                        assertThat(observation.recommendations()).isEmpty();
                    });
        }

        @Test
        @DisplayName("OBS-006 a supply with coefficients in two plants is not computable and kept out of Σβ")
        void supplyInTwoPlantsIsNotComputable() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply shared = fixture.notComputableSupply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            fixture.agreement("B", null);
            ObservedCoefficient firstInA = fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, a, "0.3", day("2024-03-01"), null);
            fixture.row(shared, a, "0.2", day("2024-03-01"), null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.3);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.analysis().notComputableSupplies()).containsExactly(shared);
            assertThat(agreementOf(result, a).coefficients()).extracting(CoefficientObservation::supply)
                    .containsExactly(first, second);
            UnallocatedShare share = agreementOf(result, a).unallocatedShare();
            assertThat(share.unallocated()).isCloseTo(0.2, org.assertj.core.data.Offset.offset(1e-9));
            assertThat(share.registeredShareWithoutData()).isCloseTo(0.2, org.assertj.core.data.Offset.offset(1e-9));
            assertThat(rowOf(result, firstInA).observedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
        }

        @Test
        @DisplayName("OBS-007 an agreement's slice is its part of the plant result, and nothing else")
        void sliceIsThePlantsPart() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, a, "0.5", day("2024-03-01"), null);
            fixture.row(first, b, "0.6", (LocalDate) null, null);
            fixture.row(second, b, "0.4", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.5);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.sliceFor(b.id())).hasValueSatisfying(slice -> {
                assertThat(slice.agreement()).isEqualTo(agreementOf(result, b));
                assertThat(slice.analysis()).isEqualTo(result.analysis());
                assertThat(slice.consecutiveDays()).isEqualTo(result.consecutiveDays());
            });
            assertThat(result.sliceFor(java.util.UUID.randomUUID())).isEmpty();
        }

        @Test
        @DisplayName("OBS-001 a run must last at least one valid day")
        void runLastsAtLeastOneDay() {
            assertThatThrownBy(() -> new ObservedSharingCalculator(0)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class Leavings {

        @Test
        @DisplayName("OBS-008 a supply leaving in B after A was observed is a leaving row of B, applied on the same date when A's row ends there")
        void leavingOnTheStoredEnd() {
            assertThat(leavingStatusWithStoredEnd(day("2024-05-10")).status())
                    .isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
        }

        @Test
        @DisplayName("OBS-008 a leaving row whose previous row is open or ends another day is applied on a different date")
        void leavingWithAnotherEnd() {
            assertThat(leavingStatusWithStoredEnd(null).status()).isEqualTo(ObservationStatus.APPLIED_DIFFERENT_DATE);
            assertThat(leavingStatusWithStoredEnd(day("2024-05-20")).status())
                    .isEqualTo(ObservationStatus.APPLIED_DIFFERENT_DATE);
        }

        @Test
        @DisplayName("OBS-008 a supply never observed with the previous agreement has no leaving row")
        void neverObservedHasNoLeavingRow() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(staying, a, "0.95", day("2024-03-01"), day("2024-05-10"));
            fixture.row(leaving, a, "0.05", day("2024-03-01"), day("2024-05-10"));
            fixture.row(staying, b, "1", day("2024-05-10"), null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.95).beta(staying, day("2024-05-10"), TO, 1.0);
            // S2's data only starts after it left.
            fixture.beta(leaving, day("2024-05-20"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, b).leavingRows()).isEmpty();
        }

        @Test
        @DisplayName("OBS-004 OBS-008 a leaving before the agreement's legal activation date is early, attributed to the leaving agreement")
        void leavingEarly() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-05"));
            fixture.row(staying, a, "0.95", day("2024-03-01"), day("2024-05-10"));
            fixture.row(leaving, a, "0.05", day("2024-03-01"), day("2024-05-10"));
            fixture.row(staying, b, "1", day("2024-05-10"), null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.95).beta(staying, day("2024-05-10"), TO, 1.0);
            fixture.beta(leaving, FROM, day("2024-05-09"), 0.05).beta(leaving, day("2024-05-10"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, leaving)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_EARLY);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
                // Sent on 5 May: in force by law from 1 June.
                assertThat(anomaly.end()).isEqualTo(day("2024-05-31"));
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
            });
        }

        private LeavingObservation leavingStatusWithStoredEnd(LocalDate storedEnd) {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(staying, a, "0.95", day("2024-03-01"), day("2024-05-10"));
            ObservedCoefficient leavingInA = fixture.row(leaving, a, "0.05", day("2024-03-01"), storedEnd);
            fixture.row(staying, b, "1", day("2024-05-10"), null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.95).beta(staying, day("2024-05-10"), TO, 1.0);
            fixture.beta(leaving, FROM, day("2024-05-09"), 0.05).beta(leaving, day("2024-05-10"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            List<LeavingObservation> rows = leavingsOf(result, b, leaving);
            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.previousAgreement().id()).isEqualTo(a.id());
                assertThat(row.previousCoefficientId()).isEqualTo(leavingInA.id());
                assertThat(row.observedLeavingDate()).isEqualTo(ObservedDate.exact(day("2024-05-10")));
                assertThat(row.storedValidTo()).isEqualTo(storedEnd);
            });
            assertThat(anomaliesOf(result, leaving)).isEmpty();
            return rows.get(0);
        }
    }

    @Nested
    class ObservedBetas {

        private static final LocalDate CHANGE = day("2024-05-10");

        @Test
        @DisplayName("OBS-009 a coefficient row reports the median of its supply's daily β over the agreement's window, an odd count")
        void rowOverAnOddCount() {
            Rows rows = twoAgreements();

            // A's window runs from its open date (on or before FROM) to the day before B's: 19 days at 2.98 % and
            // 20 at 3.02 %, so the 20th of 39 is the first at 3.02 %.
            assertThat(rowOf(rows.result(), rows.firstInA()).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.030200"), 39));
            assertThat(rowOf(rows.result(), rows.secondInA()).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.020000"), 39));
        }

        @Test
        @DisplayName("OBS-009 a coefficient row reports the median of its supply's daily β over the agreement's window, an even count")
        void rowOverAnEvenCount() {
            Rows rows = twoAgreements();

            // B's window runs from its observed date to the end of the range: 26 days at 3.99 % and 26 at 4.01 %.
            assertThat(rowOf(rows.result(), rows.firstInB()).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.040000"), 52));
            assertThat(rowOf(rows.result(), rows.secondInB()).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.050000"), 52));
        }

        @Test
        @DisplayName("OBS-009 a row with an observed date rests on the supply's days from that date to the end of the agreement's window")
        void observedRowStartsOnItsObservedDate() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply third = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            fixture.row(third, a, "0.01", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.row(second, b, "0.05", CHANGE, null);
            ObservedCoefficient thirdInB = fixture.row(third, b, "0.06", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, CHANGE, TO, 0.05);
            // S3 moves to B ten days after the others: its row leaves out the 10 days still at A's value.
            fixture.beta(third, FROM, day("2024-05-19"), 0.01).beta(third, day("2024-05-20"), TO, 0.06);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, thirdInB).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-20")));
            assertThat(rowOf(result, thirdInB).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.060000"), 42));
        }

        @Test
        @DisplayName("OBS-009 a leaving row reports the median over the leaving agreement's window: 0 after the leaving")
        void leavingRowOverTheLeavingAgreementsWindow() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(staying, a, "0.95", day("2024-03-01"), CHANGE);
            fixture.row(leaving, a, "0.05", day("2024-03-01"), CHANGE);
            fixture.row(staying, b, "1", CHANGE, null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.95).beta(staying, CHANGE, TO, 1.0);
            // A trickle on the first two days after the leaving does not move the median.
            fixture.beta(leaving, FROM, day("2024-05-09"), 0.05).beta(leaving, CHANGE, TO, 0.0)
                    .beta(leaving, CHANGE, day("2024-05-11"), 0.0005);

            PlantSharingObservation result = fixture.calculate();

            assertThat(leavingsOf(result, b, leaving)).singleElement().satisfies(row ->
                    assertThat(row.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.000000"), 52)));
        }

        @Test
        @DisplayName("OBS-009 an anomaly reports the median over its own valid days: a 5-day unknown coefficient at 4.12 % reports 4.12 %")
        void streakOverItsValidDays() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-05-10"), day("2024-05-15"), 0.0412);
            fixture.beta(second, FROM, TO, 0.02);
            // Not a valid day: inside the anomaly's dates, but not one of its days.
            fixture.production(day("2024-05-12"), 1.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.UNKNOWN_COEFFICIENT);
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.041200"), 5));
            });
        }

        @Test
        @DisplayName("OBS-009 an anomaly open until the end of the data reports the median up to the supply's last valid day")
        void openStreakUpToTheLastValidDay() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", (LocalDate) null, null);
            fixture.row(second, b, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(first, day("2024-06-25"), TO, 0.0);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.NO_ENERGY_IN_AGREEMENT);
                assertThat(anomaly.end()).isNull();
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.000000"), 6));
            });
        }

        @Test
        @DisplayName("OBS-009 a reverted application reports the median over the valid days it lasted")
        void revertedOverItsExtent() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-04-10"));
            fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-01"));
            fixture.row(first, b, "0.04", day("2024-05-01"), null);
            fixture.row(second, b, "0.02", day("2024-05-01"), null);
            fixture.beta(first, FROM, day("2024-04-30"), 0.03)
                    .beta(first, day("2024-05-01"), day("2024-05-31"), 0.04)
                    .beta(first, day("2024-06-01"), day("2024-06-10"), 0.0302)
                    .beta(first, day("2024-06-11"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.REVERTED);
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.030200"), 10));
            });
        }

        @Test
        @DisplayName("OBS-009 an early application reports the median over the valid days before the legal activation date")
        void appliedEarlyOverItsExtent() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-05"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.row(second, b, "0.02", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03)
                    .beta(first, CHANGE, day("2024-05-31"), 0.0402)
                    .beta(first, day("2024-06-01"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_EARLY);
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.040200"), 22));
            });
        }

        @Test
        @DisplayName("OBS-009 the rows of an agreement never observed applied report null over 0 days, like its 1 − Σβ")
        void agreementWithoutWindowIsNull() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            fixture.agreement("B", day("2024-05-01"));
            ObservedAgreement never = fixture.agreement("C", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, never, "0.07", (LocalDate) null, null);
            fixture.row(second, never, "0.02", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.03).beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, never).unallocatedShare()).isNull();
            assertThat(agreementOf(result, never).coefficients()).hasSize(2)
                    .allSatisfy(row -> assertThat(row.observedBeta()).isEqualTo(new ObservedBeta(null, 0)));
        }

        @Test
        @DisplayName("OBS-009 a supply without a valid day in the agreement's window reports null over 0 days")
        void supplyWithoutValidDayInTheWindowIsNull() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply gone = fixture.supply("S2");
            ObservedSupply silent = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            ObservedCoefficient goneInA = fixture.row(gone, a, "0.01", day("2024-03-01"), CHANGE);
            ObservedCoefficient silentInA = fixture.row(silent, a, "0.01", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            ObservedCoefficient goneInB = fixture.row(gone, b, "0.01", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04);
            // S2's data stops before B's window; S3 has none.
            fixture.beta(gone, FROM, day("2024-05-09"), 0.01);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, goneInA).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.010000"), 39));
            assertThat(rowOf(result, goneInB).observedBeta()).isEqualTo(new ObservedBeta(null, 0));
            assertThat(rowOf(result, silentInA).status()).isEqualTo(ObservationStatus.NO_DATA);
            assertThat(rowOf(result, silentInA).observedBeta()).isEqualTo(new ObservedBeta(null, 0));
        }

        @Test
        @DisplayName("OBS-009 a plant that is not computable has no row and no anomaly to report an observed β on")
        void notComputablePlantHasNothingToReportOn() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO).plantWithoutData();
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.beta(first, FROM, TO, 0.0412).beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.analysis().computable()).isFalse();
            assertThat(result.unattributedAnomalies()).isEmpty();
            assertThat(result.agreements()).hasSize(2).allSatisfy(observation -> {
                assertThat(observation.coefficients()).isEmpty();
                assertThat(observation.leavingRows()).isEmpty();
                assertThat(observation.anomalies()).isEmpty();
            });
        }

        @Test
        @DisplayName("OBS-009 a row applied after more than half of the agreement's window reports its registered value, not the previous one")
        void lateRowReportsItsRegisteredValue() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply late = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(late, a, "0.01", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            ObservedCoefficient lateInB = fixture.row(late, b, "0.06", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04);
            // B's window runs from 10 May to 30 June, 52 days: S2 is still at A's value on the first 31 of them.
            fixture.beta(late, FROM, day("2024-06-09"), 0.01).beta(late, day("2024-06-10"), TO, 0.06);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, lateInB).status()).isEqualTo(ObservationStatus.APPLIED_DIFFERENT_DATE);
            assertThat(rowOf(result, lateInB).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.060000"), 21));
        }

        @Test
        @DisplayName("OBS-009 a leaving row reports ≈ 0 from its own leaving date, not over the days the supply still received energy")
        void leavingRowFromItsOwnLeavingDate() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(staying, a, "0.95", day("2024-03-01"), CHANGE);
            fixture.row(leaving, a, "0.05", day("2024-03-01"), CHANGE);
            fixture.row(staying, b, "1", CHANGE, null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.95).beta(staying, CHANGE, TO, 1.0);
            // S2 keeps receiving A's value for 31 of B's 52 days, then leaves on 10 June.
            fixture.beta(leaving, FROM, day("2024-06-09"), 0.05).beta(leaving, day("2024-06-10"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(leavingsOf(result, b, leaving)).singleElement().satisfies(row -> {
                assertThat(row.observedLeavingDate()).isEqualTo(ObservedDate.exact(day("2024-06-10")));
                assertThat(row.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.000000"), 21));
            });
        }

        @Test
        @DisplayName("OBS-009 a row whose observed date falls after the end of the agreement's window reports null over 0 days")
        void rowStartingAfterTheWindowIsNull() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply newcomer = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            ObservedCoefficient newcomerInA = fixture.row(newcomer, a, "0.07", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.row(second, b, "0.05", CHANGE, null);
            ObservedCoefficient newcomerInB = fixture.row(newcomer, b, "0.07", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, CHANGE, TO, 0.05);
            // S3 receives nothing until 15 May, after A's window ends on 9 May.
            fixture.beta(newcomer, FROM, day("2024-05-14"), 0.0).beta(newcomer, day("2024-05-15"), TO, 0.07);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, newcomerInA).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-15")));
            assertThat(rowOf(result, newcomerInA).observedBeta()).isEqualTo(new ObservedBeta(null, 0));
            // Not observed on its own, the row in B keeps B's whole window.
            assertThat(rowOf(result, newcomerInB).status()).isEqualTo(ObservationStatus.NOT_DISTINGUISHABLE);
            assertThat(rowOf(result, newcomerInB).observedBeta())
                    .isEqualTo(new ObservedBeta(new BigDecimal("0.070000"), 52));
        }

        private Rows twoAgreements() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedCoefficient firstInA = fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            ObservedCoefficient secondInA = fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            ObservedCoefficient firstInB = fixture.row(first, b, "0.04", CHANGE, null);
            ObservedCoefficient secondInB = fixture.row(second, b, "0.05", CHANGE, null);
            fixture.beta(first, FROM, day("2024-04-19"), 0.0298)
                    .beta(first, day("2024-04-20"), day("2024-05-09"), 0.0302)
                    .beta(first, CHANGE, day("2024-06-04"), 0.0399)
                    .beta(first, day("2024-06-05"), TO, 0.0401);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, CHANGE, TO, 0.05);
            return new Rows(fixture.calculate(), firstInA, secondInA, firstInB, secondInB);
        }

        private record Rows(PlantSharingObservation result, ObservedCoefficient firstInA,
                            ObservedCoefficient secondInA, ObservedCoefficient firstInB,
                            ObservedCoefficient secondInB) {
        }
    }

    @Nested
    class StoredPeriods {

        @Test
        @DisplayName("OBS-010 a coefficient row reports its stored period as local days: a closed end exclusive, an open one null")
        void storedPeriod() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedCoefficient closed = fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-10"));
            // Stored at 00:00 UTC, 02:00 in Madrid: the same local day.
            ObservedCoefficient atUtcMidnight = fixture.rowAt(second, a, "0.02",
                    Instant.parse("2024-03-01T00:00:00Z"), Instant.parse("2024-05-10T00:00:00Z"));
            ObservedCoefficient open = fixture.row(first, b, "0.04", day("2024-05-10"), null);
            fixture.row(second, b, "0.05", day("2024-05-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, day("2024-05-10"), TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, closed).storedValidFrom()).isEqualTo(day("2024-03-01"));
            assertThat(rowOf(result, closed).storedValidTo()).isEqualTo(day("2024-05-10"));
            assertThat(rowOf(result, atUtcMidnight).storedValidFrom()).isEqualTo(day("2024-03-01"));
            assertThat(rowOf(result, atUtcMidnight).storedValidTo()).isEqualTo(day("2024-05-10"));
            assertThat(rowOf(result, open).storedValidTo()).isNull();
        }
    }

    @Nested
    class PlantSupplyRows {

        private static final Offset<Double> PRECISION = Offset.offset(1e-9);

        @Test
        @DisplayName("OBS-011 a plant supply's coefficient is listed as not observable, with its stored period, and counted")
        void plantSupplyRowIsNotObservable() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(first, b, "0.6", day("2024-05-01"), null);
            fixture.row(second, b, "0.39", day("2024-05-01"), null);
            ObservedCoefficient plantInB = fixture.row(plant, b, "0.01", day("2024-05-01"), day("2024-07-01"));
            fixture.beta(first, FROM, day("2024-04-30"), 0.5).beta(first, day("2024-05-01"), TO, 0.6);
            fixture.beta(second, FROM, day("2024-04-30"), 0.5).beta(second, day("2024-05-01"), TO, 0.39);

            PlantSharingObservation result = fixture.calculate();

            CoefficientObservation row = rowOf(result, plantInB);
            assertThat(row.supply()).isEqualTo(plant);
            assertThat(row.coefficient()).isEqualByComparingTo("0.01");
            assertThat(row.status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
            assertThat(row.storedValidFrom()).isEqualTo(day("2024-05-01"));
            assertThat(row.storedValidTo()).isEqualTo(day("2024-07-01"));
            assertThat(row.observedDate()).isNull();
            assertThat(row.proposedDate()).isNull();
            assertThat(row.observedBeta()).isEqualTo(ObservedBeta.NONE);
            assertThat(agreementOf(result, b).coefficients()).extracting(CoefficientObservation::supply)
                    .containsExactlyInAnyOrder(plant, first, second);
            assertThat(agreementOf(result, b).coefficientStatusCounts())
                    .containsEntry(ObservationStatus.NOT_OBSERVABLE, 1)
                    .containsEntry(ObservationStatus.APPLIED_SAME_DATE, 2);
            assertThat(agreementOf(result, a).coefficientStatusCounts())
                    .containsEntry(ObservationStatus.NOT_OBSERVABLE, 0);
            assertThat(agreementOf(result, b).leavingStatusCounts())
                    .containsEntry(ObservationStatus.NOT_OBSERVABLE, 0);
        }

        @Test
        @DisplayName("OBS-002 a row of the plant's own supply is not observable, never no data, while a consumer without valid days is")
        void plantSupplyRowIsNeverNoData() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply silent = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            fixture.agreement("B", null);
            fixture.row(first, a, "0.9", day("2024-03-01"), null);
            ObservedCoefficient silentInA = fixture.row(silent, a, "0.09", day("2024-03-01"), null);
            ObservedCoefficient plantInA = fixture.row(plant, a, "0.01", day("2024-03-01"), null);
            fixture.beta(first, FROM, TO, 0.9);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, silentInA).status()).isEqualTo(ObservationStatus.NO_DATA);
            assertThat(rowOf(result, plantInA).status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
            assertThat(result.analysis().suppliesWithoutData()).containsExactly(silent);
        }

        @Test
        @DisplayName("OBS-011 the plant supply's row counts in the share without data on every plant-valid day of the applied window, whatever its stored period")
        void shareWithoutDataCountsTheRowOnEveryDay() {
            // The plant produces twice as much in June, so a share counted only from the stored start would differ.
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            for (LocalDate day = day("2024-06-01"); !day.isAfter(TO); day = day.plusDays(1)) {
                fixture.production(day, 200);
            }
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(first, b, "0.6", day("2024-05-01"), null);
            fixture.row(second, b, "0.38", day("2024-05-01"), null);
            // Stored from 1 June, a month after B was observed applied.
            fixture.row(plant, b, "0.02", day("2024-06-01"), null);
            fixture.beta(first, FROM, day("2024-04-30"), 0.5).beta(first, day("2024-05-01"), TO, 0.6);
            fixture.beta(second, FROM, day("2024-04-30"), 0.5).beta(second, day("2024-05-01"), TO, 0.38);

            PlantSharingObservation result = fixture.calculate();

            // B is applied from 2024-05-01: 31 days at 100 kWh and 30 at 200 kWh, all under 2 %.
            UnallocatedShare share = agreementOf(result, b).unallocatedShare();
            assertThat(share.days()).isEqualTo(61);
            assertThat(share.registeredShareWithoutData()).isCloseTo(0.02, PRECISION);
            // A holds no row of the plant supply.
            assertThat(agreementOf(result, a).unallocatedShare().registeredShareWithoutData())
                    .isCloseTo(0, PRECISION);
        }

        @Test
        @DisplayName("OBS-011 the plant supply's coefficient counts as without data, and 1 − Σβ does not change")
        void plantCoefficientCountsAsWithoutData() {
            UnallocatedShare without = shareOfB(false);
            UnallocatedShare with = shareOfB(true);

            assertThat(with.registeredShareWithoutData())
                    .isCloseTo(without.registeredShareWithoutData() + 0.01, PRECISION);
            assertThat(with.unallocated()).isEqualTo(without.unallocated());
            assertThat(with.days()).isEqualTo(without.days());
        }

        private UnallocatedShare shareOfB(boolean plantHoldsARow) {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply silent = fixture.supply("S3");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(first, b, "0.6", day("2024-05-01"), null);
            fixture.row(second, b, "0.34", day("2024-05-01"), null);
            fixture.row(silent, b, "0.05", day("2024-05-01"), null);
            if (plantHoldsARow) {
                fixture.row(plant, b, "0.01", day("2024-05-01"), null);
            }
            fixture.beta(first, FROM, day("2024-04-30"), 0.5).beta(first, day("2024-05-01"), TO, 0.6);
            fixture.beta(second, FROM, day("2024-04-30"), 0.5).beta(second, day("2024-05-01"), TO, 0.34);
            return agreementOf(fixture.calculate(), b).unallocatedShare();
        }

        @Test
        @DisplayName("OBS-011 a production month's shape: the plant supply's 0.3167 % coefficient explains the unallocated share up to rounding")
        void productionMonthShapeIsExplained() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply withoutData = fixture.supply("S3");
            ObservedSupply alsoWithoutData = fixture.supply("S4");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement synthetic = fixture.agreement("Synthetic", null);
            ObservedAgreement second2026 = fixture.agreement("Second", day("2024-03-01"));
            fixture.row(first, synthetic, "0.7", (LocalDate) null, null);
            fixture.row(second, synthetic, "0.3", (LocalDate) null, null);
            // Registered for the supplies with data: 0.9435, which is what they receive.
            fixture.row(first, second2026, "0.5", day("2024-03-01"), null);
            fixture.row(second, second2026, "0.4435", day("2024-03-01"), null);
            fixture.row(withoutData, second2026, "0.020000", day("2024-03-01"), null);
            fixture.row(alsoWithoutData, second2026, "0.033333", day("2024-03-01"), null);
            fixture.row(plant, second2026, "0.003167", day("2024-03-01"), null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.4435);

            UnallocatedShare share = agreementOf(fixture.calculate(), second2026).unallocatedShare();

            assertThat(share.unallocated()).isCloseTo(0.0565, Offset.offset(1e-6));
            assertThat(share.registeredShareWithoutData()).isCloseTo(0.0565, Offset.offset(1e-6));
            assertThat(share.unallocated() - share.registeredShareWithoutData())
                    .isCloseTo(0, Offset.offset(1e-6));
        }

        @Test
        @DisplayName("OBS-011 the plant supply gets no β, anomaly, leaving row or recommendation, whatever its own data")
        void plantSupplyIsNeverObserved() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-04-10"));
            fixture.row(first, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.49", day("2024-03-01"), day("2024-05-01"));
            // Held in A, absent from B: a consumer would leave in B.
            ObservedCoefficient plantInA = fixture.row(plant, a, "0.01", (LocalDate) null, day("2024-03-15"));
            fixture.row(first, b, "0.6", day("2024-05-01"), null);
            fixture.row(second, b, "0.4", day("2024-05-01"), null);
            fixture.beta(first, FROM, day("2024-04-30"), 0.5).beta(first, day("2024-05-01"), TO, 0.6);
            fixture.beta(second, FROM, day("2024-04-30"), 0.49).beta(second, day("2024-05-01"), TO, 0.4);
            // Its own data matches its row in A, then nothing: it must not be read as a consumer.
            fixture.beta(plant, FROM, day("2024-04-30"), 0.01).beta(plant, day("2024-05-01"), TO, 0.3);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, plantInA).status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
            assertThat(rowOf(result, plantInA).observedBeta()).isEqualTo(ObservedBeta.NONE);
            assertThat(leavingsOf(result, b, plant)).isEmpty();
            assertThat(anomaliesOf(result, plant)).isEmpty();
            assertThat(result.analysis().suppliesWithData()).containsExactly(first, second);
            // Its stored dates differ from anything observed, yet nothing asks to set them.
            assertThat(agreementOf(result, a).recommendations()).containsExactly(SharingRecommendation.NONE);
            assertThat(agreementOf(result, b).recommendations()).containsExactly(SharingRecommendation.NONE);
        }

        @Test
        @DisplayName("OBS-011 an unsent agreement whose only coefficient is the plant supply's is still to deactivate")
        void onlyPlantCoefficientIsNotObserved() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement plantOnly = fixture.agreement("Plant only", null);
            fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, a, "0.5", day("2024-03-01"), null);
            ObservedCoefficient plantRow = fixture.row(plant, plantOnly, "1", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.5);

            PlantSharingObservation result = fixture.calculate();

            AgreementObservation observation = agreementOf(result, plantOnly);
            assertThat(observation.coefficients()).extracting(CoefficientObservation::coefficientId)
                    .containsExactly(plantRow.id());
            assertThat(observation.coefficientStatusCounts()).containsEntry(ObservationStatus.NOT_OBSERVABLE, 1);
            assertThat(observation.recommendations()).containsExactly(SharingRecommendation.DEACTIVATE);
            assertThat(observation.mostFrequentObservedDate()).isNull();
            assertThat(observation.unallocatedShare()).isNull();
        }

        @Test
        @DisplayName("OBS-011 an agreement's slice holds the plant supply's row exactly as the plant result does")
        void sliceHoldsThePlantSupplyRow() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, a, "0.5", day("2024-03-01"), null);
            fixture.row(first, b, "0.6", (LocalDate) null, null);
            fixture.row(second, b, "0.39", (LocalDate) null, null);
            ObservedCoefficient plantInB = fixture.row(plant, b, "0.01", (LocalDate) null, null);
            fixture.beta(first, FROM, TO, 0.5).beta(second, FROM, TO, 0.5);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.sliceFor(b.id())).hasValueSatisfying(slice -> {
                assertThat(slice.agreement()).isEqualTo(agreementOf(result, b));
                assertThat(slice.agreement().coefficients()).contains(rowOf(result, plantInB));
            });
            assertThat(rowOf(result, plantInB).status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
        }

        @Test
        @DisplayName("OBS-011 a plant that is not computable lists no row, the plant supply's included")
        void notComputablePlantListsNoPlantSupplyRow() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO).plantWithoutData();
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            fixture.agreement("B", null);
            fixture.row(first, a, "0.5", day("2024-03-01"), null);
            fixture.row(second, a, "0.49", day("2024-03-01"), null);
            fixture.row(plant, a, "0.01", day("2024-03-01"), null);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.agreements()).hasSize(2).allSatisfy(observation -> {
                assertThat(observation.coefficients()).isEmpty();
                assertThat(observation.coefficientStatusCounts()).containsEntry(ObservationStatus.NOT_OBSERVABLE, 0);
            });
        }
    }

    @Nested
    class ExpectedBeta {

        private static final LocalDate CHANGE = day("2024-05-10");

        @Test
        @DisplayName("OBS-012 an unknown coefficient attributed to B reports the supply's value in B as expected, next to what it received")
        void unknownCoefficientReportsTheValueInTheAttributedAgreement() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.0315", CHANGE, null);
            fixture.row(second, b, "0.02", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.0315)
                    .beta(first, day("2024-06-01"), day("2024-06-05"), 0.025);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.UNKNOWN_COEFFICIENT);
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.031500"));
                assertThat(anomaly.observedBeta().value()).isEqualTo(new BigDecimal("0.025000"));
            });
        }

        @Test
        @DisplayName("OBS-012 no energy in an agreement reports the supply's value in the agreement it is attributed to")
        void noEnergyReportsTheValueInTheAttributedAgreement() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.row(second, b, "0.05", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04)
                    .beta(first, day("2024-06-20"), TO, 0.0);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, CHANGE, TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.NO_ENERGY_IN_AGREEMENT);
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.040000"));
            });
        }

        @Test
        @DisplayName("OBS-012 a reverted application reports the value of the later agreement it is attributed to, not the value it reverts to")
        void revertedReportsTheLaterAgreementsValue() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-04-10"));
            fixture.row(first, a, "0.03", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.02", day("2024-03-01"), day("2024-05-01"));
            fixture.row(first, b, "0.04", day("2024-05-01"), null);
            fixture.row(second, b, "0.02", day("2024-05-01"), null);
            fixture.beta(first, FROM, day("2024-04-30"), 0.03)
                    .beta(first, day("2024-05-01"), day("2024-05-31"), 0.04)
                    .beta(first, day("2024-06-01"), day("2024-06-10"), 0.03)
                    .beta(first, day("2024-06-11"), TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.REVERTED);
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.040000"));
                // What it reverted to is what it received, not what it should have received.
                assertThat(anomaly.expectedBeta()).isNotEqualByComparingTo(new BigDecimal("0.03"));
                assertThat(anomaly.observedBeta().value()).isEqualTo(new BigDecimal("0.030000"));
            });
        }

        @Test
        @DisplayName("OBS-012 an anomaly attributed to an agreement the supply holds no row in reports 0: an unknown coefficient after leaving")
        void attributedToAnAgreementWithoutARowReportsZero() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply staying = fixture.supply("S1");
            ObservedSupply leaving = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(staying, a, "0.97", day("2024-03-01"), CHANGE);
            fixture.row(leaving, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(staying, b, "1", CHANGE, null);
            fixture.beta(staying, FROM, day("2024-05-09"), 0.97).beta(staying, CHANGE, TO, 1.0);
            // Leaves in B, then receives a share no agreement registers.
            fixture.beta(leaving, FROM, day("2024-05-09"), 0.03).beta(leaving, CHANGE, TO, 0.0)
                    .beta(leaving, day("2024-06-01"), day("2024-06-05"), 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, leaving)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.UNKNOWN_COEFFICIENT);
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.000000"));
            });
        }

        @Test
        @DisplayName("OBS-012 energy outside the agreements of a supply registered at 0 reports 0, the value of the agreement it is attributed to")
        void energyOutsideAgreementOfASupplyRegisteredAtZeroReportsZero() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply member = fixture.supply("S1");
            ObservedSupply atZero = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(member, a, "1", day("2024-03-01"), null);
            fixture.row(atZero, a, "0", day("2024-03-01"), null);
            fixture.row(member, b, "1", (LocalDate) null, null);
            fixture.beta(member, FROM, TO, 1.0);
            fixture.beta(atZero, FROM, TO, 0.0).beta(atZero, day("2024-05-01"), day("2024-05-10"), 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, atZero)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.ENERGY_OUTSIDE_AGREEMENT);
                assertThat(anomaly.attributedAgreementId()).isEqualTo(a.id());
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.000000"));
            });
        }

        @Test
        @DisplayName("OBS-012 an anomaly attributed to no agreement reports no expected β")
        void unattributedReportsNull() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply member = fixture.supply("S1");
            ObservedSupply outsider = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(member, a, "1", day("2024-03-01"), null);
            fixture.row(member, b, "1", (LocalDate) null, null);
            fixture.beta(member, FROM, TO, 1.0).beta(outsider, FROM, TO, 0.0)
                    .beta(outsider, day("2024-05-01"), day("2024-05-20"), 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(result.unattributedAnomalies()).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.ENERGY_OUTSIDE_AGREEMENT);
                assertThat(anomaly.attributedAgreementId()).isNull();
                assertThat(anomaly.expectedBeta()).isNull();
            });
        }

        @Test
        @DisplayName("OBS-012 an early application reports the value of the agreement applied early it is attributed to")
        void appliedEarlyReportsTheEarlyAgreementsValue() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-15"));
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.row(second, b, "0.02", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04);
            fixture.beta(second, FROM, TO, 0.02);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, first)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_EARLY);
                assertThat(anomaly.attributedAgreementId()).isEqualTo(b.id());
                // It matches what the supply received: the anomaly is about the date, not the value.
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.040000"));
                assertThat(anomaly.observedBeta().value()).isEqualTo(new BigDecimal("0.040000"));
            });
        }

        @Test
        @DisplayName("OBS-012 an agreement's slice reports the same expected β as the plant's result for each of its anomalies")
        void sliceReportsTheSameExpectedBeta() {
            PlantSharingObservation result = regressionFixture().fixture().calculate();

            assertThat(result.agreements()).allSatisfy(observation -> {
                SharingAgreementObservation slice = result.sliceFor(observation.agreement().id()).orElseThrow();
                assertThat(slice.agreement().anomalies())
                        .extracting(SharingAnomaly::id, SharingAnomaly::expectedBeta)
                        .containsExactlyElementsOf(observation.anomalies().stream()
                                .map(anomaly -> tuple(anomaly.id(), anomaly.expectedBeta()))
                                .toList());
            });
            assertThat(result.agreements()).flatExtracting(AgreementObservation::anomalies).isNotEmpty();
        }

        @Test
        @DisplayName("OBS-012 reporting the expected β changes no status, date, anomaly, recommendation, observed β or 1 − Σβ")
        void changesNothingElse() {
            assertNothingElseChanged(regressionFixture());
        }
    }

    @Nested
    class WindowDays {

        private static final LocalDate CHANGE = day("2024-05-10");

        @Test
        @DisplayName("OBS-013 a row observed 91 days before its agreement's 335-day window reports 426 window days; one observed on the window's start or with no observed date reports 335")
        void rowWindowFromItsOwnObservedDate() {
            LocalDate from = day("2024-04-01");
            LocalDate windowStart = from.plusDays(91);
            LocalDate to = from.plusDays(425);
            ObservationFixture fixture = new ObservationFixture(from, to);
            ObservedSupply early = fixture.supply("S1");
            ObservedSupply onTime = fixture.supply("S2");
            ObservedSupply alsoOnTime = fixture.supply("S3");
            ObservedSupply unchanged = fixture.supply("S4");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(early, a, "0.05", day("2024-03-01"), windowStart);
            fixture.row(onTime, a, "0.02", day("2024-03-01"), windowStart);
            fixture.row(alsoOnTime, a, "0.04", day("2024-03-01"), windowStart);
            fixture.row(unchanged, a, "0.07", day("2024-03-01"), windowStart);
            ObservedCoefficient earlyInB = fixture.row(early, b, "0.10", windowStart, null);
            ObservedCoefficient onTimeInB = fixture.row(onTime, b, "0.03", windowStart, null);
            fixture.row(alsoOnTime, b, "0.06", windowStart, null);
            ObservedCoefficient unchangedInB = fixture.row(unchanged, b, "0.07", windowStart, null);
            // S1 receives B's value from the first day of the data: observed "on or before" it.
            fixture.beta(early, from, to, 0.10);
            fixture.beta(onTime, from, windowStart.minusDays(1), 0.02).beta(onTime, windowStart, to, 0.03);
            fixture.beta(alsoOnTime, from, windowStart.minusDays(1), 0.04).beta(alsoOnTime, windowStart, to, 0.06);
            fixture.beta(unchanged, from, to, 0.07);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, b).unallocatedShare().days()).isEqualTo(335);
            assertThat(rowOf(result, earlyInB).observedDate()).isEqualTo(ObservedDate.onOrBefore(from));
            assertThat(rowOf(result, earlyInB).windowDays()).isEqualTo(426);
            assertThat(rowOf(result, onTimeInB).observedDate()).isEqualTo(ObservedDate.exact(windowStart));
            assertThat(rowOf(result, onTimeInB).windowDays()).isEqualTo(335);
            assertThat(rowOf(result, unchangedInB).observedDate()).isNull();
            assertThat(rowOf(result, unchangedInB).windowDays()).isEqualTo(335);
            // Every row's slice reports the same window days as the plant's result.
            assertThat(result.agreements()).allSatisfy(observation ->
                    assertThat(result.sliceFor(observation.agreement().id()).orElseThrow().agreement().coefficients())
                            .extracting(CoefficientObservation::coefficientId, CoefficientObservation::windowDays)
                            .containsExactlyElementsOf(observation.coefficients().stream()
                                    .map(row -> tuple(row.coefficientId(), row.windowDays()))
                                    .toList()));
        }

        @Test
        @DisplayName("OBS-013 a row without a row window reports 0 window days: its agreement was never observed, or the row starts after the window ends")
        void rowWithoutAWindowReportsZero() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply newcomer = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedAgreement never = fixture.agreement("Never applied", null);
            fixture.row(first, a, "0.03", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), CHANGE);
            ObservedCoefficient newcomerInA = fixture.row(newcomer, a, "0.07", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.04", CHANGE, null);
            fixture.row(second, b, "0.05", CHANGE, null);
            ObservedCoefficient newcomerInB = fixture.row(newcomer, b, "0.07", CHANGE, null);
            ObservedCoefficient firstInNever = fixture.row(first, never, "0.5", (LocalDate) null, null);
            ObservedCoefficient secondInNever = fixture.row(second, never, "0.5", (LocalDate) null, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, CHANGE, TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, CHANGE, TO, 0.05);
            // S3 receives nothing until 15 May, after A's window ends on 9 May.
            fixture.beta(newcomer, FROM, day("2024-05-14"), 0.0).beta(newcomer, day("2024-05-15"), TO, 0.07);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, never).unallocatedShare()).isNull();
            assertThat(rowOf(result, firstInNever).windowDays()).isZero();
            assertThat(rowOf(result, secondInNever).windowDays()).isZero();
            assertThat(rowOf(result, newcomerInA).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-15")));
            assertThat(rowOf(result, newcomerInA).windowDays()).isZero();
            // Not observed on its own, the row in B keeps B's whole window.
            assertThat(rowOf(result, newcomerInB).windowDays()).isEqualTo(52);
        }

        @Test
        @DisplayName("OBS-013 no row reports more observed valid days than window days, and a supply's data gap shows as fewer")
        void observedValidDaysNeverExceedWindowDays() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply gapped = fixture.supply("S2");
            ObservedSupply leaving = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), CHANGE);
            fixture.row(gapped, a, "0.3", day("2024-03-01"), CHANGE);
            fixture.row(leaving, a, "0.2", day("2024-03-01"), CHANGE);
            ObservedCoefficient firstInB = fixture.row(first, b, "0.6", CHANGE, null);
            ObservedCoefficient gappedInB = fixture.row(gapped, b, "0.4", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.5).beta(first, CHANGE, TO, 0.6);
            fixture.beta(leaving, FROM, day("2024-05-09"), 0.2).beta(leaving, CHANGE, TO, 0.0);
            // S2 publishes nothing from 1 to 6 June: six days fewer than its window.
            fixture.beta(gapped, FROM, day("2024-05-09"), 0.3).beta(gapped, CHANGE, day("2024-05-31"), 0.4)
                    .beta(gapped, day("2024-06-07"), TO, 0.4);
            // And the plant has no data on 20 May: a day out of every window.
            fixture.noPlantData(day("2024-05-20"), day("2024-05-20"));

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).windowDays()).isEqualTo(51);
            assertThat(rowOf(result, firstInB).observedBeta().validDays()).isEqualTo(51);
            assertThat(rowOf(result, gappedInB).windowDays()).isEqualTo(51);
            assertThat(rowOf(result, gappedInB).observedBeta().validDays()).isEqualTo(45);
            assertThat(result.agreements()).allSatisfy(observation -> {
                assertThat(observation.coefficients()).isNotEmpty().allSatisfy(row ->
                        assertThat(row.observedBeta().validDays()).isLessThanOrEqualTo(row.windowDays()));
                observation.leavingRows().forEach(row ->
                        assertThat(row.observedBeta().validDays()).isLessThanOrEqualTo(row.windowDays()));
            });
            assertThat(leavingsOf(result, b, leaving)).singleElement().satisfies(row ->
                    assertThat(row.observedBeta().validDays()).isEqualTo(row.windowDays()).isEqualTo(51));
        }

        @Test
        @DisplayName("OBS-013 a leaving row reports the plant-valid days from its own leaving date to the end of the agreement's window")
        void leavingRowWindowDays() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply leaving = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.55", day("2024-03-01"), CHANGE);
            fixture.row(second, a, "0.4", day("2024-03-01"), CHANGE);
            fixture.row(leaving, a, "0.05", day("2024-03-01"), CHANGE);
            fixture.row(first, b, "0.6", CHANGE, null);
            fixture.row(second, b, "0.4", CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.55).beta(first, CHANGE, TO, 0.6);
            fixture.beta(second, FROM, TO, 0.4);
            // B is applied on 10 May, but S3 keeps receiving A's share until 19 May.
            fixture.beta(leaving, FROM, day("2024-05-19"), 0.05).beta(leaving, day("2024-05-20"), TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, b).unallocatedShare().days()).isEqualTo(52);
            assertThat(leavingsOf(result, b, leaving)).singleElement().satisfies(row -> {
                assertThat(row.observedLeavingDate()).isEqualTo(ObservedDate.exact(day("2024-05-20")));
                assertThat(row.windowDays()).isEqualTo(42);
            });
            assertThat(result.sliceFor(b.id()).orElseThrow().agreement().leavingRows())
                    .extracting(LeavingObservation::windowDays)
                    .containsExactly(42);
        }

        @Test
        @DisplayName("OBS-013 the plant supply's not observable row reports the plant-valid days of its agreement's whole applied window")
        void notObservableRowWindowDays() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.5", day("2024-03-01"), day("2024-05-01"));
            fixture.row(second, a, "0.49", day("2024-03-01"), day("2024-05-01"));
            ObservedCoefficient plantInA = fixture.row(plant, a, "0.01", (LocalDate) null, day("2024-03-15"));
            fixture.row(first, b, "0.6", day("2024-05-01"), null);
            fixture.row(second, b, "0.4", day("2024-05-01"), null);
            fixture.beta(first, FROM, day("2024-04-30"), 0.5).beta(first, day("2024-05-01"), TO, 0.6);
            fixture.beta(second, FROM, day("2024-04-30"), 0.49).beta(second, day("2024-05-01"), TO, 0.4);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, plantInA).status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
            assertThat(rowOf(result, plantInA).windowDays())
                    .isEqualTo(agreementOf(result, a).unallocatedShare().days())
                    .isEqualTo(30);
            assertThat(rowOf(result, plantInA).observedBeta()).isEqualTo(ObservedBeta.NONE);
        }

        @Test
        @DisplayName("OBS-013 reporting the window days changes no status, date, anomaly, recommendation, observed β or 1 − Σβ")
        void changesNothingElse() {
            assertNothingElseChanged(regressionFixture());
        }
    }

    @Nested
    class OneRowPerSupply {

        @Test
        @DisplayName("OBS-001 OBS-011 assuming one row per supply per agreement changes no status, date, anomaly, recommendation, observed β, window days or 1 − Σβ")
        void oneRowPerSupplyChangesNothing() {
            assertCompleteRegressionUnchanged(completeRegressionFixture());
        }
    }

    @Nested
    class WindowDates {

        @Test
        @DisplayName("OBS-014 each agreement's unallocated share reports its applied window: up to the day before the next agreement's, the last one up to the end of the analysed range, none when never applied")
        void unallocatedShareReportsTheAppliedWindow() {
            CompleteRegression regression = completeRegressionFixture();

            PlantSharingObservation result = regression.fixture().calculate();

            // A starts on the open date of the first valid day; 15 and 16 May and 20 June are not plant-valid, and
            // do not move any bound.
            assertThat(List.of(regression.a(), regression.b(), regression.c()))
                    .extracting(agreement -> agreementOf(result, agreement).unallocatedShare())
                    .extracting(UnallocatedShare::from, UnallocatedShare::to, UnallocatedShare::days)
                    .containsExactly(
                            tuple(FROM, day("2024-05-09"), 39),
                            tuple(day("2024-05-10"), day("2024-05-31"), 20),
                            tuple(day("2024-06-01"), TO, 29));
            assertThat(agreementOf(result, regression.d()).unallocatedShare()).isNull();
        }

        @Test
        @DisplayName("OBS-014 an agreement's slice reports the same applied window and row windows as the plant's result")
        void sliceReportsTheSameWindows() {
            PlantSharingObservation result = completeRegressionFixture().fixture().calculate();

            assertThat(result.agreements()).allSatisfy(observation -> {
                AgreementObservation slice = result.sliceFor(observation.agreement().id()).orElseThrow().agreement();
                assertThat(slice.unallocatedShare()).isEqualTo(observation.unallocatedShare());
                assertThat(slice.coefficients())
                        .extracting(CoefficientObservation::coefficientId, CoefficientObservation::windowFrom,
                                CoefficientObservation::windowTo)
                        .containsExactlyElementsOf(observation.coefficients().stream()
                                .map(row -> tuple(row.coefficientId(), row.windowFrom(), row.windowTo()))
                                .toList());
                assertThat(slice.leavingRows())
                        .extracting(row -> row.supply().id(), LeavingObservation::windowFrom,
                                LeavingObservation::windowTo)
                        .containsExactlyElementsOf(observation.leavingRows().stream()
                                .map(row -> tuple(row.supply().id(), row.windowFrom(), row.windowTo()))
                                .toList());
            });
        }

        @Test
        @DisplayName("OBS-013 a row observed on or before a day earlier than its agreement's window starts there; a row without an observed date, a not observable one included, spans the whole window; a leaving row starts on its leaving date")
        void rowWindowDates() {
            LocalDate from = day("2024-04-01");
            LocalDate windowStart = day("2024-07-01");
            LocalDate leavingDay = day("2024-07-11");
            LocalDate to = day("2025-05-31");
            ObservationFixture fixture = new ObservationFixture(from, to);
            ObservedSupply plant = fixture.plantSupply();
            ObservedSupply early = fixture.supply("S1");
            ObservedSupply onTime = fixture.supply("S2");
            ObservedSupply alsoOnTime = fixture.supply("S3");
            ObservedSupply unchanged = fixture.supply("S4");
            ObservedSupply leaver = fixture.supply("S5");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", null);
            fixture.row(early, a, "0.05", day("2024-03-01"), windowStart);
            fixture.row(onTime, a, "0.02", day("2024-03-01"), windowStart);
            fixture.row(alsoOnTime, a, "0.04", day("2024-03-01"), windowStart);
            fixture.row(unchanged, a, "0.07", day("2024-03-01"), windowStart);
            fixture.row(leaver, a, "0.05", day("2024-03-01"), leavingDay);
            ObservedCoefficient plantInB = fixture.row(plant, b, "0.01", (LocalDate) null, null);
            ObservedCoefficient earlyInB = fixture.row(early, b, "0.10", windowStart, null);
            ObservedCoefficient onTimeInB = fixture.row(onTime, b, "0.03", windowStart, null);
            fixture.row(alsoOnTime, b, "0.06", windowStart, null);
            ObservedCoefficient unchangedInB = fixture.row(unchanged, b, "0.07", windowStart, null);
            // S1 receives B's value from the first day of the data: observed "on or before" it, 91 days before B's
            // window starts.
            fixture.beta(early, from, to, 0.10);
            fixture.beta(onTime, from, windowStart.minusDays(1), 0.02).beta(onTime, windowStart, to, 0.03);
            fixture.beta(alsoOnTime, from, windowStart.minusDays(1), 0.04).beta(alsoOnTime, windowStart, to, 0.06);
            fixture.beta(unchanged, from, to, 0.07);
            fixture.beta(leaver, from, leavingDay.minusDays(1), 0.05).beta(leaver, leavingDay, to, 0.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, a).unallocatedShare())
                    .extracting(UnallocatedShare::from, UnallocatedShare::to)
                    .containsExactly(from, windowStart.minusDays(1));
            assertThat(agreementOf(result, b).unallocatedShare())
                    .extracting(UnallocatedShare::from, UnallocatedShare::to, UnallocatedShare::days)
                    .containsExactly(windowStart, to, 335);
            assertThat(rowOf(result, earlyInB).observedDate()).isEqualTo(ObservedDate.onOrBefore(from));
            assertThat(List.of(earlyInB, onTimeInB, unchangedInB, plantInB))
                    .extracting(row -> rowOf(result, row))
                    .extracting(CoefficientObservation::status, CoefficientObservation::windowFrom,
                            CoefficientObservation::windowTo, CoefficientObservation::windowDays)
                    .containsExactly(
                            tuple(ObservationStatus.APPLIED_DIFFERENT_DATE, from, to, 426),
                            tuple(ObservationStatus.APPLIED_SAME_DATE, windowStart, to, 335),
                            tuple(ObservationStatus.NOT_DISTINGUISHABLE, windowStart, to, 335),
                            tuple(ObservationStatus.NOT_OBSERVABLE, windowStart, to, 335));
            assertThat(leavingsOf(result, b, leaver))
                    .extracting(LeavingObservation::observedLeavingDate, LeavingObservation::windowFrom,
                            LeavingObservation::windowTo, LeavingObservation::windowDays)
                    .containsExactly(tuple(ObservedDate.exact(leavingDay), leavingDay, to, 325));
        }

        @Test
        @DisplayName("OBS-013 a row without a row window reports no dates and 0 window days: its agreement was never observed, or the row starts after the window ends")
        void rowWithoutAWindowReportsNoDates() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedSupply newcomer = fixture.supply("S3");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedAgreement never = fixture.agreement("Never applied", null);
            LocalDate change = day("2024-05-10");
            fixture.row(first, a, "0.03", day("2024-03-01"), change);
            fixture.row(second, a, "0.02", day("2024-03-01"), change);
            ObservedCoefficient newcomerInA = fixture.row(newcomer, a, "0.07", day("2024-03-01"), change);
            fixture.row(first, b, "0.04", change, null);
            fixture.row(second, b, "0.05", change, null);
            fixture.row(newcomer, b, "0.07", change, null);
            ObservedCoefficient firstInNever = fixture.row(first, never, "0.5", (LocalDate) null, null);
            ObservedCoefficient secondInNever = fixture.row(second, never, "0.5", (LocalDate) null, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, change, TO, 0.04);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, change, TO, 0.05);
            // S3 receives nothing until 15 May, after A's window ends on 9 May.
            fixture.beta(newcomer, FROM, day("2024-05-14"), 0.0).beta(newcomer, day("2024-05-15"), TO, 0.07);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, newcomerInA).observedDate()).isEqualTo(ObservedDate.exact(day("2024-05-15")));
            assertThat(List.of(firstInNever, secondInNever, newcomerInA))
                    .extracting(row -> rowOf(result, row))
                    .extracting(CoefficientObservation::windowFrom, CoefficientObservation::windowTo,
                            CoefficientObservation::windowDays)
                    .containsOnly(tuple(null, null, 0));
        }

        @Test
        @DisplayName("OBS-013 every row's window days are the plant-valid days between its window's first and last day, both included")
        void windowDaysAreThePlantValidDaysBetweenTheDates() {
            PlantSharingObservation result = completeRegressionFixture().fixture().calculate();
            // The days completeRegressionFixture leaves without plant data.
            Set<LocalDate> notPlantValid = Set.of(day("2024-05-15"), day("2024-05-16"), day("2024-06-20"));

            List<Object[]> windows = new ArrayList<>();
            result.agreements().forEach(observation -> {
                observation.coefficients().forEach(row ->
                        windows.add(new Object[]{row.windowFrom(), row.windowTo(), row.windowDays()}));
                observation.leavingRows().forEach(row ->
                        windows.add(new Object[]{row.windowFrom(), row.windowTo(), row.windowDays()}));
            });
            // Rows with a window in three agreements, and rows without one.
            assertThat(windows).filteredOn(window -> window[0] != null).extracting(window -> window[0])
                    .contains(FROM, day("2024-05-10"), day("2024-06-01"));
            assertThat(windows).filteredOn(window -> window[0] == null).isNotEmpty();
            assertThat(windows).allSatisfy(window -> {
                if (window[0] == null) {
                    assertThat(window[1]).isNull();
                    assertThat(window[2]).isEqualTo(0);
                    return;
                }
                LocalDate first = (LocalDate) window[0];
                LocalDate last = (LocalDate) window[1];
                long plantValidDays = first.datesUntil(last.plusDays(1))
                        .filter(day -> !notPlantValid.contains(day))
                        .count();
                assertThat(window[2]).isEqualTo((int) plantValidDays);
            });
        }

        @Test
        @DisplayName("OBS-014 OBS-013 reporting the window dates changes no status, date, anomaly, recommendation, observed β, window days or 1 − Σβ")
        void changesNothingElse() {
            assertCompleteRegressionUnchanged(completeRegressionFixture());
        }
    }

    /**
     * Asserts every status, date, anomaly, recommendation, observed β, window days and 1 − Σβ of
     * {@link #completeRegressionFixture()}, as the analysis reported them before the window dates were added (#618).
     */
    private static void assertCompleteRegressionUnchanged(CompleteRegression regression) {
        PlantSharingObservation result = regression.fixture().calculate();
        AgreementObservation a = agreementOf(result, regression.a());
        AgreementObservation b = agreementOf(result, regression.b());
        AgreementObservation c = agreementOf(result, regression.c());
        AgreementObservation d = agreementOf(result, regression.d());
        ObservedDate fromStart = ObservedDate.onOrBefore(FROM);
        ObservedDate tenMay = ObservedDate.exact(day("2024-05-10"));
        ObservedDate firstJune = ObservedDate.exact(day("2024-06-01"));

        // Rows are listed by supply code: PLANT, S1, S2, S3, S4.
        assertThat(a.coefficients()).extracting(row -> row.supply().code(), CoefficientObservation::status,
                        CoefficientObservation::observedDate, CoefficientObservation::proposedDate,
                        CoefficientObservation::observedBeta, CoefficientObservation::windowDays)
                .containsExactly(
                        tuple("S1", ObservationStatus.APPLIED_SAME_DATE, fromStart, null, beta("0.030000", 39), 39),
                        tuple("S2", ObservationStatus.APPLIED_SAME_DATE, fromStart, null, beta("0.020000", 39), 39),
                        tuple("S3", ObservationStatus.APPLIED_SAME_DATE, fromStart, null, beta("0.050000", 39), 39),
                        tuple("S4", ObservationStatus.NO_DATA, null, null, ObservedBeta.NONE, 39));
        assertThat(b.coefficients()).extracting(row -> row.supply().code(), CoefficientObservation::status,
                        CoefficientObservation::observedDate, CoefficientObservation::proposedDate,
                        CoefficientObservation::observedBeta, CoefficientObservation::windowDays)
                .containsExactly(
                        tuple("PLANT", ObservationStatus.NOT_OBSERVABLE, null, null, ObservedBeta.NONE, 20),
                        tuple("S1", ObservationStatus.APPLIED_SAME_DATE, tenMay, null, beta("0.040000", 20), 20),
                        tuple("S2", ObservationStatus.NOT_DISTINGUISHABLE, null, tenMay, beta("0.020000", 20), 20),
                        tuple("S3", ObservationStatus.APPLIED_SAME_DATE, tenMay, null, beta("0.060000", 20), 20),
                        tuple("S4", ObservationStatus.NO_DATA, null, null, ObservedBeta.NONE, 20));
        // S1's 3 % in C completes its run on the same day as A's 3 %, already observed: C, not yet observed, is
        // chosen, so nothing is reverted (OBS-001).
        assertThat(c.coefficients()).extracting(row -> row.supply().code(), CoefficientObservation::status,
                        CoefficientObservation::observedDate, CoefficientObservation::proposedDate,
                        CoefficientObservation::observedBeta, CoefficientObservation::windowDays)
                .containsExactly(
                        tuple("S1", ObservationStatus.APPLIED_DIFFERENT_DATE, firstJune, null, beta("0.030000", 29),
                                29),
                        tuple("S2", ObservationStatus.APPLIED_SAME_DATE, firstJune, null, beta("0.050000", 29), 29),
                        tuple("S4", ObservationStatus.NO_DATA, null, null, ObservedBeta.NONE, 29));
        assertThat(d.coefficients()).extracting(row -> row.supply().code(), CoefficientObservation::status,
                        CoefficientObservation::observedDate, CoefficientObservation::proposedDate,
                        CoefficientObservation::observedBeta, CoefficientObservation::windowDays)
                .containsExactly(
                        tuple("S1", ObservationStatus.PENDING_APPLICATION, null, null, ObservedBeta.NONE, 0),
                        tuple("S2", ObservationStatus.PENDING_APPLICATION, null, null, ObservedBeta.NONE, 0));

        // S3's implicit 0 in C completes its run on the same day as its implicit 0 in D: C, earlier in registered
        // order, is chosen (OBS-001).
        assertThat(a.leavingRows()).isEmpty();
        assertThat(b.leavingRows()).isEmpty();
        assertThat(c.leavingRows()).extracting(row -> row.supply().code(), row -> row.previousAgreement().id(),
                        LeavingObservation::observedLeavingDate, LeavingObservation::storedValidTo,
                        LeavingObservation::status, LeavingObservation::proposedDate, LeavingObservation::observedBeta,
                        LeavingObservation::windowDays)
                .containsExactly(tuple("S3", regression.b().id(), firstJune, day("2024-06-01"),
                        ObservationStatus.APPLIED_SAME_DATE, null, beta("0.000000", 29), 29));
        assertThat(d.leavingRows()).isEmpty();

        assertThat(List.of(a, b, c, d)).extracting(AgreementObservation::earliestObservedDate,
                        AgreementObservation::mostFrequentObservedDate)
                .containsExactly(tuple(fromStart, fromStart), tuple(tenMay, tenMay), tuple(firstJune, firstJune),
                        tuple(null, null));

        assertThat(a.anomalies()).isEmpty();
        assertThat(b.anomalies()).extracting(anomaly -> anomaly.supply().code(), SharingAnomaly::type,
                        SharingAnomaly::start, SharingAnomaly::end, SharingAnomaly::observedBeta,
                        SharingAnomaly::expectedBeta)
                .containsExactly(tuple("S1", SharingAnomalyType.UNKNOWN_COEFFICIENT,
                        ObservedDate.exact(day("2024-05-20")), day("2024-05-24"), beta("0.025000", 5),
                        new BigDecimal("0.040000")));
        assertThat(c.anomalies()).extracting(anomaly -> anomaly.supply().code(), SharingAnomaly::type,
                        SharingAnomaly::start, SharingAnomaly::end, SharingAnomaly::observedBeta,
                        SharingAnomaly::expectedBeta)
                .containsExactly(tuple("S2", SharingAnomalyType.NO_ENERGY_IN_AGREEMENT,
                        ObservedDate.exact(day("2024-06-10")), day("2024-06-13"), beta("0.000000", 4),
                        new BigDecimal("0.050000")));
        assertThat(d.anomalies()).isEmpty();
        assertThat(result.unattributedAnomalies()).extracting(anomaly -> anomaly.supply().code(),
                        SharingAnomaly::type, SharingAnomaly::start, SharingAnomaly::end, SharingAnomaly::observedBeta,
                        SharingAnomaly::expectedBeta)
                .containsExactly(tuple("S5", SharingAnomalyType.ENERGY_OUTSIDE_AGREEMENT,
                        ObservedDate.exact(day("2024-05-01")), day("2024-05-20"), beta("0.020000", 18), null));

        assertThat(a.recommendations()).containsExactly(SharingRecommendation.NONE);
        assertThat(b.recommendations())
                .containsExactly(SharingRecommendation.SET_DATES, SharingRecommendation.REVIEW_ANOMALIES);
        assertThat(c.recommendations())
                .containsExactly(SharingRecommendation.SET_DATES, SharingRecommendation.REVIEW_ANOMALIES);
        assertThat(d.recommendations()).containsExactly(SharingRecommendation.NONE);

        // A: 39 days of 3 % + 2 % + 5 %, and 2 % to S5 on 1-9 May; S4 without data. B: 20 days (15 and 16 May are
        // not plant-valid), S1 at 2.5 % on 5 of them, and 2 % to S5 on 9; S4 and the plant supply without data.
        // C: 29 days (20 June is not plant-valid), S2 without energy on 4 of them, S3 gone; S4 without data.
        Offset<Double> precision = Offset.offset(1e-9);
        assertThat(a.unallocatedShare().unallocated()).isCloseTo(1 - (39 * 0.10 + 9 * 0.02) / 39, precision);
        assertThat(a.unallocatedShare().registeredShareWithoutData()).isCloseTo(0.1, precision);
        assertThat(a.unallocatedShare().days()).isEqualTo(39);
        assertThat(b.unallocatedShare().unallocated())
                .isCloseTo(1 - (15 * 0.04 + 5 * 0.025 + 20 * 0.02 + 20 * 0.06 + 9 * 0.02) / 20, precision);
        assertThat(b.unallocatedShare().registeredShareWithoutData()).isCloseTo(0.11, precision);
        assertThat(b.unallocatedShare().days()).isEqualTo(20);
        assertThat(c.unallocatedShare().unallocated()).isCloseTo(1 - (29 * 0.03 + 25 * 0.05) / 29, precision);
        assertThat(c.unallocatedShare().registeredShareWithoutData()).isCloseTo(0.1, precision);
        assertThat(c.unallocatedShare().days()).isEqualTo(29);
        assertThat(d.unallocatedShare()).isNull();
    }

    /**
     * Four agreements, A, B from 10 May, C from 1 June and D sent but never applied, over six supplies, with every
     * kind of row: applied on its stored date or on another one, not distinguishable, pending, without data, not
     * observable, and a leaving row; an unknown coefficient, no energy in an agreement and energy outside the
     * agreements; and two pairs of candidates completing a run on the same day. 15 and 16 May and 20 June are not
     * plant-valid.
     */
    private static CompleteRegression completeRegressionFixture() {
        LocalDate tenMay = day("2024-05-10");
        LocalDate firstJune = day("2024-06-01");
        ObservationFixture fixture = new ObservationFixture(FROM, TO)
                .noPlantData(day("2024-05-15"), day("2024-05-16"))
                .noPlantData(day("2024-06-20"), day("2024-06-20"));
        ObservedSupply plant = fixture.plantSupply();
        ObservedSupply s1 = fixture.supply("S1");
        ObservedSupply s2 = fixture.supply("S2");
        ObservedSupply s3 = fixture.supply("S3");
        ObservedSupply s4 = fixture.supply("S4");
        ObservedSupply s5 = fixture.supply("S5");
        ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
        ObservedAgreement b = fixture.agreement("B", null);
        // Sent on 10 May: in force by law from 1 June, the day it is observed.
        ObservedAgreement c = fixture.agreement("C", day("2024-05-10"));
        ObservedAgreement d = fixture.agreement("D", day("2024-06-25"));
        fixture.row(s1, a, "0.03", day("2024-03-01"), tenMay);
        fixture.row(s2, a, "0.02", day("2024-03-01"), tenMay);
        fixture.row(s3, a, "0.05", day("2024-03-01"), tenMay);
        fixture.row(s4, a, "0.1", day("2024-03-01"), tenMay);
        fixture.row(plant, b, "0.01", day("2024-05-20"), null);
        fixture.row(s1, b, "0.04", tenMay, firstJune);
        fixture.row(s2, b, "0.02", tenMay, firstJune);
        fixture.row(s3, b, "0.06", tenMay, firstJune);
        fixture.row(s4, b, "0.1", tenMay, firstJune);
        // S1 back to A's value in C, stored on another day than observed.
        fixture.row(s1, c, "0.03", day("2024-05-25"), null);
        fixture.row(s2, c, "0.05", firstJune, null);
        fixture.row(s4, c, "0.1", firstJune, null);
        fixture.row(s1, d, "0.07", (LocalDate) null, null);
        fixture.row(s2, d, "0.08", (LocalDate) null, null);
        fixture.beta(s1, FROM, day("2024-05-09"), 0.03).beta(s1, tenMay, day("2024-05-31"), 0.04)
                .beta(s1, day("2024-05-20"), day("2024-05-24"), 0.025).beta(s1, firstJune, TO, 0.03);
        fixture.beta(s2, FROM, day("2024-05-31"), 0.02).beta(s2, firstJune, TO, 0.05)
                .beta(s2, day("2024-06-10"), day("2024-06-13"), 0.0);
        fixture.beta(s3, FROM, day("2024-05-09"), 0.05).beta(s3, tenMay, day("2024-05-31"), 0.06)
                .beta(s3, firstJune, TO, 0.0);
        fixture.beta(s5, FROM, TO, 0.0).beta(s5, day("2024-05-01"), day("2024-05-20"), 0.02);
        return new CompleteRegression(fixture, a, b, c, d);
    }

    private static ObservedBeta beta(String value, int validDays) {
        return new ObservedBeta(new BigDecimal(value), validDays);
    }

    private record CompleteRegression(ObservationFixture fixture, ObservedAgreement a, ObservedAgreement b,
                                      ObservedAgreement c, ObservedAgreement d) {
    }

    /**
     * Asserts every status, date, anomaly, recommendation, observed β and 1 − Σβ of {@link #regressionFixture()}
     * (OBS-012, OBS-013): what the analysis reported before the expected β and the window days were added.
     */
    private static void assertNothingElseChanged(Regression regression) {
        PlantSharingObservation result = regression.fixture().calculate();
        AgreementObservation a = result.agreements().get(0);
        AgreementObservation b = result.agreements().get(1);
        ObservedSupply first = regression.first();
        ObservedSupply outsider = regression.outsider();

        assertThat(a.coefficients()).extracting(CoefficientObservation::status, CoefficientObservation::observedDate,
                        CoefficientObservation::proposedDate, CoefficientObservation::observedBeta)
                .containsExactly(
                        tuple(ObservationStatus.APPLIED_SAME_DATE, ObservedDate.onOrBefore(FROM), null,
                                new ObservedBeta(new BigDecimal("0.030000"), 39)),
                        tuple(ObservationStatus.APPLIED_SAME_DATE, ObservedDate.onOrBefore(FROM), null,
                                new ObservedBeta(new BigDecimal("0.020000"), 39)));
        assertThat(b.coefficients()).extracting(CoefficientObservation::status, CoefficientObservation::observedDate,
                        CoefficientObservation::proposedDate, CoefficientObservation::observedBeta)
                .containsExactly(
                        tuple(ObservationStatus.APPLIED_SAME_DATE, ObservedDate.exact(REGRESSION_CHANGE), null,
                                new ObservedBeta(new BigDecimal("0.040000"), 52)),
                        tuple(ObservationStatus.APPLIED_SAME_DATE, ObservedDate.exact(REGRESSION_CHANGE), null,
                                new ObservedBeta(new BigDecimal("0.050000"), 52)));
        assertThat(a.mostFrequentObservedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
        assertThat(b.mostFrequentObservedDate()).isEqualTo(ObservedDate.exact(REGRESSION_CHANGE));

        assertThat(b.anomalies()).extracting(SharingAnomaly::id, SharingAnomaly::type, SharingAnomaly::start,
                        SharingAnomaly::end, SharingAnomaly::attributedAgreementId, SharingAnomaly::observedBeta)
                .containsExactly(tuple(
                        AnomalyCollector.idOf(first.id(), SharingAnomalyType.UNKNOWN_COEFFICIENT, day("2024-06-01")),
                        SharingAnomalyType.UNKNOWN_COEFFICIENT, ObservedDate.exact(day("2024-06-01")),
                        day("2024-06-05"), b.agreement().id(), new ObservedBeta(new BigDecimal("0.025000"), 5)));
        assertThat(a.anomalies()).isEmpty();
        assertThat(result.unattributedAnomalies()).extracting(SharingAnomaly::id, SharingAnomaly::type,
                        SharingAnomaly::start, SharingAnomaly::end, SharingAnomaly::attributedAgreementId,
                        SharingAnomaly::observedBeta)
                .containsExactly(tuple(
                        AnomalyCollector.idOf(outsider.id(), SharingAnomalyType.ENERGY_OUTSIDE_AGREEMENT,
                                day("2024-05-01")),
                        SharingAnomalyType.ENERGY_OUTSIDE_AGREEMENT, ObservedDate.exact(day("2024-05-01")),
                        day("2024-05-20"), null, new ObservedBeta(new BigDecimal("0.020000"), 20)));

        assertThat(a.recommendations()).containsExactly(SharingRecommendation.NONE);
        assertThat(b.recommendations()).containsExactly(SharingRecommendation.REVIEW_ANOMALIES);

        // A: 39 days of 3 % + 2 %, and 2 % to the outsider on 1-9 May. B: 52 days, 5 of them at 2.5 % for S1,
        // and 2 % to the outsider on 10-20 May.
        assertThat(a.unallocatedShare().unallocated()).isCloseTo(1 - (39 * 0.05 + 9 * 0.02) / 39, Offset.offset(1e-9));
        assertThat(a.unallocatedShare().registeredShareWithoutData()).isCloseTo(0, Offset.offset(1e-9));
        assertThat(a.unallocatedShare().days()).isEqualTo(39);
        assertThat(b.unallocatedShare().unallocated())
                .isCloseTo(1 - (47 * 0.04 + 5 * 0.025 + 52 * 0.05 + 11 * 0.02) / 52, Offset.offset(1e-9));
        assertThat(b.unallocatedShare().registeredShareWithoutData()).isCloseTo(0, Offset.offset(1e-9));
        assertThat(b.unallocatedShare().days()).isEqualTo(52);
    }

    /**
     * Two supplies moving from A to B on 10 May, the first with an unknown coefficient in B, and a third in no
     * agreement receiving energy: one attributed and one unattributed anomaly.
     */
    private static Regression regressionFixture() {
        ObservationFixture fixture = new ObservationFixture(FROM, TO);
        ObservedSupply first = fixture.supply("S1");
        ObservedSupply second = fixture.supply("S2");
        ObservedSupply outsider = fixture.supply("S3");
        ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
        ObservedAgreement b = fixture.agreement("B", null);
        fixture.row(first, a, "0.03", day("2024-03-01"), REGRESSION_CHANGE);
        fixture.row(second, a, "0.02", day("2024-03-01"), REGRESSION_CHANGE);
        fixture.row(first, b, "0.04", REGRESSION_CHANGE, null);
        fixture.row(second, b, "0.05", REGRESSION_CHANGE, null);
        fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, REGRESSION_CHANGE, TO, 0.04)
                .beta(first, day("2024-06-01"), day("2024-06-05"), 0.025);
        fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, REGRESSION_CHANGE, TO, 0.05);
        fixture.beta(outsider, FROM, TO, 0.0).beta(outsider, day("2024-05-01"), day("2024-05-20"), 0.02);
        return new Regression(fixture, first, outsider);
    }

    private record Regression(ObservationFixture fixture, ObservedSupply first, ObservedSupply outsider) {
    }

    @Nested
    class LeavesDistribution {

        @Test
        @DisplayName("OBS-015 a row dropping to 0 after 4 % is flagged, keeps its status and date, and is no leaving row")
        void dropToZeroIsFlaggedInItsCoefficientRow() {
            BothLeavings f = bothLeavingsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            CoefficientObservation zero = rowOf(result, f.zeroInB());
            assertThat(zero.leavesDistribution()).isTrue();
            assertThat(zero.status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
            assertThat(zero.observedDate()).isEqualTo(ObservedDate.exact(REGRESSION_CHANGE));
            assertThat(rowOf(result, f.staysInB()).leavesDistribution()).isFalse();
            assertThat(rowOf(result, f.dropsInA()).leavesDistribution()).isFalse();
            assertThat(rowOf(result, f.absentInA()).leavesDistribution()).isFalse();
            assertThat(leavingsOf(result, f.b(), f.drops())).isEmpty();
            assertThat(leavingsOf(result, f.b(), f.absent())).hasSize(1);
        }

        @Test
        @DisplayName("OBS-015 the agreement's slice reports the same flags as the plant's observation")
        void sliceAgreesWithThePlant() {
            BothLeavings f = bothLeavingsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            assertThat(result.sliceFor(f.b().id()).orElseThrow().agreement().coefficients())
                    .extracting(CoefficientObservation::coefficientId, CoefficientObservation::leavesDistribution)
                    .containsExactly(tuple(f.zeroInB().id(), true), tuple(f.staysInB().id(), false));
            assertThat(result.sliceFor(f.b().id()).orElseThrow().agreement())
                    .isEqualTo(agreementOf(result, f.b()));
        }

        @Test
        @DisplayName("OBS-015 a supply at 4 % in A, absent from B and at 0 in C is a leaving row of B, and not flagged in C")
        void zeroAfterAnAbsenceIsNotFlagged() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            ObservedAgreement c = fixture.agreement("C", day("2024-06-01"));
            fixture.row(first, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(second, a, "0.02", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(second, b, "0.03", REGRESSION_CHANGE, day("2024-06-10"));
            ObservedCoefficient firstInC = fixture.row(first, c, "0", day("2024-06-10"), null);
            fixture.row(second, c, "0.05", day("2024-06-10"), null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.04).beta(first, REGRESSION_CHANGE, TO, 0.0);
            fixture.beta(second, FROM, day("2024-05-09"), 0.02).beta(second, REGRESSION_CHANGE, day("2024-06-09"), 0.03)
                    .beta(second, day("2024-06-10"), TO, 0.05);

            PlantSharingObservation result = fixture.calculate();

            assertThat(leavingsOf(result, b, first)).hasSize(1);
            assertThat(rowOf(result, firstInC).leavesDistribution()).isFalse();
            assertThat(leavingsOf(result, c, first)).isEmpty();
        }

        @Test
        @DisplayName("OBS-015 a row at 0 after 0 in the previous agreement is not flagged")
        void zeroAfterZeroIsNotFlagged() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(second, a, "1", day("2024-03-01"), REGRESSION_CHANGE);
            ObservedCoefficient firstInB = fixture.row(first, b, "0", REGRESSION_CHANGE, null);
            fixture.row(second, b, "1", REGRESSION_CHANGE, null);
            fixture.beta(first, FROM, TO, 0.0);
            fixture.beta(second, FROM, TO, 1.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).leavesDistribution()).isFalse();
        }

        @Test
        @DisplayName("OBS-015 a DRAFT is ignored when finding the previous agreement")
        void draftIsNotThePreviousAgreement() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            // Sent between A and B, the draft would be B's previous agreement, were it in scope.
            ObservedAgreement draft = fixture.agreement("Draft", SharingAgreementStatus.DRAFT, day("2024-04-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(second, a, "0.96", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(first, draft, "0", (LocalDate) null, null);
            ObservedCoefficient firstInB = fixture.row(first, b, "0", REGRESSION_CHANGE, null);
            fixture.row(second, b, "1", REGRESSION_CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.04).beta(first, REGRESSION_CHANGE, TO, 0.0);
            fixture.beta(second, FROM, day("2024-05-09"), 0.96).beta(second, REGRESSION_CHANGE, TO, 1.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, firstInB).leavesDistribution()).isTrue();
        }

        @Test
        @DisplayName("OBS-015 the plant's own supply's row at 0 after 4 % is flagged, and still not observable")
        void plantSupplyRowIsFlagged() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply plantSupply = fixture.plantSupply();
            ObservedSupply first = fixture.supply("S1");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(plantSupply, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(first, a, "0.96", day("2024-03-01"), REGRESSION_CHANGE);
            ObservedCoefficient plantInB = fixture.row(plantSupply, b, "0", REGRESSION_CHANGE, null);
            fixture.row(first, b, "1", REGRESSION_CHANGE, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.96).beta(first, REGRESSION_CHANGE, TO, 1.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, plantInB).leavesDistribution()).isTrue();
            assertThat(rowOf(result, plantInB).status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
            assertThat(agreementOf(result, b).leavingRows()).isEmpty();
        }

        @Test
        @DisplayName("OBS-015 leaving by zero changes no status, date, leaving row, anomaly, recommendation, observed β, window or 1 − Σβ")
        void leavingByZeroChangesNothingElse() {
            BothLeavings f = bothLeavingsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            AgreementObservation a = agreementOf(result, f.a());
            AgreementObservation b = agreementOf(result, f.b());
            assertThat(a.coefficients()).extracting(CoefficientObservation::coefficientId,
                            CoefficientObservation::status, CoefficientObservation::observedDate,
                            CoefficientObservation::proposedDate, CoefficientObservation::observedBeta,
                            CoefficientObservation::windowDays, CoefficientObservation::windowFrom,
                            CoefficientObservation::windowTo)
                    .containsExactly(
                            tuple(f.dropsInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.040000"), 39), 39, FROM, day("2024-05-09")),
                            tuple(f.absentInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.030000"), 39), 39, FROM, day("2024-05-09")),
                            tuple(f.staysInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.020000"), 39), 39, FROM, day("2024-05-09")));
            assertThat(b.coefficients()).extracting(CoefficientObservation::coefficientId,
                            CoefficientObservation::status, CoefficientObservation::observedDate,
                            CoefficientObservation::proposedDate, CoefficientObservation::observedBeta,
                            CoefficientObservation::windowDays, CoefficientObservation::windowFrom,
                            CoefficientObservation::windowTo)
                    .containsExactly(
                            tuple(f.zeroInB().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.exact(REGRESSION_CHANGE), null,
                                    new ObservedBeta(new BigDecimal("0.000000"), 52), 52, REGRESSION_CHANGE, TO),
                            tuple(f.staysInB().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.exact(REGRESSION_CHANGE), null,
                                    new ObservedBeta(new BigDecimal("0.050000"), 52), 52, REGRESSION_CHANGE, TO));
            assertThat(a.leavingRows()).isEmpty();
            assertThat(b.leavingRows()).extracting(row -> row.supply().id(), LeavingObservation::previousCoefficientId,
                            LeavingObservation::status, LeavingObservation::observedLeavingDate,
                            LeavingObservation::storedValidTo, LeavingObservation::observedBeta,
                            LeavingObservation::windowDays)
                    .containsExactly(tuple(f.absent().id(), f.absentInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                            ObservedDate.exact(REGRESSION_CHANGE), REGRESSION_CHANGE,
                            new ObservedBeta(new BigDecimal("0.000000"), 52), 52));
            assertThat(b.coefficientStatusCounts()).containsEntry(ObservationStatus.APPLIED_SAME_DATE, 2);
            assertThat(b.leavingStatusCounts()).containsEntry(ObservationStatus.APPLIED_SAME_DATE, 1);
            assertThat(a.mostFrequentObservedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
            assertThat(b.mostFrequentObservedDate()).isEqualTo(ObservedDate.exact(REGRESSION_CHANGE));
            assertThat(a.anomalies()).isEmpty();
            assertThat(b.anomalies()).isEmpty();
            assertThat(result.unattributedAnomalies()).isEmpty();
            assertThat(a.recommendations()).containsExactly(SharingRecommendation.NONE);
            assertThat(b.recommendations()).containsExactly(SharingRecommendation.NONE);
            assertThat(a.unallocatedShare().unallocated()).isCloseTo(1 - 0.09, Offset.offset(1e-9));
            assertThat(a.unallocatedShare().registeredShareWithoutData()).isCloseTo(0, Offset.offset(1e-9));
            assertThat(a.unallocatedShare().days()).isEqualTo(39);
            assertThat(b.unallocatedShare().unallocated()).isCloseTo(1 - 0.05, Offset.offset(1e-9));
            assertThat(b.unallocatedShare().registeredShareWithoutData()).isCloseTo(0, Offset.offset(1e-9));
            assertThat(b.unallocatedShare().days()).isEqualTo(52);
        }
    }

    /**
     * Three supplies in A until 10 May. In B the first drops from 4 % to 0 % (leaving by zero), the second is absent
     * (leaving by absence) and the third goes from 2 % to 5 %. Each one receives what is registered.
     */
    private static BothLeavings bothLeavingsFixture() {
        ObservationFixture fixture = new ObservationFixture(FROM, TO);
        ObservedSupply drops = fixture.supply("S1");
        ObservedSupply absent = fixture.supply("S2");
        ObservedSupply stays = fixture.supply("S3");
        ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
        ObservedAgreement b = fixture.agreement("B", null);
        ObservedCoefficient dropsInA = fixture.row(drops, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient absentInA = fixture.row(absent, a, "0.03", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient staysInA = fixture.row(stays, a, "0.02", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient zeroInB = fixture.row(drops, b, "0", REGRESSION_CHANGE, null);
        ObservedCoefficient staysInB = fixture.row(stays, b, "0.05", REGRESSION_CHANGE, null);
        fixture.beta(drops, FROM, day("2024-05-09"), 0.04).beta(drops, REGRESSION_CHANGE, TO, 0.0);
        fixture.beta(absent, FROM, day("2024-05-09"), 0.03).beta(absent, REGRESSION_CHANGE, TO, 0.0);
        fixture.beta(stays, FROM, day("2024-05-09"), 0.02).beta(stays, REGRESSION_CHANGE, TO, 0.05);
        return new BothLeavings(fixture, a, b, drops, absent, dropsInA, absentInA, staysInA, zeroInB, staysInB);
    }

    private record BothLeavings(ObservationFixture fixture, ObservedAgreement a, ObservedAgreement b,
                            ObservedSupply drops, ObservedSupply absent, ObservedCoefficient dropsInA,
                            ObservedCoefficient absentInA, ObservedCoefficient staysInA,
                            ObservedCoefficient zeroInB, ObservedCoefficient staysInB) {
    }

    @Nested
    class LeavesDistributionCounts {

        @Test
        @DisplayName("OBS-016 two rows leaving by zero, one on its stored date and one on another, are counted 1 and 1 under their statuses")
        void leavingsByZeroAreCountedUnderTheirStatuses() {
            LeavingCounts f = leavingCountsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            assertThat(agreementOf(result, f.b()).leavesDistributionStatusCounts())
                    .isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 1,
                            ObservationStatus.APPLIED_DIFFERENT_DATE, 1)));
        }

        @Test
        @DisplayName("OBS-016 a row at 0 after 0, or with no row in the previous agreement, is not counted as leaving by zero")
        void zeroThatIsNoLeavingIsNotCounted() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply zeroBefore = fixture.supply("S1");
            ObservedSupply noRowBefore = fixture.supply("S2");
            ObservedSupply drops = fixture.supply("S3");
            ObservedSupply stays = fixture.supply("S4");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(zeroBefore, a, "0", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(drops, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(stays, a, "0.96", day("2024-03-01"), REGRESSION_CHANGE);
            ObservedCoefficient zeroBeforeInB = fixture.row(zeroBefore, b, "0", REGRESSION_CHANGE, null);
            ObservedCoefficient noRowBeforeInB = fixture.row(noRowBefore, b, "0", REGRESSION_CHANGE, null);
            ObservedCoefficient dropsInB = fixture.row(drops, b, "0", REGRESSION_CHANGE, null);
            fixture.row(stays, b, "1", REGRESSION_CHANGE, null);
            fixture.beta(zeroBefore, FROM, TO, 0.0);
            fixture.beta(noRowBefore, FROM, TO, 0.0);
            fixture.beta(drops, FROM, day("2024-05-09"), 0.04).beta(drops, REGRESSION_CHANGE, TO, 0.0);
            fixture.beta(stays, FROM, day("2024-05-09"), 0.96).beta(stays, REGRESSION_CHANGE, TO, 1.0);

            PlantSharingObservation result = fixture.calculate();

            assertThat(rowOf(result, zeroBeforeInB).leavesDistribution()).isFalse();
            assertThat(rowOf(result, noRowBeforeInB).leavesDistribution()).isFalse();
            assertThat(rowOf(result, dropsInB).status()).isEqualTo(ObservationStatus.APPLIED_SAME_DATE);
            assertThat(agreementOf(result, b).leavesDistributionStatusCounts())
                    .isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 1)));
        }

        @Test
        @DisplayName("OBS-016 the rows leaving by zero stay counted among the coefficient rows and never among the leaving rows")
        void leavingsByZeroStayAmongTheCoefficientCounts() {
            LeavingCounts f = leavingCountsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            AgreementObservation b = agreementOf(result, f.b());
            assertThat(b.coefficientStatusCounts()).isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 2,
                    ObservationStatus.APPLIED_DIFFERENT_DATE, 1)));
            assertThat(b.leavingStatusCounts()).isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 1)));
            assertThat(b.leavingRows()).extracting(row -> row.supply().id()).containsExactly(f.absent().id());
        }

        @Test
        @DisplayName("OBS-016 an agreement with no row leaving by zero reports all zeros")
        void agreementWithoutLeavingsByZeroReportsZeros() {
            LeavingCounts f = leavingCountsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            assertThat(agreementOf(result, f.a()).leavesDistributionStatusCounts()).isEqualTo(counts(Map.of()));
        }

        @Test
        @DisplayName("OBS-016 a plant that is not computable reports all zeros, even for an agreement with a row at 0 after 4 %")
        void notComputablePlantReportsZeros() {
            LeavingCounts f = leavingCountsFixture();

            PlantSharingObservation result = f.fixture().plantWithoutData().calculate();

            assertThat(agreementOf(result, f.a()).leavesDistributionStatusCounts()).isEqualTo(counts(Map.of()));
            assertThat(agreementOf(result, f.b()).leavesDistributionStatusCounts()).isEqualTo(counts(Map.of()));
        }

        @Test
        @DisplayName("OBS-016 the plant's own supply's row leaving by zero is counted under not observable")
        void plantSupplyLeavingByZeroIsCountedNotObservable() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply plantSupply = fixture.plantSupply();
            ObservedSupply stays = fixture.supply("S1");
            ObservedSupply absent = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(plantSupply, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(stays, a, "0.5", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(absent, a, "0.46", day("2024-03-01"), REGRESSION_CHANGE);
            fixture.row(plantSupply, b, "0", REGRESSION_CHANGE, null);
            fixture.row(stays, b, "1", REGRESSION_CHANGE, null);
            fixture.beta(stays, FROM, day("2024-05-09"), 0.5).beta(stays, REGRESSION_CHANGE, TO, 1.0);
            fixture.beta(absent, FROM, day("2024-05-09"), 0.46).beta(absent, REGRESSION_CHANGE, TO, 0.0);

            PlantSharingObservation result = fixture.calculate();

            AgreementObservation observation = agreementOf(result, b);
            assertThat(observation.leavesDistributionStatusCounts())
                    .isEqualTo(counts(Map.of(ObservationStatus.NOT_OBSERVABLE, 1)));
            assertThat(observation.leavingStatusCounts())
                    .isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 1)));
            assertThat(agreementOf(result, a).leavesDistributionStatusCounts()).isEqualTo(counts(Map.of()));
        }

        @Test
        @DisplayName("OBS-016 the agreement's slice reports the same counts of leavings by zero as the plant's observation")
        void sliceReportsTheSameCounts() {
            LeavingCounts f = leavingCountsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            for (ObservedAgreement agreement : List.of(f.a(), f.b())) {
                assertThat(result.sliceFor(agreement.id()).orElseThrow().agreement().leavesDistributionStatusCounts())
                        .isEqualTo(agreementOf(result, agreement).leavesDistributionStatusCounts());
            }
            assertThat(result.sliceFor(f.b().id()).orElseThrow().agreement().leavesDistributionStatusCounts())
                    .isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 1,
                            ObservationStatus.APPLIED_DIFFERENT_DATE, 1)));
        }

        @Test
        @DisplayName("OBS-016 counting the leavings by zero changes no other count, date, row, anomaly, recommendation or 1 − Σβ")
        void countingLeavingsByZeroChangesNothingElse() {
            LeavingCounts f = leavingCountsFixture();

            PlantSharingObservation result = f.fixture().calculate();

            AgreementObservation a = agreementOf(result, f.a());
            AgreementObservation b = agreementOf(result, f.b());
            assertThat(a.coefficientStatusCounts()).isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 4)));
            assertThat(a.leavingStatusCounts()).isEqualTo(counts(Map.of()));
            assertThat(b.coefficientStatusCounts()).isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 2,
                    ObservationStatus.APPLIED_DIFFERENT_DATE, 1)));
            assertThat(b.leavingStatusCounts()).isEqualTo(counts(Map.of(ObservationStatus.APPLIED_SAME_DATE, 1)));
            assertThat(a.coefficients()).extracting(CoefficientObservation::coefficientId,
                            CoefficientObservation::status, CoefficientObservation::observedDate,
                            CoefficientObservation::proposedDate, CoefficientObservation::observedBeta,
                            CoefficientObservation::windowDays, CoefficientObservation::windowFrom,
                            CoefficientObservation::windowTo, CoefficientObservation::leavesDistribution)
                    .containsExactly(
                            tuple(f.onTimeInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.040000"), 39), 39, FROM, day("2024-05-09"),
                                    false),
                            tuple(f.lateInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.030000"), 39), 39, FROM, day("2024-05-09"),
                                    false),
                            tuple(f.absentInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.020000"), 39), 39, FROM, day("2024-05-09"),
                                    false),
                            tuple(f.staysInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.onOrBefore(FROM), null,
                                    new ObservedBeta(new BigDecimal("0.010000"), 39), 39, FROM, day("2024-05-09"),
                                    false));
            assertThat(b.coefficients()).extracting(CoefficientObservation::coefficientId,
                            CoefficientObservation::status, CoefficientObservation::observedDate,
                            CoefficientObservation::proposedDate, CoefficientObservation::observedBeta,
                            CoefficientObservation::windowDays, CoefficientObservation::windowFrom,
                            CoefficientObservation::windowTo, CoefficientObservation::leavesDistribution)
                    .containsExactly(
                            tuple(f.onTimeInB().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.exact(REGRESSION_CHANGE), null,
                                    new ObservedBeta(new BigDecimal("0.000000"), 52), 52, REGRESSION_CHANGE, TO, true),
                            tuple(f.lateInB().id(), ObservationStatus.APPLIED_DIFFERENT_DATE,
                                    ObservedDate.exact(REGRESSION_CHANGE), null,
                                    new ObservedBeta(new BigDecimal("0.000000"), 52), 52, REGRESSION_CHANGE, TO, true),
                            tuple(f.staysInB().id(), ObservationStatus.APPLIED_SAME_DATE,
                                    ObservedDate.exact(REGRESSION_CHANGE), null,
                                    new ObservedBeta(new BigDecimal("0.050000"), 52), 52, REGRESSION_CHANGE, TO,
                                    false));
            assertThat(a.leavingRows()).isEmpty();
            assertThat(b.leavingRows()).extracting(row -> row.supply().id(), LeavingObservation::previousCoefficientId,
                            LeavingObservation::status, LeavingObservation::observedLeavingDate,
                            LeavingObservation::storedValidTo, LeavingObservation::proposedDate,
                            LeavingObservation::observedBeta, LeavingObservation::windowDays,
                            LeavingObservation::windowFrom, LeavingObservation::windowTo)
                    .containsExactly(tuple(f.absent().id(), f.absentInA().id(), ObservationStatus.APPLIED_SAME_DATE,
                            ObservedDate.exact(REGRESSION_CHANGE), REGRESSION_CHANGE, null,
                            new ObservedBeta(new BigDecimal("0.000000"), 52), 52, REGRESSION_CHANGE, TO));
            assertThat(a.earliestObservedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
            assertThat(a.mostFrequentObservedDate()).isEqualTo(ObservedDate.onOrBefore(FROM));
            assertThat(b.earliestObservedDate()).isEqualTo(ObservedDate.exact(REGRESSION_CHANGE));
            assertThat(b.mostFrequentObservedDate()).isEqualTo(ObservedDate.exact(REGRESSION_CHANGE));
            assertThat(a.anomalies()).isEmpty();
            assertThat(b.anomalies()).isEmpty();
            assertThat(result.unattributedAnomalies()).isEmpty();
            assertThat(a.recommendations()).containsExactly(SharingRecommendation.NONE);
            assertThat(b.recommendations()).containsExactly(SharingRecommendation.SET_DATES);
            assertThat(a.unallocatedShare().unallocated()).isCloseTo(1 - 0.10, Offset.offset(1e-9));
            assertThat(a.unallocatedShare().registeredShareWithoutData()).isCloseTo(0, Offset.offset(1e-9));
            assertThat(a.unallocatedShare().days()).isEqualTo(39);
            assertThat(a.unallocatedShare().from()).isEqualTo(FROM);
            assertThat(a.unallocatedShare().to()).isEqualTo(day("2024-05-09"));
            assertThat(b.unallocatedShare().unallocated()).isCloseTo(1 - 0.05, Offset.offset(1e-9));
            assertThat(b.unallocatedShare().registeredShareWithoutData()).isCloseTo(0, Offset.offset(1e-9));
            assertThat(b.unallocatedShare().days()).isEqualTo(52);
            assertThat(b.unallocatedShare().from()).isEqualTo(REGRESSION_CHANGE);
            assertThat(b.unallocatedShare().to()).isEqualTo(TO);
        }
    }

    /**
     * Four supplies in A until 10 May. In B two drop to 0 % (leavings by zero), one on its stored date and one
     * stored ten days later; the third is absent (a leaving by absence) and the fourth goes from 1 % to 5 %. Each
     * one receives what is registered.
     */
    private static LeavingCounts leavingCountsFixture() {
        ObservationFixture fixture = new ObservationFixture(FROM, TO);
        ObservedSupply onTime = fixture.supply("S1");
        ObservedSupply late = fixture.supply("S2");
        ObservedSupply absent = fixture.supply("S3");
        ObservedSupply stays = fixture.supply("S4");
        ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
        ObservedAgreement b = fixture.agreement("B", null);
        ObservedCoefficient onTimeInA = fixture.row(onTime, a, "0.04", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient lateInA = fixture.row(late, a, "0.03", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient absentInA = fixture.row(absent, a, "0.02", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient staysInA = fixture.row(stays, a, "0.01", day("2024-03-01"), REGRESSION_CHANGE);
        ObservedCoefficient onTimeInB = fixture.row(onTime, b, "0", REGRESSION_CHANGE, null);
        ObservedCoefficient lateInB = fixture.row(late, b, "0", day("2024-05-20"), null);
        ObservedCoefficient staysInB = fixture.row(stays, b, "0.05", REGRESSION_CHANGE, null);
        fixture.beta(onTime, FROM, day("2024-05-09"), 0.04).beta(onTime, REGRESSION_CHANGE, TO, 0.0);
        fixture.beta(late, FROM, day("2024-05-09"), 0.03).beta(late, REGRESSION_CHANGE, TO, 0.0);
        fixture.beta(absent, FROM, day("2024-05-09"), 0.02).beta(absent, REGRESSION_CHANGE, TO, 0.0);
        fixture.beta(stays, FROM, day("2024-05-09"), 0.01).beta(stays, REGRESSION_CHANGE, TO, 0.05);
        return new LeavingCounts(fixture, a, b, absent, onTimeInA, lateInA, absentInA, staysInA, onTimeInB, lateInB,
                staysInB);
    }

    private record LeavingCounts(ObservationFixture fixture, ObservedAgreement a, ObservedAgreement b,
                                 ObservedSupply absent, ObservedCoefficient onTimeInA, ObservedCoefficient lateInA,
                                 ObservedCoefficient absentInA, ObservedCoefficient staysInA,
                                 ObservedCoefficient onTimeInB, ObservedCoefficient lateInB,
                                 ObservedCoefficient staysInB) {
    }

    /**
     * A coefficient applied to the plant but not to its supply (OBS-017), and two supplies swapped (OBS-018), on the
     * shape of a real case: agreement 2 applied to the plant from 1 December 2025.
     */
    @Nested
    class NotApplied {

        private static final LocalDate REAL_FROM = day("2025-09-01");
        private static final LocalDate REAL_TO = day("2026-10-31");
        private static final LocalDate WINDOW_START = day("2025-12-01");

        @Test
        @DisplayName("OBS-017 OBS-018 a supply still receiving its previous value inside the agreement's window is not applied, attributed to it, swapped with the supply receiving its value, its row still pending")
        void previousValueInsideTheWindowIsNotApplied() {
            RealCase real = realCase();

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, real.b())).extracting(SharingAnomaly::id, SharingAnomaly::type,
                            SharingAnomaly::attributedAgreementId, SharingAnomaly::start, SharingAnomaly::end,
                            SharingAnomaly::expectedBeta, SharingAnomaly::observedBeta, SharingAnomaly::swappedWith)
                    .containsExactly(tuple(
                            AnomalyCollector.idOf(real.b().id(), SharingAnomalyType.NOT_APPLIED, WINDOW_START),
                            SharingAnomalyType.NOT_APPLIED, real.second().id(), ObservedDate.exact(WINDOW_START), null,
                            new BigDecimal("0.033333"), beta("0.041667", 335), real.a()));
            assertThat(rowOf(result, real.bInSecond()).status()).isEqualTo(ObservationStatus.PENDING_APPLICATION);
            assertThat(rowOf(result, real.aInSecond()).status()).isEqualTo(ObservationStatus.PENDING_APPLICATION);
        }

        @Test
        @DisplayName("OBS-017 OBS-004 OBS-018 a supply receiving another value is an unknown coefficient up to the window's start, then not applied, split by what it receives, each part swapped only where it is reciprocal")
        void unknownCoefficientIsCutAtTheWindowStartAndSplitByMatchedValue() {
            RealCase real = realCase();

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, real.a())).extracting(SharingAnomaly::id, SharingAnomaly::type,
                            SharingAnomaly::attributedAgreementId, SharingAnomaly::start, SharingAnomaly::end,
                            SharingAnomaly::expectedBeta, SharingAnomaly::observedBeta, SharingAnomaly::swappedWith)
                    .containsExactlyInAnyOrder(
                            tuple(AnomalyCollector.idOf(real.a().id(), SharingAnomalyType.UNKNOWN_COEFFICIENT,
                                            day("2025-10-01")), SharingAnomalyType.UNKNOWN_COEFFICIENT,
                                    real.first().id(), ObservedDate.exact(day("2025-10-01")), day("2025-11-30"),
                                    new BigDecimal("0.020509"), beta("0.033333", 61), null),
                            tuple(AnomalyCollector.idOf(real.a().id(), SharingAnomalyType.NOT_APPLIED, WINDOW_START),
                                    SharingAnomalyType.NOT_APPLIED, real.second().id(),
                                    ObservedDate.exact(WINDOW_START), day("2025-12-31"), new BigDecimal("0.041667"),
                                    beta("0.033333", 31), real.b()),
                            tuple(AnomalyCollector.idOf(real.a().id(), SharingAnomalyType.NOT_APPLIED,
                                            day("2026-01-01")), SharingAnomalyType.NOT_APPLIED, real.second().id(),
                                    ObservedDate.exact(day("2026-01-01")), day("2026-02-28"),
                                    new BigDecimal("0.041667"), beta("0.020509", 59), null),
                            tuple(AnomalyCollector.idOf(real.a().id(), SharingAnomalyType.NOT_APPLIED,
                                            day("2026-03-01")), SharingAnomalyType.NOT_APPLIED, real.second().id(),
                                    ObservedDate.exact(day("2026-03-01")), null, new BigDecimal("0.041667"),
                                    beta("0.033333", 245), real.b()));
            assertThat(anomaliesOf(result, real.a()))
                    .filteredOn(anomaly -> anomaly.type() == SharingAnomalyType.UNKNOWN_COEFFICIENT)
                    .allSatisfy(anomaly -> assertThat(anomaly.end()).isBefore(WINDOW_START));
        }

        @Test
        @DisplayName("OBS-017 days receiving the previous value and days receiving no registered value are two anomalies, each with its own id")
        void previousValueAndUnknownValueAreSplit() {
            RealCase real = realCase();
            ObservedSupply split = real.fixture().supply("S5");
            real.fixture().row(split, real.first(), "0.06", day("2025-08-01"), null);
            real.fixture().row(split, real.second(), "0.07", (LocalDate) null, null);
            real.fixture().beta(split, REAL_FROM, day("2026-01-10"), 0.06).beta(split, day("2026-01-11"), REAL_TO, 0.09);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, split)).extracting(SharingAnomaly::id, SharingAnomaly::type,
                            SharingAnomaly::start, SharingAnomaly::end, SharingAnomaly::observedBeta)
                    .containsExactlyInAnyOrder(
                            tuple(AnomalyCollector.idOf(split.id(), SharingAnomalyType.NOT_APPLIED, WINDOW_START),
                                    SharingAnomalyType.NOT_APPLIED, ObservedDate.exact(WINDOW_START),
                                    day("2026-01-10"), beta("0.060000", 41)),
                            tuple(AnomalyCollector.idOf(split.id(), SharingAnomalyType.NOT_APPLIED, day("2026-01-11")),
                                    SharingAnomalyType.NOT_APPLIED, ObservedDate.exact(day("2026-01-11")), null,
                                    beta("0.090000", 294)));
        }

        @Test
        @DisplayName("OBS-017 a part shorter than N days between two longer ones is no anomaly, and does not join them")
        void shortPartBreaksItsNeighbours() {
            RealCase real = realCase();
            ObservedSupply interrupted = real.fixture().supply("S5");
            real.fixture().row(interrupted, real.first(), "0.06", day("2025-08-01"), null);
            real.fixture().row(interrupted, real.second(), "0.07", (LocalDate) null, null);
            real.fixture().beta(interrupted, REAL_FROM, REAL_TO, 0.06)
                    .beta(interrupted, day("2025-12-11"), day("2025-12-12"), 0.09);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, interrupted)).extracting(SharingAnomaly::id, SharingAnomaly::type,
                            SharingAnomaly::start, SharingAnomaly::end, SharingAnomaly::observedBeta)
                    .containsExactlyInAnyOrder(
                            tuple(AnomalyCollector.idOf(interrupted.id(), SharingAnomalyType.NOT_APPLIED,
                                            WINDOW_START), SharingAnomalyType.NOT_APPLIED,
                                    ObservedDate.exact(WINDOW_START), day("2025-12-10"), beta("0.060000", 10)),
                            tuple(AnomalyCollector.idOf(interrupted.id(), SharingAnomalyType.NOT_APPLIED,
                                            day("2025-12-13")), SharingAnomalyType.NOT_APPLIED,
                                    ObservedDate.exact(day("2025-12-13")), null, beta("0.060000", 323)));
        }

        @Test
        @DisplayName("OBS-017 a row equal to the previous value within ±0.1 pp is not distinguishable and never not applied")
        void notDistinguishableRowIsNeverNotApplied() {
            RealCase real = realCase();
            ObservedSupply same = real.fixture().supply("S5");
            real.fixture().row(same, real.first(), "0.02", day("2025-08-01"), null);
            ObservedCoefficient sameInSecond = real.fixture().row(same, real.second(), "0.0205", (LocalDate) null, null);
            real.fixture().beta(same, REAL_FROM, REAL_TO, 0.02).beta(same, day("2026-02-01"), day("2026-02-10"), 0.09);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(rowOf(result, sameInSecond).status()).isEqualTo(ObservationStatus.NOT_DISTINGUISHABLE);
            assertThat(anomaliesOf(result, same)).extracting(SharingAnomaly::type, SharingAnomaly::attributedAgreementId,
                            SharingAnomaly::start, SharingAnomaly::end)
                    .containsExactly(tuple(SharingAnomalyType.UNKNOWN_COEFFICIENT, real.first().id(),
                            ObservedDate.exact(day("2026-02-01")), day("2026-02-10")));
        }

        @Test
        @DisplayName("OBS-017 a supply observed applied to the agreement and then back to its previous value is reverted, not not applied")
        void revertedIsNotNotApplied() {
            RealCase real = realCase();
            ObservedSupply back = real.fixture().supply("S5");
            real.fixture().row(back, real.first(), "0.06", day("2025-08-01"), null);
            real.fixture().row(back, real.second(), "0.07", WINDOW_START, null);
            real.fixture().beta(back, REAL_FROM, REAL_TO, 0.07).beta(back, REAL_FROM, day("2025-11-30"), 0.06)
                    .beta(back, day("2026-02-01"), day("2026-02-28"), 0.06);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, back)).extracting(SharingAnomaly::type, SharingAnomaly::attributedAgreementId,
                            SharingAnomaly::start, SharingAnomaly::end)
                    .containsExactly(tuple(SharingAnomalyType.REVERTED, real.second().id(),
                            ObservedDate.exact(day("2026-02-01")), day("2026-02-28")));
        }

        @Test
        @DisplayName("OBS-017 fewer than N days, an agreement without a window, a newcomer receiving nothing and a row applied late give no not applied")
        void noNotAppliedWithoutItsConditions() {
            RealCase real = realCase();
            ObservationFixture fixture = real.fixture();
            // In force by law from 1 December 2026, after the data.
            ObservedAgreement third = fixture.agreement("3", day("2026-10-15"));
            ObservedSupply brief = fixture.supply("S5");
            fixture.row(brief, real.first(), "0.06", day("2025-08-01"), null);
            fixture.row(brief, real.second(), "0.07", (LocalDate) null, null);
            fixture.beta(brief, REAL_FROM, day("2025-12-02"), 0.06);
            ObservedSupply newcomer = fixture.supply("S6");
            ObservedCoefficient newcomerInSecond = fixture.row(newcomer, real.second(), "0.05", (LocalDate) null, null);
            fixture.beta(newcomer, REAL_FROM, REAL_TO, 0.0);
            ObservedSupply late = fixture.supply("S7");
            fixture.row(late, real.first(), "0.08", day("2025-08-01"), null);
            ObservedCoefficient lateInSecond = fixture.row(late, real.second(), "0.09", WINDOW_START, null);
            fixture.beta(late, REAL_FROM, day("2026-01-14"), 0.08).beta(late, day("2026-01-15"), REAL_TO, 0.09);
            // Never applied to anyone: the third agreement has no window.
            fixture.row(real.c(), third, "0.04", (LocalDate) null, null);

            PlantSharingObservation result = fixture.calculate();

            assertThat(anomaliesOf(result, brief)).isEmpty();
            assertThat(anomaliesOf(result, newcomer)).isEmpty();
            assertThat(rowOf(result, newcomerInSecond).status()).isEqualTo(ObservationStatus.PENDING_APPLICATION);
            // Applied late, it reports its delay (OBS-022), never a not applied.
            assertThat(anomaliesOf(result, late)).extracting(SharingAnomaly::type, SharingAnomaly::start,
                            SharingAnomaly::end)
                    .containsExactly(tuple(SharingAnomalyType.APPLIED_LATE, ObservedDate.exact(WINDOW_START),
                            day("2026-01-14")));
            assertThat(rowOf(result, lateInSecond).observedDate()).isEqualTo(ObservedDate.exact(day("2026-01-15")));
            assertThat(agreementOf(result, third).unallocatedShare()).isNull();
            assertThat(agreementOf(result, third).anomalies()).isEmpty();
            assertThat(anomaliesOf(result, real.c())).isEmpty();
        }

        @Test
        @DisplayName("OBS-017 OBS-004 no energy after a first observation is no energy in an agreement up to the window's start, then not applied")
        void noEnergyIsCutAtTheWindowStart() {
            RealCase real = realCase();
            ObservedSupply silent = real.fixture().supply("S5");
            real.fixture().row(silent, real.first(), "0.08", day("2025-08-01"), null);
            real.fixture().row(silent, real.second(), "0.09", (LocalDate) null, null);
            real.fixture().beta(silent, REAL_FROM, day("2025-11-19"), 0.08)
                    .beta(silent, day("2025-11-20"), REAL_TO, 0.0);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, silent)).extracting(SharingAnomaly::type,
                            SharingAnomaly::attributedAgreementId, SharingAnomaly::start, SharingAnomaly::end,
                            SharingAnomaly::expectedBeta, SharingAnomaly::observedBeta)
                    .containsExactlyInAnyOrder(
                            tuple(SharingAnomalyType.NO_ENERGY_IN_AGREEMENT, real.first().id(),
                                    ObservedDate.exact(day("2025-11-20")), day("2025-11-30"),
                                    new BigDecimal("0.080000"), beta("0.000000", 11)),
                            tuple(SharingAnomalyType.NOT_APPLIED, real.second().id(),
                                    ObservedDate.exact(WINDOW_START), null, new BigDecimal("0.090000"),
                                    beta("0.000000", 335)));
        }

        @Test
        @DisplayName("OBS-018 a supply registered at the swapped value that receives it is never named")
        void supplyReceivingItsOwnValueIsNeverNamed() {
            RealCase real = realCase(0.041667);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, real.c())).isEmpty();
            assertThat(result.agreements()).flatExtracting(AgreementObservation::anomalies)
                    .extracting(SharingAnomaly::swappedWith)
                    .doesNotContain(real.c())
                    .contains(real.a(), real.b());
        }

        @Test
        @DisplayName("OBS-018 a match that is not reciprocal names no supply on either side")
        void notReciprocalNamesNone() {
            // B receives 5 %, not A's 4.1667 %: A receives B's value, but not the other way round.
            RealCase real = realCase(0.05);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, real.a()))
                    .filteredOn(anomaly -> anomaly.type() == SharingAnomalyType.NOT_APPLIED)
                    .hasSize(3)
                    .allSatisfy(anomaly -> assertThat(anomaly.swappedWith()).isNull());
            assertThat(anomaliesOf(result, real.b())).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.NOT_APPLIED);
                assertThat(anomaly.swappedWith()).isNull();
            });
        }

        @Test
        @DisplayName("OBS-018 a supply reciprocal with two others names none of them; each of the two names the one it is reciprocal with")
        void severalReciprocalSuppliesNameNone() {
            RealCase real = realCase(0.041667);
            ObservedSupply twin = real.fixture().supply("S5");
            real.fixture().row(twin, real.first(), "0.041017", day("2024-02-01"), null);
            real.fixture().row(twin, real.second(), "0.033333", (LocalDate) null, null);
            real.fixture().beta(twin, REAL_FROM, day("2025-11-30"), 0.041017).beta(twin, WINDOW_START, REAL_TO, 0.041667);

            PlantSharingObservation result = real.fixture().calculate();

            assertThat(anomaliesOf(result, real.a()))
                    .filteredOn(anomaly -> anomaly.type() == SharingAnomalyType.NOT_APPLIED)
                    .hasSize(3)
                    .allSatisfy(anomaly -> assertThat(anomaly.swappedWith()).isNull());
            assertThat(anomaliesOf(result, real.b())).extracting(SharingAnomaly::swappedWith)
                    .containsExactly(real.a());
            assertThat(anomaliesOf(result, twin)).extracting(SharingAnomaly::swappedWith)
                    .containsExactly(real.a());
        }

        @Test
        @DisplayName("OBS-017 OBS-005 the agreement counts its not applied anomalies and is to review; its slice agrees with the plant")
        void countedAndToReview() {
            RealCase real = realCase();

            PlantSharingObservation result = real.fixture().calculate();

            AgreementObservation second = agreementOf(result, real.second());
            assertThat(second.anomalyCounts()).containsEntry(SharingAnomalyType.NOT_APPLIED, 4)
                    .containsEntry(SharingAnomalyType.UNKNOWN_COEFFICIENT, 0);
            assertThat(second.recommendations()).containsExactly(SharingRecommendation.REVIEW_ANOMALIES);
            assertThat(agreementOf(result, real.first()).anomalyCounts())
                    .containsEntry(SharingAnomalyType.UNKNOWN_COEFFICIENT, 1)
                    .containsEntry(SharingAnomalyType.NOT_APPLIED, 0);
            assertThat(result.unattributedAnomalies()).isEmpty();
            assertThat(result.sliceFor(real.second().id())).hasValueSatisfying(slice -> {
                assertThat(slice.agreement()).isEqualTo(second);
                assertThat(slice.agreement().anomalies()).extracting(SharingAnomaly::swappedWith)
                        .containsOnly(real.a(), real.b(), null);
            });
        }

        @Test
        @DisplayName("OBS-017 OBS-018 without a row left unapplied, every status, date, anomaly, recommendation, observed β, window and 1 − Σβ is unchanged")
        void changesNothingElse() {
            assertCompleteRegressionUnchanged(completeRegressionFixture());
            assertNothingElseChanged(regressionFixture());
            assertThat(completeRegressionFixture().fixture().calculate().agreements())
                    .allSatisfy(agreement -> assertThat(agreement.anomalyCounts())
                            .containsEntry(SharingAnomalyType.NOT_APPLIED, 0));
        }

        /**
         * Agreement 1, applied before the data starts, and agreement 2, sent on 12 November 2024 and applied to the
         * plant on 1 December 2025 by C and D. A (2.0509 % → 4.1667 %) receives 3.3333 % from October, back to its
         * agreement 1 value in January and February 2026; B (4.1017 % → 3.3333 %) receives 4.1667 % from December.
         */
        private static RealCase realCase() {
            return realCase(0.041667);
        }

        /**
         * @param bReceives what B receives from 1 December 2025
         */
        private static RealCase realCase(double bReceives) {
            ObservationFixture fixture = new ObservationFixture(REAL_FROM, REAL_TO);
            ObservedSupply a = fixture.supply("S1");
            ObservedSupply b = fixture.supply("S2");
            ObservedSupply c = fixture.supply("S3");
            ObservedSupply d = fixture.supply("S4");
            ObservedAgreement first = fixture.agreement("1", day("2024-01-15"));
            // Sent on 10 November: in force by law from 1 December, the day it is applied to the plant.
            ObservedAgreement second = fixture.agreement("2", day("2025-11-10"));
            fixture.row(a, first, "0.020509", day("2024-02-01"), null);
            fixture.row(b, first, "0.041017", day("2024-02-01"), null);
            fixture.row(c, first, "0.05", day("2024-02-01"), WINDOW_START);
            fixture.row(d, first, "0.10", day("2024-02-01"), WINDOW_START);
            ObservedCoefficient aInSecond = fixture.row(a, second, "0.041667", (LocalDate) null, null);
            ObservedCoefficient bInSecond = fixture.row(b, second, "0.033333", (LocalDate) null, null);
            fixture.row(c, second, "0.033333", WINDOW_START, null);
            fixture.row(d, second, "0.12", WINDOW_START, null);
            fixture.beta(a, REAL_FROM, day("2025-09-30"), 0.020509)
                    .beta(a, day("2025-10-01"), day("2025-12-31"), 0.033333)
                    .beta(a, day("2026-01-01"), day("2026-02-28"), 0.020509)
                    .beta(a, day("2026-03-01"), REAL_TO, 0.033333);
            fixture.beta(b, REAL_FROM, day("2025-11-30"), 0.041017).beta(b, WINDOW_START, REAL_TO, bReceives);
            fixture.beta(c, REAL_FROM, day("2025-11-30"), 0.05).beta(c, WINDOW_START, REAL_TO, 0.033333);
            fixture.beta(d, REAL_FROM, day("2025-11-30"), 0.10).beta(d, WINDOW_START, REAL_TO, 0.12);
            return new RealCase(fixture, a, b, c, first, second, aInSecond, bInSecond);
        }
    }

    @Nested
    class DataGaps {

        /**
         * On 20 May the plant produces 10 kWh, under the 50 kWh a valid day needs: no supply's day is valid there,
         * whatever its records, so only the gaps may differ.
         */
        @Test
        @DisplayName("OBS-020 AC11 data gaps change no status, date, anomaly, observed β, recommendation or 1 − Σβ")
        void dataGapsChangeNothingElse() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-05-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.row(first, b, "0.04", day("2024-05-01"), null);
            fixture.row(second, b, "0.05", (LocalDate) null, null);
            fixture.beta(first, FROM, day("2024-05-09"), 0.03).beta(first, day("2024-05-10"), TO, 0.04);
            fixture.beta(second, FROM, day("2024-06-09"), 0.02).beta(second, day("2024-06-10"), TO, 0.07);
            fixture.production(day("2024-05-20"), 10);
            ObservationInput complete = fixture.input();

            PlantSharingObservation full = new ObservedSharingCalculator(3).calculate(complete);
            PlantSharingObservation gapped = new ObservedSharingCalculator(3)
                    .calculate(withPublishedHours(complete, first, day("2024-05-20"), 20));

            assertThat(full.analysis().dataGaps()).isEmpty();
            assertThat(gapped.analysis().dataGaps()).containsExactly(new SupplyDataGap(first, new DataGap(1, 4)));
            assertThat(gapped.agreements()).isNotEmpty().isEqualTo(full.agreements());
            assertThat(gapped.unattributedAnomalies()).isEqualTo(full.unattributedAnomalies());
            assertThat(gapped.analysis()).usingRecursiveComparison().ignoringFields("dataGaps")
                    .isEqualTo(full.analysis());
        }

        @Test
        @DisplayName("OBS-020 AC10 the plant supply's gaps are reported apart from the consumer supplies'")
        void thePlantsGapsAreReportedApart() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply first = fixture.supply("S1");
            ObservedSupply second = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            fixture.row(first, a, "0.03", day("2024-03-01"), null);
            fixture.row(second, a, "0.02", day("2024-03-01"), null);
            fixture.beta(first, FROM, TO, 0.03).beta(second, FROM, TO, 0.02)
                    .supplyPublishedHours(second, day("2024-05-02"), 21);
            fixture.plantPublishedHours(day("2024-05-01"), 22).noPlantData(day("2024-06-01"), day("2024-06-01"));

            AnalysisStatus analysis = fixture.calculate().analysis();

            assertThat(analysis.plantDataGaps()).isEqualTo(new DataGap(2, 2 + 24));
            assertThat(analysis.dataGaps()).containsExactly(new SupplyDataGap(second, new DataGap(1, 3)));
        }

        @Test
        @DisplayName("OBS-020 a plant that is not computable reports no data gap")
        void aNonComputablePlantReportsNoGap() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO).plantWithoutData();
            ObservedSupply first = fixture.supply("S1");
            fixture.supply("S2");
            fixture.beta(first, FROM, TO, 0.03);

            AnalysisStatus analysis = fixture.calculate().analysis();

            assertThat(analysis.computable()).isFalse();
            assertThat(analysis.dataGaps()).isEmpty();
            assertThat(analysis.plantDataGaps()).isNull();
        }

        /**
         * The same input, with the supply's records on {@code day} covering {@code hours} hours.
         */
        private static ObservationInput withPublishedHours(ObservationInput input, ObservedSupply supply,
                                                           LocalDate day, long hours) {
            Map<UUID, List<SupplyDailyEnergy>> supplyDays = new HashMap<>(input.supplyDays());
            supplyDays.put(supply.id(), supplyDays.get(supply.id()).stream()
                    .map(energy -> energy.day().equals(day)
                            ? new SupplyDailyEnergy(day, energy.energyKWh(), hours) : energy)
                    .toList());
            Map<UUID, HourlyCoverage> supplyCoverage = new HashMap<>(input.supplyCoverage());
            HourlyCoverage coverage = supplyCoverage.get(supply.id());
            Map<LocalDate, Long> hoursByDay = new HashMap<>(coverage.hoursByDay());
            hoursByDay.put(day, hours);
            supplyCoverage.put(supply.id(), new HourlyCoverage(coverage.firstRecord(), hoursByDay));
            return new ObservationInput(input.zone(), input.peakPowerKWp(), input.plantSupply(),
                    input.analysedFrom(), input.analysedTo(), input.plantDays(), input.plantCoverage(),
                    input.supplies(), supplyDays, supplyCoverage, input.notComputableSupplies(),
                    input.agreements(), input.coefficients());
        }
    }

    private record RealCase(ObservationFixture fixture, ObservedSupply a, ObservedSupply b, ObservedSupply c,
                            ObservedAgreement first, ObservedAgreement second, ObservedCoefficient aInSecond,
                            ObservedCoefficient bInSecond) {
    }

    /**
     * A count for every status: the given ones, and 0 for the others.
     */
    private static Map<ObservationStatus, Integer> counts(Map<ObservationStatus, Integer> nonZero) {
        Map<ObservationStatus, Integer> counts = new EnumMap<>(ObservationStatus.class);
        for (ObservationStatus status : ObservationStatus.values()) {
            counts.put(status, nonZero.getOrDefault(status, 0));
        }
        return counts;
    }

    /**
     * Applications judged against the legal activation date of Orden TED/1247/2021 (OBS-004, OBS-012, OBS-022), on
     * the shape of a real case: agreement B sent on 12 November 2024, so in force by law from 1 January 2025.
     */
    @Nested
    class LegalActivation {

        private static final LocalDate LEGAL_FROM = day("2024-11-01");
        private static final LocalDate LEGAL_TO = day("2025-12-31");
        private static final LocalDate LEGAL = day("2025-01-01");

        @Test
        @DisplayName("OBS-022 OBS-009 OBS-012 a row observed on 1 December 2025, in force by law from 1 January, is late from 1 January to 30 November, measured on those days")
        void observedAfterTheLegalDateIsLate() {
            Legal legal = legal();
            // Before the legal date S1 receives a value within A's tolerance, not A's own: it must not be counted.
            ObservedSupply late = legal.fixture().supply("S1");
            legal.fixture().row(late, legal.a(), "0.03", day("2024-10-01"), null);
            ObservedCoefficient lateInB = legal.fixture().row(late, legal.b(), "0.04", (LocalDate) null, null);
            legal.fixture().beta(late, LEGAL_FROM, day("2024-12-31"), 0.0305)
                    .beta(late, LEGAL, day("2025-11-30"), 0.03)
                    .beta(late, day("2025-12-01"), LEGAL_TO, 0.04);
            ObservedSupply onTime = legal.moving("S2", "0.02", "0.05", LEGAL);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(rowOf(result, lateInB).observedDate()).isEqualTo(ObservedDate.exact(day("2025-12-01")));
            assertThat(anomaliesOf(result, late)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.id()).isEqualTo(
                        AnomalyCollector.idOf(late.id(), SharingAnomalyType.APPLIED_LATE, LEGAL));
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_LATE);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(LEGAL));
                assertThat(anomaly.end()).isEqualTo(day("2025-11-30"));
                assertThat(anomaly.attributedAgreementId()).isEqualTo(legal.b().id());
                // The 334 valid days from 1 January to 30 November, all at A's value.
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.030000"), 334));
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.040000"));
            });
            assertThat(anomaliesOf(result, onTime)).isEmpty();
        }

        @Test
        @DisplayName("OBS-004 OBS-012 a row observed on 1 December 2024, before its legal activation date, is early until the day before it, expecting its value")
        void observedBeforeTheLegalDateIsEarly() {
            Legal legal = legal();
            ObservedSupply early = legal.moving("S1", "0.03", "0.04", day("2024-12-01"));
            ObservedSupply onTime = legal.moving("S2", "0.02", "0.05", LEGAL);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(anomaliesOf(result, early)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_EARLY);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2024-12-01")));
                assertThat(anomaly.end()).isEqualTo(day("2024-12-31"));
                assertThat(anomaly.attributedAgreementId()).isEqualTo(legal.b().id());
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.040000"), 31));
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.040000"));
            });
            assertThat(anomaliesOf(result, onTime)).isEmpty();
        }

        @Test
        @DisplayName("OBS-004 an early application whose legal activation date falls after the data is open")
        void earlyBeyondTheDataIsOpen() {
            Legal legal = legal();
            // Sent on 15 December 2025: in force by law from 1 February 2026, after the data.
            ObservedAgreement c = legal.fixture().agreement("C", day("2025-12-15"));
            ObservedSupply early = legal.moving("S1", "0.03", "0.04", LEGAL);
            legal.fixture().row(early, c, "0.06", (LocalDate) null, null);
            legal.fixture().beta(early, day("2025-12-10"), LEGAL_TO, 0.06);
            ObservedSupply onTime = legal.moving("S2", "0.02", "0.05", LEGAL);
            legal.fixture().row(onTime, c, "0.05", (LocalDate) null, null);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(anomaliesOf(result, early)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_EARLY);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(day("2025-12-10")));
                assertThat(anomaly.end()).isNull();
                assertThat(anomaly.attributedAgreementId()).isEqualTo(c.id());
            });
            assertThat(anomaliesOf(result, onTime)).isEmpty();
        }

        @Test
        @DisplayName("OBS-022 a row observed exactly on its legal activation date, in a range holding it, or on an open date is neither early nor late")
        void onTheLegalDateIsNeitherEarlyNorLate() {
            Legal legal = legal();
            ObservedSupply exact = legal.moving("S1", "0.03", "0.04", LEGAL);
            // No data from 28 December to 3 January: observed between 28 December and 4 January.
            ObservedSupply ranged = legal.fixture().supply("S2");
            legal.fixture().row(ranged, legal.a(), "0.02", day("2024-10-01"), null);
            ObservedCoefficient rangedInB = legal.fixture().row(ranged, legal.b(), "0.05", (LocalDate) null, null);
            legal.fixture().beta(ranged, LEGAL_FROM, day("2024-12-27"), 0.02)
                    .beta(ranged, day("2025-01-04"), LEGAL_TO, 0.05);
            // Data only from 1 March, already at B's value: observed on or before it.
            ObservedSupply open = legal.fixture().supply("S3");
            ObservedCoefficient openInB = legal.fixture().row(open, legal.b(), "0.06", (LocalDate) null, null);
            legal.fixture().beta(open, day("2025-03-01"), LEGAL_TO, 0.06);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(rowOf(result, rangedInB).observedDate())
                    .isEqualTo(new ObservedDate(day("2024-12-28"), day("2025-01-04")));
            assertThat(rowOf(result, openInB).observedDate()).isEqualTo(ObservedDate.onOrBefore(day("2025-03-01")));
            assertThat(anomaliesOf(result, exact)).isEmpty();
            assertThat(anomaliesOf(result, ranged)).isEmpty();
            assertThat(anomaliesOf(result, open)).isEmpty();
        }

        @Test
        @DisplayName("OBS-022 a row observed in a range from 10 to 20 March is late until 9 March")
        void observedInALaterRangeIsLateUntilTheRangeStarts() {
            Legal legal = legal();
            ObservedSupply onTime = legal.moving("S1", "0.03", "0.04", LEGAL);
            ObservedSupply ranged = legal.fixture().supply("S2");
            legal.fixture().row(ranged, legal.a(), "0.02", day("2024-10-01"), null);
            ObservedCoefficient rangedInB = legal.fixture().row(ranged, legal.b(), "0.05", (LocalDate) null, null);
            legal.fixture().beta(ranged, LEGAL_FROM, day("2025-03-09"), 0.02)
                    .beta(ranged, day("2025-03-20"), LEGAL_TO, 0.05);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(rowOf(result, rangedInB).observedDate())
                    .isEqualTo(new ObservedDate(day("2025-03-10"), day("2025-03-20")));
            assertThat(anomaliesOf(result, ranged)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_LATE);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(LEGAL));
                assertThat(anomaly.end()).isEqualTo(day("2025-03-09"));
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.020000"), 68));
            });
            assertThat(anomaliesOf(result, onTime)).isEmpty();
        }

        @Test
        @DisplayName("OBS-022 OBS-009 a row never observed after its legal activation date is late with an open end, measured up to the supply's last valid day; rows without data, not observable or not distinguishable are not")
        void notObservedIsLateWithAnOpenEnd() {
            Legal legal = legal();
            // Nobody receives B: it has no applied window.
            ObservedSupply pending = legal.moving("S1", "0.03", "0.04", null);
            ObservedSupply withoutData = legal.fixture().supply("S2");
            legal.fixture().row(withoutData, legal.a(), "0.02", day("2024-10-01"), null);
            ObservedCoefficient withoutDataInB =
                    legal.fixture().row(withoutData, legal.b(), "0.05", (LocalDate) null, null);
            ObservedSupply same = legal.moving("S3", "0.06", "0.06", null);
            ObservedCoefficient sameInB = legal.fixture().coefficientOf(same, legal.b());
            ObservedSupply plant = legal.fixture().plantSupply();
            ObservedCoefficient plantInB = legal.fixture().row(plant, legal.b(), "0.01", (LocalDate) null, null);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(anomaliesOf(result, pending)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_LATE);
                assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(LEGAL));
                assertThat(anomaly.end()).isNull();
                assertThat(anomaly.attributedAgreementId()).isEqualTo(legal.b().id());
                // Every valid day of 2025, the last day of the data included.
                assertThat(anomaly.observedBeta()).isEqualTo(new ObservedBeta(new BigDecimal("0.030000"), 365));
                assertThat(anomaly.expectedBeta()).isEqualTo(new BigDecimal("0.040000"));
            });
            assertThat(rowOf(result, withoutDataInB).status()).isEqualTo(ObservationStatus.NO_DATA);
            assertThat(rowOf(result, sameInB).status()).isEqualTo(ObservationStatus.NOT_DISTINGUISHABLE);
            assertThat(rowOf(result, plantInB).status()).isEqualTo(ObservationStatus.NOT_OBSERVABLE);
            assertThat(anomaliesOf(result, withoutData)).isEmpty();
            assertThat(anomaliesOf(result, same)).isEmpty();
            assertThat(anomaliesOf(result, plant)).isEmpty();
        }

        @Test
        @DisplayName("OBS-022 a late row ends the day before the next legal activation date in registered order, skipping an agreement without a sent date")
        void lateEndsBeforeTheNextLegalDate() {
            Legal legal = legal();
            // Unsent, ordered by its rows' start between B and C: it has no legal date to end B's delay.
            ObservedAgreement unsent = legal.fixture().agreement("D", null);
            // Sent on 5 May 2025: in force by law from 1 June.
            ObservedAgreement c = legal.fixture().agreement("C", day("2025-05-05"));
            ObservedSupply first = legal.moving("S1", "0.03", "0.04", null);
            legal.fixture().row(first, unsent, "0.07", day("2025-02-01"), null);
            legal.fixture().row(first, c, "0.05", (LocalDate) null, null);
            legal.fixture().beta(first, day("2025-06-01"), LEGAL_TO, 0.05);
            ObservedSupply second = legal.moving("S2", "0.02", "0.06", null);
            legal.fixture().row(second, unsent, "0.08", day("2025-02-01"), null);
            legal.fixture().row(second, c, "0.01", (LocalDate) null, null);
            legal.fixture().beta(second, day("2025-06-01"), LEGAL_TO, 0.01);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(result.agreements()).extracting(observation -> observation.agreement().name())
                    .containsExactly("A", "B", "D", "C");
            for (ObservedSupply supply : List.of(first, second)) {
                assertThat(anomaliesOf(result, supply)).singleElement().satisfies(anomaly -> {
                    assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_LATE);
                    assertThat(anomaly.attributedAgreementId()).isEqualTo(legal.b().id());
                    assertThat(anomaly.start()).isEqualTo(ObservedDate.exact(LEGAL));
                    assertThat(anomaly.end()).isEqualTo(day("2025-05-31"));
                    assertThat(anomaly.observedBeta().validDays()).isEqualTo(151);
                });
            }
        }

        @Test
        @DisplayName("OBS-022 a next legal activation date after the data leaves the late period open")
        void nextLegalDateAfterTheDataLeavesItOpen() {
            Legal legal = legal();
            // Sent on 15 December 2025: in force by law from 1 February 2026, after the data.
            ObservedAgreement c = legal.fixture().agreement("C", day("2025-12-15"));
            ObservedSupply first = legal.moving("S1", "0.03", "0.04", null);
            legal.fixture().row(first, c, "0.05", (LocalDate) null, null);
            ObservedSupply second = legal.moving("S2", "0.02", "0.06", null);
            legal.fixture().row(second, c, "0.01", (LocalDate) null, null);

            PlantSharingObservation result = legal.fixture().calculate();

            for (ObservedSupply supply : List.of(first, second)) {
                assertThat(anomaliesOf(result, supply)).singleElement().satisfies(anomaly -> {
                    assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_LATE);
                    assertThat(anomaly.attributedAgreementId()).isEqualTo(legal.b().id());
                    assertThat(anomaly.end()).isNull();
                    assertThat(anomaly.observedBeta().validDays()).isEqualTo(365);
                });
            }
        }

        @Test
        @DisplayName("OBS-022 OBS-017 a row not applied inside its agreement's window is late until the day before the window, never on the same days")
        void lateEndsBeforeNotApplied() {
            Legal legal = legal();
            ObservedSupply notApplied = legal.moving("S1", "0.03", "0.04", null);
            ObservedSupply firstApplied = legal.moving("S2", "0.02", "0.05", day("2025-03-01"));
            ObservedSupply secondApplied = legal.moving("S3", "0.06", "0.07", day("2025-03-01"));

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(anomaliesOf(result, notApplied)).extracting(SharingAnomaly::type, SharingAnomaly::start,
                            SharingAnomaly::end, anomaly -> anomaly.observedBeta().validDays())
                    .containsExactly(
                            tuple(SharingAnomalyType.APPLIED_LATE, ObservedDate.exact(LEGAL), day("2025-02-28"), 59),
                            tuple(SharingAnomalyType.NOT_APPLIED, ObservedDate.exact(day("2025-03-01")), null, 306));
            for (ObservedSupply supply : List.of(firstApplied, secondApplied)) {
                assertThat(anomaliesOf(result, supply)).extracting(SharingAnomaly::type, SharingAnomaly::end)
                        .containsExactly(tuple(SharingAnomalyType.APPLIED_LATE, day("2025-02-28")));
            }
        }

        @Test
        @DisplayName("OBS-022 a late period with fewer than N valid days is not reported; one with N is")
        void lateNeedsNValidDays() {
            Legal legal = legal();
            ObservedSupply twoDays = legal.moving("S1", "0.03", "0.04", day("2025-01-03"));
            ObservedSupply threeDays = legal.moving("S2", "0.02", "0.05", day("2025-01-04"));

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(anomaliesOf(result, twoDays)).isEmpty();
            assertThat(anomaliesOf(result, threeDays)).singleElement().satisfies(anomaly -> {
                assertThat(anomaly.type()).isEqualTo(SharingAnomalyType.APPLIED_LATE);
                assertThat(anomaly.end()).isEqualTo(day("2025-01-03"));
                assertThat(anomaly.observedBeta().validDays()).isEqualTo(3);
            });
        }

        @Test
        @DisplayName("OBS-022 OBS-012 a leaving row and a leaving by zero observed after the legal activation date are late, expecting 0")
        void leavingsAreLateExpectingZero() {
            Legal legal = legal();
            ObservedSupply absent = legal.fixture().supply("S1");
            legal.fixture().row(absent, legal.a(), "0.03", day("2024-10-01"), null);
            legal.fixture().beta(absent, LEGAL_FROM, day("2025-03-31"), 0.03)
                    .beta(absent, day("2025-04-01"), LEGAL_TO, 0.0);
            ObservedSupply zero = legal.moving("S2", "0.02", "0", day("2025-04-01"));
            ObservedSupply stays = legal.moving("S3", "0.01", "0.015", LEGAL);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(leavingsOf(result, legal.b(), absent)).singleElement()
                    .satisfies(row -> assertThat(row.observedLeavingDate())
                            .isEqualTo(ObservedDate.exact(day("2025-04-01"))));
            assertThat(rowOf(result, legal.fixture().coefficientOf(zero, legal.b())).leavesDistribution()).isTrue();
            assertThat(anomaliesOf(result, absent)).extracting(SharingAnomaly::type, SharingAnomaly::start,
                            SharingAnomaly::end, SharingAnomaly::attributedAgreementId, SharingAnomaly::observedBeta,
                            SharingAnomaly::expectedBeta)
                    .containsExactly(tuple(SharingAnomalyType.APPLIED_LATE, ObservedDate.exact(LEGAL),
                            day("2025-03-31"), legal.b().id(), new ObservedBeta(new BigDecimal("0.030000"), 90),
                            new BigDecimal("0.000000")));
            assertThat(anomaliesOf(result, zero)).extracting(SharingAnomaly::type, SharingAnomaly::start,
                            SharingAnomaly::end, SharingAnomaly::attributedAgreementId, SharingAnomaly::observedBeta,
                            SharingAnomaly::expectedBeta)
                    .containsExactly(tuple(SharingAnomalyType.APPLIED_LATE, ObservedDate.exact(LEGAL),
                            day("2025-03-31"), legal.b().id(), new ObservedBeta(new BigDecimal("0.020000"), 90),
                            new BigDecimal("0.000000")));
            assertThat(anomaliesOf(result, stays)).isEmpty();
        }

        @Test
        @DisplayName("OBS-021 OBS-022 an agreement without a sent date has no legal activation date, and none of its rows is early or late")
        void withoutSentDateNothingIsEarlyOrLate() {
            ObservationFixture fixture = new ObservationFixture(LEGAL_FROM, LEGAL_TO);
            ObservedAgreement a = fixture.agreement("A", day("2024-09-05"));
            ObservedAgreement unsent = fixture.agreement("B", null);
            Legal legal = new Legal(fixture, a, unsent);
            ObservedSupply first = legal.moving("S1", "0.03", "0.04", day("2025-03-05"));
            ObservedSupply second = legal.moving("S2", "0.02", "0.05", day("2024-12-01"));

            PlantSharingObservation result = fixture.calculate();

            assertThat(agreementOf(result, unsent).agreement().legalActivationDate()).isNull();
            assertThat(anomaliesOf(result, first)).isEmpty();
            assertThat(anomaliesOf(result, second)).isEmpty();
        }

        @Test
        @DisplayName("OBS-004 OBS-022 early and late anomalies keep their ids across reads of unchanged data")
        void idsAreStable() {
            Legal legal = legal();
            ObservedSupply early = legal.moving("S1", "0.03", "0.04", day("2024-12-01"));
            ObservedSupply late = legal.moving("S2", "0.02", "0.05", day("2025-03-01"));

            List<SharingAnomaly> first = legal.fixture().calculate().agreements().get(1).anomalies();
            List<SharingAnomaly> again = legal.fixture().calculate().agreements().get(1).anomalies();

            assertThat(first).extracting(SharingAnomaly::id).containsExactly(
                    AnomalyCollector.idOf(early.id(), SharingAnomalyType.APPLIED_EARLY, day("2024-12-01")),
                    AnomalyCollector.idOf(late.id(), SharingAnomalyType.APPLIED_LATE, LEGAL));
            assertThat(again).extracting(SharingAnomaly::id)
                    .containsExactlyElementsOf(first.stream().map(SharingAnomaly::id).toList());
        }

        @Test
        @DisplayName("OBS-004 OBS-022 an agreement counts its early and late anomalies")
        void earlyAndLateAreCounted() {
            Legal legal = legal();
            legal.moving("S1", "0.03", "0.04", day("2024-12-01"));
            legal.moving("S2", "0.02", "0.05", day("2025-03-01"));
            legal.moving("S3", "0.06", "0.07", day("2025-04-01"));
            legal.moving("S4", "0.01", "0.015", LEGAL);

            PlantSharingObservation result = legal.fixture().calculate();

            assertThat(agreementOf(result, legal.b()).anomalyCounts())
                    .containsEntry(SharingAnomalyType.APPLIED_EARLY, 1)
                    .containsEntry(SharingAnomalyType.APPLIED_LATE, 2);
            assertThat(agreementOf(result, legal.a()).anomalyCounts())
                    .containsEntry(SharingAnomalyType.APPLIED_EARLY, 0)
                    .containsEntry(SharingAnomalyType.APPLIED_LATE, 0);
        }

        @Test
        @DisplayName("OBS-022 late anomalies are ordered with the other types by start, supply and type, in the plant's result and in the agreement's slice")
        void lateIsOrderedWithTheOtherTypes() {
            Legal legal = legal();
            // Each applies B late, then receives a value no agreement registers for ten days.
            ObservedSupply first = legal.moving("S1", "0.03", "0.04", day("2025-03-01"));
            legal.fixture().beta(first, day("2025-05-01"), day("2025-05-10"), 0.09);
            ObservedSupply second = legal.moving("S2", "0.02", "0.05", day("2025-02-01"));
            legal.fixture().beta(second, day("2025-04-01"), day("2025-04-10"), 0.09);

            PlantSharingObservation result = legal.fixture().calculate();

            List<SharingAnomaly> inB = agreementOf(result, legal.b()).anomalies();
            assertThat(inB).extracting(anomaly -> anomaly.supply().code(), SharingAnomaly::type,
                            anomaly -> anomaly.start().to())
                    .containsExactly(
                            tuple("S1", SharingAnomalyType.APPLIED_LATE, LEGAL),
                            tuple("S2", SharingAnomalyType.APPLIED_LATE, LEGAL),
                            tuple("S2", SharingAnomalyType.UNKNOWN_COEFFICIENT, day("2025-04-01")),
                            tuple("S1", SharingAnomalyType.UNKNOWN_COEFFICIENT, day("2025-05-01")));
            assertThat(result.sliceFor(legal.b().id()).orElseThrow().agreement().anomalies())
                    .containsExactlyElementsOf(inB);
        }

        /**
         * A in force by law since before the data, B sent on 12 November 2024, in force by law from 1 January 2025.
         */
        private Legal legal() {
            ObservationFixture fixture = new ObservationFixture(LEGAL_FROM, LEGAL_TO);
            ObservedAgreement a = fixture.agreement("A", day("2024-09-05"));
            ObservedAgreement b = fixture.agreement("B", day("2024-11-12"));
            return new Legal(fixture, a, b);
        }

        private record Legal(ObservationFixture fixture, ObservedAgreement a, ObservedAgreement b) {

            /**
             * A supply at {@code inA} in A and {@code inB} in B, receiving A's value until the day before
             * {@code appliedOn} and B's from it; A's value throughout when {@code appliedOn} is null.
             */
            ObservedSupply moving(String code, String inA, String inB, LocalDate appliedOn) {
                ObservedSupply supply = fixture.supply(code);
                fixture.row(supply, a, inA, day("2024-10-01"), null);
                fixture.row(supply, b, inB, (LocalDate) null, null);
                if (appliedOn == null) {
                    fixture.beta(supply, LEGAL_FROM, LEGAL_TO, Double.parseDouble(inA));
                } else {
                    fixture.beta(supply, LEGAL_FROM, appliedOn.minusDays(1), Double.parseDouble(inA))
                            .beta(supply, appliedOn, LEGAL_TO, Double.parseDouble(inB));
                }
                return supply;
            }
        }
    }

    @Nested
    class UnallocatedBreakdown {

        private static final Offset<Double> IDENTITY = Offset.offset(1e-9);

        @Test
        @DisplayName("OBS-023 AC1 the worked example: a supply without data on one day carries 0.2 without data and a deviation of −0.05, adding up to 0.25")
        void workedExample() {
            // #664 uses two 10 kWh days, never plant-valid under the 12 kWh floor (OBS-001): the same days at 100 kWh
            // give the same shares.
            LocalDate first = day("2024-04-01");
            LocalDate second = day("2024-04-02");
            ObservationFixture fixture = new ObservationFixture(first, second).consecutiveDays(1);
            ObservedSupply s1 = fixture.supply("S1");
            ObservedSupply s2 = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement never = fixture.agreement("Never", day("2024-03-20"));
            fixture.row(s1, a, "0.6", first, null);
            fixture.row(s2, a, "0.4", first, null);
            fixture.row(s1, never, "0.5", (LocalDate) null, null);
            fixture.row(s2, never, "0.5", (LocalDate) null, null);
            fixture.beta(s1, first, second, 0.6).beta(s2, first, first, 0.3);

            UnallocatedShare share = agreementOf(fixture.calculate(), a).unallocatedShare();

            assertThat(share.supplies()).extracting(part -> part.supply().code(),
                            UnallocatedSupplyShare::registeredBeta, UnallocatedSupplyShare::daysWithoutData)
                    .containsExactly(tuple("S2", new BigDecimal("0.400000"), 1),
                            tuple("S1", new BigDecimal("0.600000"), 0));
            UnallocatedSupplyShare second2 = share.supplies().get(0);
            UnallocatedSupplyShare first1 = share.supplies().get(1);
            assertThat(second2.shareWithoutData()).isCloseTo(0.2, IDENTITY);
            assertThat(second2.deviation()).isCloseTo(-0.05, IDENTITY);
            assertThat(first1.shareWithoutData()).isCloseTo(0, IDENTITY);
            assertThat(first1.deviation()).isCloseTo(0, IDENTITY);
            assertThat(share.unregisteredShare()).isCloseTo(0, IDENTITY);
            assertThat(share.unallocated()).isCloseTo(0.25, IDENTITY);
            assertThat(share.unregisteredShare() + 0.2 - (-0.05)).isCloseTo(share.unallocated(), IDENTITY);
        }

        @Test
        @DisplayName("OBS-023 AC2 a supply with energy and no row is listed with β 0 and its energy as a positive deviation; one without energy is not listed")
        void supplyWithEnergyAndNoRowIsADeviation() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply s1 = fixture.supply("S1");
            ObservedSupply s2 = fixture.supply("S2");
            ObservedSupply outside = fixture.supply("S3");
            ObservedSupply nothing = fixture.supply("S4");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-08-01"));
            fixture.row(s1, a, "0.6", day("2024-03-01"), null);
            fixture.row(s2, a, "0.4", day("2024-03-01"), null);
            fixture.row(outside, b, "0.5", (LocalDate) null, null);
            fixture.row(nothing, b, "0.5", (LocalDate) null, null);
            fixture.beta(s1, FROM, TO, 0.55).beta(s2, FROM, TO, 0.4).beta(outside, FROM, TO, 0.05)
                    .beta(nothing, FROM, TO, 0.0);

            UnallocatedShare share = agreementOf(fixture.calculate(), a).unallocatedShare();

            assertThat(share.supplies()).extracting(part -> part.supply().code(),
                            UnallocatedSupplyShare::registeredBeta, UnallocatedSupplyShare::daysWithoutData)
                    .containsExactlyInAnyOrder(tuple("S1", new BigDecimal("0.600000"), 0),
                            tuple("S2", new BigDecimal("0.400000"), 0),
                            tuple("S3", new BigDecimal("0.000000"), 0));
            assertThat(partOf(share, outside).deviation()).isCloseTo(0.05, IDENTITY);
            assertThat(partOf(share, s1).deviation()).isCloseTo(-0.05, IDENTITY);
            assertThat(share.unregisteredShare()).isCloseTo(0, IDENTITY);
            assertBreakdownAddsUp(share);
        }

        @Test
        @DisplayName("OBS-023 AC3 rows adding up to 0.98 leave an unregistered share of 0.02")
        void rowsAddingUpTo98LeaveTwoPercentUnregistered() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply s1 = fixture.supply("S1");
            ObservedSupply s2 = fixture.supply("S2");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-08-01"));
            fixture.row(s1, a, "0.6", day("2024-03-01"), null);
            fixture.row(s2, a, "0.38", day("2024-03-01"), null);
            fixture.row(s1, b, "0.5", (LocalDate) null, null);
            fixture.row(s2, b, "0.5", (LocalDate) null, null);
            fixture.beta(s1, FROM, TO, 0.6).beta(s2, FROM, TO, 0.38);

            UnallocatedShare share = agreementOf(fixture.calculate(), a).unallocatedShare();

            assertThat(share.unregisteredShare()).isCloseTo(0.02, IDENTITY);
            assertThat(share.unallocated()).isCloseTo(0.02, IDENTITY);
            assertBreakdownAddsUp(share);
        }

        @Test
        @DisplayName("OBS-023 AC5 the plant's own supply and a not-computable supply are listed with every window day without data")
        void plantAndNotComputableSuppliesAreWithoutDataEveryDay() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply s1 = fixture.supply("S1");
            ObservedSupply s2 = fixture.supply("S2");
            ObservedSupply plant = fixture.plantSupply();
            ObservedSupply shared = fixture.notComputableSupply("S9");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-08-01"));
            fixture.row(s1, a, "0.5", day("2024-03-01"), null);
            fixture.row(s2, a, "0.47", day("2024-03-01"), null);
            fixture.row(plant, a, "0.01", day("2024-03-01"), null);
            fixture.row(shared, a, "0.02", day("2024-03-01"), null);
            fixture.row(s1, b, "0.5", (LocalDate) null, null);
            fixture.row(s2, b, "0.5", (LocalDate) null, null);
            fixture.beta(s1, FROM, TO, 0.5).beta(s2, FROM, TO, 0.47);

            UnallocatedShare share = agreementOf(fixture.calculate(), a).unallocatedShare();

            assertThat(share.days()).isEqualTo(91);
            assertThat(share.supplies()).extracting(part -> part.supply().code(),
                            UnallocatedSupplyShare::daysWithoutData)
                    .containsExactly(tuple("S9", 91), tuple("PLANT", 91), tuple("S1", 0), tuple("S2", 0));
            assertThat(partOf(share, shared).shareWithoutData()).isCloseTo(0.02, IDENTITY);
            assertThat(partOf(share, shared).deviation()).isEqualTo(0);
            assertThat(partOf(share, plant).shareWithoutData()).isCloseTo(0.01, IDENTITY);
            assertThat(partOf(share, plant).deviation()).isEqualTo(0);
            assertBreakdownAddsUp(share);
        }

        @Test
        @DisplayName("OBS-023 AC6 supplies are ordered by |shareWithoutData − deviation|, largest first, a tie broken by CUPS")
        void suppliesAreOrderedByTheirPart() {
            // Values a double holds exactly, so the tie between S1 and S3 is exact.
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply s4 = fixture.supply("S4");
            ObservedSupply s3 = fixture.supply("S3");
            ObservedSupply s2 = fixture.supply("S2");
            ObservedSupply s1 = fixture.supply("S1");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-08-01"));
            // Registered in reverse CUPS order, so the order is not the rows'.
            fixture.row(s4, a, "0.125", day("2024-03-01"), null);
            fixture.row(s3, a, "0.5", day("2024-03-01"), null);
            fixture.row(s2, a, "0.125", day("2024-03-01"), null);
            fixture.row(s1, a, "0.25", day("2024-03-01"), null);
            fixture.row(s1, b, "0.7", (LocalDate) null, null);
            fixture.row(s3, b, "0.3", (LocalDate) null, null);
            fixture.beta(s4, FROM, TO, 0.125).beta(s3, FROM, TO, 0.25).beta(s1, FROM, TO, 0.5);

            UnallocatedShare share = agreementOf(fixture.calculate(), a).unallocatedShare();

            assertThat(share.supplies()).extracting(part -> part.supply().code(),
                            UnallocatedSupplyShare::shareWithoutData, UnallocatedSupplyShare::deviation)
                    .containsExactly(tuple("S1", 0.0, 0.25), tuple("S3", 0.0, -0.25), tuple("S2", 0.125, 0.0),
                            tuple("S4", 0.0, 0.0));
            assertBreakdownAddsUp(share);
        }

        @Test
        @DisplayName("OBS-023 AC7 an agreement without an unattributed production share reports no breakdown")
        void noShareNoBreakdown() {
            CompleteRegression regression = completeRegressionFixture();

            // D is sent but never applied: it has no applied window.
            assertThat(agreementOf(regression.fixture().calculate(), regression.d()).unallocatedShare()).isNull();
        }

        @Test
        @DisplayName("OBS-023 a row held by another plant's own supply in the community is not listed, and its β counts in the unregistered share")
        void otherPlantSupplyRowCountsInTheUnregisteredShare() {
            ObservationFixture fixture = new ObservationFixture(FROM, TO);
            ObservedSupply s1 = fixture.supply("S1");
            ObservedSupply s2 = fixture.supply("S2");
            ObservedSupply otherPlant = fixture.otherPlantSupply("OTHER");
            ObservedAgreement a = fixture.agreement("A", day("2024-03-01"));
            ObservedAgreement b = fixture.agreement("B", day("2024-08-01"));
            fixture.row(s1, a, "0.5", day("2024-03-01"), null);
            fixture.row(s2, a, "0.47", day("2024-03-01"), null);
            fixture.row(otherPlant, a, "0.03", day("2024-03-01"), null);
            fixture.row(s1, b, "0.5", (LocalDate) null, null);
            fixture.row(s2, b, "0.5", (LocalDate) null, null);
            fixture.beta(s1, FROM, TO, 0.5).beta(s2, FROM, TO, 0.47);

            UnallocatedShare share = agreementOf(fixture.calculate(), a).unallocatedShare();

            assertThat(share.supplies()).extracting(part -> part.supply().code()).containsExactly("S1", "S2");
            assertThat(share.unregisteredShare()).isCloseTo(0.03, IDENTITY);
            // Its β is in neither the share without data nor a deviation (#664 findings).
            assertThat(share.registeredShareWithoutData()).isCloseTo(0, IDENTITY);
            assertThat(share.unallocated()).isCloseTo(0.03, IDENTITY);
            assertBreakdownAddsUp(share);
        }

        @Test
        @DisplayName("OBS-023 AC4 the breakdown adds up to the unattributed production on every agreement of the complete regression and the real case")
        void breakdownAddsUpOnEveryAgreement() {
            List<AgreementObservation> agreements = new ArrayList<>(
                    completeRegressionFixture().fixture().calculate().agreements());
            agreements.addAll(NotApplied.realCase().fixture().calculate().agreements());

            List<UnallocatedShare> shares = agreements.stream()
                    .map(AgreementObservation::unallocatedShare)
                    .filter(Objects::nonNull)
                    .toList();

            // A, B and C of the complete regression (D is never applied), 1 and 2 of the real case.
            assertThat(shares).hasSize(5);
            shares.forEach(this::assertBreakdownAddsUp);
        }

        private void assertBreakdownAddsUp(UnallocatedShare share) {
            double withoutData = share.supplies().stream().mapToDouble(UnallocatedSupplyShare::shareWithoutData).sum();
            double deviation = share.supplies().stream().mapToDouble(UnallocatedSupplyShare::deviation).sum();
            assertThat(share.unregisteredShare() + withoutData - deviation).isCloseTo(share.unallocated(), IDENTITY);
            assertThat(withoutData).isCloseTo(share.registeredShareWithoutData(), IDENTITY);
        }

        private static UnallocatedSupplyShare partOf(UnallocatedShare share, ObservedSupply supply) {
            return share.supplies().stream()
                    .filter(part -> part.supply().id().equals(supply.id()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(supply.code() + " is not in the breakdown"));
        }
    }
}
