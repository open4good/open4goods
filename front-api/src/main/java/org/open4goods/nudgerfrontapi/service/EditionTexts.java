package org.open4goods.nudgerfrontapi.service;

import java.nio.charset.StandardCharsets;

import org.open4goods.model.localization.Edition;
import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Texts written by front-api, one resource file per language: {@code texts/edition_<language>.properties} (ADR 0025).
 *
 * <p>There is no default file and no fallback on another language: a language without a file gives {@code null}, and
 * the caller treats its text as absent.</p>
 */
public final class EditionTexts {

    private static final String BUNDLE = "texts/edition";
    private static final ResourceBundleMessageSource SOURCE = source();

    private EditionTexts() {
    }

    /**
     * @param edition edition of the site
     * @return whether the texts exist in the language of the edition
     */
    public static boolean available(Edition edition) {
        return EditionTexts.class.getResource("/" + BUNDLE + "_" + edition.language() + ".properties") != null;
    }

    /**
     * @param edition edition of the site
     * @param key     key of the text
     * @param values  values of the placeholders, already formatted
     * @return the text, or {@code null} when it does not exist in the language of the edition
     */
    public static String text(Edition edition, String key, String... values) {
        return available(edition) ? SOURCE.getMessage(key, values, null, edition.locale()) : null;
    }

    private static ResourceBundleMessageSource source() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBundleClassLoader(EditionTexts.class.getClassLoader());
        source.setBasename(BUNDLE);
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setFallbackToSystemLocale(false);
        return source;
    }
}
