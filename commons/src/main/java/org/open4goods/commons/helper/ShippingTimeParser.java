package org.open4goods.commons.helper;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.slf4j.Logger;

import ch.qos.logback.classic.Level;

/**
 * Parses merchant-provided shipping delays into a conservative number of days.
 */
public class ShippingTimeParser {

	private static final Logger logger = GenericFileLogger.initLogger("product-shipping-time-parser", Level.INFO, "/opt/open4goods/logs/");
	private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+");
	private static final Pattern RANGE_PATTERN = Pattern.compile("(\\d+)\\s*(?:a|to|-)\\s*(\\d+)");

	private static final String AMOUNT = "(\\d+(?:[.,]\\d+)?)";
	/** {@code 7j/7} and {@code 7 jours sur 7} are opening days, not a delay. */
	private static final String NOT_OPENING_DAYS = "(?!\\s?(?:/|sur)\\s?7(?!\\d))";
	/** A unit right after its number, abbreviations included. The first letter identifies it (see {@link #toDays}). */
	private static final String UNIT = "(h|hrs?|heures?|hours?|sem|semaines?|weeks?|mois|months?"
			+ "|(?:j|jours?|days?)" + NOT_OPENING_DAYS + ")(?![a-z])";
	private static final Pattern AMOUNT_UNIT_PATTERN = Pattern.compile(AMOUNT + "\\s*" + UNIT);
	private static final Pattern UNIT_RANGE_PATTERN = Pattern.compile(AMOUNT + "\\s*(?:" + UNIT
			+ ")?\\.?\\s*(?:a|to|et|and|ou|or|/|-|\\u2013)\\s*" + AMOUNT + "\\s*(?:" + UNIT + ")?");
	/** A unit away from its number ({@code 5 working days}, {@code delai en jours : 5}): whole words only. */
	private static final Pattern DISTANT_UNIT_PATTERN = Pattern
			.compile("(heures?|hours?|semaines?|weeks?|mois|months?|(?:jours?|days?)" + NOT_OPENING_DAYS + ")(?![a-z])");
	private static final Pattern PRE_ORDER_PATTERN = Pattern.compile("\\bpre[- ]?command");
	// Pre-compiled to avoid Pattern.compile() on every normalize() call
	private static final Pattern P_DIACRITICS = Pattern.compile("\\p{M}");
	// The slash of a range (24/48h) and the comma of a decimal (1,5 jour) are kept
	private static final Pattern P_PUNCTUATION = Pattern.compile("[()_;:]|(?<!\\d),|,(?!\\d)");
	private static final Pattern P_WHITESPACE  = Pattern.compile("[\\s\\h]+");

	/**
	 * Parses a raw shipping time. The unit is the one of the number: hours (rounded up to a day), days, weeks (7 days) or
	 * months (30 days). A range gives its upper bound.
	 *
	 * @param val raw merchant value
	 * @return parsed delay in days, {@code null} when the text gives none
	 * @throws InvalidParameterException when the value is empty or unknown
	 */
	public static Integer parse(final String val) throws InvalidParameterException {
		if (StringUtils.isEmpty(val)) {
			throw new InvalidParameterException("Cannot evaluate empty ShippingTime value");
		}

		String tmp = normalize(val);
		switch (tmp) {
		case "livraison sous 3 a 5 jours":
			return 5;
		case "livraison sous 6 a 10 jours":
			return 10;
		case "sous 3 a 8 jours ouvres":
			return 8;
		case "demain":
		case "tomorrow":
		case "sous 1 jour ouvre":
			return 1;
		case "livraison sous 72h":
			return 3;
		case "aujourd hui":
		case "today":
		case "immediat":
		case "immediate":
		case "24h":
			return 1;
		default:
			break;
		}

		if (NumberUtils.isCreatable(tmp)) {
			return NumberUtils.createInteger(tmp);
		}

		Matcher unitRange = UNIT_RANGE_PATTERN.matcher(tmp);
		while (unitRange.find()) {
			String firstUnit = unitRange.group(2);
			String lastUnit = unitRange.group(4);
			if (firstUnit != null && lastUnit != null) {
				// Two full delays, in any order: "5 jours ou 24h en express"
				return Math.max(toDays(unitRange.group(1), firstUnit), toDays(unitRange.group(3), lastUnit));
			}
			if (firstUnit != null || lastUnit != null) {
				return toDays(unitRange.group(3), lastUnit != null ? lastUnit : firstUnit);
			}
		}

		Matcher amountUnit = AMOUNT_UNIT_PATTERN.matcher(tmp);
		if (amountUnit.find()) {
			return toDays(amountUnit.group(1), amountUnit.group(2));
		}

		Matcher distantUnit = DISTANT_UNIT_PATTERN.matcher(tmp);
		String unit = distantUnit.find() ? distantUnit.group(1) : null;
		Matcher range = RANGE_PATTERN.matcher(tmp);
		if (range.find()) {
			return unit == null ? Integer.valueOf(range.group(2)) : toDays(range.group(2), unit);
		}
		Matcher number = NUMBER_PATTERN.matcher(tmp);
		if (unit != null && number.find()) {
			return toDays(number.group(), unit);
		}

		logger.debug("Unknown ShippingTime value: raw='{}', normalized='{}'", val, tmp);
		return null;
	}

	/**
	 * Tells a delay that announces a pre-order ({@code En pré-commande}, {@code Précommande : 3 semaines}): the item can
	 * be ordered, but it is not in stock (GOU-4950).
	 *
	 * @param val raw merchant value, may be {@code null}
	 * @return true when the text says so
	 */
	public static boolean announcesPreOrder(final String val) {
		return !StringUtils.isEmpty(val) && PRE_ORDER_PATTERN.matcher(normalize(val)).find();
	}

	private static Integer toDays(String amount, String unit) {
		double value = Double.parseDouble(amount.replace(',', '.'));
		// A number too large for a delay is refused, not capped
		return Math.toIntExact((long) switch (unit.charAt(0)) {
		case 'h' -> Math.max(1, Math.ceil(value / 24));
		case 's', 'w' -> Math.ceil(value * 7);
		case 'm' -> Math.ceil(value * 30);
		default -> Math.ceil(value);
		});
	}

	private static String normalize(String val) {
		String normalized = P_DIACRITICS.matcher(Normalizer.normalize(val.trim(), Normalizer.Form.NFD)).replaceAll("")
				.toLowerCase(Locale.ROOT);
		normalized = P_PUNCTUATION.matcher(normalized).replaceAll(" ");
		normalized = P_WHITESPACE.matcher(normalized).replaceAll(" ").trim();
		return normalized;
	}
}
