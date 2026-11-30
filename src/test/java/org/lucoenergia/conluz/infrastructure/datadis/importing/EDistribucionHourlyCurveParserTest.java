package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileEmptyException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileError;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileErrorCode;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileHeaderInvalidException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileValidationException;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.infrastructure.datadis.importing.EDistribucionHourlyCurveParser.ParsedHourlyCurve;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder.MADRID;
import static org.lucoenergia.conluz.infrastructure.datadis.importing.HourlyCurveFileBuilder.file;

/**
 * The e-distribución hourly curve parser, from the rules of the format and of HCU-001/HCU-002. All CUPS are invented.
 */
class EDistribucionHourlyCurveParserTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);
    private static final String OTHER_CUPS = "ES0031999999999999ZZ0F";

    private final Supply supply = SupplyMother.random().build();
    private final String cups = supply.getCode();

    // --- HCU-001: placement and mapping ---

    @Test
    @DisplayName("HCU-001 AC1 October 2026 gives 745 consecutive hours, from 2026-09-30T22:00Z to 2026-10-31T22:00Z, the 25th hour of the 25th its own instant")
    void octoberHasItsHoursAtConsecutiveInstants() {
        ParsedHourlyCurve curve = parse(file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)));

        List<Instant> instants = instants(curve);
        assertThat(instants).hasSize(745);
        assertThat(instants.get(0)).isEqualTo(Instant.parse("2026-09-30T22:00:00Z"));
        assertThat(instants.get(744)).isEqualTo(Instant.parse("2026-10-31T22:00:00Z"));
        IntStream.range(1, instants.size()).forEach(i ->
                assertThat(Duration.between(instants.get(i - 1), instants.get(i))).isEqualTo(Duration.ofHours(1)));
        // The 25th, the day the clocks go back: its 3rd and 4th hours both start at local 02:00, an hour apart.
        assertThat(recordAt(curve, Instant.parse("2026-10-25T00:00:00Z")).getConsumptionKWh()).isEqualTo(0.03f);
        assertThat(recordAt(curve, Instant.parse("2026-10-25T01:00:00Z")).getConsumptionKWh()).isEqualTo(0.04f);
        assertThat(recordAt(curve, Instant.parse("2026-10-25T22:00:00Z")).getConsumptionKWh()).isEqualTo(0.25f);
        assertThat(curve.days()).hasSize(31);
    }

    @Test
    @DisplayName("HCU-001 AC2 a 23-hour day the clocks go forward is stored at 23 consecutive instants, around another day")
    void springForwardDayHas23ConsecutiveInstants() {
        ParsedHourlyCurve curve = parse(file(cups).days(LocalDate.of(2026, 3, 28), LocalDate.of(2026, 3, 30)));

        List<Instant> instants = instants(curve);
        assertThat(instants).hasSize(24 + 23 + 24);
        List<Instant> springDay = instants.subList(24, 47);
        assertThat(springDay.get(0)).isEqualTo(Instant.parse("2026-03-28T23:00:00Z"));
        assertThat(springDay.get(22)).isEqualTo(Instant.parse("2026-03-29T21:00:00Z"));
        IntStream.range(1, instants.size()).forEach(i ->
                assertThat(Duration.between(instants.get(i - 1), instants.get(i))).isEqualTo(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("HCU-001 AC3 a file with the 20-character form of the supply's 22-character code is accepted, and every record carries the stored code")
    void shortFormOfAFullCodeIsAccepted() {
        String shortForm = cups.substring(0, 20);

        ParsedHourlyCurve curve = parse(file(shortForm).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 2)));

        assertThat(curve.records()).hasSize(48)
                .allSatisfy(record -> assertThat(record.record().getCups()).isEqualTo(cups));
    }

    @Test
    @DisplayName("HCU-001 AC3 a file with the 22-character form of a supply stored with its 20-character code is accepted, and every record carries the stored code")
    void fullFormOfAShortCodeIsAccepted() {
        Supply shortCoded = SupplyMother.random().withCode(cups.substring(0, 20)).build();

        ParsedHourlyCurve curve = EDistribucionHourlyCurveParser.parse(
                file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 2)).bytes(), shortCoded, MADRID,
                TODAY);

        assertThat(curve.records()).hasSize(48)
                .allSatisfy(record -> assertThat(record.record().getCups()).isEqualTo(cups.substring(0, 20)));
    }

    @Test
    @DisplayName("HCU-001 AC14 R rows are stored as Real and E rows as Estimada")
    void realAndEstimatedMapToTheDatadisValues() {
        ParsedHourlyCurve curve = parse(file(cups)
                .day(LocalDate.of(2026, 10, 1), "R")
                .day(LocalDate.of(2026, 10, 2), "E"));

        assertThat(curve.records().subList(0, 24))
                .allSatisfy(record -> assertThat(record.record().getObtainMethod()).isEqualTo("Real"));
        assertThat(curve.records().subList(24, 48))
                .allSatisfy(record -> assertThat(record.record().getObtainMethod()).isEqualTo("Estimada"));
    }

    @Test
    @DisplayName("HCU-001 AE is the consumption, AS the surplus and AE_AUTOCONS the self-consumption, and no generation is set")
    void columnsMapToTheConsumptionFields() {
        ParsedHourlyCurve curve = parse(file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 2)));

        DatadisConsumption fifthHour = recordAt(curve, Instant.parse("2026-10-01T02:00:00Z"));
        assertThat(fifthHour.getConsumptionKWh()).isEqualTo(0.05f);
        assertThat(fifthHour.getSurplusEnergyKWh()).isEqualTo(0.005f);
        assertThat(fifthHour.getSelfConsumptionEnergyKWh()).isEqualTo(0.0005f);
        assertThat(fifthHour.getDate()).isEqualTo("2026/10/01");
        assertThat(curve.records()).allSatisfy(record -> assertThat(record.record().getGenerationEnergyKWh()).isNull());
    }

    @Test
    @DisplayName("HCU-001 a BOM and a header in another casing are accepted")
    void bomAndHeaderCasingAreAccepted() {
        byte[] withBom = ("﻿" + new String(
                file(cups, "cups;FECHA;hora;ae_kwh;as_kwh;ae_autocons_kwh;real/estimado")
                        .day(LocalDate.of(2026, 10, 1)).bytes(), StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8);

        ParsedHourlyCurve curve = EDistribucionHourlyCurveParser.parse(withBom, supply, MADRID, TODAY);

        assertThat(curve.records()).hasSize(24);
    }

    @Test
    @DisplayName("HCU-001 days need not be consecutive: a file skipping a day stores the hours of the days it has, and covers them")
    void daysNeedNotBeConsecutive() {
        ParsedHourlyCurve curve = parse(file(cups)
                .day(LocalDate.of(2026, 10, 1))
                .day(LocalDate.of(2026, 10, 3)));

        assertThat(curve.records()).hasSize(48);
        assertThat(curve.days()).containsExactly(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 3));
        assertThat(instants(curve)).doesNotContain(Instant.parse("2026-10-02T10:00:00Z"));
    }

    // --- HCU-002: refusals ---

    @Test
    @DisplayName("HCU-002 AC4 a row with another CUPS refuses the file, with its line and without any CUPS")
    void anotherCupsIsRefusedWithoutEchoingIt() {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 4, "R");
        int line = builder.nextLine();
        builder.row(OTHER_CUPS, "02/10/2026", "5", "0,1", "0,0", "0,0", "R").hours(LocalDate.of(2026, 10, 2), 6, 24, "R");

        HourlyCurveFileError error = singleError(builder);

        assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.CUPS_MISMATCH);
        assertThat(error.params()).isEqualTo(Map.of("line", String.valueOf(line)));
        assertThat(error.params().values()).noneMatch(value -> value.contains(OTHER_CUPS) || value.contains(cups));
    }

    @Test
    @DisplayName("HCU-002 AC5 a day with one row too few is refused with the hours found and expected, and the other days are not")
    void aDayWithTooFewRowsIsRefused() {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1));
        int line = builder.nextLine();
        builder.hours(LocalDate.of(2026, 10, 2), 1, 23, "R").day(LocalDate.of(2026, 10, 3));

        HourlyCurveFileError error = singleError(builder);

        assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.DAY_HOURS_INVALID);
        assertThat(error.params()).isEqualTo(Map.of("line", String.valueOf(line), "date", "2026-10-02",
                "found", "23", "expected", "24"));
    }

    @Test
    @DisplayName("HCU-002 AC5 a 24-hour day with a 25th row is refused")
    void aDayWithTooManyRowsIsRefused() {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 25, "R");

        HourlyCurveFileError error = singleError(builder);

        assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.DAY_HOURS_INVALID);
        assertThat(error.params()).containsEntry("found", "25").containsEntry("expected", "24");
    }

    @Test
    @DisplayName("HCU-002 AC5 a day with a repeated Hora, and so a missing one, is refused even though it has as many rows as hours")
    void aDayWithARepeatedHourIsRefused() {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1))
                .hours(LocalDate.of(2026, 10, 2), 1, 5, "R")
                .hours(LocalDate.of(2026, 10, 2), 5, 5, "R")
                .hours(LocalDate.of(2026, 10, 2), 7, 24, "R");

        HourlyCurveFileError error = singleError(builder);

        assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.DAY_HOURS_INVALID);
        assertThat(error.params()).containsEntry("date", "2026-10-02").containsEntry("found", "24")
                .containsEntry("expected", "24");
    }

    @Test
    @DisplayName("HCU-002 AC5 a 25-hour day with only 24 rows is refused: the day the clocks go back has 25 hours")
    void aFallBackDayWith24RowsIsRefused() {
        HourlyCurveFileBuilder builder = file(cups).hours(LocalDate.of(2026, 10, 25), 1, 24, "R");

        HourlyCurveFileError error = singleError(builder);

        assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.DAY_HOURS_INVALID);
        assertThat(error.params()).containsEntry("found", "24").containsEntry("expected", "25");
    }

    @Test
    @DisplayName("HCU-002 AC6 one invalid value in the last row refuses the whole file")
    void anInvalidLastRowRefusesTheFile() {
        HourlyCurveFileBuilder builder = file(cups).days(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 2))
                .hours(LocalDate.of(2026, 10, 3), 1, 23, "R");
        int line = builder.nextLine();
        builder.row(cups, "03/10/2026", "24", "0,24", "abc", "0,0", "R");

        HourlyCurveFileError error = singleError(builder);

        assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.VALUE_INVALID);
        assertThat(error.params()).isEqualTo(Map.of("line", String.valueOf(line), "column", "AS_KWh", "value", "abc"));
    }

    @Test
    @DisplayName("HCU-002 AC7 30 invalid rows list exactly the first 20, in line order, and count all 30")
    void atMostTwentyErrorsAreListed() {
        HourlyCurveFileBuilder builder = file(cups);
        int firstLine = builder.nextLine();
        for (int day = 1; day <= 2; day++) {
            for (int hour = 1; hour <= 24; hour++) {
                String realOrEstimated = (day - 1) * 24 + hour <= 30 ? "X" : "R";
                builder.row(cups, String.format("%02d/10/2026", day), String.valueOf(hour), "0,1", "0,0", "0,0",
                        realOrEstimated);
            }
        }

        HourlyCurveFileValidationException refusal = refusal(builder);

        assertThat(refusal.getTotalErrors()).isEqualTo(30);
        assertThat(refusal.getErrors()).hasSize(20)
                .allSatisfy(error -> assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.OBTAIN_METHOD_INVALID));
        assertThat(refusal.getErrors()).extracting(HourlyCurveFileError::line)
                .containsExactlyElementsOf(IntStream.range(firstLine, firstLine + 20).boxed().toList());
    }

    @Test
    @DisplayName("HCU-002 AC8 the current local day is refused as not ended, and a later one too")
    void theCurrentAndLaterDaysAreRefused() {
        HourlyCurveFileBuilder builder = file(cups).day(TODAY.minusDays(1));
        int todayLine = builder.nextLine();
        builder.day(TODAY);
        int tomorrowLine = builder.nextLine();
        builder.day(TODAY.plusDays(1));

        HourlyCurveFileValidationException refusal = refusal(builder);

        assertThat(refusal.getErrors()).containsExactly(
                new HourlyCurveFileError(HourlyCurveFileErrorCode.DAY_NOT_ENDED, todayLine,
                        Map.of("line", String.valueOf(todayLine), "date", TODAY.toString())),
                new HourlyCurveFileError(HourlyCurveFileErrorCode.DAY_NOT_ENDED, tomorrowLine,
                        Map.of("line", String.valueOf(tomorrowLine), "date", TODAY.plusDays(1).toString())));
    }

    @Test
    @DisplayName("HCU-002 AC9 a Facturaluz file and a quarter-hourly file are refused by their header, whatever their rows")
    void anotherFormatIsRefusedByItsHeader() {
        HourlyCurveFileBuilder facturaluz = file(cups, "CUPS;Fecha;Hora;Consumo_kWh;Metodo_obtencion")
                .line(cups + ";01/10/2026;1;0,690;R");
        HourlyCurveFileBuilder quarterHourly = file(cups, "CUPS;Fecha;Hora;Minuto;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO")
                .line(cups + ";01/10/2026;1;15;0,690;0,000;0,000;R");

        assertThatThrownBy(() -> parse(facturaluz)).isInstanceOf(HourlyCurveFileHeaderInvalidException.class);
        assertThatThrownBy(() -> parse(quarterHourly)).isInstanceOf(HourlyCurveFileHeaderInvalidException.class);
    }

    @Test
    @DisplayName("HCU-002 AC11 an empty file, a blank one and one with only its header are refused as empty")
    void anEmptyFileIsRefused() {
        for (byte[] content : List.of(new byte[0], "\r\n \r\n".getBytes(StandardCharsets.UTF_8),
                file(cups).bytes())) {
            assertThatThrownBy(() -> EDistribucionHourlyCurveParser.parse(content, supply, MADRID, TODAY))
                    .isInstanceOf(HourlyCurveFileEmptyException.class);
        }
    }

    @Test
    @DisplayName("HCU-002 a negative value, a decimal point and an empty value are refused, each with its column")
    void invalidEnergyValuesAreRefused() {
        HourlyCurveFileBuilder builder = file(cups);
        builder.row(cups, "01/10/2026", "1", "-0,1", "0,0", "0,0", "R");
        builder.row(cups, "01/10/2026", "2", "0,1", "0.5", "0,0", "R");
        builder.row(cups, "01/10/2026", "3", "0,1", "0,0", "", "R");
        builder.hours(LocalDate.of(2026, 10, 1), 4, 24, "R");

        HourlyCurveFileValidationException refusal = refusal(builder);

        assertThat(refusal.getErrors()).extracting(error -> error.params().get("column"))
                .containsExactly("AE_kWh", "AS_KWh", "AE_AUTOCONS_kWh");
        assertThat(refusal.getErrors())
                .allSatisfy(error -> assertThat(error.code()).isEqualTo(HourlyCurveFileErrorCode.VALUE_INVALID));
    }

    @Test
    @DisplayName("HCU-002 a malformed row, an unreadable date, an invalid hour and an unknown reading kind are refused, each once")
    void invalidRowsAreRefusedWithTheirCode() {
        HourlyCurveFileBuilder builder = file(cups);
        builder.line(cups + ";01/10/2026;1;0,1;0,0");
        builder.row(cups, "32/10/2026", "2", "0,1", "0,0", "0,0", "R");
        builder.row(cups, "01/10/2026", "0", "0,1", "0,0", "0,0", "R");
        builder.row(cups, "01/10/2026", "4", "0,1", "0,0", "0,0", "Q");
        builder.hours(LocalDate.of(2026, 10, 1), 5, 24, "R");

        HourlyCurveFileValidationException refusal = refusal(builder);

        assertThat(refusal.getErrors()).extracting(HourlyCurveFileError::code).containsExactly(
                HourlyCurveFileErrorCode.ROW_MALFORMED, HourlyCurveFileErrorCode.DATE_INVALID,
                HourlyCurveFileErrorCode.HOUR_INVALID, HourlyCurveFileErrorCode.OBTAIN_METHOD_INVALID);
        assertThat(refusal.getErrors().get(0).params()).isEqualTo(Map.of("line", "2"));
        assertThat(refusal.getErrors().get(1).params()).isEqualTo(Map.of("line", "3", "value", "32/10/2026"));
    }

    @Test
    @DisplayName("HCU-002 one invalid row in an otherwise complete day is one entry, not a second one for its day")
    void oneInvalidRowIsOneEntry() {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 9, "R");
        builder.row(cups, "02/10/2026", "10", "0,1", "-1", "0,0", "R");
        builder.hours(LocalDate.of(2026, 10, 2), 11, 24, "R").day(LocalDate.of(2026, 10, 3));

        assertThat(singleError(builder).code()).isEqualTo(HourlyCurveFileErrorCode.VALUE_INVALID);
    }

    @Test
    @DisplayName("HCU-002 one row with an unreadable date in an otherwise complete day is one entry, not a second one for its day")
    void oneUndatedRowIsOneEntry() {
        HourlyCurveFileBuilder builder = file(cups).day(LocalDate.of(2026, 10, 1)).hours(LocalDate.of(2026, 10, 2), 1, 9, "R");
        builder.row(cups, "2026-10-02", "10", "0,1", "0,0", "0,0", "R");
        builder.hours(LocalDate.of(2026, 10, 2), 11, 24, "R").day(LocalDate.of(2026, 10, 3));

        assertThat(singleError(builder).code()).isEqualTo(HourlyCurveFileErrorCode.DATE_INVALID);
    }

    private ParsedHourlyCurve parse(HourlyCurveFileBuilder builder) {
        return EDistribucionHourlyCurveParser.parse(builder.bytes(), supply, MADRID, TODAY);
    }

    private HourlyCurveFileValidationException refusal(HourlyCurveFileBuilder builder) {
        HourlyCurveFileValidationException refusal =
                catchThrowableOfType(() -> parse(builder), HourlyCurveFileValidationException.class);
        assertThat(refusal).as("the file is refused").isNotNull();
        return refusal;
    }

    private HourlyCurveFileError singleError(HourlyCurveFileBuilder builder) {
        HourlyCurveFileValidationException refusal = refusal(builder);
        assertThat(refusal.getTotalErrors()).isEqualTo(1);
        return refusal.getErrors().get(0);
    }

    private static List<Instant> instants(ParsedHourlyCurve curve) {
        List<Instant> instants = curve.records().stream().map(DatadisHourlyRecord::instant).toList();
        assertThat(new HashSet<>(instants)).hasSameSizeAs(instants);
        return instants;
    }

    private static DatadisConsumption recordAt(ParsedHourlyCurve curve, Instant instant) {
        return curve.records().stream().filter(record -> record.instant().equals(instant)).findFirst()
                .orElseThrow().record();
    }
}
