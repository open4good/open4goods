package org.open4goods.ui.services;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * What a visitor sees on a product page, one digest per {@link Group}: two fingerprints that differ in a group mean
 * a visible change of that group (GOU-5590).
 *
 * <p>Only what the page shows counts: the price, the number of offers, the technical dates, the order of the lists,
 * the raw value of the impact score and the attributes the page hides do not. The factual summary of the page is not
 * a group of its own: it is written from the score, the attributes (both groups) and the vertical's median price,
 * which does not count.</p>
 *
 * @param digests one digest per group, in the order of {@link Group#values()}; {@code null} for a group whose digest
 *                is unknown (state of an older {@link #VERSION}), which never counts as a change
 */
record ProductPageFingerprint(String[] digests) {

	/**
	 * Version of the definition of the fingerprint. Raise it when a group reads other fields: the state written under
	 * another version keeps its dates and gets its digests recomputed.
	 */
	static final int VERSION = 1;

	/** The groups of a product page whose change dates the page. */
	enum Group {
		/** The title of the page, {@code names.pageTitle} of the edition (the brand and model without one). */
		TITLE,
		/** The indexed attributes the page shows, by key, not excluded by the vertical. */
		ATTRIBUTES,
		/** The texts of the data sources, shown in the catalogue language only. */
		TEXT,
		/** The main image. */
		IMAGE,
		/** The impact score as the page shows it: on 20, rounded to one decimal, absent when not current. */
		RATING,
		/** Whether the product has an active offer on the market of the edition. */
		OFFER;

		/** @return the name written in the stats log */
		String label() {
			return name().toLowerCase();
		}
	}

	private static final HexFormat HEX = HexFormat.of();

	private static final int GROUP_COUNT = Group.values().length;

	/** Hexadecimal characters of a digest. */
	private static final int DIGEST_LENGTH = 16;

	/** Follows each part of a group in its digest, a byte absent from the product texts (unit separator). */
	private static final byte SEPARATOR = 0x1f;

	ProductPageFingerprint {
		if (digests.length != GROUP_COUNT) {
			throw new IllegalArgumentException("Expected " + GROUP_COUNT + " digests, got " + digests.length);
		}
	}

	/**
	 * Fingerprint of a product page.
	 *
	 * @param product     exported product
	 * @param vertical    vertical of the page
	 * @param edition     edition of the page
	 * @param nowMillis   current instant, which dates the offers
	 * @param maxOfferAge maximum age of an active offer
	 * @return the fingerprint
	 */
	static ProductPageFingerprint of(Product product, VerticalConfig vertical, Edition edition, long nowMillis,
			Duration maxOfferAge) {
		MessageDigest sha256 = sha256();
		String[] digests = new String[GROUP_COUNT];
		digests[Group.TITLE.ordinal()] = digest(sha256, title(product, edition));
		digests[Group.ATTRIBUTES.ordinal()] = digest(sha256, attributes(product, vertical));
		digests[Group.TEXT.ordinal()] = digest(sha256, text(product, edition));
		digests[Group.IMAGE.ordinal()] = digest(sha256, image(product));
		digests[Group.RATING.ordinal()] = digest(sha256, shownRating(product, vertical));
		digests[Group.OFFER.ordinal()] = digest(sha256,
				String.valueOf(ProductIndexability.hasActiveOffer(product, edition.market(), nowMillis, maxOfferAge)));
		return new ProductPageFingerprint(digests);
	}

	/**
	 * Fingerprint whose digests are all unknown: it never differs from another one.
	 *
	 * @return the fingerprint
	 */
	static ProductPageFingerprint unknown() {
		return new ProductPageFingerprint(new String[GROUP_COUNT]);
	}

	/**
	 * Groups that changed, a group unknown on one side never counting.
	 *
	 * @param other the newer fingerprint
	 * @return the changed groups, empty when the visitor sees no change
	 */
	Set<Group> changedGroups(ProductPageFingerprint other) {
		Set<Group> changed = EnumSet.noneOf(Group.class);
		for (Group group : Group.values()) {
			String mine = digests[group.ordinal()];
			String theirs = other.digests[group.ordinal()];
			if (mine != null && theirs != null && !mine.equals(theirs)) {
				changed.add(group);
			}
		}
		return changed;
	}

	/**
	 * The impact score as the product page shows it: the ECOSCORE value of the current methodology, bounded to 0..20
	 * and rounded to one decimal, half up, as {@code Number(score.toFixed(1))} of {@code ProductPage.vue}.
	 *
	 * @param product  product
	 * @param vertical its vertical
	 * @return the shown value ({@code "14.3"}, {@code "14"}), or an empty string when the page shows no score
	 */
	static String shownRating(Product product, VerticalConfig vertical) {
		Score score = ProductIndexability.shownImpactScore(product, vertical);
		if (score == null || score.getValue() == null || score.getValue().isNaN()) {
			return "";
		}
		double bounded = Math.max(0, Math.min(score.getValue(), 20));
		return new BigDecimal(bounded).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	private static String title(Product product, Edition edition) {
		String title = product.getNames() == null ? null : edition.localise(product.getNames().getPageTitle());
		if (StringUtils.isNotBlank(title)) {
			return title.trim();
		}
		// Not bestName(): without brand or model it falls back to an offer name, which follows the offers
		return StringUtils.isEmpty(product.brand()) || StringUtils.isEmpty(product.model()) ? ""
				: product.brandAndModel();
	}

	/** The shown attributes, sorted by key, each key followed by its value. */
	private static List<String> attributes(Product product, VerticalConfig vertical) {
		if (product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
			return List.of();
		}
		Set<String> exclusions = vertical.getAttributesConfig() == null
				|| vertical.getAttributesConfig().getExclusions() == null ? Set.of()
						: vertical.getAttributesConfig().getExclusions();
		Map<String, String> shown = new TreeMap<>();
		product.getAttributes().getIndexed().forEach((key, attribute) -> {
			String value = attributeValue(attribute);
			if (!exclusions.contains(key) && StringUtils.isNotBlank(value)) {
				shown.put(key, value);
			}
		});
		return flatten(shown);
	}

	private static String attributeValue(IndexedAttribute attribute) {
		if (attribute == null) {
			return null;
		}
		if (StringUtils.isNotBlank(attribute.getValue())) {
			return attribute.getValue().trim();
		}
		return attribute.getNumericValue() == null ? null : attribute.getNumericValue().toString();
	}

	/** The texts of the data sources, sorted by data source, each data source followed by its text. */
	private static List<String> text(Product product, Edition edition) {
		Map<String, String> descriptions = product.getDescriptionsByDatasource();
		if (!edition.isInCatalogueLanguage() || descriptions == null) {
			return List.of();
		}
		Map<String, String> shown = new TreeMap<>();
		descriptions.forEach((datasource, text) -> {
			if (datasource != null && StringUtils.isNotBlank(text)) {
				shown.put(datasource, text.trim());
			}
		});
		return flatten(shown);
	}

	private static String image(Product product) {
		return StringUtils.isNotBlank(product.getCoverImagePath()) ? product.getCoverImagePath()
				: StringUtils.defaultString(product.externalCover());
	}

	private static List<String> flatten(Map<String, String> values) {
		List<String> parts = new ArrayList<>(values.size() * 2);
		values.forEach((key, value) -> {
			parts.add(key);
			parts.add(value);
		});
		return parts;
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is a mandatory JDK algorithm", e);
		}
	}

	private static String digest(MessageDigest sha256, String value) {
		return digest(sha256, List.of(value));
	}

	/**
	 * First 8 bytes of the SHA-256 of the parts, each followed by a separator, in hexadecimal: stable from one JVM to
	 * the next.
	 */
	private static String digest(MessageDigest sha256, List<String> parts) {
		for (String part : parts) {
			sha256.update(part.getBytes(StandardCharsets.UTF_8));
			sha256.update(SEPARATOR);
		}
		return HEX.formatHex(sha256.digest(), 0, DIGEST_LENGTH / 2);
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof ProductPageFingerprint fingerprint && Arrays.equals(digests, fingerprint.digests);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(digests);
	}

	@Override
	public String toString() {
		return String.join(",", Arrays.stream(digests).map(digest -> digest == null ? "-" : digest).toList());
	}

	/**
	 * Reads {@link #toString()}.
	 *
	 * @param value the written fingerprint
	 * @return the fingerprint
	 * @throws IllegalArgumentException when the value is not a fingerprint
	 */
	static ProductPageFingerprint parse(String value) {
		String[] parts = value.split(",", -1);
		for (int i = 0; i < parts.length; i++) {
			if ("-".equals(parts[i])) {
				parts[i] = null;
			} else if (!isDigest(parts[i])) {
				throw new IllegalArgumentException("Not a digest: " + parts[i]);
			}
		}
		return new ProductPageFingerprint(parts);
	}

	private static boolean isDigest(String value) {
		if (value.length() != DIGEST_LENGTH) {
			return false;
		}
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if ((c < '0' || c > '9') && (c < 'a' || c > 'f')) {
				return false;
			}
		}
		return true;
	}
}
