package org.lucoenergia.conluz.infrastructure.production.sharingagreement.deactivate;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficient;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.SupplyPartitionCoefficientDetail;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationService;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.PartitionCoefficientCapabilitiesAssembler;
import org.lucoenergia.conluz.infrastructure.production.sharingagreement.activation.CoefficientActivationResponse;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.PartitionCoefficientService;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.BadRequestErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.ForbiddenErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.InternalServerErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.NotFoundErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.UnauthorizedErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestError;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(
        value = "/api/v1/plants/{plantId}/sharing-agreements/{sharingAgreementId}/partition-coefficients/deactivate",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
)
@Validated
public class DeactivateCoefficientsController {

    private final CoefficientActivationService service;
    private final PartitionCoefficientService partitionCoefficientService;
    private final PartitionCoefficientCapabilitiesAssembler capabilitiesAssembler;

    public DeactivateCoefficientsController(CoefficientActivationService service,
                                             PartitionCoefficientService partitionCoefficientService,
                                             PartitionCoefficientCapabilitiesAssembler capabilitiesAssembler) {
        this.service = service;
        this.partitionCoefficientService = partitionCoefficientService;
        this.capabilitiesAssembler = capabilitiesAssembler;
    }

    @PostMapping
    @Operation(
            summary = "Reverts a batch of coefficients to pending",
            description = """
                    Retracts the activation of each given coefficient: the distributor never applied
                    it, so no date is correct. Splices the chain -- the coefficient's predecessor for
                    the same (plant, supply), if any, has its `validTo` set to the coefficient's own
                    former `validTo` (which may itself be null, reopening the predecessor to infinity).
                    If there is no predecessor and a successor exists, this deliberately leaves a gap:
                    that supply resolves to zero over the window, the honest representation of "this
                    agreement was never applied".

                    **Required: Community Admin**

                    PUBLISHED or SUPERSEDED agreements only -- see the `activate` endpoint for why DRAFT
                    is rejected and why this is nonetheless the correct write on a non-DRAFT agreement.

                    Idempotent in effect: re-sending a batch that would produce no change is a no-op.

                    Returns 404 if the plant or the agreement does not exist, does not belong to this
                    plant, or the caller is not a member of its community, to avoid leaking existence.
                    Returns 409 if the agreement is DRAFT, or if any coefficient does not belong to it.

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
            operationId = "deactivatePartitionCoefficients",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "The batch has been applied (or was already a no-op).",
                    useReturnTypeSchema = true
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "The agreement is DRAFT, or one or more coefficients do not belong to it.",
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
    public CoefficientActivationResponse deactivateCoefficients(
            @AuthenticationPrincipal User currentUser,
            @PathVariable UUID plantId,
            @PathVariable UUID sharingAgreementId,
            @Valid @RequestBody DeactivateCoefficientsBody body) {
        List<SupplyPartitionCoefficient> touched = service.setValidFrom(plantId, sharingAgreementId, null, body.getCoefficientIds())
                .touched();
        List<SupplyPartitionCoefficientDetail> details = partitionCoefficientService.findDetailsInOrderOf(touched);
        return new CoefficientActivationResponse(details, capabilitiesAssembler.assembleAll(currentUser, details));
    }
}
