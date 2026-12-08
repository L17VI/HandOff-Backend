package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.UserProfileDto;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.UserService;

/**
 * Endpoints for the authenticated user's own profile.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "Операции профиля текущего пользователя")
public class UserController {

    private final UserService userService;

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Получить профиль текущего пользователя",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public UserProfileDto getCurrentUser(@AuthenticationPrincipal AuthenticatedUserPrincipal principal) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return userService.getCurrentUserProfile(principal.id());
    }
}
