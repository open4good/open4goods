package org.open4goods.services.brandsites.service;

import java.nio.file.Path;
import java.util.function.Predicate;

/**
 * What the application wants of the images of the brand sites, and where their files go: the reader knows neither the
 * products nor the cache of the images.
 */
public interface BrandImageTarget {

    /** Wants no image. */
    BrandImageTarget NONE = new BrandImageTarget() {
        @Override
        public Predicate<String> wanted(String brand) {
            return reference -> false;
        }

        @Override
        public Path file(String url) {
            throw new IllegalStateException("No image is wanted: " + url);
        }
    };

    /**
     * Asked once per session.
     *
     * @param brand a brand
     * @return tells whether the images of the page of a reference are wanted
     */
    Predicate<String> wanted(String brand);

    /**
     * @param url an image address
     * @return the file of the image; it exists once the image is downloaded
     */
    Path file(String url);
}
