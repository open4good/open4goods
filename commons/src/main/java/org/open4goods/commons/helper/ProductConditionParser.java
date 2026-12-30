package org.open4goods.commons.helper;

import java.text.Normalizer;
import java.util.List;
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
 * <p>
 * Used goods are split in two (GOU-4580): a label that says the item is refurbished ("Reconditionne", "Refurbished",
 * "Remis a neuf"...) gives {@link ProductCondition#REFURBISHED}, every other used label (used, grades, "comme neuf",
 * open box, exhibition model, "seconde vie") gives {@link ProductCondition#OCCASION}. The more precise word wins in a
 * composite label ("Occasion reconditionnee", "Neuf - reconditionne"); an alternative that does not choose ("Occasion
 * / Reconditionne") stays {@link ProductCondition#OCCASION}.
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
			"NIEUW", "NEUWARE", "BRANDNEU", "FABRIKNEU", "NAGELNEU", "NEUES PRODUKT", "NEUER ARTIKEL", "NEU OVP", "NEU IN OVP",
			"NEU MIT OVP", "NEU ORIGINALVERPACKT");

	/** Full labels (normalized) of used, refurbished or open-box items. */
	private static final Set<String> OCCASION_LABELS = Set.of("PRODUIT RECONDITIONNE", "RECONDITIONNE",
			"RECONDITIONNEE", "RECONDITIONNES", "RECONDITIONNEES", "DEPACKAGED", "USED", "OCCASION", "REFURBUSHED",
			"REFURBISHED", "REFURB", "RECONDITIONED", "VERY GOOD", "VERYGOOD", "VERY BON", "TRES BON", "TRES BON ETAT",
			"BON", "GOOD", "BON ETAT", "ETAT CORRECT", "CORRECT", "ACCEPTABLE", "FAIR", "EXCELLENT", "EXCELLENT ETAT",
			"COLLECTION", "SECOND HAND", "SECONDE MAIN", "PRE OWNED", "PREOWNED", "COMME NEUF", "REMIS A NEUF",
			"PARFAIT ETAT", "LIKE NEW", "OPEN BOX", "USEDCONDITION", "REFURBISHEDCONDITION", "DAMAGEDCONDITION",
			"GEBRAUCHT", "GENERALUBERHOLT", "B WARE", "USATO", "RICONDIZIONATO", "USADO", "REACONDICIONADO",
			"TWEEDEHANDS", "GEBRUIKT", "COME NUOVO", "COMO NUEVO", "WIE NEU", "RENEWED", "VERY GOOD CONDITION",
			"OCCASIONS", "SECONDE VIE", "NEUWERTIG", "AUS ZWEITER HAND", "ZWEITE HAND");

	/** First words that make a composite label a used one ("Occasion - Bon etat"). */
	private static final Set<String> OCCASION_FIRST_WORDS = Set.of("OCCASION", "REFURBISHED", "REFURB", "RECONDITIONED",
			"USED", "GEBRAUCHT", "GEBRAUCHTE", "GEBRAUCHTER", "GEBRAUCHTES", "GEBRAUCHTWARE", "GEBRAUCHTGERAT");

	/** First words that make a composite label a new one ("Neuf sous blister"). */
	private static final Set<String> NEW_FIRST_WORDS = Set.of("NEUF", "NEUFS", "NEUVE", "NEUVES", "NEW", "NEUWARE");

	/** Whole-word occasion indicators of a composite label ("Neuf - reconditionne", "New (open box)"). */
	private static final Pattern OCCASION_INDICATOR = Pattern.compile("(?iu)(?<!\\p{L})(?:RECONDITIONNE\\p{L}*|REFURB\\p{L}*"
			+ "|RECONDITIONED|OCCASION|USED|USATO|USADO|GEBRAUCHT\\p{L}*|OPEN BOX|DEBALLE\\p{L}*|DEFAUT\\p{L}*|B WARE|EXPOSITION"
			+ "|DEMO|SECONDE MAIN|SECOND HAND|PRE OWNED|PREOWNED|RICONDIZIONATO|REACONDICIONADO|TWEEDEHANDS"
			+ "|GENERALUE?BERHOLT\\p{L}*|(?:WIEDER)?AUFBEREITET\\p{L}*|AUSSTELLUNGSSTUCK|VORFUHR(?:GERAT|WARE))(?!\\p{L})");

	/** Words before a refurbished indicator that deny it ("Occasion non reconditionnee"). */
	private static final String NEGATIONS = "NON|PAS|NI|JAMAIS|SANS|NOT|NEVER|NICHT";

	/**
	 * Words that make a used label a refurbished one. The adjective only: "Reconditionnement" is not a condition. Only
	 * read on a label already known as used, so it never changes what is new, absent or unknown.
	 */
	private static final Pattern REFURBISHED_LABEL = Pattern.compile("(?<!\\p{L})(?<!\\b(?:" + NEGATIONS + ") )"
			+ "(?:RECONDITIONNE(?:E|S|ES)?|REFURB|REFURBED|REFURBISHED|REFURBUSHED|REFURBISHEDCONDITION|RECONDITIONED|RENEWED"
			+ "|REMIS A NEUF|GENERALUE?BERHOLT(?:E[RNSM]?)?|(?:WIEDER)?AUFBEREITET(?:E[RNSM]?)?|RICONDIZIONATO|REACONDICIONADO)(?!\\p{L})");

	/** Words for used goods that are not refurbished, the other half of "Occasion / Reconditionne". */
	private static final Pattern SECOND_HAND_WORD = Pattern.compile("(?<!\\p{L})(?:OCCASIONS?|USED|SECONDE MAIN|SECOND HAND"
			+ "|PRE OWNED|PREOWNED|GEBRAUCHT(?:E[RNSM]?)?|USATO|USADO|TWEEDEHANDS|GEBRUIKT)(?!\\p{L})");

	/** Before a refurbished indicator in a name: neither denied, nor a noun ("le guide du ..."), nor "neuf ou ...". */
	private static final String NAME_INDICATOR_START = "(?<!\\p{L})(?<!\\b(?:" + NEGATIONS + "|DU|LE|AU|OU|ODER) )"
			+ "(?<!(?<!\\b(?:COMME|QUASI|LIKE|WIE|BATTERIE|BATTERY) )\\b(?:NEUFS?|NEUVES?|NEW|NEU) ?(?:/|ET|OR|AND|UND) ?)";

	/** After a refurbished indicator in a name: the end of the word, and no "... ou neuf". */
	private static final String NAME_INDICATOR_END =
			"(?!\\p{L})(?! ?(?:/|OU|ET|OR|AND|ODER|UND) ?(?:NEUF|NEUVE|NEW|NEU)S?(?!\\p{L}))";

	/**
	 * Refurbished indicator in an offer name, where the words around are free text: whole adjective only (neither
	 * "reconditionneur" nor "reconditionnement"), not denied ("non reconditionne"), not a noun ("le guide du
	 * reconditionne") nor an open choice with new ("neuf ou reconditionne", "reconditionne / neuf"). Merchants also
	 * write "reconditione" and "recondit."; "recondit..." is a cut word, maybe "reconditionnement". "Renewed" and
	 * "reconditioned" also are plain words of English titles: they only count between brackets, as Amazon writes them
	 * ("(Renewed)").
	 */
	private static final Pattern REFURBISHED_NAME = Pattern.compile(NAME_INDICATOR_START
			+ "(?:RECONDITIONN?E(?:E|S|ES)?|RECONDIT\\.(?!\\.)|REFURBISHED|GENERALUE?BERHOLT(?:E[RNSM]?)?"
			+ "|RICONDIZIONAT[OAIE]|REACONDICIONAD[OA]S?)" + NAME_INDICATOR_END
			+ "|[(\\[] ?(?:RENEWED(?: PREMIUM)?|RECONDITIONED) ?[)\\]]");

	/**
	 * "Remis a neuf" in an offer name, only read with {@link #PHONE_OR_COMPUTER}. "Remise a neuf" is the noun, not the
	 * adjective, at the start of a name or after an article or "de" ("Service de remise a neuf").
	 */
	private static final Pattern RESTORED_NAME = Pattern.compile(NAME_INDICATOR_START
			+ "(?:REMIS|(?<!^|\\b(?:DE|LA|UNE|POUR|SERVICE) )REMISES?) A NEUF" + NAME_INDICATOR_END);

	/** Reborn, a brand of refurbished phones, but also of dolls and books: only read with {@link #REBORN_PHONE}. */
	private static final Pattern REBORN_NAME = Pattern.compile(NAME_INDICATOR_START + "REBORN" + NAME_INDICATOR_END);

	/**
	 * Fragments of a normalized offer name, one of which is in every match of {@link #REFURBISHED_NAME},
	 * {@link #RESTORED_NAME} and {@link #REBORN_NAME}: a name with none of them skips these slow expressions (GOU-5664).
	 * A new indicator in one of the three expressions must also be covered here, or it never matches.
	 */
	private static final List<String> NAME_INDICATOR_FRAGMENTS = List.of("RECONDIT", "REFURBISHED", "BERHOLT",
			"RICONDIZIONAT", "REACONDICIONAD", "RENEWED", "A NEUF", "REBORN");

	/** Phone words. "Galaxy" needs its model: alone, it is also a word of book titles. */
	private static final String PHONE_WORDS = "SMARTPHONES?|IPHONES?|GALAXY (?:NOTE|TAB|BOOK|FOLD|FLIP|XCOVER|Z|[ASMFJ] ?\\d+)";

	/** Words that tell a phone or a computer. "SIM" needs its count or size ("sim racing"). */
	private static final Pattern PHONE_OR_COMPUTER = Pattern.compile("(?<!\\p{L})(?:" + PHONE_WORDS
			+ "|TELEPHONES?|XPERIA|(?:\\d|SIMPLE|DOUBLE|DUAL|NANO|MICRO|E) ?SIM|PC PORTABLES?|ORDINATEURS?|LAPTOP|MACBOOK"
			+ "|IMAC|CHROMEBOOK|THINKPAD)(?!\\p{L})");

	/** Words that tell a phone, or a Reborn reference: model, storage, colour ("IP1164W", "B-IP13MINI128B"). */
	private static final Pattern REBORN_PHONE = Pattern.compile("(?<!\\p{L})(?:" + PHONE_WORDS
			+ "|IP(?:SE(?:20\\d\\d|\\d)?|X[SR]?|\\d{1,2})(?:MINI|PLUS|PRO|MAX)*(?:32|64|128|256|512)[A-Z]{1,4})(?!\\p{L})");

	/**
	 * Names that quote a phone but sell something else: accessory, care product, toy, book, anything "pour iPhone". An
	 * accessory given with the phone ("+ coque", "avec chargeur") does not count.
	 */
	private static final Pattern NOT_A_DEVICE = Pattern.compile("(?<!\\p{L})(?:POUR (?:VOTRE |TOUS )?(?:" + PHONE_WORDS
			+ "|TELEPHONES?|XPERIA|PC|ORDINATEURS?|MACBOOK)"
			+ "|(?<!\\b(?:AVEC|ET) |\\+ ?)(?:COQUES?|ETUIS?|HOUSSES?|CASE|COVER|FILM|VERRE|PROTECTION|PROTECTEUR|SUPPORT"
			+ "|STICKERS?|CABLES?|CHARGEURS?|ADAPTATEURS?|CASQUE|ECOUTEURS|STYLETS?|KIT|POLISH|NETTOYANT|POUPEES?|DOLL|BEBE"
			+ "|JOUET|LIVRE|GUIDE|MANGA|BROCHE)|^(?:BATTERIE|ECRAN))(?!\\p{L})");

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

	/** Spaces, hyphens and underscores, all read as one space in an offer name. */
	private static final Pattern NAME_SEPARATORS = Pattern.compile("[\\s\\p{Z}\\p{Pd}_]+");

	/** "Near new" phrases: used goods that contain the word "new" ("Comme neuf", "Like new", "Remis a neuf"). */
	private static final Pattern NEAR_NEW_PHRASE = Pattern.compile(
			"(?iu)(?<!\\p{L})(?:COMME NEUF|LIKE NEW|REMIS A NEUF|A NEUF|WIE NEU|NEUWERTIG|COME NUOVO|COMO NUEVO)(?!\\p{L})");

	/** Same, plus "Etat neuf", which is genuinely new but is the other half of "Neuf ou etat neuf". */
	private static final Pattern NEAR_NEW_OR_STATE = Pattern.compile(
			"(?iu)(?<!\\p{L})(?:COMME NEUF|LIKE NEW|REMIS A NEUF|A NEUF|WIE NEU|NEUWERTIG|COME NUOVO|COMO NUEVO|ETAT NEUF)(?!\\p{L})");

	/** Grade words that can be the used half of an alternative ("Neuf ou tres bon etat"). */
	private static final Pattern GRADE_WORD = Pattern.compile(
			"(?iu)(?<!\\p{L})(?:TRES BON|BON ETAT|ETAT CORRECT|PARFAIT ETAT|EXCELLENT|VERY GOOD|GOOD|CORRECT|SEHR GUT|GUT|GUTER ZUSTAND|AKZEPTABEL)(?!\\p{L})");

	/** "Without defect": the word DEFAUT does not then announce a used item. */
	private static final Pattern WITHOUT_DEFECT = Pattern.compile("(?iu)(?<!\\p{L})SANS DEFAUT\\p{L}*");

	/** Longest label (in words) in which a used indicator anywhere is trusted; longer text is not a condition. */
	private static final int MAX_INDICATOR_WORDS = 3;

	/** Words that say "new" in a composite label. */
	private static final Pattern NEW_WORD = Pattern.compile("(?iu)(?<!\\p{L})(?:NEUF|NEUFS|NEUVE|NEUVES|NEW|NEU|NUEVO|NUOVO|NIEUW|NEUWARE)(?!\\p{L})");

	/** Joins two alternatives: "Neuf ou occasion", "New or used", "Neu oder gebraucht", "Neuf/Occasion" (the French word "or" alone is gold). */
	private static final Pattern ALTERNATIVE_JOINER = Pattern.compile("(?iu)(?<!\\p{L})(?:OU|OR|ODER)(?!\\p{L})|/");

	/** Words that leave a "new" label uncertain ("New other (see details)"). */
	private static final Pattern UNCERTAIN_NEW = Pattern.compile("(?iu)(?<!\\p{L})(?:OTHER|AUTRE|SEE DETAILS)(?!\\p{L})");

	/** Leading "Etat", "Produit d'", "Article de", "Zustand" words, removed before reading the label. */
	private static final Pattern LABEL_PREFIX = Pattern.compile("^(?:ETAT|PRODUIT|ARTICLE|ZUSTAND)(?: D| DE)? (?=\\S)");

	/** Prefixes of used-grade labels ("Tres bon etat - Grade A", "Comme neuf Grade A"). */
	private static final Pattern USED_GRADE_LABEL = Pattern.compile(
			"^(?:COMME NEUF|TRES BON ETAT|TRES BON|BON ETAT|ETAT CORRECT|PARFAIT ETAT|EXCELLENT|CORRECT"
			+ "|NEUWERTIG|WIE NEU|SEHR GUT|SEHR GUTER ZUSTAND|GUT|GUTER ZUSTAND|AKZEPTABEL)(?: GRADE [A-Z0-9+]{1,3})?$");

	/** Known grade or state abbreviations: not a condition we understand, and not another column either. */
	private static final Set<String> GRADE_ABBREVIATIONS = Set.of("BE", "TB", "TBE", "HS", "LN", "OB");

	/** Values that are not a condition: another column, stock words, filler. */
	private static final Set<String> NON_CONDITION_VALUES = Set.of("NON", "NO", "FALSE", "N", "OUI", "YES", "TRUE", "Y",
			"EUR", "EURO", "NULL", "N A", "NA", "NC", "EN STOCK", "IN STOCK", "DISPONIBLE", "INDISPONIBLE", "RUPTURE",
			"RUPTURE DE STOCK", "OUT OF STOCK", "AVAILABLE", "SUR COMMANDE", "PREORDER", "UNKNOWN", "INCONNU",
			"NON SPECIFIE", "NON RENSEIGNE", "NONE", "AUCUN", "AUCUNE", "N C", "N D", "#N A", "NAN", "UNDEFINED",
			"VIDE", "NON COMMUNIQUE", "NON APPLICABLE", "SANS", "NEIN", "AUF LAGER", "LIEFERBAR", "SOFORT LIEFERBAR",
			"NICHT LIEFERBAR", "VERFUGBAR", "SOFORT VERFUGBAR", "NICHT VERFUGBAR", "AUSVERKAUFT", "UNBEKANNT", "KEINE ANGABE",
			"K A");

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
			return used(raw, label);
		}
		if (NEW_LABELS.contains(label)) {
			return recognised(ProductCondition.NEW, label);
		}
		if (USED_GRADE_LABEL.matcher(label).matches()) {
			return used(raw, label);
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
			return used(raw, label);
		}
		if (label.startsWith("COMME NEUF ") || label.startsWith("LIKE NEW ") || label.startsWith("REMIS A NEUF ")
				|| label.startsWith("WIE NEU ") || label.startsWith("COME NUOVO ") || label.startsWith("COMO NUEVO ")) {
			return used(raw, label);
		}
		// A used indicator in a short label makes it used ("Neuf - reconditionne", "Certified Refurbished"); a longer
		// text is a shifted row or a description, not a condition
		if (OCCASION_INDICATOR.matcher(WITHOUT_DEFECT.matcher(label).replaceAll(" ")).find()) {
			return words.length <= MAX_INDICATOR_WORDS ? used(raw, label)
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

	/**
	 * Tells whether an offer name announces a refurbished item ("TV TCL 65P635 165 cm Reconditionne"), for the offers
	 * of a feed that gives no condition (GOU-4580). Strict on purpose: a missed name keeps the datasource default, a
	 * wrong match would show a new item as second-hand. "Comme neuf" and "occasion" say nothing here.
	 * <p>
	 * Two indicators need a second word of the name (GOU-5200), and are ignored on an accessory, a care product, a toy
	 * or a book: "remis a neuf", also said of headlights or leather, needs a phone or a computer; "Reborn", a brand of
	 * refurbished phones but also dolls and books, needs a phone word or a Reborn reference ("IP1164W"). A denial or an
	 * open choice with new ("non remis a neuf", "neuf ou reconditionne") cancels every indicator.
	 * </p>
	 *
	 * @param name offer name as given by the merchant, may be {@code null}
	 * @return {@code true} when the name says the item is refurbished
	 */
	public static boolean announcesRefurbished(String name) {
		if (StringUtils.isBlank(name)) {
			return false;
		}
		String plain = DIACRITICS.matcher(Normalizer.normalize(name, Normalizer.Form.NFKD)).replaceAll("")
				.toUpperCase(Locale.ROOT);
		String text = NAME_SEPARATORS.matcher(plain).replaceAll(" ").trim();
		if (NAME_INDICATOR_FRAGMENTS.stream().noneMatch(text::contains)) {
			return false;
		}
		if (REFURBISHED_NAME.matcher(text).find()) {
			return true;
		}
		boolean device = RESTORED_NAME.matcher(text).find() && PHONE_OR_COMPUTER.matcher(text).find()
				|| REBORN_NAME.matcher(text).find() && REBORN_PHONE.matcher(text).find();
		return device && !NOT_A_DEVICE.matcher(text).find();
	}

	/**
	 * Classifies a label known as used: refurbished when it says so, second-hand otherwise.
	 *
	 * @param raw normalized value, its slashes kept
	 * @param label normalized label
	 * @return the recognised condition
	 */
	private static Classification used(String raw, String label) {
		boolean undecided = ALTERNATIVE_JOINER.matcher(raw).find() && SECOND_HAND_WORD.matcher(label).find();
		return recognised(!undecided && REFURBISHED_LABEL.matcher(label).find() ? ProductCondition.REFURBISHED
				: ProductCondition.OCCASION, label);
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
