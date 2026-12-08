package ru.handoff.security;

/**
 * Sentinel markers for non-usable password hashes in persisted user accounts.
 */
public final class PasswordMarkers {

    /**
     * Marker written by {@code V1000__dev_seed.sql} for local dev accounts until
     * a developer initializes them via local environment variables.
     */
    public static final String DISABLED_PASSWORD_HASH = "!DISABLED_DEV_ACCOUNT_SET_VIA_ENV!";

    private PasswordMarkers() {
    }

    /**
     * Checks whether the stored hash equals the disabled dev-account sentinel.
     *
     * @param passwordHash stored {@code users.password_hash} value
     * @return {@code true} if login must remain disabled for this account
     */
    public static boolean isDisabledPasswordHash(String passwordHash) {
        return DISABLED_PASSWORD_HASH.equals(passwordHash);
    }
}
