package org.open4goods.commons.helper;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;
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
	/** A range without any unit, or whose unit comes first: {@code delai en semaines 3 a 6}. */
	private static final Pattern RANGE_PATTERN = Pattern.compile(
			"(?:(heures|hours|jours|days|semaines|weeks|mois|months)\\s*)?(?<!\\d)(\\d++)\\s*(?:a|to|-)\\s*(\\d+)");

	/** A whole number or a decimal, read once: a long run of digits is not tried again from each digit. */
	private static final String AMOUNT = "(?<!\\d)(?<!\\d[.,])(\\d++(?:[.,]\\d++)?+)";
	private static final String DAY = "(?:j|jours?|days?)";
	/** A unit right after its number, abbreviations included. The first letter identifies it (see {@link #toDays}). */
	private static final String UNIT = "(?:(?:working|business) )?(h|hrs?|heures?|hours?|" + DAY + "|sem|semaines?|weeks?|mois|months?)(?![a-z])";
	private static final Pattern AMOUNT_UNIT_PATTERN = Pattern.compile(AMOUNT + "\\s*" + UNIT);
	private static final Pattern UNIT_RANGE_PATTERN = Pattern
			.compile(AMOUNT + "\\s*(?:" + UNIT + ")?\\.?\\s*(?:a|to|/|-|\\u2013)\\s*" + AMOUNT + "\\s*" + UNIT);
	/**
	 * A range whose upper bound has no unit, at the end of the text only ({@code 24h/48}, {@code 2 semaines a 3}):
	 * elsewhere, or after a dash, the second number is a price, a date or a quantity ({@code 3 semaines - 15 EUR}).
	 */
	private static final Pattern OPEN_RANGE_PATTERN = Pattern
			.compile(AMOUNT + "\\s*" + UNIT + "(?:/|\\.? (?:a|to) )(\\d{1,2})$");
	/** A unit away from its number ({@code delai en jours : 5}): whole words only. */
	private static final Pattern DISTANT_UNIT_PATTERN = Pattern
			.compile("(heures?|hours?|semaines?|weeks?|mois|months?|jours?|days?)(?![a-z])");
	/**
	 * Durations that are no delivery delay: opening days and hours ({@code 7j/7}, {@code 5 jours sur 7}, {@code 24h/24},
	 * {@code 9h-18h}), the time to return the item ({@code retour 30 jours}, {@code 14 jours de retractation}) and its warranty.
	 */
	private static final Pattern NOT_A_DELAY_PATTERN = Pattern.compile("(?<!\\d)(?<!\\d[.,])(?:"
			+ "(?:[5-7]\\s?" + DAY + "(?:\\s?(?:/|sur)\\s?)?|24\\s?h?\\s?(?:/|sur)\\s?)"
			+ "7(?!\\d|[.,]\\d|\\s?(?:" + DAY + ")?\\s?(?:/|sur)\\s?7)(?:\\s?" + DAY + "(?![a-z]))?"
			+ "|24\\s?h?\\s?(?:/|sur)\\s?24(?:\\s?h)?+(?!\\s?[a-z\\d/])"
			+ "|\\d{1,2}\\s?h(?:\\d\\d)?\\s?(?:a|-|/)\\s?(?:1[3-9]|2[0-3])\\s?h(?:\\d\\d)?(?![a-z\\d]))"
			+ "|(?:retours?|echanges?|retractation|rembourses?)(?: (?:gratuits?|possibles?|sous|en|de))*+ " + AMOUNT + "\\s*" + UNIT
			+ "|" + AMOUNT + "\\s*" + UNIT + " de (?:retour|retractation|garantie)"
			+ "|garantie " + AMOUNT + "\\s*mois(?![a-z])");
	private static final Pattern PRE_ORDER_PATTERN = Pattern.compile("\\bpre[- ]?command");
	// Pre-compiled to avoid Pattern.compile() on every normalize() call
	private static final Pattern P_DIACRITICS = Pattern.compile("\\p{M}");
	// The slash of a range (24/48h) and the comma of a decimal (1,5 jour) are kept
	private static final Pattern P_PUNCTUATION = Pattern.compile("[()_;:]|(?<!\\d),|,(?!\\d)");
	private static final Pattern P_WHITESPACE  = Pattern.compile("[\\s\\h]+");

	/**
	 * Parses a raw shipping time. The unit is the one of the number: hours (rounded up to a day), days, weeks (7 days) or
	 * months (30 days). A range gives its upper bound. An unknown delay is better than a wrong one that looks right.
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

		tmp = NOT_A_DELAY_PATTERN.matcher(tmp).replaceAll(" ");

		Matcher unitRange = UNIT_RANGE_PATTERN.matcher(tmp);
		if (unitRange.find()) {
			int last = toDays(unitRange.group(3), unitRange.group(4));
			// Two full delays can come in any order: "5 jours / 24h en express"
			return unitRange.group(2) == null ? last : Math.max(toDays(unitRange.group(1), unitRange.group(2)), last);
		}
		Matcher openRange = OPEN_RANGE_PATTERN.matcher(tmp);
		if (openRange.find()) {
			String unit = openRange.group(2);
			return Math.max(toDays(openRange.group(1), unit), toDays(openRange.group(3), unit));
		}

		Matcher amountUnit = AMOUNT_UNIT_PATTERN.matcher(tmp);
		if (amountUnit.find()) {
			return toDays(amountUnit.group(1), amountUnit.group(2));
		}

		Matcher range = RANGE_PATTERN.matcher(tmp);
		if (range.find()) {
			return toDays(range.group(3), Objects.toString(range.group(1), "jours"));
		}
		Matcher distantUnit = DISTANT_UNIT_PATTERN.matcher(tmp);
		Matcher number = NUMBER_PATTERN.matcher(tmp);
		if (distantUnit.find() && number.find()) {
			return toDays(number.group(), distantUnit.group(1));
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

	private static int toDays(String amount, String unit) {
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
