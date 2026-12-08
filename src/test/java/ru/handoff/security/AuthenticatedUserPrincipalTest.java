package ru.handoff.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.RoleEntity;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthenticatedUserPrincipalTest {

    @Test
    void shouldPreserveGrantsImmutableAndDeduplicateRoleAuthorities() {
        Instant now = Instant.parse("2026-12-08T10:00:00Z");

        UserEntity user = new UserEntity();
        user.setId(42L);
        user.setEmail("curator@handoff.local");
        user.setFullName("Екатерина Куратор");
        user.setTrusted(true);
        user.setActive(true);

        List<UserRoleEntity> activeRoles = new ArrayList<>();
        activeRoles.add(roleGrant(RoleCode.EVENT_CURATOR, 10L, now));
        activeRoles.add(roleGrant(RoleCode.EVENT_CURATOR, 20L, now));
        activeRoles.add(roleGrant(RoleCode.STUDENT, null, now));

        AuthenticatedUserPrincipal principal = AuthenticatedUserPrincipal.from(user, activeRoles);

        assertThat(principal.id()).isEqualTo(42L);
        assertThat(principal.email()).isEqualTo("curator@handoff.local");
        assertThat(principal.getName()).isEqualTo("curator@handoff.local");
        assertThat(principal.fullName()).isEqualTo("Екатерина Куратор");
        assertThat(principal.isTrusted()).isTrue();
        assertThat(principal.isActive()).isTrue();
        assertThat(principal.roles()).hasSize(3);

        assertThat(principal.hasRole(RoleCode.EVENT_CURATOR)).isTrue();
        assertThat(principal.hasRole(RoleCode.STUDENT)).isTrue();
        assertThat(principal.hasRole(RoleCode.ADMIN)).isFalse();
        assertThat(principal.hasEventCuratorAccess(10L)).isTrue();
        assertThat(principal.hasEventCuratorAccess(20L)).isTrue();
        assertThat(principal.hasEventCuratorAccess(99L)).isFalse();

        assertThat(principal.toAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_EVENT_CURATOR", "ROLE_STUDENT");

        assertThatThrownBy(() -> principal.roles().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static UserRoleEntity roleGrant(RoleCode code, Long eventId, Instant validFrom) {
        RoleEntity role = new RoleEntity();
        role.setCode(code);

        UserRoleEntity grant = new UserRoleEntity();
        grant.setRole(role);
        grant.setEventId(eventId);
        grant.setValidFrom(validFrom);
        return grant;
    }
}
