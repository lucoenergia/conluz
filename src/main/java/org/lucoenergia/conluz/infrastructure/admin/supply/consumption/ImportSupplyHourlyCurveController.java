package org.lucoenergia.conluz.infrastructure.admin.supply.consumption;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.HourlyCurveFileFormat;
import org.lucoenergia.conluz.domain.consumption.datadis.importing.ImportSupplyHourlyCurveService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.ForbiddenErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.InternalServerErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.NotFoundErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.PayloadTooLargeErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.UnauthorizedErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestError;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ImportSupplyHourlyCurveController {

    private final ImportSupplyHourlyCurveService service;

    public ImportSupplyHourlyCurveController(ImportSupplyHourlyCurveService service) {
        this.service = service;
    }

    @PostMapping(path = "/supplies/{supplyId}/consumption/hourly/import",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Imports a distributor's hourly curve file into a supply's hourly consumption.",
            description = """
                    Stores the hours of a file downloaded from the distributor's private area as the supply's
                    hourly consumption, for hours Datadis does not serve: older than the 24 months it keeps, or
                    never returned. The file's format is declared in `format`, and the file is validated only
                    against it; it is never recognised from its content.

                    **`EDISTRIBUCION`:** the hourly CSV of e-distribución's private area ("Datos horarios", with
                    "Todas las magnitudes de energía"). Header `CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO`,
                    matched ignoring case; `;` separated; a decimal comma; dates as `dd/MM/yyyy`; `Hora` is the
                    position of the hour in its local day, from 1. Every row must carry the supply's CUPS, in its
                    20- or 22-character form. Every day must have exactly one row for each of its local hours (23
                    on the day the clocks go forward, 25 on the day they go back), and must have ended. The days
                    need not be consecutive. `AE` is stored as the consumption, `AS` as the surplus, `AE_AUTOCONS`
                    as the self-consumption, and `R`/`E` as a real or estimated reading. The file has no
                    generation, so none is stored, and a generation value already stored for an hour is kept.

                    **All or nothing:** a file with any invalid row or day stores nothing, and is answered 400
                    with one entry per invalid row or day, each with its own code and its `line` in `params`, at
                    most 20, the summary counting them all. A file of another format is answered with the single
                    code `HOURLY_CURVE_FILE_HEADER_INVALID`, and an empty one with `HOURLY_CURVE_FILE_EMPTY`.

                    **Afterwards:** the monthly and yearly totals of every month and year the file touches are
                    recomputed. A failure to recompute them does not fail the import. For a plant's own supply,
                    the hourly production is stored as the Datadis synchronisation stores it.

                    **No precedence:** an imported hour is stored like a Datadis one, and a later Datadis
                    synchronisation that returns that hour overwrites it.

                    **Storage failure:** if storing a valid file fails part way, it is answered 500 with code
                    `HOURLY_CURVE_WRITE_FAILED`. Some of its hours may be stored; uploading the same file again is
                    safe.

                    **Required: Community Admin of the supply's community** (the supply's `canImportHourlyCurve`
                    capability). Its owner is answered 403; any caller who cannot see the supply, a platform admin
                    who is not a member included, 404; a request without a token 401.
                    """,
            tags = ApiTag.SUPPLIES,
            operationId = "importSupplyHourlyCurve",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "The file has been stored", useReturnTypeSchema = true),
            @ApiResponse(responseCode = "400", description = """
                    The file, or the request, is invalid, and nothing has been stored: an invalid row or day
                    (one entry each, at most 20), a file of another format (`HOURLY_CURVE_FILE_HEADER_INVALID`),
                    an empty file (`HOURLY_CURVE_FILE_EMPTY`), or a missing or unknown `format`, or a missing
                    `file`.""",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = {
                                    @ExampleObject(name = "Invalid rows", value = """
                                            {
                                               "timestamp": "2026-11-30T10:10:25.534035352+01:00",
                                               "status": 400,
                                               "message": "The file has 2 invalid rows or days.",
                                               "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                               "errors": [
                                                 {
                                                   "message": "Line 5: the CUPS is not the one of this supply.",
                                                   "code": "HOURLY_CURVE_FILE_CUPS_MISMATCH",
                                                   "params": { "line": "5" }
                                                 },
                                                 {
                                                   "message": "Line 27: the AE_kWh value '-0,120' must be a number of zero or more, with a decimal comma.",
                                                   "code": "HOURLY_CURVE_FILE_VALUE_INVALID",
                                                   "params": { "line": "27", "column": "AE_kWh", "value": "-0,120" }
                                                 }
                                               ]
                                            }
                                            """),
                                    @ExampleObject(name = "Another format", value = """
                                            {
                                               "timestamp": "2026-11-30T10:10:25.534035352+01:00",
                                               "status": 400,
                                               "message": "The file is not an e-distribución hourly file: its header must be CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO. Download it from \\"Datos horarios\\" with \\"Todas las magnitudes de energía\\".",
                                               "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                               "errors": [
                                                 {
                                                   "message": "The file is not an e-distribución hourly file: its header must be CUPS;Fecha;Hora;AE_kWh;AS_KWh;AE_AUTOCONS_kWh;REAL/ESTIMADO. Download it from \\"Datos horarios\\" with \\"Todas las magnitudes de energía\\".",
                                                   "code": "HOURLY_CURVE_FILE_HEADER_INVALID",
                                                   "params": { "format": "EDISTRIBUCION" }
                                                 }
                                               ]
                                            }
                                            """)
                            }))
    })
    @UnauthorizedErrorResponse
    @ForbiddenErrorResponse
    @NotFoundErrorResponse
    @PayloadTooLargeErrorResponse
    @InternalServerErrorResponse
    @PreAuthorize("@communityAccessGuard.canImportSupplyHourlyCurve(#supplyId)")
    public ImportSupplyHourlyCurveResponse importSupplyHourlyCurve(
            @PathVariable("supplyId") UUID supplyId,
            @Parameter(description = "The distributor's hourly curve file, in the format declared in `format`.",
                    required = true)
            @RequestParam("file") MultipartFile file,
            @Parameter(description = "The format of the file. It is validated only against this format.",
                    required = true)
            @RequestParam("format") HourlyCurveFileFormat format) throws IOException {

        return new ImportSupplyHourlyCurveResponse(
                service.importFile(SupplyId.of(supplyId), format, file.getBytes()));
    }
}
