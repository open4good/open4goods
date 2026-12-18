package org.open4goods.commons.helper;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.product.ProductCondition;

/**
 * Classifies merchant-provided product condition labels into the internal
 * {@link ProductCondition} enum.
 * <p>
 * The vocabulary is deliberately wide: a label that is present but not understood makes the feed ingestion skip the
 * offer, so every usual spelling (French, English, German, Italian, Spanish, Dutch, schema.org) must be known.
 * </p>
 */
public class ProductConditionParser {

	/** Numeric values, which come from another feed column. */
	private static final Pattern NUMERIC_VALUE = Pattern.compile("\\d+(?:[., ]\\d+)*");

	/** Optional URL prefix of the schema.org availability-like values ({@code http://schema.org/NewCondition}). */
	private static final Pattern SCHEMA_PREFIX = Pattern.compile("^(?:HTTPS? )?(?:WWW )?(?:SCHEMA ORG )?");

	/** Full labels (normalized) of new items. */
	private static final Set<String> NEW_LABELS = Set.of("NEUF", "NEUFS", "NEUVE", "NEUVES", "NEW", "BRAND NEW",
			"NEW ITEM", "PRODUIT NEUF", "NOUVEAU", "PRODUIT NEW", "ETAT NEUF", "NEWCONDITION", "NEU", "NUEVO", "NUOVO",
			"NIEUW", "NEUWARE");

	/** Full labels (normalized) of used, refurbished or open-box items. */
	private static final Set<String> OCCASION_LABELS = Set.of("PRODUIT RECONDITIONNE", "RECONDITIONNE",
			"RECONDITIONNEE", "RECONDITIONNES", "RECONDITIONNEES", "DEPACKAGED", "USED", "OCCASION", "REFURBUSHED",
			"REFURBISHED", "REFURB", "RECONDITIONED", "VERY GOOD", "VERYGOOD", "VERY BON", "TRES BON", "TRES BON ETAT",
			"BON", "GOOD", "BON ETAT", "ETAT CORRECT", "CORRECT", "ACCEPTABLE", "FAIR", "EXCELLENT", "EXCELLENT ETAT",
			"COLLECTION", "SECOND HAND", "SECONDE MAIN", "PRE OWNED", "PREOWNED", "COMME NEUF", "REMIS A NEUF",
			"PARFAIT ETAT", "LIKE NEW", "OPEN BOX", "USEDCONDITION", "REFURBISHEDCONDITION", "DAMAGEDCONDITION",
			"GEBRAUCHT", "GENERALUBERHOLT", "B WARE", "USATO", "RICONDIZIONATO", "USADO", "REACONDICIONADO",
			"TWEEDEHANDS", "GEBRUIKT", "COME NUOVO", "COMO NUEVO", "WIE NEU", "RENEWED", "VERY GOOD CONDITION",
			"OCCASIONS", "SECONDE VIE");

	/** First words that make a composite label a used one ("Occasion - Bon etat"). */
	private static final Set<String> OCCASION_FIRST_WORDS = Set.of("OCCASION", "REFURBISHED", "REFURB", "RECONDITIONED",
			"USED");

	/** First words that make a composite label a new one ("Neuf sous blister"). */
	private static final Set<String> NEW_FIRST_WORDS = Set.of("NEUF", "NEUFS", "NEUVE", "NEUVES", "NEW", "NEUWARE");

	/** Whole-word occasion indicators of a composite label ("Neuf - reconditionne", "New (open box)"). */
	private static final Pattern OCCASION_INDICATOR = Pattern.compile("(?iu)(?<!\\p{L})(?:RECONDITIONNE\\p{L}*|REFURB\\p{L}*"
			+ "|RECONDITIONED|OCCASION|USED|USATO|USADO|GEBRAUCHT|OPEN BOX|DEBALLE\\p{L}*|DEFAUT\\p{L}*|B WARE|EXPOSITION"
			+ "|DEMO|SECONDE MAIN|SECOND HAND|PRE OWNED|PREOWNED|RICONDIZIONATO|REACONDICIONADO|TWEEDEHANDS"
			+ "|GENERALUBERHOLT)(?!\\p{L})");

	/** "Near new" phrases: used goods that contain the word "new" ("Comme neuf", "Like new", "Remis a neuf"). */
	private static final Pattern NEAR_NEW_PHRASE = Pattern.compile(
			"(?iu)(?<!\\p{L})(?:COMME NEUF|LIKE NEW|REMIS A NEUF|A NEUF|WIE NEU|COME NUOVO|COMO NUEVO)(?!\\p{L})");

