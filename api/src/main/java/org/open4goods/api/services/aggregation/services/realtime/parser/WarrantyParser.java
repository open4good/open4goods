package org.open4goods.api.services.aggregation.services.realtime.parser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.exceptions.ParseException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeParser;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Parses warranty strings into a standardized duration in YEARS (Double).
 * Supports explicit years ("2 ans", "2 years", "1.5 ans", "2,5 ans"), months ("24 months"), and implicit numeric values.
 * Decimals are kept in the output ("18 mois" gives "1.5", at most 2 decimals).
 * <p>
 * Several sources: the longest warranty wins, unless {@code parsers.warranty.eprelOnlyWhenPresent} of the vertical
 * makes a readable EPREL value the only source. An EPREL warranty equal to a support duration
 * ({@code eprelIgnoredFromYearsWhenEqualToSupport}, GOU-5122) or whose raw value is too low
 * ({@code eprelIgnoredBelowRawValue}, GOU-5666) is left out before this parser, by the aggregation.
 * <p>
 * A source of {@code parsers.warranty.fallbackDatasources} (Icecat) counts only when no other source gives a
 * readable warranty, and only up to {@code fallbackMaxYears}: its field can give the warranty of one part, such as
 * 10 years on a motor (GOU-5747).
 * <p>
 * Configuration (bounds, EPREL rule) is managed via {@link VerticalConfig.WarrantyParserConfig}.
 */
public class WarrantyParser extends AttributeParser {

    private static final Logger LOGGER = LoggerFactory.getLogger(WarrantyParser.class);
    
    // Default safe range if not configured: 0 to 10 years
    private static final double DEFAULT_MIN_YEARS = 0.0;
    private static final double DEFAULT_MAX_YEARS = 10.0;

    // Matches numbers with optional decimals
    private static final Pattern NUMBER_PATTERN = Pattern.compile("(-?\\d+(?:[\\.,]\\d+)?)");

    // Matches explicit units
    private static final Pattern YEAR_PATTERN = Pattern.compile("(?i)(-?\\d+(?:[\\.,]\\d+)?)\\s*(ans?|years?|yrs?|a|y)\\b");
    private static final Pattern MONTH_PATTERN = Pattern.compile("(?i)(-?\\d+(?:[\\.,]\\d+)?)\\s*(mois?|months?|m)\\b");
    // Placeholders that carry no warranty, compared after normalize(). "eur" is specific to this parser.
    private static final Set<String> IGNORED_VALUES = EmptyValuePlaceholders.with("eur");
    // Datasource name of the EPREL completion (EprelCompletionService.EPREL_DS_NAME)
    private static final String EPREL_DATASOURCE = "eprel";

    @Override
    public String parse(ProductAttribute attribute, AttributeConfig attributeConfig, VerticalConfig verticalConfig)
            throws ParseException {

        if (attribute == null || attribute.getSource() == null || attribute.getSource().isEmpty()) {
            return null;
        }

        List<Double> candidates = new ArrayList<>();
        List<Double> eprelCandidates = new ArrayList<>();
        List<Double> fallbackCandidates = new ArrayList<>();

        for (SourcedAttribute src : attribute.getSource()) {
            String raw = src.getValue();
            if (raw == null || raw.isBlank()) {
                continue;
            }

            Double val = parseInternal(raw, verticalConfig);
            if (val != null && isFallbackSource(src, verticalConfig)) {
                if (val <= fallbackMaxYears(verticalConfig)) {
                    fallbackCandidates.add(val);
                }
            } else if (val != null) {
                candidates.add(val);
                if (EPREL_DATASOURCE.equalsIgnoreCase(src.getDataSourcename())) {
                    eprelCandidates.add(val);
                }
            }
        }

        // A fallback source (Icecat) only fills a missing warranty: it never changes the one the other sources give.
        if (candidates.isEmpty()) {
            candidates = fallbackCandidates;
        }

        if (candidates.isEmpty()) {
            return null;
        }

        // A warranty declared in EPREL is the one of the model: where the vertical says so, it alone counts, and a
        // merchant no longer raises it (GOU-3097, decision of 29/11/2026).
        if (eprelOnlyWhenPresent(verticalConfig) && !eprelCandidates.isEmpty()) {
            candidates = eprelCandidates;
        }

        // Otherwise the longest valid warranty found (optimistic approach for a beneficial attribute): a merchant
        // often adds its own warranty to the manufacturer's.
        double best = candidates.stream().mapToDouble(d -> d).max().orElse(0.0);

        return formatYears(best);
    }

    private static boolean isFallbackSource(SourcedAttribute src, VerticalConfig vc) {
        if (src.getDataSourcename() == null || vc == null || vc.getParsers() == null
                || vc.getParsers().getWarranty() == null || vc.getParsers().getWarranty().getFallbackDatasources() == null) {
            return false;
        }
        return vc.getParsers().getWarranty().getFallbackDatasources().stream()
                .anyMatch(src.getDataSourcename()::equalsIgnoreCase);
    }

