package org.open4goods.nudgerfrontapi.config;

import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.format.support.FormattingConversionService;

/** Conversion service of the application for standalone MockMvc tests: it reads {@code edition=fr-FR}. */
public final class EditionConversion {

    private EditionConversion() {
    }

    public static FormattingConversionService service() {
        FormattingConversionService service = new DefaultFormattingConversionService();
        new EditionWebConfig().addFormatters(service);
        return service;
    }
}
