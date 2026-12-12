package ru.handoff.service;

import ru.handoff.exception.BadRequestException;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates and normalizes equipment photo URLs to prevent XSS URI schemes and path traversal.
 */
final class PhotoUrlValidator {

    static final int MAX_PHOTO_URL_LENGTH = 500;

    private static final Set<Character> FORBIDDEN_CHARS = Set.of('<', '>', '"', '\'', '`', '\\');
    private static final Pattern ENCODED_SLASH_PATTERN = Pattern.compile("%2f", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENCODED_DOT_PATTERN = Pattern.compile("%2e", Pattern.CASE_INSENSITIVE);

    private PhotoUrlValidator() {
    }

    static String normalizeAndValidate(String rawPhotoUrl) {
        if (rawPhotoUrl == null) {
            return null;
        }
        for (int i = 0; i < rawPhotoUrl.length(); i++) {
            if (Character.isISOControl(rawPhotoUrl.charAt(i))) {
                throw new BadRequestException("Photo URL must not contain control characters");
            }
        }

        String trimmed = rawPhotoUrl.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_PHOTO_URL_LENGTH) {
            throw new BadRequestException("Photo URL must not exceed " + MAX_PHOTO_URL_LENGTH + " characters");
        }

        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (Character.isWhitespace(ch) || Character.isSpaceChar(ch)) {
                throw new BadRequestException("Photo URL must not contain whitespace");
            }
            if (FORBIDDEN_CHARS.contains(ch)) {
                throw new BadRequestException("Photo URL contains forbidden characters");
            }
        }

        if (trimmed.startsWith("//")) {
            throw new BadRequestException("Protocol-relative photo URLs are not allowed");
        }

        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return validateHttpUri(trimmed);
        }
        return validateRelativeAssetPath(trimmed);
    }

    private static String validateHttpUri(String candidate) {
        final URI uri;
        try {
            uri = new URI(candidate);
        } catch (URISyntaxException ex) {
            throw new BadRequestException("Photo URL is not a valid URI");
        }

        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new BadRequestException("Photo URL scheme must be http or https");
        }
        if (uri.isOpaque()) {
            throw new BadRequestException("Photo URL must not be an opaque URI");
        }

        String rawAuthority = uri.getRawAuthority();
        if (rawAuthority == null || rawAuthority.isBlank()
                || uri.getRawUserInfo() != null || rawAuthority.contains("@")) {
            throw new BadRequestException("Photo URL must contain a valid host without userinfo");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BadRequestException("Photo URL must contain a valid host");
        }
        int port = uri.getPort();
        if (port != -1 && (port < 1 || port > 65535)) {
            throw new BadRequestException("Photo URL port is out of range");
        }

        validateNoPathTraversal(uri.getRawPath());
        return candidate;
    }

    private static String validateRelativeAssetPath(String candidate) {
        if (candidate.indexOf(':') >= 0) {
            throw new BadRequestException("Photo URL only allows http://, https://, or relative asset paths");
        }

        final URI uri;
        try {
            uri = new URI(candidate);
        } catch (URISyntaxException ex) {
            throw new BadRequestException("Photo URL is not a valid relative path");
        }
        if (uri.getScheme() != null || uri.getRawAuthority() != null) {
            throw new BadRequestException("Photo URL must not specify an unsupported scheme or authority");
        }

        String pathPart = stripQueryAndFragment(candidate);
        String withoutLeadingSlash = pathPart.startsWith("/") ? pathPart.substring(1) : pathPart;
        if (withoutLeadingSlash.isEmpty() || ".".equals(withoutLeadingSlash) || "./".equals(withoutLeadingSlash)) {
            throw new BadRequestException("Photo URL relative path must not be empty");
        }

        validateNoPathTraversal(pathPart);
        return candidate;
    }

    private static String stripQueryAndFragment(String value) {
        int end = value.length();
        int queryIdx = value.indexOf('?');
        if (queryIdx >= 0 && queryIdx < end) {
            end = queryIdx;
        }
        int fragmentIdx = value.indexOf('#');
        if (fragmentIdx >= 0 && fragmentIdx < end) {
            end = fragmentIdx;
        }
        return value.substring(0, end);
    }

    private static void validateNoPathTraversal(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return;
        }
        String normalizedSlashes = ENCODED_SLASH_PATTERN.matcher(rawPath).replaceAll("/");
        String[] segments = normalizedSlashes.split("/", -1);
        for (String segment : segments) {
            String decodedSegment = ENCODED_DOT_PATTERN.matcher(segment).replaceAll(".");
            if ("..".equals(decodedSegment)) {
                throw new BadRequestException("Photo URL must not contain path traversal segments ('..')");
            }
        }
    }
}