	/** Same, plus "Etat neuf", which is genuinely new but is the other half of "Neuf ou etat neuf". */
	private static final Pattern NEAR_NEW_OR_STATE = Pattern.compile(
			"(?iu)(?<!\\p{L})(?:COMME NEUF|LIKE NEW|REMIS A NEUF|A NEUF|WIE NEU|COME NUOVO|COMO NUEVO|ETAT NEUF)(?!\\p{L})");

	/** Grade words that can be the used half of an alternative ("Neuf ou tres bon etat"). */
	private static final Pattern GRADE_WORD = Pattern.compile(
			"(?iu)(?<!\\p{L})(?:TRES BON|BON ETAT|ETAT CORRECT|PARFAIT ETAT|EXCELLENT|VERY GOOD|GOOD|CORRECT)(?!\\p{L})");

	/** "Without defect": the word DEFAUT does not then announce a used item. */
	private static final Pattern WITHOUT_DEFECT = Pattern.compile("(?iu)(?<!\\p{L})SANS DEFAUT\\p{L}*");

	/** Longest label (in words) in which a used indicator anywhere is trusted; longer text is not a condition. */
	private static final int MAX_INDICATOR_WORDS = 3;

	/** Words that say "new" in a composite label. */
	private static final Pattern NEW_WORD = Pattern.compile("(?iu)(?<!\\p{L})(?:NEUF|NEUFS|NEUVE|NEUVES|NEW|NEU|NUEVO|NUOVO|NIEUW|NEUWARE)(?!\\p{L})");

	/** Joins two alternatives: "Neuf ou occasion", "New or used", "Neuf/Occasion" (the French word "or" alone is gold). */
	private static final Pattern ALTERNATIVE_JOINER = Pattern.compile("(?iu)(?<!\\p{L})(?:OU|OR)(?!\\p{L})|/");

	/** Words that leave a "new" label uncertain ("New other (see details)"). */
	private static final Pattern UNCERTAIN_NEW = Pattern.compile("(?iu)(?<!\\p{L})(?:OTHER|AUTRE|SEE DETAILS)(?!\\p{L})");

	/** Leading "Etat", "Produit d'", "Article de" words, removed before reading the label. */
	private static final Pattern LABEL_PREFIX = Pattern.compile("^(?:ETAT|PRODUIT|ARTICLE)(?: D| DE)? (?=\\S)");

	/** Prefixes of used-grade labels ("Tres bon etat - Grade A", "Comme neuf Grade A"). */
	private static final Pattern USED_GRADE_LABEL = Pattern.compile(
			"^(?:COMME NEUF|TRES BON ETAT|TRES BON|BON ETAT|ETAT CORRECT|PARFAIT ETAT|EXCELLENT|CORRECT)(?: GRADE [A-Z0-9+]{1,3})?$");

	/** Known grade or state abbreviations: not a condition we understand, and not another column either. */
	private static final Set<String> GRADE_ABBREVIATIONS = Set.of("BE", "TB", "TBE", "HS", "LN", "OB");

	/** Values that are not a condition: another column, stock words, filler. */
	private static final Set<String> NON_CONDITION_VALUES = Set.of("NON", "NO", "FALSE", "N", "OUI", "YES", "TRUE", "Y",
			"EUR", "EURO", "NULL", "N A", "NA", "NC", "EN STOCK", "IN STOCK", "DISPONIBLE", "INDISPONIBLE", "RUPTURE",
			"RUPTURE DE STOCK", "OUT OF STOCK", "AVAILABLE", "SUR COMMANDE", "PREORDER", "UNKNOWN", "INCONNU",
			"NON SPECIFIE", "NON RENSEIGNE", "NONE", "AUCUN", "AUCUNE", "N C", "N D", "#N A", "NAN", "UNDEFINED",
			"VIDE", "NON COMMUNIQUE", "NON APPLICABLE", "SANS");

