package org.open4goods.commons.helper;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.product.ProductCondition;
import org.slf4j.Logger;

import ch.qos.logback.classic.Level;

/**
 * Parses merchant-provided product condition labels into the internal
 * {@link ProductCondition} enum.
 */
public class ProductConditionParser {

	private static final Logger logger = GenericFileLogger.initLogger("product-condition-parser", Level.INFO, "/opt/open4goods/logs/");

	/** Numeric values, which come from another feed column. */
	private static final Pattern NUMERIC_VALUE = Pattern.compile("\\d+(?:[., ]\\d+)*");

	/**
	 * Parses a raw merchant condition.
	 *
	 * @param val raw condition label
	 * @return parsed product condition
	 * @throws InvalidParameterException when the value is empty or unknown
	 */
	public static ProductCondition parse(String val) throws InvalidParameterException {

		if (StringUtils.isEmpty(val)) {
			throw new InvalidParameterException("Cannot evaluate null or empty ProductCondition");
		}
		Classification classification = classify(val);
		if (classification.kind() == Kind.RECOGNISED) {
			return classification.condition();
		}
		if (classification.kind() == Kind.UNKNOWN) {
			logger.warn("Unknown ProductCondition value : {}", classification.label());
		} else {
			logger.debug("Ignoring non-condition ProductCondition value : {}", classification.label());
		}
		throw new InvalidParameterException("Cannot parse ProductCondition value : " + classification.label());
	}

	/**
	 * How a raw merchant condition value is understood.
	 */
	public enum Kind {
		/** Empty value, or a value clearly from another column (number, yes/no, currency...): no condition given. */
		ABSENT,
		/** A known condition label. */
		RECOGNISED,
		/** A genuine label that is not a known condition (GEBRAUCHT, LIKE NEW, grade "A"...). */
		UNKNOWN
	}

	/**
	 * Result of {@link #classify(String)}.
	 *
	 * @param kind how the value is understood
	 * @param condition the parsed condition, only for {@link Kind#RECOGNISED}
	 * @param label the normalized label ({@code ""} when absent)
	 */
	public record Classification(Kind kind, ProductCondition condition, String label) {
	}

	/**
	 * Classifies a raw merchant condition without raising or logging, for the per-line feed ingestion.
	 *
	 * @param val raw condition label, may be {@code null}
	 * @return the classification of the value
	 */
	public static Classification classify(String val) {
		if (StringUtils.isBlank(val)) {
			return new Classification(Kind.ABSENT, null, "");
		}
		String label = normalize(val);
		ProductCondition condition = switch (label) {
			case "NEUF", "NEW", "PRODUIT NEUF", "NOUVEAU", "PRODUIT NEW", "HTTP SCHEMA ORG NEWCONDITION",
					"ETAT NEUF" -> ProductCondition.NEW;
			case "PRODUIT RECONDITIONNE", "RECONDITIONNE", "DEPACKAGED", "USED", "OCCASION", "REFURBUSHED",
					"REFURBISHED", "VERY GOOD", "VERYGOOD", "VERY BON", "TRES BON", "TRES BON ETAT", "BON",
					"GOOD", "BON ETAT", "ETAT CORRECT", "CORRECT", "ACCEPTABLE", "FAIR", "EXCELLENT",
					"EXCELLENT ETAT", "COLLECTION", "SECOND HAND", "PRE OWNED", "PREOWNED",
					"COMME NEUF" -> ProductCondition.OCCASION;
			default -> null;
		};
		if (condition != null) {
			return new Classification(Kind.RECOGNISED, condition, label);
		}
		if (label.isEmpty() || isKnownNonConditionValue(label)) {
			return new Classification(Kind.ABSENT, null, label);
		}
		return new Classification(Kind.UNKNOWN, null, label);
	}

	/**
	 * Normalizes separators, accents and marketplace enum spellings.
	 *
	 * @param value raw condition label
	 * @return normalized uppercase value
	 */
	private static String normalize(String value) {
		String normalized = Normalizer.normalize(value.trim(), Normalizer.Form.NFKD)
				.replaceAll("\\p{M}", "")
				.replace('_', ' ')
				.replace('-', ' ')
				.replace('/', ' ')
				.replace(':', ' ')
				.replace(".", " ")
				.toUpperCase(Locale.ROOT);
		return normalized.replaceAll("\\s+", " ").trim();
	}

	/**
	 * Detects values that often arrive in the condition field but are clearly from
	 * another feed column.
	 *
	 * @param value normalized condition candidate
	 * @return {@code true} when the value should not be logged as an unknown label
	 */
	private static boolean isKnownNonConditionValue(String value) {
		return NUMERIC_VALUE.matcher(value).matches() || switch (value) {
			case "NON", "NO", "FALSE", "N", "OUI", "YES", "TRUE", "Y", "EUR", "EURO", "NULL", "N A", "NA", "NC" -> true;
			default -> false;
		};
	}
}
