package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisConsumption;
import org.lucoenergia.conluz.domain.consumption.datadis.DatadisObtainMethod;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileEmptyException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileError;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileErrorCode;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileFormat;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileHeaderInvalidException;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileValidationException;
import org.lucoenergia.conluz.domain.datadis.DatadisHourlyRecord;
import org.lucoenergia.conluz.domain.shared.SupplyCode;
import org.lucoenergia.conluz.domain.shared.time.LocalDayHours;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Reads an e-distribución hourly curve file ({@link HourlyCurveFileFormat#EDISTRIBUCION}) into the hourly consumption
 * records of one supply, or refuses the whole file (HCU-002).
 *
 * <p>The file is a UTF-8 CSV, optionally with a BOM, {@code ;} separated, with a decimal comma. Its header is
 * {@code CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO}, matched ignoring case because e-distribución
 * spells it inconsistently. Each row is one hour: the supply's CUPS, the local date ({@code dd/MM/yyyy}), the 1-based
 * position of the hour in that local day, the energy taken from the grid, the surplus and the self-consumption in kWh,
 * and whether the reading is real ({@code R}) or estimated ({@code E}).</p>
 *
 * <p>Every day must have exactly one row for each of its hours in the supply's zone (23, 24 or 25), numbered from 1,
 * and must have ended. A row is placed at the start of its day plus (position - 1) hours, as a complete Datadis day is
 * (DHI-001). The days need not be consecutive.</p>
 *
 * <p>A row is reported once, for the first of its columns that is invalid. A day is reported only when none of its
 * rows is, so a single invalid row is never reported twice; a row whose date cannot be read counts for the day of the
 * row before it. No error carries the CUPS.</p>
 */
public final class EDistribucionHourlyCurveParser {

    private static final List<String> HEADER =
            List.of("CUPS", "Fecha", "Hora", "AE_kWh", "AS_KWh", "AE_AUTOCONS_kWh", "REAL/ESTIMADO");
    private static final String SEPARATOR = ";";
    private static final String BOM = "﻿";
    private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\r|\n");
    private static final Pattern ENERGY = Pattern.compile("\\d+(,\\d+)?");
    private static final DateTimeFormatter FILE_DATE =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATADIS_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private EDistribucionHourlyCurveParser() {
    }

    /**
     * @param supply the supply the file is imported into: every row must carry its CUPS, in either length form, and
     *               every record is given the supply's stored code
     * @param zone   the supply's time zone, in which the days and hours are read
     * @param today  the current day in {@code zone}: it and any later day have not ended
     * @throws HourlyCurveFileEmptyException         if the file holds no hour
     * @throws HourlyCurveFileHeaderInvalidException if the header is not the e-distribución one
     * @throws HourlyCurveFileValidationException    if any row or day is invalid
     */
    public static ParsedHourlyCurve parse(byte[] content, Supply supply, ZoneId zone, LocalDate today) {
        List<String> lines = linesOf(content);
        if (lines.isEmpty()) {
            throw new HourlyCurveFileEmptyException();
        }
        if (!isHeader(lines.get(0))) {
            throw new HourlyCurveFileHeaderInvalidException(HourlyCurveFileFormat.EDISTRIBUCION);
        }
        if (lines.size() == 1) {
            throw new HourlyCurveFileEmptyException();
        }

        Set<String> supplyCups = cupsFormsOf(supply.getCode());
        List<HourlyCurveFileError> errors = new ArrayList<>();
        Map<LocalDate, Day> days = new LinkedHashMap<>();
        LocalDate previousDate = null;
        List<Integer> undatedLinesBeforeAnyDate = new ArrayList<>();

        for (int index = 1; index < lines.size(); index++) {
            int line = index + 1;
            Row row = readRow(lines.get(index), line, supplyCups, supply.getCode());
            LocalDate date = row.date() != null ? row.date() : previousDate;
            if (row.error() != null) {
                errors.add(row.error());
            }
            if (date == null) {
                undatedLinesBeforeAnyDate.add(line);
                continue;
            }
            Day day = days.computeIfAbsent(date, Day::new);
            day.add(line, row);
            if (!undatedLinesBeforeAnyDate.isEmpty()) {
                // The rows before the first readable date count for the first day that has one.
                day.hasInvalidRow = true;
                undatedLinesBeforeAnyDate.forEach(day::addFirstLine);
                undatedLinesBeforeAnyDate.clear();
            }
            previousDate = date;
        }

        List<DatadisHourlyRecord<DatadisConsumption>> records = new ArrayList<>();
        for (Day day : days.values()) {
            HourlyCurveFileError dayError = checkDay(day, zone, today);
            if (dayError != null) {
                errors.add(dayError);
            } else if (!day.hasInvalidRow) {
                day.rows.forEach(row -> records.add(new DatadisHourlyRecord<>(
                        LocalDayHours.startOfHour(day.date, row.hour(), zone), row.record())));
            }
        }

        if (!errors.isEmpty()) {
            List<HourlyCurveFileError> listed = errors.stream()
                    .sorted(Comparator.comparingInt(HourlyCurveFileError::line))
                    .limit(HourlyCurveFileValidationException.MAX_LISTED_ERRORS)
                    .toList();
            throw new HourlyCurveFileValidationException(listed, errors.size());
        }

        records.sort(Comparator.comparing(DatadisHourlyRecord::instant));
        return new ParsedHourlyCurve(records, new TreeMap<>(days).navigableKeySet());
    }

    private static List<String> linesOf(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith(BOM)) {
            text = text.substring(BOM.length());
        }
        List<String> lines = new ArrayList<>(Arrays.asList(LINE_BREAK.split(text, -1)));
        // Trailing blank lines, the final line end included, are not rows.
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isBlank()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static boolean isHeader(String line) {
        String[] columns = line.split(SEPARATOR, -1);
        return columns.length == HEADER.size()
                && IntStream.range(0, columns.length).allMatch(i -> columns[i].trim().equalsIgnoreCase(HEADER.get(i)));
    }

    /**
     * The forms of the supply's CUPS a row may carry: the 22-character one and, when it ends in {@code 0F}, the
     * 20-character one. A stored code that is not a CUPS is matched as it is.
     */
    private static Set<String> cupsFormsOf(String code) {
        String upperCased = code.toUpperCase(Locale.ROOT);
        return SupplyCode.toFullLength(upperCased).isPresent()
                ? Set.copyOf(SupplyCode.of(upperCased).sameCupsForms())
                : Set.of(upperCased);
    }

    private static Row readRow(String text, int line, Set<String> supplyCups, String storedCode) {
        String[] fields = text.split(SEPARATOR, -1);
        if (fields.length != HEADER.size()) {
            return Row.invalid(null, error(HourlyCurveFileErrorCode.ROW_MALFORMED, line, Map.of()));
        }
        for (int i = 0; i < fields.length; i++) {
            fields[i] = fields[i].trim();
        }

        LocalDate date = parseDate(fields[1]);
        if (!supplyCups.contains(fields[0].toUpperCase(Locale.ROOT))) {
            return Row.invalid(date, error(HourlyCurveFileErrorCode.CUPS_MISMATCH, line, Map.of()));
        }
        if (date == null) {
            return Row.invalid(null, error(HourlyCurveFileErrorCode.DATE_INVALID, line, Map.of("value", fields[1])));
        }
        Integer hour = parseHour(fields[2]);
        if (hour == null) {
            return Row.invalid(date, error(HourlyCurveFileErrorCode.HOUR_INVALID, line, Map.of("value", fields[2])));
        }
        Float[] energies = new Float[3];
        for (int column = 3; column <= 5; column++) {
            if (!ENERGY.matcher(fields[column]).matches()) {
                return Row.invalid(date, error(HourlyCurveFileErrorCode.VALUE_INVALID, line,
                        Map.of("column", HEADER.get(column), "value", fields[column])));
            }
            energies[column - 3] = new BigDecimal(fields[column].replace(',', '.')).floatValue();
        }
        String obtainMethod = switch (fields[6]) {
            case "R" -> DatadisObtainMethod.REAL;
            case "E" -> DatadisObtainMethod.ESTIMATED;
            default -> null;
        };
        if (obtainMethod == null) {
            return Row.invalid(date,
                    error(HourlyCurveFileErrorCode.OBTAIN_METHOD_INVALID, line, Map.of("value", fields[6])));
        }

        DatadisConsumption record = new DatadisConsumption();
        record.setCups(storedCode);
        record.setDate(date.format(DATADIS_DATE));
        record.setConsumptionKWh(energies[0]);
        record.setSurplusEnergyKWh(energies[1]);
        record.setSelfConsumptionEnergyKWh(energies[2]);
        // The file has no generation: it is left out, and a value already stored for the hour is kept (HCU-AE-1).
        record.setGenerationEnergyKWh(null);
        record.setObtainMethod(obtainMethod);
        return new Row(date, hour, record, null);
    }

    private static LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value, FILE_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer parseHour(String value) {
        if (!value.matches("\\d{1,2}")) {
            return null;
        }
        int hour = Integer.parseInt(value);
        return hour >= 1 ? hour : null;
    }

    private static HourlyCurveFileError checkDay(Day day, ZoneId zone, LocalDate today) {
        if (!day.date.isBefore(today)) {
            return error(HourlyCurveFileErrorCode.DAY_NOT_ENDED, day.firstLine, Map.of("date", day.date.toString()));
        }
        if (day.hasInvalidRow) {
            return null;
        }
        int expected = LocalDayHours.hoursIn(day.date, zone);
        Set<Integer> hours = new HashSet<>();
        day.rows.forEach(row -> hours.add(row.hour()));
        boolean complete = day.rows.size() == expected
                && hours.size() == expected
                && hours.stream().allMatch(hour -> hour <= expected);
        if (complete) {
            return null;
        }
        return error(HourlyCurveFileErrorCode.DAY_HOURS_INVALID, day.firstLine, Map.of(
                "date", day.date.toString(),
                "found", String.valueOf(day.rows.size()),
                "expected", String.valueOf(expected)));
    }

    private static HourlyCurveFileError error(HourlyCurveFileErrorCode code, int line, Map<String, String> params) {
        Map<String, String> withLine = new LinkedHashMap<>(params);
        withLine.put("line", String.valueOf(line));
        return new HourlyCurveFileError(code, line, withLine);
    }

    /**
     * What the file holds once validated.
     *
     * @param records every hour of the file at the instant it starts, ordered by it
     * @param days    the local days the file covers, ordered
     */
    public record ParsedHourlyCurve(List<DatadisHourlyRecord<DatadisConsumption>> records,
                                    NavigableSet<LocalDate> days) {
    }

    private record Row(LocalDate date, Integer hour, DatadisConsumption record, HourlyCurveFileError error) {

        static Row invalid(LocalDate date, HourlyCurveFileError error) {
            return new Row(date, null, null, error);
        }
    }

    private static final class Day {

        private final LocalDate date;
        private final List<Row> rows = new ArrayList<>();
        private int firstLine = Integer.MAX_VALUE;
        private boolean hasInvalidRow;

        private Day(LocalDate date) {
            this.date = date;
        }

        private void add(int line, Row row) {
            addFirstLine(line);
            if (row.error() != null) {
                hasInvalidRow = true;
            } else {
                rows.add(row);
            }
        }

        private void addFirstLine(int line) {
            firstLine = Math.min(firstLine, line);
        }
    }
}
