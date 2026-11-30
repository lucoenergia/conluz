package org.lucoenergia.conluz.domain.consumption.datadis.get;

import jakarta.validation.constraints.NotNull;

import java.time.YearMonth;
import java.util.UUID;

/**
 * Writes the stored hourly Datadis records of a community's supplies as one CSV file.
 */
public interface GetDatadisConsumptionReportService {

    /**
     * Writes the stored hourly Datadis records, whose hour starts inside the calendar month in the application's
     * time zone, of every supply of the community, disabled ones included. The records are grouped by supply, the
     * groups in ascending CUPS order, and each group is in chronological order. A supply without records in the
     * month writes no line.
     *
     * @param communityId the community whose supplies are written
     * @param month       the calendar month, the current one at the latest
     * @return the file, with the header only when no supply has a record in the month
     * @throws ConsumptionCsvMonthInFutureException when the month is after the current one
     */
    CommunityDatadisConsumptionCsv getHourlyCsv(@NotNull UUID communityId, @NotNull YearMonth month);
}
