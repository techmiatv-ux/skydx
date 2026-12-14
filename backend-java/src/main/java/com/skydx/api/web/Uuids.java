package com.skydx.api.web;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Uuids {

    private static final Pattern CANONICAL =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private Uuids() {
    }

    /**
     * Parses only the canonical 8-4-4-4-12 form. {@link UUID#fromString} also accepts
     * shortened forms such as "1-2-3-4-5", which callers should not be able to send.
     */
    public static Optional<UUID> parseCanonical(String value) {
        if (value == null || !CANONICAL.matcher(value).matches()) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(value));
    }
}
