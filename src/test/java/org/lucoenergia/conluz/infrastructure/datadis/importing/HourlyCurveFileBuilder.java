package org.lucoenergia.conluz.infrastructure.datadis.importing;

import org.lucoenergia.conluz.domain.shared.time.LocalDayHours;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds e-distribución hourly curve files for tests. Every hour of a day built here carries values that depend on
 * its position, so an hour stored at the wrong instant or dropped changes the sums asserted:
 * {@code AE = position / 100}, {@code AS = position / 1000}, {@code AE_AUTOCONS = position / 10000}.
 */
public final class HourlyCurveFileBuilder {

    public static final String HEADER = "CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO";
    public static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final String cups;
    private final List<String> lines = new ArrayList<>();

    private HourlyCurveFileBuilder(String cups, String header) {
        this.cups = cups;
        lines.add(header);
    }

    public static HourlyCurveFileBuilder file(String cups) {
        return new HourlyCurveFileBuilder(cups, HEADER);
    }

    public static HourlyCurveFileBuilder file(String cups, String header) {
        return new HourlyCurveFileBuilder(cups, header);
    }

    /**
     * Every hour of the local day in Madrid, as real readings.
     */
    public HourlyCurveFileBuilder day(LocalDate date) {
        return day(date, "R");
    }

    public HourlyCurveFileBuilder day(LocalDate date, String realOrEstimated) {
        return hours(date, 1, LocalDayHours.hoursIn(date, MADRID), realOrEstimated);
    }

    /**
     * Every day from {@code first} to {@code last}, both included.
     */
    public HourlyCurveFileBuilder days(LocalDate first, LocalDate last) {
        for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
            day(date);
        }
        return this;
    }

    /**
     * The hours at positions {@code from} to {@code to} of the day, both included.
     */
    public HourlyCurveFileBuilder hours(LocalDate date, int from, int to, String realOrEstimated) {
        for (int position = from; position <= to; position++) {
            row(cups, date.format(FILE_DATE), String.valueOf(position), energy(position, 100),
                    energy(position, 1000), energy(position, 10000), realOrEstimated);
        }
        return this;
    }

    public HourlyCurveFileBuilder row(String rowCups, String date, String hour, String ae, String as,
                                      String autoconsumption, String realOrEstimated) {
        return line(String.join(";", rowCups, date, hour, ae, as, autoconsumption, realOrEstimated));
    }

    public HourlyCurveFileBuilder line(String line) {
        lines.add(line);
        return this;
    }

    /**
     * The value of the hour at {@code position} divided by {@code divisor}, with a decimal comma.
     */
    public static String energy(int position, int divisor) {
        return String.format(Locale.ROOT, "%.4f", position / (double) divisor).replace('.', ',');
    }

    public byte[] bytes() {
        return (String.join("\r\n", lines) + "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * The line number the next row would get: the header is line 1.
     */
    public int nextLine() {
        return lines.size() + 1;
    }
}
