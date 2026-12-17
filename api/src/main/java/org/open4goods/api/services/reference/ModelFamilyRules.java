package org.open4goods.api.services.reference;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.api.services.reference.ModelFamilyRule.Extractor;

/**
 * Laptop brand rules of {@link ModelFamilyResolver}, one constant per brand, each usable alone. Patterns read
 * normalised texts: upper case, letters and digits, single spaces.
 *
 * <p>A key keeps the most specific code written ({@code FA608UP}, not {@code FA608U}): P0-12 links a registry token to
 * a product when the keys are {@link ModelFamilyResolver#compatible(String, String) compatible}, a code being a prefix
 * of the other followed by a letter, so {@code FA608UMI} and {@code FA608UP} stay apart, and {@code S410} and
 * {@code S4100VA}. Series keys are series, number, variant and generation ({@code ELITEBOOK 840 G6},
 * {@code THINKPAD X1 2IN1 GEN 9}), read through the screen size of the HP names ({@code 840 14 INCH G11}), and must be
 * equal. Token shapes: plans 14 (section 11), 16 and 17 of {@code docs/datasources/integration}.
 */
public final class ModelFamilyRules {

	private static final Set<String> NOT_ASUS_PREFIXES = Set.of("N", "U", "AC", "AX", "BE", "HD", "HX", "MT", "MX", "RX");

	/** Processor letters of ASUS TUF codes: AMD ({@code FA608UP}, {@code FA506NFR}, {@code FA608PP}, {@code FA507RM}). */
	private static final Set<String> TUF_AMD = Set.of("I", "N", "P", "Q", "R", "U", "W", "X");

	/** Intel ({@code FX608JMR}, {@code FX506HC}, {@code FX507ZC}, {@code FX507VV}, {@code FX506LH}, {@code FX505GT}). */
	private static final Set<String> TUF_INTEL = Set.of("G", "H", "J", "L", "V", "Z");

	private static final Set<String> NOT_LENOVO_PLATFORMS = Set.of("AMD", "IPS");

	/** Lenovo platform: processor family and generation ({@code IRL}, {@code AHP}, {@code QOY} for a Snapdragon). */
	private static final String LENOVO_PLATFORM = "([IAQ][A-Z0-9]{2})";

	/**
	 * Lenovo machine type, alone ({@code 21U2}, the ENERGY STAR {@code model_number}) or opening a product number
	 * ({@code 21U2002SFR}): {@code 20} or {@code 21} for a ThinkPad or a ThinkBook, {@code 82} or {@code 83} for an
	 * IdeaPad, then a letter among its two characters. Neither a size ({@code 20GB}) nor a Windows version
	 * ({@code 21H2}).
	 */
	private static final String LENOVO_MACHINE_TYPE = "\\b(?![0-9]{2}(?:GB|GO|TB|TO|HZ|CM|MM|MP|WH|H[12])\\b)"
			+ "((?:2[01]|8[23])(?:[A-Z][A-Z0-9]|[0-9][A-Z]))(?:[A-Z0-9]{6})?\\b";

	/** Letters, tier digit since 2026, size, year, variant digit: {@code MC16250}, {@code PR514260}, {@code D15261}. */
	private static final String DELL_CODE = "\\b[A-Z]{1,2}[0-9]?1[3-8]2[5-9][0-9]\\b";

	/** "2-in-1", "2in1": a variant of its own, written {@code 2IN1} in the key. */
	private static final String TWO_IN_ONE = "2 ?IN ?1";

	private static final Pattern TWO_IN_ONE_WRITTEN = Pattern.compile(TWO_IN_ONE);

