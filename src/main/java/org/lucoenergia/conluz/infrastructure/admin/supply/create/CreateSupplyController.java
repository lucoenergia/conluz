package org.lucoenergia.conluz.infrastructure.admin.supply.create;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyService;
import org.lucoenergia.conluz.domain.shared.UserPersonalId;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyPlantAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyStatusDateAssembler;
import org.lucoenergia.conluz.infrastructure.admin.supply.SupplyResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.BadRequestErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.ForbiddenErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.InternalServerErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.NotFoundErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.UnauthorizedErrorResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.infrastructure.admin.community.access.capability.SupplyCapabilitiesAssembler;
import java.util.UUID;
import org.lucoenergia.conluz.infrastructure.admin.community.membership.MemberDataAssembler;

/**
 * Adds a new supply
 */
@RestController
@RequestMapping(
        value = "/api/v1/supplies",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class CreateSupplyController {

    private final CreateSupplyService service;
    private final SupplyCapabilitiesAssembler capabilitiesAssembler;
    private final MemberDataAssembler memberDataAssembler;
    private final SupplyPlantAssembler supplyPlantAssembler;
    private final SupplyStatusDateAssembler supplyStatusDateAssembler;

    public CreateSupplyController(CreateSupplyService service,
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

    @PostMapping
    @Operation(
            summary = "Creates a new supply within the system.",
            description = """
                    This endpoint is designed to create a new supply within the system.
                    
                    To utilize this endpoint, a client sends a request containing essential details such as the supply's address, partition coefficient, and any relevant parameters.
                    
                    The supply's community is provided in the body via the required `communityId` field.

                    Proper authentication, through authentication tokens, is required to access this endpoint.
                    **Required: Community Admin of the community. Returns 400 if `communityId` is missing, 404 if the
                    community does not exist or the caller is not a member of it, or 403 if the caller is a member but
                    not one of its admins.**

                    The owner identified by `personalId` must be a member of the supply's community. An owner who is
                    not a member of it is reported as not found (404, `SUPPLY_OWNER_NOT_FOUND`), exactly like a
                    `personalId` that matches no user.

                    The `code` is the supply's CUPS. It is upper-cased and stored that way; it must then hold no
                    whitespace and be 20 or 22 characters long, or the request is refused with 400
                    `SUPPLY_CUPS_INVALID`. A CUPS is the same as another once both are completed to 22 characters
                    (a 20-character one with `0F`) and compared case-insensitively. If a supply of this community
                    already has the same CUPS, the request is refused with 400 `SUPPLY_ALREADY_EXISTS`; if only a
                    supply of another community has it, with 400 `SUPPLY_REGISTERED_IN_ANOTHER_COMMUNITY`, which
                    names neither that community nor its owner.

                    Upon successful creation, the server responds with a status code of 200, providing comprehensive details about the newly created supply, including its unique identifier.
                    
                    In case of failure, the server returns an appropriate error status code along with a descriptive error message, aiding the client in diagnosing and addressing the issue. This endpoint plays a pivotal role in dynamically expanding the system's repertoire of energy supplies.

                    An `address` longer than 250 characters is answered 400 with the `FIELD_TOO_LONG` code, whose params give the `field`, its `maxLength` and the length `n` sent, and nothing is created.
                    """,
            tags = ApiTag.SUPPLIES,
            operationId = "createSupply",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "The supply has been successfully created.",
                    useReturnTypeSchema = true
            )
    })
    @BadRequestErrorResponse
    @InternalServerErrorResponse
    @UnauthorizedErrorResponse
    @ForbiddenErrorResponse
    @NotFoundErrorResponse
    @PreAuthorize("@communityAccessGuard.canManageCommunity(#body.communityId)")
    public SupplyResponse createSupply(@AuthenticationPrincipal User currentUser,
                                      @Valid @RequestBody CreateSupplyBody body) {
        Supply newSupply = service.create(body.mapToSupply(), UserPersonalId.of(body.getPersonalId()), body.getCommunityId());
        return new SupplyResponse(newSupply, capabilitiesAssembler.assemble(currentUser, newSupply),
                memberDataAssembler.recordOfSupplyOwner(newSupply), supplyPlantAssembler.plantOf(newSupply),
                supplyStatusDateAssembler.statusDateOf(newSupply));
    }
}