	/**
	 * How a raw merchant condition value is understood.
	 */
	public enum Kind {
		/** Empty value, or a value clearly from another column (number, yes/no, currency, stock...): no condition given. */
		ABSENT,
		/** A known condition label. */
		RECOGNISED,
		/** A genuine label that is not a known condition (grade "A", exotic wording...). */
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
		String raw = normalize(val);
		// Alternatives and uncertain "new" are decided before anything else ("Neuf/Occasion", "New other")
		// "Comme neuf" and friends are used goods: they do not count as the word "new"
		String unmasked = NEAR_NEW_PHRASE.matcher(raw).replaceAll(" ");
		if (NEW_WORD.matcher(unmasked).find()
				&& ((ALTERNATIVE_JOINER.matcher(raw).find() && (OCCASION_INDICATOR.matcher(unmasked).find()
						|| NEAR_NEW_OR_STATE.matcher(raw).find() || GRADE_WORD.matcher(unmasked).find()))
						|| UNCERTAIN_NEW.matcher(raw).find())) {
			return new Classification(Kind.UNKNOWN, null, raw.replace('/', ' ').replaceAll("\\s+", " ").trim());
		}
		String label = SCHEMA_PREFIX.matcher(raw.replace('/', ' ').replaceAll("\\s+", " ").trim()).replaceFirst("");
		label = LABEL_PREFIX.matcher(label).replaceFirst("");
		// Explicit full labels have priority over the first-word rule ("COMME NEUF" is used)
		if (OCCASION_LABELS.contains(label)) {
			return recognised(ProductCondition.OCCASION, label);
		}
		if (NEW_LABELS.contains(label)) {
			return recognised(ProductCondition.NEW, label);
		}
		if (USED_GRADE_LABEL.matcher(label).matches()) {
			return recognised(ProductCondition.OCCASION, label);
		}
		if (GRADE_ABBREVIATIONS.contains(label)) {
			return new Classification(Kind.UNKNOWN, null, label);
		}
		if (isNonConditionValue(label)) {
			return new Classification(Kind.ABSENT, null, label);
		}
		String[] words = label.split(" ");
		String first = words[0];
		if (OCCASION_FIRST_WORDS.contains(first) || first.startsWith("RECONDITIONNE")
				|| (words.length > 1 && Set.of("SECONDE MAIN", "SECOND HAND", "PRE OWNED").contains(first + " " + words[1]))) {
			return recognised(ProductCondition.OCCASION, label);
		}
		if (label.startsWith("COMME NEUF ") || label.startsWith("LIKE NEW ") || label.startsWith("REMIS A NEUF ")
				|| label.startsWith("WIE NEU ") || label.startsWith("COME NUOVO ") || label.startsWith("COMO NUEVO ")) {
			return recognised(ProductCondition.OCCASION, label);
		}
		// A used indicator in a short label makes it used ("Neuf - reconditionne", "Certified Refurbished"); a longer
		// text is a shifted row or a description, not a condition
		if (OCCASION_INDICATOR.matcher(WITHOUT_DEFECT.matcher(label).replaceAll(" ")).find()) {
			return words.length <= MAX_INDICATOR_WORDS ? recognised(ProductCondition.OCCASION, label)
					: new Classification(Kind.UNKNOWN, null, label);
		}
		if (NEW_FIRST_WORDS.contains(first)) {
			// "Neuf - Comme neuf", "New (like new)", "Neuf tres bon etat": contradictory, never a reliable "new"
			if (NEAR_NEW_PHRASE.matcher(label).find() || GRADE_WORD.matcher(label).find()) {
				return new Classification(Kind.UNKNOWN, null, label);
			}
			return recognised(ProductCondition.NEW, label);
		}
		return new Classification(Kind.UNKNOWN, null, label);
	}

	private static Classification recognised(ProductCondition condition, String label) {
		return new Classification(Kind.RECOGNISED, condition, label);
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
				.replace(':', ' ')
				.replace(',', ' ').replace(';', ' ').replace('"', ' ').replace('\'', ' ').replace('\u2019', ' ')
				.replace('(', ' ').replace(')', ' ').replace('!', ' ')
				.replace(".", " ")
				.toUpperCase(Locale.ROOT);
		return normalized.replaceAll("\\s+", " ").trim();
	}

	/**
	 * Detects values that often arrive in the condition field but are clearly from another feed column: numbers,
	 * yes/no, currencies, stock words, filler, anything without a letter or digit, and two-letter codes (country,
	 * state). One-letter grades ("A", "B") are not in this set.
	 *
	 * @param value normalized condition candidate
	 * @return {@code true} when the value is not a condition
	 */
	private static boolean isNonConditionValue(String value) {
		if (value.isEmpty() || NON_CONDITION_VALUES.contains(value) || NUMERIC_VALUE.matcher(value).matches()) {
			return true;
		}
		if (value.chars().noneMatch(Character::isLetterOrDigit)) {
			return true;
		}
		return value.length() == 2 && Character.isLetter(value.charAt(0)) && Character.isLetter(value.charAt(1));
	}
}