	/**
	 * ASUS: letters, 3 or 4 digits not starting with 0, the processor letter and up to two letters more
	 * ({@code X1605VA}, {@code G815JMR}, {@code UX3407} when the title stops there). {@code TUF} reads {@code FA} before an
	 * AMD processor letter, {@code FX} before an Intel one, and gives no key without a known letter ({@code TUF607}). The
	 * first code of a text wins: configuration suffixes ({@code SH2056W}) follow it. Part numbers ({@code 90NB...}) are
	 * removed first; processor, graphics and radio names ({@code N100}, {@code RX7600S}, {@code AX201},
	 * {@code MT8183}, {@code ARC A370M}) are not codes.
	 */
	public static final ModelFamilyRule ASUS = new ModelFamilyRule("ASUS", List.of("ASUS", "ASUSTEK"),
			markers("VIVOBOOK|ZENBOOK|EXPERTBOOK|PROART|ROG|TUF"),
			Pattern.compile("\\b90N[A-Z][A-Z0-9]{4}(?: [A-Z0-9]{6})?\\b"),
			List.of(extractor("(?<!\\bARC |\\bRTX )\\b(TUF ?|[A-Z]{1,2})([1-9][0-9]{2,3})(?:([A-Z]{1,3})|\\b)", m -> {
				String prefix = m.group(1).strip();
				String letters = Objects.toString(m.group(3), "");
				if ("TUF".equals(prefix)) {
					String processor = letters.isEmpty() ? "" : letters.substring(0, 1);
					prefix = TUF_AMD.contains(processor) ? "FA" : TUF_INTEL.contains(processor) ? "FX" : null;
				}
				return prefix == null || NOT_ASUS_PREFIXES.contains(prefix) ? null : prefix + m.group(2) + letters;
			})), null);

	/**
	 * HP business lines: series, number, generation ({@code ELITEBOOK 8 G1I}, {@code PROBOOK 4 G1IR}) or a number of 3
	 * digits at least ({@code ELITEBOOK 8460P}); the screen size the names write before the generation since the G9 is
	 * skipped ({@code EliteBook 840 14 inch G11} gives {@code ELITEBOOK 840 G11}). A bare {@code 840 G3} is an EliteBook,
	 * not after {@code X360}: since the G9 the convertible is named "Elite x360 1040 G9", read {@code ELITEBOOK X360 1040 G9}.
	 * Consumer lines and all-in-ones give no key, but the first wave of the OMEN Transcend 14 (GOU-4326): the platform
	 * name {@code 14 FB} of "OMEN 14-fb0162nf" (configuration {@code fb0xxx}) and of the registry model number
	 * {@code 14t-fb}, read as a whole text. ENERGY STAR has one record for 14-fb (2024); the 2025 wave is
	 * {@code 14-ga}, so {@code 14-fb1xxx} gives no key, and no other consumer platform gives one. Regulatory model:
	 * {@code HSN-Q38C-4}.
	 */
	public static final ModelFamilyRule HP = new ModelFamilyRule("HP", List.of("HP", "HEWLETT PACKARD"),
			markers("ELITEBOOK|PROBOOK|ZBOOK"), null,
			List.of(extractor("\\b(ELITEBOOK|PROBOOK|ZBOOK|ELITE(?= X360\\b))((?: (?:X360|FURY|FIREFLY|STUDIO|POWER|DRAGONFLY|FOLIO))?)"
					+ " ([0-9]{1,4}[A-Z]?)(?:(?: [0-9]{2}(?: [0-9])?)? INCH)?(?: (G[0-9]{1,2}[A-Z]{0,2}))?\\b",
					m -> m.group(4) == null && m.group(3).length() < 3 ? null
							: join((m.group(1).equals("ELITE") ? "ELITEBOOK" : m.group(1)) + m.group(2), m.group(3), m.group(4))),
					extractor("(?<!\\bX360 )\\b(8[2-5][05]|10[34]0) (G[0-9]{1,2})\\b", m -> join("ELITEBOOK", m.group(1), m.group(2))),
					// OMEN Transcend 14, first wave only: "OMEN 14-fb0162nf" in a title, "14t-fb" alone in a registry
					extractor("\\bOMEN (?:TRANSCEND )?14 FB0[0-9]{3}[A-Z]{0,2}\\b", m -> "14 FB"),
					extractor("^14T? FB$", m -> "14 FB")),
			extractor("\\b(HSN|TPN) ([A-Z][0-9]{2,3}[A-Z]?)(?: ([0-9]{1,2}))?\\b",
					m -> join(m.group(1), m.group(2), m.group(3)).replace(' ', '-')));

