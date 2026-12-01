package org.lucoenergia.conluz.infrastructure.admin.supply.enable;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.enable.EnableSupplyService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.SupplyCapabilitiesAssembler;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.MemberDataAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyPlantAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyStatusDateAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyResponse;
import org.lucoenergia.conluz.infrastructure.admin.supply.status.SupplyStatusChangeBody;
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
public class EnableSupplyController {

    private final EnableSupplyService service;
    private final SupplyCapabilitiesAssembler capabilitiesAssembler;
    private final MemberDataAssembler memberDataAssembler;
    private final SupplyPlantAssembler supplyPlantAssembler;
    private final SupplyStatusDateAssembler supplyStatusDateAssembler;

    public EnableSupplyController(EnableSupplyService service,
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

    @PostMapping(path = "/supplies/{supplyId}/enable")
    @Operation(
            summary = "Enables a supply: records that it rejoined its community from a date",
            description = """
                    Records that the supply rejoined its community from `effectiveDate`, its first day back, and \
                    enables it. A supply disabled before status changes were dated, which has no recorded change, \
                    is out of its community for its whole history until it is enabled: it may be enabled with any \
                    date allowed below that is on or before the start of its first activated partition coefficient \
                    above 0, so that it can then be disabled with its real exit date. \
                    Every status change is recorded with the new status, the effective date, who made it and when.

                    **Required: Community Admin of the supply's community.** The supply's owner is answered 403. \
                    Anyone who cannot see the supply, a platform admin included, is answered 404.

                    Enabling a supply that is already enabled is answered 409 `SUPPLY_ALREADY_ENABLED`. The \
                    `effectiveDate` cannot be later than today in the community's time zone (400 `SUPPLY_STATUS_DATE_IN_FUTURE`), nor earlier than the effective \
                    date of the supply's last status change (409 `SUPPLY_STATUS_DATE_BEFORE_PREVIOUS`). It may be \
                    equal to it: a mistaken disable is undone with the same date, and leaves no day in \
                    between.
                    A write that would leave the supply out of its community, as its status changes give its out \
                    periods, during the period of an activated partition coefficient above 0 of it, in any plant and \
                    agreement, is answered 409 `SUPPLY_OUT_PERIOD_OVERLAPS_PARTITION_COEFFICIENT`. Its params name the \
                    earliest such coefficient: `sharingAgreementId`, `validFrom` and `validTo` (dates; `validTo` is \
                    null when the coefficient is open). A coefficient of 0 never conflicts.
                    When the request is refused, nothing is changed.
                    """,
            tags = ApiTag.SUPPLIES,
            operationId = "enableSupply",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Supply enabled successfully. The response is the supply with its new status.",
                    useReturnTypeSchema = true
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "The supply is already enabled, the effective date is earlier than the date of the supply's last status change, or the supply would be out of its community during an activated partition coefficient above 0 of it. Nothing is changed.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = {
                                    @ExampleObject(
                                            name = "Already enabled",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-01T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "The supply is already enabled.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The supply is already enabled.",
                                                           "code": "SUPPLY_ALREADY_ENABLED",
                                                           "params": {}
                                                         }
                                                       ]
                                                    }
                                                    """
                                    ),
                                    @ExampleObject(
                                            name = "Date before the last status change",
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
    public SupplyResponse enableSupply(@AuthenticationPrincipal User currentUser,
                                       @PathVariable("supplyId") UUID supplyId,
                                       @Valid @RequestBody SupplyStatusChangeBody body) {
        Supply updated = service.enable(SupplyId.of(supplyId), body.getEffectiveDate(), UserId.of(currentUser.getId()));
        return new SupplyResponse(updated, capabilitiesAssembler.assemble(currentUser, updated),
                memberDataAssembler.recordOfSupplyOwner(updated), supplyPlantAssembler.plantOf(updated),
                supplyStatusDateAssembler.statusDateOf(updated));
    }
}
