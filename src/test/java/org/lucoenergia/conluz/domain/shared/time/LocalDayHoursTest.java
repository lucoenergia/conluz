package org.lucoenergia.conluz.domain.shared.time;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class LocalDayHoursTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    @Test
    @DisplayName("an ordinary day has 24 hours, the first starting at local midnight")
    void ordinaryDay() {
        LocalDate day = LocalDate.of(2026, 10, 1);

        assertThat(LocalDayHours.hoursIn(day, MADRID)).isEqualTo(24);
        assertThat(LocalDayHours.startOf(day, MADRID)).isEqualTo(Instant.parse("2026-09-30T22:00:00Z"));
        assertThat(LocalDayHours.startOfHour(day, 1, MADRID)).isEqualTo(Instant.parse("2026-09-30T22:00:00Z"));
        assertThat(LocalDayHours.startOfHour(day, 24, MADRID)).isEqualTo(Instant.parse("2026-10-01T21:00:00Z"));
    }

    @Test
    @DisplayName("the day the clocks go back has 25 hours, the 3rd and 4th both at local 02:00 but an hour apart")
    void dayTheClocksGoBack() {
        LocalDate day = LocalDate.of(2026, 10, 25);

        assertThat(LocalDayHours.hoursIn(day, MADRID)).isEqualTo(25);
        assertThat(LocalDayHours.startOfHour(day, 3, MADRID)).isEqualTo(Instant.parse("2026-10-25T00:00:00Z"));
        assertThat(LocalDayHours.startOfHour(day, 4, MADRID)).isEqualTo(Instant.parse("2026-10-25T01:00:00Z"));
        assertThat(LocalDayHours.startOfHour(day, 25, MADRID)).isEqualTo(Instant.parse("2026-10-25T22:00:00Z"));
    }

    @Test
    @DisplayName("the day the clocks go forward has 23 hours, the last starting an hour before the next local midnight")
    void dayTheClocksGoForward() {
        LocalDate day = LocalDate.of(2026, 3, 29);

        assertThat(LocalDayHours.hoursIn(day, MADRID)).isEqualTo(23);
        assertThat(LocalDayHours.startOfHour(day, 3, MADRID)).isEqualTo(Instant.parse("2026-03-29T01:00:00Z"));
        assertThat(LocalDayHours.startOfHour(day, 23, MADRID))
                .isEqualTo(LocalDayHours.startOf(day.plusDays(1), MADRID).minusSeconds(3600));
    }
}