	/**
	 * Dell: model code of the 2025-2026 ranges ({@code MC16250}, {@code P713265}) and its variant, before or after it
	 * ({@code PB14250 2IN1} for "Pro 14 Plus 2-in-1 PB14250"), else series and number without the size, then the variant
	 * ({@code LATITUDE 5430 CHROMEBOOK}, {@code LATITUDE 7310 2IN1}, {@code LATITUDE 5430 RUGGED}). The {@code E} of
	 * old Latitudes stays: {@code LATITUDE E7440} (2014) and {@code LATITUDE 7440} (2023) are two families, so a
	 * merchant who adds it to a later model ("Latitude E7310 2in1") gives a key that links to nothing rather than to the
	 * wrong family. A bare {@code E7440} is a Latitude. Regulatory model: {@code P192G}.
	 */
	public static final ModelFamilyRule DELL = new ModelFamilyRule("DELL", List.of("DELL"),
			markers("LATITUDE|PRECISION|VOSTRO|INSPIRON|XPS|ALIENWARE", DELL_CODE), null,
			List.of(extractor("(?:\\b(" + TWO_IN_ONE + ") )?(" + DELL_CODE + ")(?: (" + TWO_IN_ONE + ")\\b)?",
					m -> join(m.group(2), m.group(1) != null || m.group(3) != null ? "2IN1" : null)),
					extractor("\\b(LATITUDE|PRECISION|VOSTRO|INSPIRON|XPS)(?: 1[0-8])? (E?[0-9]{4})"
							+ "(?: (" + TWO_IN_ONE + "|CHROMEBOOK|RUGGED(?: EXTREME)?))?\\b",
							m -> join(m.group(1), m.group(2), twoInOne(m.group(3)))),
					extractor("\\bE[4-7][0-9]{3}\\b", m -> join("LATITUDE", m.group()))),
			extractor("\\bP([0-9]{2,3})([A-Z])(?:[0-9]{3})?\\b", m -> "P" + m.group(1) + m.group(2)));

