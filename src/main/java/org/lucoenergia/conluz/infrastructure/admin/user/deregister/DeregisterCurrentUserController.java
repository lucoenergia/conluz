package org.lucoenergia.conluz.infrastructure.admin.user.deregister;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.auth.Token;
import org.lucoenergia.conluz.domain.admin.user.deregister.DeregisterCurrentUserService;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.AuthResponseHandler;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.JwtAccessTokenHandler;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.ApiTag;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.InternalServerErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.PasswordChangeRequiredErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.TooManyRequestsErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.apidocs.response.UnauthorizedErrorResponse;
import org.lucoenergia.conluz.infrastructure.shared.web.error.RestError;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets a person close their own access to the platform without leaving their communities (ACC-025).
 *
 * <p>Like {@code changePassword}, it acts on the caller and has no user id to point anywhere, which is why
 * {@code isAuthenticated()} is the whole rule. A wrong password is a 400, never a 401, as for {@code changePassword}.
 * </p>
 */
@RestController
@RequestMapping("/api/v1/users/current")
@Validated
public class DeregisterCurrentUserController {

    private final DeregisterCurrentUserService service;
    private final JwtAccessTokenHandler jwtAccessTokenHandler;
    private final AuthResponseHandler authResponseHandler;

    public DeregisterCurrentUserController(DeregisterCurrentUserService service,
                                           JwtAccessTokenHandler jwtAccessTokenHandler,
                                           AuthResponseHandler authResponseHandler) {
        this.service = service;
        this.jwtAccessTokenHandler = jwtAccessTokenHandler;
        this.authResponseHandler = authResponseHandler;
    }

    @PostMapping("/deregister")
    @Operation(
            summary = "Deregisters the current user from the platform",
            description = """
                This endpoint lets the authenticated user close their own access to Conluz without leaving their
                energy communities. It always acts on the caller.

                The current password must be supplied and must match. On success the server answers 204: the
                account's password and email are removed, every session ends (every token issued before, including
                the one used for this request, is rejected with 401 from then on, and the access cookie is
                removed), and every pending link sent to the account stops working. The person can no longer log
                in. Their personal ID, their name, every membership in its current state and every member record
                are kept: the person is still a member of their communities, and a community admin can invite them
                back to the platform. An account left with no membership is deleted.

                A platform admin may deregister: the platform-admin role is removed, and a pending invitation to it
                is withdrawn. The last enabled platform admin is answered 409 with the `USER_LAST_PLATFORM_ADMIN`
                code. The last active admin of any of the caller's communities is answered 409 with the
                `MEMBERSHIP_LAST_ACTIVE_ADMIN` code, naming that community: another member must be made admin
                first. In both cases nothing changes, and the caller's session stays valid. A user who must change
                their password is answered 403 until they have changed it.

                A wrong password is answered 400 with the `USER_CURRENT_PASSWORD_INCORRECT` code, never 401, and
                changes nothing. Wrong passwords count together with failed logins and failed password changes on
                the same account: after 5 failures on the account, or 20 from the same client address, within 15
                minutes, further requests are answered 429 with a Retry-After header, without checking the
                password.

                **Required: any authenticated user (deregisters themselves).**""",
            tags = ApiTag.USERS,
            operationId = "deregisterCurrentUser",
            security = @SecurityRequirement(name = "bearerToken")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "204",
                    description = "Deregistered. Every previously issued token is now rejected."
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = """
                            The body is invalid, or the password is incorrect \
                            (`USER_CURRENT_PASSWORD_INCORRECT`).""",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = {
                                    @ExampleObject(
                                            name = "USER_CURRENT_PASSWORD_INCORRECT",
                                            description = "The password is incorrect.",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-04T10:10:25.534035352+01:00",
                                                       "status": 400,
                                                       "message": "The current password is incorrect.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The current password is incorrect.",
                                                           "code": "USER_CURRENT_PASSWORD_INCORRECT",
                                                           "params": null
                                                         }
                                                       ]
                                                    }
                                                    """
                                    )
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = """
                            Nothing changes: the caller is the last enabled platform admin \
                            (`USER_LAST_PLATFORM_ADMIN`), or the last active admin of one of their communities \
                            (`MEMBERSHIP_LAST_ACTIVE_ADMIN`, naming it). The platform-admin refusal answers first.""",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = RestError.class),
                            examples = {
                                    @ExampleObject(
                                            name = "USER_LAST_PLATFORM_ADMIN",
                                            description = "The caller is the last enabled platform admin.",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-04T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "Cannot perform this action as it would leave the system with zero platform admins.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "Cannot perform this action as it would leave the system with zero platform admins.",
                                                           "code": "USER_LAST_PLATFORM_ADMIN",
                                                           "params": null
                                                         }
                                                       ]
                                                    }
                                                    """
                                    ),
                                    @ExampleObject(
                                            name = "MEMBERSHIP_LAST_ACTIVE_ADMIN",
                                            description = "The caller is the last active admin of a community.",
                                            value = """
                                                    {
                                                       "timestamp": "2026-12-04T10:10:25.534035352+01:00",
                                                       "status": 409,
                                                       "message": "The user with ID '0b8dc1a4-9e6b-4e4a-9a3e-2ab5a4a0f0a1' is the last active admin of the community with ID '5c2f8f0e-3f4a-4a2b-9a1e-8c7d6e5f4a3b', so they cannot be made a member or removed from it. Promote another active member to admin first.",
                                                       "traceId": "6e602860-80f7-4802-b20f-8b53fb011013",
                                                       "errors": [
                                                         {
                                                           "message": "The user with ID '0b8dc1a4-9e6b-4e4a-9a3e-2ab5a4a0f0a1' is the last active admin of the community with ID '5c2f8f0e-3f4a-4a2b-9a1e-8c7d6e5f4a3b', so they cannot be made a member or removed from it. Promote another active member to admin first.",
                                                           "code": "MEMBERSHIP_LAST_ACTIVE_ADMIN",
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
    @UnauthorizedErrorResponse
    @PasswordChangeRequiredErrorResponse
    @TooManyRequestsErrorResponse
    @InternalServerErrorResponse
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deregisterCurrentUser(@AuthenticationPrincipal User currentUser,
                                                      @Valid @RequestBody DeregisterCurrentUserBody body,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        // An authenticated request always carries the token it was authenticated with.
        Token usedToken = Token.of(jwtAccessTokenHandler.getTokenFromRequest(request).orElseThrow());

        service.deregister(UserId.of(currentUser.getId()), body.getPassword(), usedToken, request.getRemoteAddr());

        authResponseHandler.unsetAccessCookie(response);
        return ResponseEntity.noContent().build();
    }
}
