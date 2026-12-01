package org.lucoenergia.conluz.infrastructure.production.sharingagreement.dates;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.production.sharingagreement.dates.SetCoefficientDatesService;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.BadRequestErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.ForbiddenErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.InternalServerErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.NotFoundErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.UnauthorizedErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestError;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(
        value = "/api/v1/plants/{plantId}/sharing-agreements/{sharingAgreementId}/partition-coefficients/set-dates",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
)
@Validated
public class SetCoefficientDatesController {

    private final SetCoefficientDatesService service;

    public SetCoefficientDatesController(SetCoefficientDatesService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(
            summary = "Sets the application date of each coefficient of an agreement and the closing date of each supply leaving it",
            description = """
                    Sets, in one request, the date each coefficient of the agreement started to apply and the date
                    each supply that leaves the distribution stopped receiving production. Validates the whole
                    request, then writes everything in one transaction and recomputes the status of every agreement
                    owning a changed coefficient; a failure on any row rejects the whole request and nothing is
                    written. Date writes on the same plant run one after another. The response reports the effects
                    as written; `preview-dates` with the same body reports them without writing.

                    Each coefficient is placed chronologically within the timeline of its (plant, supply), as
                    `activate` does, in ascending `validFrom` order and then by coefficient id, each on the timeline
                    as the previous ones left it. A pending coefficient is activated and an active one corrected.

                    Each listed leaving supply must have no coefficient, pending or not, in this agreement. Its
                    closed coefficient is its activated coefficient with the latest `validFrom` before the
                    agreement's earliest `validFrom` once the coefficients of the request are placed. Its `validTo`
                    becomes `closedOn`: that may shorten it or extend it, up to the next start of the supply. It is
                    an ordinary close, which `reopen` undoes.

                    On the agreement's first activation (none of its coefficients had a `validFrom` before the
                    request), every supply that leaves the distribution and is not listed is closed at the earliest
                    `validFrom` of the request, as `activate` does, and reported with source `DEFAULT`. A later
                    request closes only the listed supplies.

                    The response lists every effect: each requested coefficient's period before and after, each
                    neighbour whose end moves, each leaving closure, the status of every agreement owning a changed
                    coefficient before and after, and the earliest `validFrom` of the plant's community before and
                    after. Rows that do not change are not listed. A row error in `details` carries `coefficientId`,
                    `supplyId` or both, and `conflictingCoefficientId` for an overlap.

                    **Required: Community Admin**

                    PUBLISHED or SUPERSEDED agreements only.

                    Returns 400 if both lists are empty or a coefficient or a supply is listed twice.
                    Returns 404 if the plant or the agreement does not exist, does not belong to this plant, or the
                    caller is not a member of its community, to avoid leaking existence. Returns 409 if the agreement
                    is DRAFT, or with every invalid row: a coefficient not in this agreement, a date in the future,
                    a start equal to another start of the supply or a period overlapping another, a correction not
                    before the coefficient's own close, a listed supply holding a coefficient in this agreement, a
                    listed supply with no coefficient to close, or a closing date not after the closed coefficient's
                    start.

                    Once every other item is valid, each coefficient above 0 whose period the request places or
                    extends, named in it or not (such as a predecessor a join extends, or a leaving closure), is
                    refused with the per-item error `SUPPLY_OUT_OF_COMMUNITY` when that period overlaps a period
                    during which its supply is out of its community. Its params are `coefficientId`, `cups`,
                    `outFrom` and `outTo`: the out period's first day, null when the supply was out from the start
                    of its history, and the day it rejoined, null while it is still out. A write that only shortens
                    a period, and a coefficient of 0, are never refused for this.

                    Authentication is required using a Bearer token.
                    """,
            tags = ApiTag.SHARING_AGREEMENTS,
            operationId = "setPartitionCoefficientDates",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "The request has been applied; the effects as written.",
                    useReturnTypeSchema = true
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "The agreement is DRAFT, or one or more rows failed validation.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = @ExampleObject(
                                    name = "Supply out of the community",
                                    value = """
                                            {
                                               "timestamp": "2026-12-01T10:10:25.534035352+01:00",
                                               "status": 409,
                                               "message": "The batch contains 1 invalid item(s).",
                                               "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                               "errors": [
                                                 {
                                                   "message": "The supply is out of the community during part of that period, so it cannot receive a coefficient above 0.",
                                                   "code": "SUPPLY_OUT_OF_COMMUNITY",
                                                   "params": {
                                                     "coefficientId": "9a1b2c3d-4e5f-4a6b-8c7d-0e1f2a3b4c5d",
                                                     "cups": "ES0000000000000000XX0F",
                                                     "outFrom": "2026-07-01",
                                                     "outTo": null
                                                   }
                                                 }
                                               ]
                                            }
                                            """
                            )
                    )
            )
    })
    @BadRequestErrorResponse
    @UnauthorizedErrorResponse
    @ForbiddenErrorResponse
    @NotFoundErrorResponse
    @InternalServerErrorResponse
    @PreAuthorize("@communityAccessGuard.canManageSharingAgreement(#plantId, #sharingAgreementId)")
    public CoefficientDatesEffectsResponse setCoefficientDates(
            @PathVariable UUID plantId,
            @PathVariable UUID sharingAgreementId,
            @Valid @RequestBody SetCoefficientDatesBody body) {
        return new CoefficientDatesEffectsResponse(service.setDates(plantId, sharingAgreementId, body.toRequest()));
    }
}