	/**
	 * Lenovo: ThinkPad model, variant and generation ({@code THINKPAD E14 GEN 3}, {@code THINKPAD X1 2IN1 GEN 9},
	 * {@code THINKPAD X9 14 GEN 1}, "X1 Carbon 9th Gen"; a bare {@code X230} is a ThinkPad), ThinkBook
	 * and V series with generation and platform ({@code THINKBOOK 16 G8 IRL}, {@code V15 G4 IRU}, {@code THINKBOOK 16 G7 QOY};
	 * the plus of a ThinkBook stays, {@code THINKBOOK 14 G4PLUS IAP} for "ThinkBook 14 G4+ IAP"),
	 * consumer series with their platform code ({@code LOQ 15IRX10}). A ThinkPad code without generation followed by a
	 * platform it does not keep ("Lenovo P16v IAX") gives no key, rather than the key of no single model. The machine
	 * type ({@code 21U2}, {@code 21T9}) is read beside the key: ENERGY STAR certifies each of the ThinkPad E14 Gen 7.
	 */
	public static final ModelFamilyRule LENOVO = new ModelFamilyRule("LENOVO", List.of("LENOVO"),
			markers("THINKPAD|THINKBOOK|IDEAPAD|LEGION|LOQ|YOGA"), null,
			List.of(extractor("\\bTHINKPAD (X9 1[45]P?|[A-Z][0-9]{1,3}[A-Z]?)"
					+ "((?: (?:CARBON|YOGA|NANO|EXTREME|TITANIUM|FOLD|DETACHABLE|" + TWO_IN_ONE + "))?)"
					+ "(?: (?:GEN|G) ?([0-9]{1,2})| ([0-9]{1,2})(?:ST|ND|RD|TH) GEN)?(?: " + LENOVO_PLATFORM + ")?\\b",
					m -> thinkPad(m.group(1) + twoInOne(m.group(2)), m.group(3) != null ? m.group(3) : m.group(4), m.group(5))),
					extractor("\\b(THINKBOOK [0-9]{2}[A-Z]?(?:PLUS)?(?: YOGA| PLUS| FLIP| " + TWO_IN_ONE + ")?|V1[0-9]) (G[0-9]{1,2}(?:PLUS)?)(?: " + LENOVO_PLATFORM + ")?\\b",
							m -> join(twoInOne(m.group(1)), m.group(2), m.group(3) == null || NOT_LENOVO_PLATFORMS.contains(m.group(3)) ? null : m.group(3))),
					extractor("\\b(IDEAPAD|LEGION|YOGA|LOQ)((?: (?:SLIM|PRO|FLEX|GAMING|DUET|PLUS|" + TWO_IN_ONE + "|[0-9]I?)\\b){0,4})"
							+ " ([0-9]{2}[A-Z]{2,4}[0-9]{1,2}H?)\\b", m -> join(m.group(1) + twoInOne(m.group(2)), m.group(3))),
					extractor("\\b([TXLPE][0-9]{2,3}[A-Z]?)(?: (?:GEN|G) ?([0-9]{1,2}))?(?: " + LENOVO_PLATFORM + ")?\\b",
							m -> thinkPad(m.group(1), m.group(2), m.group(3)))),
			null, false, Pattern.compile(LENOVO_MACHINE_TYPE));

	/**
	 * MSI: model, series and platform of the former naming ({@code P65 CREATOR 9SD}), or series, size and platform
	 * ({@code CYBORG 15 B2R} for "Cyborg 15 B2RWFKG").
	 */
	public static final ModelFamilyRule MSI = new ModelFamilyRule("MSI", List.of("MSI", "MICRO STAR"),
			markers("CYBORG|KATANA|PRESTIGE|STEALTH|RAIDER"), null,
			List.of(extractor("\\b(?!W1[01]\\b)([A-Z]{1,2}[0-9]{2})((?: (?:CREATOR|STEALTH|RAIDER|LEOPARD|TITAN|THIN|PRESTIGE|SWORD|BRAVO|ALPHA))?)"
					+ " ([0-9]{1,2}[A-Z]{2,3})\\b", m -> join(m.group(1) + m.group(2), m.group(3))),
					extractor("\\b(CYBORG|KATANA|SWORD|PULSE|CROSSHAIR|VECTOR|RAIDER|STEALTH|TITAN|MODERN|PRESTIGE|SUMMIT|VENTURE|BRAVO|ALPHA)"
							+ "(?: ([0-9]{2}))? ([A-Z][0-9]{1,2}[A-Z])", m -> join(m.group(1), m.group(2), m.group(3)))),
			null);

	/** Thomson: the Neo model ({@code N17R5} for "N17R5-16BK512"). */
	public static final ModelFamilyRule THOMSON = new ModelFamilyRule("THOMSON", List.of("THOMSON"), null, null,
			List.of(extractor("\\bN[0-9]{2}[A-Z][0-9]{1,2}\\b", MatchResult::group)), null);

	/** Medion and its Erazer range: series, size and model ({@code BEAST 16 X1}). */
	public static final ModelFamilyRule MEDION = new ModelFamilyRule("MEDION", List.of("MEDION", "ERAZER"),
			markers("ERAZER|MEDION|AKOYA"), null,
			List.of(extractor("\\b(BEAST|DEFENDER|CRAWLER|SCOUT|MAJOR|DEPUTY|HUNTER)(?: ([0-9]{2}))? ([A-Z][0-9]{1,2})\\b",
					m -> join(m.group(1), m.group(2), m.group(3)))),
			null);

