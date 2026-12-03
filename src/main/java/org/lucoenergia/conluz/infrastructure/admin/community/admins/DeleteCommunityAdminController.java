package org.lucoenergia.conluz.infrastructure.admin.community.admins;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.lucoenergia.conluz.domain.admin.community.admins.DeleteCommunityAdminService;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.shared.UserId;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/communities/{communityId}/admins")
public class DeleteCommunityAdminController {

    private final DeleteCommunityAdminService service;

    public DeleteCommunityAdminController(DeleteCommunityAdminService service) {
        this.service = service;
    }

    @DeleteMapping("/{userId}")
    @Operation(
            summary = "Deletes a community admin's membership.",
            description = """
                    Deletes a community admin's membership of this community, pending or accepted, with its member record and its invitation tokens. Only a platform admin may delete it, without needing a membership of the community. Only memberships with the COMMUNITY_ADMIN role: any other is answered 404, as one that does not exist. The community's other active admins, and the deleted admin when they were active, are told by email.

                    It is allowed even when the membership is the community's last active admin: the community is then left without an active admin, and the platform admin invites a new one (`POST /api/v1/communities/{communityId}/admins/invite`).

                    The membership of an admin who owns supplies in the community is not deleted: the request is answered 409 with `MEMBERSHIP_OWNS_SUPPLIES`, and nothing is deleted. To stop their access, disable the membership instead (`POST /api/v1/communities/{communityId}/admins/{userId}/disable`). `ownsSupplies` on the admin says in advance whether this applies.
                    """,
            tags = ApiTag.MEMBERSHIPS,
            operationId = "deleteCommunityAdmin",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Community admin membership deleted"
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "The membership is not deleted, and nothing is: the admin owns supplies in the community (`MEMBERSHIP_OWNS_SUPPLIES`). To stop their access, disable the membership instead.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = {
                                    @ExampleObject(
                                            name = "MEMBERSHIP_OWNS_SUPPLIES",
                                            description = "The admin owns supplies in the community.",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-03T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "The user with ID '0b8dc1a4-9e6b-4e4a-9a3e-2ab5a4a0f0a1' owns supplies in the community with ID '5c2f8f0e-3f4a-4a2b-9a1e-8c7d6e5f4a3b', so their membership cannot be deleted. To stop their access, disable the membership instead; to delete it, delete their supplies in the community first.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The user with ID '0b8dc1a4-9e6b-4e4a-9a3e-2ab5a4a0f0a1' owns supplies in the community with ID '5c2f8f0e-3f4a-4a2b-9a1e-8c7d6e5f4a3b', so their membership cannot be deleted. To stop their access, disable the membership instead; to delete it, delete their supplies in the community first.",
                                                           "code": "MEMBERSHIP_OWNS_SUPPLIES",
                                                           "params": {
                                                             "userId": "0b8dc1a4-9e6b-4e4a-9a3e-2ab5a4a0f0a1",
                                                             "communityId": "5c2f8f0e-3f4a-4a2b-9a1e-8c7d6e5f4a3b"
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
    @BadRequestErrorResponse
    @InternalServerErrorResponse
    @UnauthorizedErrorResponse
    @ForbiddenErrorResponse
    @NotFoundErrorResponse
    @PreAuthorize("@communityAccessGuard.canManageCommunityAdmins(#communityId)")
    public void deleteCommunityAdmin(@AuthenticationPrincipal User currentUser,
                                     @PathVariable("communityId") UUID communityId,
                                     @PathVariable("userId") UUID userId) {
        service.delete(communityId, UserId.of(userId), UserId.of(currentUser.getId()));
    }
}
