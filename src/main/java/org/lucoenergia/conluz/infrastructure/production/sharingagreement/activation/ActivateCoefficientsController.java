package org.lucoenergia.conluz.infrastructure.production.sharingagreement.activation;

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
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationResult;
import org.lucoenergia.conluz.domain.production.sharingagreement.activation.CoefficientActivationService;
import org.lucoenergia.conluz.domain.admin.supply.partitioncoefficient.PartitionCoefficientService;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.PartitionCoefficientCapabilitiesAssembler;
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
import java.util.stream.Collectors;

@RestController
@RequestMapping(
        value = "/api/v1/plants/{plantId}/sharing-agreements/{sharingAgreementId}/partition-coefficients/activate",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
)
@Validated
public class ActivateCoefficientsController {

    private final CoefficientActivationService service;
    private final PartitionCoefficientService partitionCoefficientService;
    private final PartitionCoefficientCapabilitiesAssembler capabilitiesAssembler;

    public ActivateCoefficientsController(CoefficientActivationService service,
                                             PartitionCoefficientService partitionCoefficientService,
                                             PartitionCoefficientCapabilitiesAssembler capabilitiesAssembler) {
        this.service = service;
        this.partitionCoefficientService = partitionCoefficientService;
        this.capabilitiesAssembler = capabilitiesAssembler;
    }

    @PostMapping
    @Operation(
            summary = "Records or corrects the date the distributor applied a batch of coefficients",
            description = """
                    Sets `validFrom` for each of the given coefficients to `appliedOn` (activation), or
                    corrects it if already set. Each coefficient is placed chronologically within the
                    timeline of its (plant, supply), whatever order the agreements are activated in: it
                    ends where the next coefficient starts, or stays open if there is none, and the
                    previous coefficient's `validTo` is moved back to `appliedOn` in the same transaction
                    when it is open or later. Placing a coefficient never extends a `validTo`: a close on
                    or before `appliedOn` is kept, and so is the gap after it.

                    Correcting an active coefficient first joins its former neighbours, as `deactivate`
                    does, then places it at the new date. A close set on the coefficient itself is kept,
                    shortened to the next coefficient's start if that comes earlier.

                    The first activation of an agreement (none of its coefficients had a `validFrom`
                    before the request) also closes on `appliedOn`, in the same transaction, the
                    coefficient in force on that day of every supply of the plant that has no coefficient
                    in the agreement: a supply that leaves the distribution stops receiving production. A
                    coefficient that ended on or before `appliedOn`, or starts on or after it, is not
                    touched. Later activations of the agreement and corrections close nothing, and
                    deactivating the agreement does not reopen these closures: use `reopen`.
                    `leavingClosures` is the subset of `coefficients` closed because their supply is absent
                    from the agreement.

                    Date writes on the same plant run one after another.

                    **Required: Community Admin**

                    PUBLISHED or SUPERSEDED agreements only -- DRAFT is rejected (a DRAFT has not been
                    finalised, and a subsequent coefficient replacement would delete the activated row).
                    This is the one write allowed on a non-DRAFT agreement: it records WHEN the
                    distributor applied a coefficient, not WHICH coefficients exist (sealed at publish).

                    Idempotent in effect: re-sending a batch that would produce no change is a no-op,
                    not an error. A failure on any item rejects the whole batch -- nothing is written.

                    Returns 404 if the plant or the agreement does not exist, does not belong to this
                    plant, or the caller is not a member of its community, to avoid leaking existence.
                    Returns 409 if the agreement is DRAFT, or if any coefficient fails validation: it does
                    not belong to this agreement, the date is in the future, another coefficient of the
                    same (plant, supply) already starts on that date, or a correction's date is not before
                    the close set on the coefficient itself.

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
            operationId = "activatePartitionCoefficients",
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
                    description = "The agreement is DRAFT, or one or more coefficients failed validation.",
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
    public ActivateCoefficientsResponse activateCoefficients(
            @AuthenticationPrincipal User currentUser,
            @PathVariable UUID plantId,
            @PathVariable UUID sharingAgreementId,
            @Valid @RequestBody ActivateCoefficientsBody body) {
        CoefficientActivationResult result = service.setValidFrom(plantId, sharingAgreementId, body.getAppliedOn(),
                body.getCoefficientIds());
        List<SupplyPartitionCoefficientDetail> details = partitionCoefficientService.findDetailsInOrderOf(result.touched());
        return new ActivateCoefficientsResponse(details,
                result.leavingClosures().stream().map(SupplyPartitionCoefficient::getId).collect(Collectors.toSet()),
                capabilitiesAssembler.assembleAll(currentUser, details));
    }
}