	/**
	 * Samsung Galaxy Book: the full code, market, series, size, variant, form, generation and edition letters
	 * ({@code NP764BJG}; {@code NP960XFH} is a Book3 Ultra, {@code NP960XFG} a Book3 Pro), the country suffix of a
	 * reference left out ({@code NP764BJG-KG1FR}). TCO lists the codes of a certificate in one value: listed. The file
	 * has no brand and its sales names start with {@code Galaxy}: the markers.
	 */
	public static final ModelFamilyRule SAMSUNG = new ModelFamilyRule("SAMSUNG", List.of("SAMSUNG"),
			markers("GALAXY BOOK[0-9]*|GALAXY[0-9]|GALAXY CHROMEBOOK"), null,
			List.of(extractor("\\bN[PT][0-9]{3}[A-Z]{3,4}\\b", MatchResult::group)), null, true);

	/**
	 * Acer: series code, model and its letters, generation and TCO edition ({@code TMP216 71 G3 TCO} for
	 * "TMP216-71-G3-TCO-58PE", {@code A14 52M} for "A14-52M-59SX"); the configuration suffix ({@code 58PE}) and the part
	 * number ({@code NX.JFVEF.00F}) give no key. A key of several words links an equal key only: {@code TMP614 51T},
	 * {@code TMP614 51} and {@code TMP614 55T} are three families. Graphics and processor names ({@code ARC B390 32 GO},
	 * {@code N100 16 GO}) are not codes. Regulatory model: {@code N24Q6}. TCO lists the models of a certificate in one
	 * value: listed.
	 */
	public static final ModelFamilyRule ACER = new ModelFamilyRule("ACER", List.of("ACER"),
			markers("TRAVELMATE|ASPIRE|SWIFT|PREDATOR|NITRO|EXTENSA|CONCEPTD"), null,
			List.of(extractor("(?<!\\bARC |\\bRTX |\\bGTX )\\b([A-Z]{1,3}[0-9]{2,3}) ([0-9]{2}[A-Z]{0,2})"
					+ "(?: (G[0-9]{1,2}))?(?: (TCO))?\\b(?! (?:GO|GB|TO|TB|GHZ|MHZ|HZ|W|WH|MAH|CM|MM|PO|POUCES|NITS|INCH)\\b)",
					m -> join(m.group(1), m.group(2), m.group(3), m.group(4)))),
			extractor("\\bN[0-9]{2}[A-Z][0-9]{1,2}\\b", MatchResult::group), true);

	/** All rules, in the order used to recognise the brand of a text. */
	public static final List<ModelFamilyRule> ALL = List.of(ASUS, HP, DELL, LENOVO, MSI, THOMSON, MEDION, SAMSUNG, ACER);

	private ModelFamilyRules() {
	}

	private static String thinkPad(String model, String generation, String platform) {
		if (generation == null && platform != null && !NOT_LENOVO_PLATFORMS.contains(platform)) {
			return null;
		}
		return join("THINKPAD", model, generation == null ? null : "GEN " + generation);
	}

	private static String twoInOne(String written) {
		return written == null ? null : TWO_IN_ONE_WRITTEN.matcher(written).replaceAll("2IN1");
	}

	private static String join(String... parts) {
		return Stream.of(parts).filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(" "));
	}

	private static Pattern markers(String series, String... codes) {
		return Pattern.compile(Stream.concat(Stream.of("\\b(?:" + series + ")\\b"), Stream.of(codes))
				.collect(Collectors.joining("|")));
	}

	private static Extractor extractor(String regex, Function<MatchResult, String> key) {
		return new Extractor(Pattern.compile(regex), key);
	}
}
