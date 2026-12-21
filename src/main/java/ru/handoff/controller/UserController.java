package ru.handoff.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.handoff.config.OpenApiConfig;
import ru.handoff.dto.AssignUserRoleRequest;
import ru.handoff.dto.ChangePasswordRequest;
import ru.handoff.dto.CreateUserRequest;
import ru.handoff.dto.UpdateUserRequest;
import ru.handoff.dto.UserManagementDto;
import ru.handoff.dto.UserProfileDto;
import ru.handoff.dto.UserRoleAssignmentDto;
import ru.handoff.entity.RoleCode;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.security.AuthenticatedUserPrincipal;
import ru.handoff.service.UserManagementService;
import ru.handoff.service.UserService;

import java.util.List;

/**
 * Endpoints for the authenticated user's profile and administrative user/role management.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "Профиль текущего пользователя и администрирование пользователей")
public class UserController {

    private final UserService userService;
    private final UserManagementService userManagementService;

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

    @PostMapping("/me/change-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Сменить собственный пароль текущего пользователя",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public void changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        userService.changePassword(principal.id(), request);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CURATOR')")
    @Operation(
            summary = "Получить список пользователей с опциональной фильтрацией",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public List<UserManagementDto> getUsers(
            @RequestParam(required = false) RoleCode role,
            @RequestParam(required = false) Boolean isTrusted,
            @RequestParam(required = false) Boolean isActive,
            @RequestParam(required = false) String search
    ) {
        return userManagementService.getUsers(role, isTrusted, isActive, search);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Создать пользователя с первичной ролью",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public UserManagementDto createUser(
            @Valid @RequestBody CreateUserRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return userManagementService.createUser(request, principal.id());
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Обновить профиль, флаг доверенности или статус активности пользователя",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public UserManagementDto updateUser(
            @PathVariable Long id,
            @Valid @RequestBody UpdateUserRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return userManagementService.updateUser(id, request, principal.id());
    }

    @PostMapping("/{id}/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Назначить дополнительную роль пользователю",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public UserRoleAssignmentDto assignRole(
            @PathVariable Long id,
            @Valid @RequestBody AssignUserRoleRequest request,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return userManagementService.assignRole(id, request, principal.id());
    }

    @DeleteMapping("/{id}/roles/{userRoleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(
            summary = "Отозвать назначенную роль у пользователя",
            security = @SecurityRequirement(name = OpenApiConfig.SECURITY_SCHEME_NAME)
    )
    public void revokeRole(
            @PathVariable Long id,
            @PathVariable Long userRoleId,
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        userManagementService.revokeRole(id, userRoleId, principal.id());
    }
}
