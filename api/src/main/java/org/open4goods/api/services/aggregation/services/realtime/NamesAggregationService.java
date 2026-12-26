package org.open4goods.api.services.aggregation.services.realtime;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.model.Localisable;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductNameResolver;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.vertical.PrefixedAttrText;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Aggregation service in charge of:
 * <ul>
 *   <li>Collecting and normalizing raw offer names from {@link DataFragment}s</li>
 *   <li>Generating localized product naming elements (URL, H1, etc.) from templates/config</li>
 * </ul>
 *
 * <p>The URL slug is frozen once generated: it is only regenerated when missing or when the product
 * vertical differs from {@link ProductTexts#getUrlVertical()}. {@code forceNameGeneration} regenerates
 * titles only (GOU-1708).</p>
 *
 * <p>External contract preserved: same class name, same method signatures, same return types.</p>
 */
public class NamesAggregationService extends AbstractAggregationService {

	private static final Logger logger = LoggerFactory.getLogger(NamesAggregationService.class);

	/** Pattern for template placeholders like {@code {BRAND}}, {@code {DIAGONALE_POUCES}}. */
	private static final Pattern TEMPLATE_PLACEHOLDER = Pattern.compile("\\{([A-Z0-9_]+)\\}");

	/** Maximum number of offer names kept per product (the most recently seen ones). */
	static final int MAX_OFFER_NAMES = 50;

	private final BlablaService blablaService;

	public NamesAggregationService(final Logger logger, final BlablaService blablaService) {
		super(logger);
		this.blablaService = blablaService;
	}

	/**
	 * Collects names from the incoming data fragment, normalizes them, and triggers product-level naming generation.
	 *
	 * @param df input fragment
	 * @param output target product being aggregated
	 * @param vConf vertical config provided to this aggregation pass
	 * @throws AggregationSkipException if aggregation must be skipped
	 */
	@Override
	public void onDataFragment(final DataFragment df, final Product output, final VerticalConfig vConf)
			throws AggregationSkipException {

		// Adding raw offer names (not localized). They are read as text of the catalogue by every edition: a feed in the
		// second language of its market (nl in Belgium, GOU-5237) gives none.
		if (df != null && df.inMainLanguage() && df.getNames() != null && output != null && output.getOfferNames() != null) {
			for (String raw : df.getNames()) {
				String normalized = normalizeName(raw);
				if (normalized != null) {
					// Re-seen name moves to the end (most recent).
					output.getOfferNames().remove(normalized);
					output.getOfferNames().add(normalized);
				}
			}
			truncateOldest(output.getOfferNames());
		}

		onProduct(output, vConf);
	}

	/**
	 * Generates localized naming fields (URL, H1, etc.).
	 *
	 * @param data product to enrich
	 * @param vConf vertical configuration for this run
	 * @throws AggregationSkipException if aggregation must be skipped
	 */
	@Override
	public void onProduct(final Product data, final VerticalConfig vConf) throws AggregationSkipException {

		if (data == null) {
			return; // Nothing to do
		}

		logger.debug("Name generation for product {}", data.getId());

		// Cleaning offer names too long (can happen on some CSV parsing bugs)
		if (data.getOfferNames() != null && !data.getOfferNames().isEmpty()) {
			final Set<String> kept = data.getOfferNames()
					.stream()
					.filter(e -> e != null && e.length() < 200)
					.collect(Collectors.toCollection(LinkedHashSet::new));
			truncateOldest(kept);
			data.setOfferNames(kept);
		}

		// vConf is already the configuration of the product vertical, or the default one: the aggregator resolves it
		// with getConfigByIdOrDefault(data.getVertical()) before each service.
		final Map<String, ProductI18nElements> i18nConfs = (vConf != null) ? vConf.getI18n() : null;

		// If no i18n config exists, skip name generation safely.
		if (i18nConfs != null && !i18nConfs.isEmpty()) {

			// A published slug is frozen: it is only regenerated when the vertical changed since its
			// generation, never because the name, the attributes or forceNameGeneration changed (GOU-1708).
			final boolean regenerateUrls = urlVerticalChanged(data);
			boolean urlsUpToDate = true;
			boolean urlGenerated = false;
			boolean urlKept = false;

			for (Map.Entry<String, ProductI18nElements> entry : i18nConfs.entrySet()) {
				final String lang = entry.getKey();
				final ProductI18nElements tConf = entry.getValue();
				if (StringUtils.isBlank(lang) || tConf == null) {
					continue;
				}

				try {

					// ---- URL ----
					// data.getNames().getUrl() is assumed existing by domain model, but we still guard nulls
					// to avoid unexpected NPEs if upstream product object is partially initialized.
					final boolean urlMissing =
							data.getNames() == null
							|| data.getNames().getUrl() == null
							|| data.getNames().getUrl().get(lang) == null;

					if (urlMissing || regenerateUrls) {
						logger.debug("Generating product url for productId={} lang={}", data.getId(), lang);

						final PrefixedAttrText urlPrefix = tConf.getUrl();
						final String url;
						try {
							url = generateUrl(data, urlPrefix, vConf);
						} catch (InvalidParameterException | RuntimeException ex) {
							urlsUpToDate = false;
							throw ex;
						}

						if (data.getNames() != null && data.getNames().getUrl() != null) {
							data.getNames().getUrl().put(lang, url);
							urlGenerated = true;
						}
					} else {
						urlKept = true;
						logger.debug("Keeping frozen URL for productId={} lang={}", data.getId(), lang);
					}


					// ---- Canonical product names ----
					if (data.getNames() != null) {
						final boolean forceNames = vConf != null && vConf.isForceNameGeneration();
						final Set<String> excludedBrands = vConf != null ? vConf.getBrandsExclusion() : null;
						final String generatedDisplayName = computeSafeTemplate(data, tConf.getDisplayName());
						final String generatedCardName = computeSafeTemplate(data, tConf.getCardName());
						final String generatedPageTitle = computeSafeTemplate(data, tConf.getPageTitle());
						final String generatedSeoName = computeSafeTemplate(data, tConf.getSeoName());

						putCanonicalName(data, lang, data.getNames().getDisplayName(), generatedDisplayName, forceNames,
								excludedBrands);
						putCanonicalName(data, lang, data.getNames().getCardName(), generatedCardName, forceNames,
								excludedBrands);
						putCanonicalName(data, lang, data.getNames().getPageTitle(), generatedPageTitle, forceNames,
								excludedBrands);
						putCanonicalName(data, lang, data.getNames().getSeoName(), generatedSeoName, forceNames,
								excludedBrands);
					}


				} catch (InvalidParameterException ex) {
					logger.error("Error while computing names for product {}", data.getId(), ex);
				} catch (RuntimeException ex) {
					// Guardrail: do not let one language/config issue break the whole aggregation.
					logger.error("Unexpected error while computing names for product {}", data.getId(), ex);
				}
			}

			if (urlsUpToDate) {
				recordUrlVertical(data, urlGenerated, urlKept);
			}
		}

	}

	/**
	 * Drops the oldest names (head of the insertion-ordered set) until at most {@link #MAX_OFFER_NAMES} remain.
	 *
	 * @param names insertion-ordered offer names
	 */
	private static void truncateOldest(final Set<String> names) {
		int excess = names.size() - MAX_OFFER_NAMES;
		if (excess <= 0) {
			return;
		}
		final Iterator<String> it = names.iterator();
		while (excess-- > 0 && it.hasNext()) {
			it.next();
			it.remove();
		}
	}

	/**
	 * Tells whether the product slugs must be regenerated because the product vertical changed since
	 * they were generated.
	 *
	 * <p>Slugs are kept when the generation vertical is unknown (slug generated before GOU-1708) and
	 * when the product has lost its vertical: a vertical removed by mistake then restored gives back
	 * the same public URL.</p>
	 *
	 * @param data product being aggregated
	 * @return {@code true} when the slugs must be regenerated
	 */
	private boolean urlVerticalChanged(final Product data) {
		if (data.getNames() == null || StringUtils.isBlank(data.getVertical())) {
			return false;
		}
		final String generationVertical = data.getNames().getUrlVertical();
		return generationVertical != null && !generationVertical.equals(data.getVertical());
	}

	/**
	 * Records the vertical the slugs now correspond to.
	 *
	 * <p>With a vertical, it is recorded when a slug was generated in this pass or when the generation
	 * vertical was unknown. Without a vertical, {@link ProductTexts#URL_WITHOUT_VERTICAL} is recorded
	 * only when every slug was generated in this pass: a slug kept while the vertical is missing keeps
	 * its recorded (or unknown) vertical, so that restoring the vertical does not change the public URL.</p>
	 *
	 * @param data product being aggregated
	 * @param generated whether at least one slug was generated in this pass
	 * @param kept whether at least one existing slug was kept in this pass
	 */
	private void recordUrlVertical(final Product data, final boolean generated, final boolean kept) {
		if (data.getNames() == null) {
			return;
		}
		if (StringUtils.isNotBlank(data.getVertical())) {
			if (generated || data.getNames().getUrlVertical() == null) {
				data.getNames().setUrlVertical(data.getVertical());
			}
		} else if (generated && !kept) {
			data.getNames().setUrlVertical(ProductTexts.URL_WITHOUT_VERTICAL);
		}
	}

	/**
	 * Generates a URL slug from GTIN + configured naming parts.
	 *
	 * @param data product
	 * @param urlPrefix url configuration (prefix + attrs)
	 * @param vConf current vertical config (used to decide strategy when vertical is undefined)
	 * @return sanitized url slug
	 * @throws InvalidParameterException if template generation fails
	 */
	private String generateUrl(final Product data, final PrefixedAttrText urlPrefix, final VerticalConfig vConf)
			throws InvalidParameterException {

		// Defensive: gtin can be null; original code would NPE.
		String url = "";

		final String urlSuffix;
		if (vConf == null || vConf.getId() == null) {
			// Undefined vertical: apply shortest offer name (as original).
			urlSuffix = data.shortestOfferName();
		} else {
			// Defined vertical: apply computed names from config.
			urlSuffix = StringUtils.stripAccents(computePrefixedText(data, urlPrefix, "-"));
		}

		url += data.gtin();

		if (StringUtils.isNotBlank(urlSuffix)) {
			if (StringUtils.isNotBlank(url)) {
				url += "-";
			}
			url += urlSuffix;
		}

		// Url sanitisation
		url = IdHelper.azCharAndDigits(url, "-");
		url = StringUtils.normalizeSpace(url).replace(' ', '-');
		url = url.replaceAll("-{2,}", "-");
		url = url.toLowerCase();

		if (url.endsWith("-")) {
			url = url.substring(0, url.length() - 1);
		}

		return url;
	}

	/**
	 * Computes a text made of:
	 * <ul>
	 *   <li>an optional template prefix (generated via {@link BlablaService})</li>
	 *   <li>followed by configured product attributes present on the product</li>
	 * </ul>
	 *
	 * @param data product
	 * @param config configuration (prefix + list of attributes)
	 * @param separator separator between chunks (e.g. " " or "-")
	 * @return computed text (possibly empty)
	 * @throws InvalidParameterException if template evaluation fails
	 */
	private String computePrefixedText(final Product data, final PrefixedAttrText config, final String separator)
			throws InvalidParameterException {

		if (data == null || config == null) {
			return "";
		}

		final StringBuilder sb = new StringBuilder();

		// Adding the prefix (template)
		final String p = config.getPrefix();
		if (StringUtils.isNotBlank(p)) {
			final String prefix = blablaService.generateBlabla(p, data);
			if (StringUtils.isNotBlank(prefix)) {
				sb.append(prefix);
			}
		}

		// Adding configured attrs if present
		if (config.getAttrs() != null) {
			for (String attr : config.getAttrs()) {
				if (StringUtils.isBlank(attr) || data.getAttributes() == null) {
					continue;
				}
				final String refVal = data.getAttributes().val(attr);
				if (refVal != null) {
					// Note: azCharAndDigits() already filters characters; lowercasing is kept (original behavior).
					if (sb.length() > 0) {
						sb.append(separator);
					}
					sb.append(IdHelper.azCharAndDigits(refVal).toLowerCase());
				}
			}
		}

		return sb.toString();
	}

	/**
	 * Persist a canonical localized product name when missing or forced.
	 *
	 * @param data product to name
	 * @param lang localization key
	 * @param target target localisable field
	 * @param generatedName optional generated name from vertical configuration
	 * @param forceNames whether existing names must be replaced
	 */
	/**
	 * Stores the canonical name of a language, unless one is already stored. A stored name is replaced when
	 * {@code forceNames} is set, or when it starts with an excluded brand: it was then built from a brand removed
	 * since (merchant name taken as brand, GOU-3006), and would otherwise outlive it. Such a stale name is removed
	 * when no safe name replaces it.
	 *
	 * @param data           product being aggregated
	 * @param lang           language of the name
	 * @param target         localised name to fill
	 * @param generatedName  name computed from the vertical template, may be blank
	 * @param forceNames     whether stored names are always regenerated
	 * @param excludedBrands brands excluded by the vertical, may be {@code null}
	 */
	private void putCanonicalName(final Product data, final String lang, final Localisable<String, String> target,
			final String generatedName, final boolean forceNames, final Set<String> excludedBrands) {
		if (target == null) {
			return;
		}
		final String stored = target.get(lang);
		final boolean staleBrand = startsWithExcludedBrand(stored, excludedBrands);
		if (!forceNames && !staleBrand && StringUtils.isNotBlank(stored)) {
			return;
		}

		String resolved = ProductNameResolver.resolve(data, generatedName);
		if (StringUtils.isNotBlank(resolved) && !ProductNameResolver.containsUnresolvedTemplate(resolved)) {
			target.put(lang, resolved);
		} else if (staleBrand) {
			target.remove(lang);
		}
	}

	/**
	 * Tells whether a name starts with an excluded brand, as a whole word, compared with the brand normalisation.
	 *
	 * @param name           stored name
	 * @param excludedBrands brands excluded by the vertical, may be {@code null}
	 * @return {@code true} when the name begins with one of the excluded brands
	 */
	static boolean startsWithExcludedBrand(final String name, final Set<String> excludedBrands) {
		if (StringUtils.isBlank(name) || excludedBrands == null || excludedBrands.isEmpty()) {
			return false;
		}
		final String normalized = Product.normalizeBrand(name).trim();
		return excludedBrands.stream()
				.filter(StringUtils::isNotBlank)
				.map(brand -> Product.normalizeBrand(brand).trim())
				.anyMatch(brand -> normalized.equals(brand) || normalized.startsWith(brand + " "));
	}

	private String computeSafeTemplate(final Product data, final String template) {
		String computed = computeTemplate(data, template);
		return ProductNameResolver.isSafeProductName(computed, data) ? computed : "";
	}

	/**
	 * Normalizes a raw offer name.
	 *
	 * @param name raw name
	 * @return trimmed name, or null if blank / null
	 */
	private String normalizeName(final String name) {
		if (name == null) {
			return null;
		}
		final String trimmed = name.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	/**
	 * Computes a text from a template string with placeholders like {BRAND}, {MODEL}, {ATTRIBUTE_KEY}.
	 * Placeholders are replaced by product attribute values.
	 * If a placeholder cannot be resolved, it is removed.
	 *
	 * @param data product data
	 * @param template the template string
	 * @return computed text
	 */
	private String computeTemplate(final Product data, final String template) {
		if (data == null || StringUtils.isBlank(template)) {
			return "";
		}



		java.util.regex.Matcher matcher = TEMPLATE_PLACEHOLDER.matcher(template);
		StringBuilder sb = new StringBuilder();
		while (matcher.find()) {
			String key = matcher.group(1);
			String value = null;

			if ("BRAND".equals(key)) {
				value = data.brand();
			} else if ("MODEL".equals(key)) {
				value = data.model();
			} else {
				// Fallback to indexed attributes
				if (data.getAttributes() != null) {
					value = data.getAttributes().val(key);
				}
			}

			if (value != null) {
				// Sanitize value
				matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(value.trim()));
			} else {
				// If not found, replace with empty string
				matcher.appendReplacement(sb, "");
			}
		}
		matcher.appendTail(sb);

		return StringUtils.normalizeSpace(sb.toString());
	}

}
