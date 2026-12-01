package org.lucoenergia.conluz.infrastructure.admin.supply.status;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.status.CorrectSupplyStatusDateService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.SupplyCapabilitiesAssembler;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.MemberDataAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyPlantAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyStatusDateAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.*;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestError;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class CorrectSupplyStatusDateController {

    private final CorrectSupplyStatusDateService service;
    private final SupplyCapabilitiesAssembler capabilitiesAssembler;
    private final MemberDataAssembler memberDataAssembler;
    private final SupplyPlantAssembler supplyPlantAssembler;
    private final SupplyStatusDateAssembler supplyStatusDateAssembler;

    public CorrectSupplyStatusDateController(CorrectSupplyStatusDateService service,
                                             SupplyCapabilitiesAssembler capabilitiesAssembler,
                                             MemberDataAssembler memberDataAssembler,
                                             SupplyPlantAssembler supplyPlantAssembler,
                                             SupplyStatusDateAssembler supplyStatusDateAssembler) {
        this.service = service;
        this.capabilitiesAssembler = capabilitiesAssembler;
        this.memberDataAssembler = memberDataAssembler;
        this.supplyPlantAssembler = supplyPlantAssembler;
        this.supplyStatusDateAssembler = supplyStatusDateAssembler;
    }

    @PostMapping(path = "/supplies/{supplyId}/status-date/correct")
    @Operation(
            summary = "Corrects the date of a supply's last status change",
            description = """
                    Changes the effective date of the supply's last status change, the date it left its community \
                    or rejoined it, for example when it was recorded with the wrong day. Only the last change can be \
                    corrected; earlier changes are never changed. Every correction is recorded with the previous \
                    date, the new one, who made it and when, and the change keeps its original author. A date equal \
                    to the change's current one changes nothing, and is not recorded.

                    **Required: Community Admin of the supply's community.** The supply's owner is answered 403. \
                    Anyone who cannot see the supply, a platform admin included, is answered 404.

                    A supply with no recorded status change is answered 409 `SUPPLY_STATUS_CHANGE_NOT_FOUND`. The \
                    `effectiveDate` cannot be later than today in the community's time zone (400 \
                    `SUPPLY_STATUS_DATE_IN_FUTURE`), nor earlier than the effective date of the change before the \
                    last one (409 `SUPPLY_STATUS_DATE_BEFORE_PREVIOUS`), which it may equal.
                    A write that would leave the supply out of its community, as its status changes give its out \
                    periods, during the period of an activated partition coefficient above 0 of it, in any plant and \
                    agreement, is answered 409 `SUPPLY_OUT_PERIOD_OVERLAPS_PARTITION_COEFFICIENT`. Its params name the \
                    earliest such coefficient: `sharingAgreementId`, `validFrom` and `validTo` (dates; `validTo` is \
                    null when the coefficient is open). A coefficient of 0 never conflicts.
                    When the request is refused, nothing is changed.
                    """,
            tags = ApiTag.SUPPLIES,
            operationId = "correctSupplyStatusDate",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Date corrected successfully. The response is the supply.",
                    useReturnTypeSchema = true
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "The supply has no status change to correct, the effective date is earlier than the date of the change before the last one, or the corrected date would leave the supply out of its community during an activated partition coefficient above 0 of it. Nothing is changed.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = {
                                    @ExampleObject(
                                            name = "No status change",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-01T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "The supply has no status change to correct.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The supply has no status change to correct.",
                                                           "code": "SUPPLY_STATUS_CHANGE_NOT_FOUND",
                                                           "params": {}
                                                         }
                                                       ]
                                                    }
                                                    """
                                    ),
                                    @ExampleObject(
                                            name = "Date before the previous status change",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-01T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "The date cannot be earlier than the date of the supply's previous status change.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The date cannot be earlier than the date of the supply's previous status change.",
                                                           "code": "SUPPLY_STATUS_DATE_BEFORE_PREVIOUS",
                                                           "params": {}
                                                         }
                                                       ]
                                                    }
                                                    """
                                    ),
                                    @ExampleObject(
                                            name = "Out period overlapping a coefficient above 0",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-01T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "The supply has a sharing coefficient above 0 in an agreement in force during that period. Take it out of the sharing with a new agreement first, or choose a date after the end of that coefficient.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The supply has a sharing coefficient above 0 in an agreement in force during that period. Take it out of the sharing with a new agreement first, or choose a date after the end of that coefficient.",
                                                           "code": "SUPPLY_OUT_PERIOD_OVERLAPS_PARTITION_COEFFICIENT",
                                                           "params": {
                                                             "sharingAgreementId": "0b7c2a8e-4c1d-4f6a-9d3e-5a1b2c3d4e5f",
                                                             "validFrom": "2025-01-01",
                                                             "validTo": null
                                                           }
                                                         }
                                                       ]
                                                    }
                                                    """
                                    )
                            }
                    )
            )
    })
    @ForbiddenErrorResponse
    @UnauthorizedErrorResponse
    @BadRequestErrorResponse
    @InternalServerErrorResponse
    @NotFoundErrorResponse
    @PreAuthorize("@communityAccessGuard.canEditSupply(#supplyId)")
    public SupplyResponse correctSupplyStatusDate(@AuthenticationPrincipal User currentUser,
                                                  @PathVariable("supplyId") UUID supplyId,
                                                  @Valid @RequestBody SupplyStatusChangeBody body) {
        Supply supply = service.correct(SupplyId.of(supplyId), body.getEffectiveDate(), UserId.of(currentUser.getId()));
        return new SupplyResponse(supply, capabilitiesAssembler.assemble(currentUser, supply),
                memberDataAssembler.recordOfSupplyOwner(supply), supplyPlantAssembler.plantOf(supply),
                supplyStatusDateAssembler.statusDateOf(supply));
    }
}
