package ru.handoff.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.handoff.dto.AssignUserRoleRequest;
import ru.handoff.dto.ChangePasswordRequest;
import ru.handoff.dto.CreateUserRequest;
import ru.handoff.dto.UpdateUserRequest;
import ru.handoff.entity.RoleCode;
import ru.handoff.exception.UnauthorizedException;
import ru.handoff.service.UserManagementService;
import ru.handoff.service.UserService;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    @Mock
    private UserService userService;

    @Mock
    private UserManagementService userManagementService;

    @Test
    void endpointsRequiringPrincipalShouldRejectNullWithUnauthorizedException() {
        UserController controller = new UserController(userService, userManagementService);
        String ephemeralPassword = "Pw-" + UUID.randomUUID();

        assertThatThrownBy(() -> controller.getCurrentUser(null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> controller.changePassword(
                new ChangePasswordRequest(ephemeralPassword, ephemeralPassword + "-new"),
                null
        )).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> controller.createUser(
                new CreateUserRequest(
                        "user@handoff.local",
                        ephemeralPassword,
                        "Test User",
                        null,
                        false,
                        RoleCode.STUDENT,
                        null,
                        null
                ),
                null
        )).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> controller.updateUser(
                1L,
                new UpdateUserRequest("Updated", null, true, true),
                null
        )).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> controller.assignRole(
                1L,
                new AssignUserRoleRequest(RoleCode.CURATOR, null, null, null),
                null
        )).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> controller.revokeRole(1L, 10L, null))
                .isInstanceOf(UnauthorizedException.class);

        verifyNoInteractions(userService, userManagementService);
    }
}