    private static double fallbackMaxYears(VerticalConfig vc) {
        if (vc == null || vc.getParsers() == null || vc.getParsers().getWarranty() == null
                || vc.getParsers().getWarranty().getFallbackMaxYears() == null) {
            return Double.MAX_VALUE;
        }
        return vc.getParsers().getWarranty().getFallbackMaxYears();
    }

    private static boolean eprelOnlyWhenPresent(VerticalConfig vc) {
        return vc != null && vc.getParsers() != null && vc.getParsers().getWarranty() != null
                && Boolean.TRUE.equals(vc.getParsers().getWarranty().getEprelOnlyWhenPresent());
    }
    
    /**
     * Convenience method for unit testing.
     */
    public String parse(String value, AttributeConfig attributeConfig, VerticalConfig verticalConfig) throws ParseException {
        Double d = parseInternal(value, verticalConfig);
        return d == null ? null : formatYears(d);
    }

    private Double parseInternal(String raw, VerticalConfig verticalConfig) {
        String normalized = normalize(raw);
        if (normalized.isBlank()) {
            return null;
        }
        if (IGNORED_VALUES.contains(normalized)) {
            LOGGER.debug("Ignoring non-warranty placeholder '{}'", raw);
            return null;
        }

        // Resolve range
        Range validRange = resolveRange(verticalConfig);

        // Try explicit patterns first
        // If an explicit unit is present, we MUST respect it. If it's out of bounds, we reject it.
        // We do NOT fallback to implicit interpretation if an explicit unit was understood but rejected.
        
        Double yearsById = parseExplicitStrict(normalized, YEAR_PATTERN, 1.0, validRange);
        if (yearsById != null) {
            return Double.isNaN(yearsById) ? null : yearsById; 
        }

        Double yearsByMonth = parseExplicitStrict(normalized, MONTH_PATTERN, 1.0 / 12.0, validRange);
        if (yearsByMonth != null) {
            return Double.isNaN(yearsByMonth) ? null : yearsByMonth;
        }
        
        // Try implicit numeric
        Double number = extractFirstNumber(normalized);
        if (number != null) {
            // Hypothesis 1: It is years
            if (validRange.contains(number)) {
                return number;
            }
            // Hypothesis 2: It is months
            double converted = number / 12.0;
            if (validRange.contains(converted)) {
                return converted;
            }
        }
        
        LOGGER.debug("Could not parse warranty '{}' within range [{}, {}]", raw, validRange.min, validRange.max);
        return null;
    }

    /**
     * Returns:
     * - valid Double value if matched and in range
     * - Double.NaN if matched but out of range (signal to stop)
     * - null if no match found
     */
    private Double parseExplicitStrict(String normalized, Pattern pattern, double factorToYears, Range validRange) {
        Matcher m = pattern.matcher(normalized);
        if (m.find()) {
            String valStr = m.group(1).replace(',', '.');
            if (IdHelper.isPureDouble(valStr)) {
                double val = Double.parseDouble(valStr);
                double years = val * factorToYears;
                if (validRange.contains(years)) {
                    return years;
                } else {
                    return Double.NaN; // Matched but rejected
                }
            }
        }
        return null;
    }
    
    private Double extractFirstNumber(String normalized) {
        Matcher m = NUMBER_PATTERN.matcher(normalized);
        if (m.find()) {
             String valStr = m.group(1).replace(',', '.');
             if (IdHelper.isPureDouble(valStr)) {
                 return Double.parseDouble(valStr);
             }
        }
        return null;
    }

    private Range resolveRange(VerticalConfig vc) {
        double min = DEFAULT_MIN_YEARS;
        double max = DEFAULT_MAX_YEARS;
        
        if (vc != null && vc.getParsers() != null && vc.getParsers().getWarranty() != null) {
            VerticalConfig.WarrantyParserConfig wpc = vc.getParsers().getWarranty();
            if (wpc.getMinYears() != null) min = wpc.getMinYears();
            if (wpc.getMaxYears() != null) max = wpc.getMaxYears();
        }
        return new Range(min, max);
    }

    /**
     * Lower-cases, strips accents and turns punctuation into spaces ("n/a" becomes "n a"). A point
     * between two digits is a decimal point and is kept: "1.5 ans" stays 1.5 years.
     */
    private String normalize(String s) {
        if (s == null) return "";
        s = s.trim();
        s = Normalizer.normalize(s, Normalizer.Form.NFKC);
        s = s.toLowerCase(Locale.ROOT);
        s = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
        s = s.replaceAll("[()_/]+|(?<!\\d)\\.|\\.(?!\\d)", " ");
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    private String formatYears(double years) {
        BigDecimal bd = BigDecimal.valueOf(years).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.toPlainString();
    }
    

    private record Range(double min, double max) {
        boolean contains(double val) {
            return val >= min && val <= max;
        }
    }
}
