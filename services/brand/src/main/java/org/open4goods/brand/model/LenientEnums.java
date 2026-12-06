package org.open4goods.brand.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lenient parsing of the enum values read from the brand referential. The
 * loader ships to production before the referential uses a new value, so an
 * unknown value must never make a whole company fail to load: it falls back to
 * a documented constant and is logged.
 */
final class LenientEnums {

    private static final Logger LOGGER = LoggerFactory.getLogger(LenientEnums.class);

    private LenientEnums() {
    }

    /**
     * @param type enum class
     * @param value raw JSON value; case, surrounding spaces and {@code -} versus
     *        {@code _} are ignored
     * @param whenBlank constant returned for a {@code null} or blank value
     * @param whenUnknown constant returned, with a warning, for an unknown value
     * @return the matching constant or the relevant fallback
     */
    static <E extends Enum<E>> E parse(Class<E> type, String value, E whenBlank, E whenUnknown) {
        if (value == null || value.isBlank()) {
            return whenBlank;
        }
        String name = value.trim().toUpperCase().replace('-', '_');
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equals(name)) {
                return constant;
            }
        }
        LOGGER.warn("Unknown {} value '{}' in the brand referential, read as {}", type.getSimpleName(), value,
                whenUnknown);
        return whenUnknown;
    }
}
