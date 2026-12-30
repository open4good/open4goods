package org.open4goods.services.brandsites.model;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * The images of a brand that gave no usable file, {@code <brand>/_images.json}: without them, each session would ask
 * the same missing image again. An image downloaded needs no trace, its file is the proof.
 *
 * @param failedAt image address to the date of its last failure
 * @param refused  image addresses on which the host refused the reader, asked after the others
 */
public record BrandImageFailures(Map<String, Instant> failedAt, Set<String> refused) {

    public BrandImageFailures {
        failedAt = failedAt == null ? Map.of() : Map.copyOf(failedAt);
        refused = refused == null ? Set.of() : Set.copyOf(refused);
    }
}
