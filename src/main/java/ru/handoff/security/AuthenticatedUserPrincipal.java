package ru.handoff.security;

import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import ru.handoff.entity.RoleCode;
import ru.handoff.entity.UserEntity;
import ru.handoff.entity.UserRoleEntity;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Immutable authenticated user principal stored in Spring SecurityContext.
 */
public record AuthenticatedUserPrincipal(
        Long id,
        String email,
        String fullName,
        boolean isTrusted,
        boolean isActive,
        List<ActiveRoleGrant> roles
) implements AuthenticatedPrincipal, Serializable {

    public AuthenticatedUserPrincipal {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(email, "email must not be null");
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    public static AuthenticatedUserPrincipal from(UserEntity user, List<UserRoleEntity> activeRoles) {
        Objects.requireNonNull(user, "user must not be null");
        List<ActiveRoleGrant> grants = activeRoles == null
                ? List.of()
                : activeRoles.stream().map(ActiveRoleGrant::from).toList();
        return new AuthenticatedUserPrincipal(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.isTrusted(),
                user.isActive(),
                grants
        );
    }

    @Override
    public String getName() {
        return email;
    }

    public Collection<GrantedAuthority> toAuthorities() {
        return roles.stream()
                .map(ActiveRoleGrant::code)
                .distinct()
                .map(code -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + code.name()))
                .toList();
    }

    public boolean hasRole(RoleCode roleCode) {
        return roles.stream().anyMatch(grant -> grant.code() == roleCode);
    }

    public boolean hasEventCuratorAccess(Long eventId) {
        return eventId != null && roles.stream()
                .anyMatch(grant -> grant.code() == RoleCode.EVENT_CURATOR && eventId.equals(grant.eventId()));
    }
}
