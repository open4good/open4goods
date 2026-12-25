package org.open4goods.model.localization;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Edition of the site: a market and a language (ADR 0025). It is the only source of the language, the locale and the
 * market of a request.
 *
 * <p>Texts are read with {@link #localise(Map)}: an edition never shows a text of another language. A missing text is
 * returned as missing ({@code null}), and the caller treats the page as absent in this edition.</p>
 */
public enum Edition {

	/** France, in French: the default edition. */
	FR_FR("fr", Market.FR),

	/** Austria, in German. */
	DE_AT("de", Market.AT),

	/** Belgium, in French. */
	FR_BE("fr", Market.BE);

	/** Tag of the default edition, for annotation attributes. */
	public static final String DEFAULT_TAG = "fr-FR";

	/** Edition served when the request names none. */
	public static final Edition DEFAULT = FR_FR;

	/** Key of the language-neutral value of a localised map. The catalogue wrote it for the French site. */
	private static final String NEUTRAL_KEY = "default";

	private final String language;
	private final Market market;
	private final String tag;

	Edition(String language, Market market) {
		this.language = language;
		this.market = market;
		this.tag = language + "-" + market.name();
	}

	/** @return BCP 47 tag, the value of the {@code edition} parameter ({@code fr-FR}) */
	@JsonValue
	public String tag() {
		return tag;
	}

	/** @return ISO 639-1 language, the key of localised texts ({@code fr}) */
	public String language() {
		return language;
	}

	/** @return market whose offers and currency the edition shows */
	public Market market() {
		return market;
	}

	/** @return locale of the formats and texts of the edition */
	public Locale locale() {
		return Locale.forLanguageTag(tag);
	}

	/**
	 * Read a text or a configuration block of this edition.
	 *
	 * @param values values by language, may be {@code null}
	 * @param <T>    type of the value
	 * @return the value of the edition's language, or {@code null} when it has none. The French editions also read the
	 *         {@code default} key, whose values were written for the French site.
	 */
	public <T> T localise(Map<String, T> values) {
		return keys().stream().map(key -> values == null ? null : values.get(key)).filter(Objects::nonNull)
				.findFirst().orElse(null);
	}

	/**
	 * Read a text or a configuration block that depends on the market (ADR 0025, section 3): sales periods, legal
	 * mentions. Two editions of the same language never share it.
	 *
	 * @param values values by edition tag, may be {@code null}
	 * @param <T>    type of the value
	 * @return the value of the edition, or {@code null} when it has none. The default edition also reads the keys of
	 *         {@link #localise(Map)}, under which its values were written.
	 */
	public <T> T localiseForMarket(Map<String, T> values) {
		T value = values == null ? null : values.get(tag);
		return value == null && this == DEFAULT ? localise(values) : value;
	}

	/** @return keys of a localised map read by {@link #localise(Map)}, in order */
	public List<String> keys() {
		return isInCatalogueLanguage() ? List.of(language, NEUTRAL_KEY) : List.of(language);
	}

	/**
	 * For a rule on the language, such as a raw merchant text. A rule on French content (guides, blog) or on the French
	 * market tests the edition itself.
	 *
	 * @return whether the edition is in French, the language the merchants of the catalogue write in
	 */
	public boolean isInCatalogueLanguage() {
		return language.equals(DEFAULT.language);
	}

	/**
	 * Single rule for a missing edition.
	 *
	 * @param edition edition of the request, may be {@code null}
	 * @return the edition, {@link #DEFAULT} when {@code null}
	 */
	public static Edition orDefault(Edition edition) {
		return edition == null ? DEFAULT : edition;
	}

	/**
	 * @param tag BCP 47 tag, case-insensitive
	 * @return the edition with this tag, empty when none has it
	 */
	public static Optional<Edition> fromTag(String tag) {
		return Arrays.stream(values()).filter(edition -> edition.tag.equalsIgnoreCase(tag)).findFirst();
	}
}
