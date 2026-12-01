package org.lucoenergia.conluz.infrastructure.admin.supply.update;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.admin.supply.update.UpdateSupplyService;
import org.lucoenergia.conluz.domain.shared.SupplyId;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyPlantAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyStatusDateAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.SupplyCapabilitiesAssembler;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.MemberDataAssembler;

/**
 * Updates an existing supply
 */
@RestController
@RequestMapping("/api/v1")
@Validated
public class UpdateSupplyController {

    private final UpdateSupplyService service;
    private final SupplyCapabilitiesAssembler capabilitiesAssembler;
    private final MemberDataAssembler memberDataAssembler;
    private final SupplyPlantAssembler supplyPlantAssembler;
    private final SupplyStatusDateAssembler supplyStatusDateAssembler;

    public UpdateSupplyController(UpdateSupplyService service,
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

    @PutMapping("/supplies/{supplyId}")
    @Operation(
            summary = "Updates supply information",
            description = """
                This endpoint enables the update of supply information by specifying the supply's unique identifier in the endpoint path.
                
                Clients send a request containing the updated supply details, and authentication, through an authentication token, is required for secure access.
                **Required: Community Admin of the supply's community.**

                A successful update results in an HTTP status code of 200, indicating that the supply information has been successfully modified. In cases where the update encounters errors, the server responds with an appropriate error status code along with a descriptive error message to assist clients in addressing and resolving the issue.
                
                If you don't provide some of the optional parameters, they will be considered as null value so their values will be updated with a null value.

                A `code` equal to the stored one is kept as it is, even if it was stored before the CUPS rules. A changed `code` follows the rules of `createSupply`: it is upper-cased, and refused with 400 `SUPPLY_CUPS_INVALID` if it is not a CUPS, `SUPPLY_ALREADY_EXISTS` if another supply of this community has the same CUPS, or `SUPPLY_REGISTERED_IN_ANOTHER_COMMUNITY` if only a supply of another community has it.

                An `address` longer than 250 characters is answered 400 with the `FIELD_TOO_LONG` code, whose params give the `field`, its `maxLength` and the length `n` sent, and nothing is updated.""",
            tags = ApiTag.SUPPLIES,
            operationId = "updateSupply"
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Supply successfully updated.",
                    useReturnTypeSchema = true
            )
    })
    @ForbiddenErrorResponse
    @UnauthorizedErrorResponse
    @BadRequestErrorResponse
    @InternalServerErrorResponse
    @NotFoundErrorResponse
    @PreAuthorize("@communityAccessGuard.canEditSupply(#supplyId)")
    public SupplyResponse updateSupply(@AuthenticationPrincipal User currentUser,
                                      @PathVariable("supplyId") UUID supplyId,
                                      @Valid @RequestBody UpdateSupplyBody body) {
        Supply updated = service.update(SupplyId.of(supplyId), body.mapToSupply());
        return new SupplyResponse(updated, capabilitiesAssembler.assemble(currentUser, updated),
                memberDataAssembler.recordOfSupplyOwner(updated), supplyPlantAssembler.plantOf(updated),
                supplyStatusDateAssembler.statusDateOf(updated));
    }
}
