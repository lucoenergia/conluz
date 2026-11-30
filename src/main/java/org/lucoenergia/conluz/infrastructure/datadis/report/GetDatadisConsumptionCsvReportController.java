package org.lucoenergia.conluz.infrastructure.datadis.report;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletResponse;
import org.lucoenergia.conluz.domain.consumption.datadis.get.CommunityDatadisConsumptionCsv;
import org.lucoenergia.conluz.domain.consumption.datadis.get.GetDatadisConsumptionReportService;
import org.lucoenergia.conluz.infrastructure.datadis.csv.DatadisHourlyConsumptionCsv;
import org.lucoenergia.conluz.infrastructure.shared.web.FileDownload;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.BadRequestErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.ForbiddenErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.InternalServerErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.NotFoundErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.UnauthorizedErrorResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/communities/{communityId}/consumption/datadis/report/hourly")
public class GetDatadisConsumptionCsvReportController {

    private final GetDatadisConsumptionReportService getDatadisConsumptionReportService;

    public GetDatadisConsumptionCsvReportController(GetDatadisConsumptionReportService getDatadisConsumptionReportService) {
        this.getDatadisConsumptionReportService = getDatadisConsumptionReportService;
    }

    @GetMapping(value = "/csv")
    @Operation(
            summary = "Exports hourly consumption data of a community's supplies as a CSV file",
            description = """
                    Writes the hourly records of every supply of the community identified by the path
                    `communityId`, as Datadis delivered them and Conluz stored them, for one calendar month, to
                    analyse outside Conluz. Nothing is computed from them. Every supply of the community is
                    included, a disabled one too.

                    **Authorization Rules:**
                    - Only a Community Admin of the community can access this endpoint.
                    - Returns 404 if the community does not exist or the caller is not a member of it,
                      or 403 if the caller is a member of the community but not one of its admins.

                    **Format:** the same CSV as `getSupplyDatadisConsumptionHourlyCsv`, under the same rules
                    (`text/csv`, UTF-8 with a BOM, `;` separated, CRLF line ends, the header
                    `cups;date;time;consumptionKWh;obtainMethod;surplusEnergyKWh;generationEnergyKWh;selfConsumptionEnergyKWh`,
                    then one line per stored record), named `community-consumptions-{YYYY-MM}.csv`. A supply's
                    lines are exactly the lines of its own export for the same month.

                    - `date` and `time`: the local calendar date (`yyyy/MM/dd`) and the local time (`HH:mm`), in
                      the time zone the application is configured with, at which the record's hour **starts**,
                      `00:00` to `23:00`. Datadis's own labels, which name the hour's **end** (`01:00` for
                      00:00-01:00, up to `24:00`), are not stored.
                    - Every other column is Datadis's value as stored, unrounded, with a decimal comma. A value
                      Datadis did not deliver is an empty field. `generationEnergyKWh` is the distributor's own
                      figure, not the supply's assigned production.

                    **Order:** the lines are grouped by supply, the groups in ascending order of CUPS. Within a
                    group, lines follow the stored instants, oldest first: on the day the clocks go back, the
                    repeated local hour is two consecutive lines with the same `date` and `time`, the earlier
                    instant first; on the day they go forward, the skipped local hour has no line.

                    **Absent hours:** an hour without a stored record has no line, and a supply without any
                    record in the month has none. A month in which no supply has a record is answered with the
                    header line only.

                    **Month:** `month` is required, as `YYYY-MM`, and covers the hours that start from the
                    first day of the month at 00:00 up to, not including, the first day of the next month at
                    00:00, in the time zone the application is configured with. The current month may be
                    requested and holds the records stored so far; a later month is a bad request with code
                    `CONSUMPTION_CSV_MONTH_IN_FUTURE`. There is no earliest month.
                    """,
            tags = ApiTag.CONSUMPTION,
            operationId = "getDatadisConsumptionHourlyCsvReport",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "CSV file with hourly consumption data for the community's supplies",
                    content = @Content(mediaType = "text/csv",
                            schema = @Schema(type = "string", format = "binary"))
            )
    })
    @BadRequestErrorResponse
    @InternalServerErrorResponse
    @UnauthorizedErrorResponse
    @ForbiddenErrorResponse
    @NotFoundErrorResponse
    @PreAuthorize("@communityAccessGuard.canManageCommunity(#communityId)")
    public ResponseEntity<byte[]> getDatadisConsumptionHourlyCsvReport(
            @PathVariable UUID communityId,
            @Parameter(description = "The calendar month to export, as YYYY-MM.", required = true,
                    schema = @Schema(type = "string", pattern = "^\\d{4}-(0[1-9]|1[0-2])$", example = "2026-09"))
            @RequestParam(value = "month")
            @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
            HttpServletResponse response) {

        CommunityDatadisConsumptionCsv file = getDatadisConsumptionReportService.getHourlyCsv(communityId, month);

        return FileDownload.attachment(response, file.filename(),
                MediaType.parseMediaType(DatadisHourlyConsumptionCsv.CONTENT_TYPE), file.content());
    }
}
