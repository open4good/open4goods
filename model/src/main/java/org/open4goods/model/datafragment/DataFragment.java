
package org.open4goods.model.datafragment;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.open4goods.model.Standardisable;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.Validable;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.product.ExternalIds;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.rating.Rating;
import org.open4goods.model.rating.RatingType;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.constraints.NotNull;

/**
 * The main product document a some (lot) of structured fields and some other
 * arbitrary ones.
 * @author Goulven.Furet
 */


public class DataFragment implements Standardisable, Validable {

	public static final String DATAFRAGMENTS_INDEX = "datafragments";

	private static final Logger logger = LoggerFactory.getLogger(DataFragment.class);

	/** Currencies read in a price text, see {@link Currency#convert(String)}. */
	private static final String CURRENCY_TOKENS = "(EUROS?|EUR|USD|CNY|€|\\$)";

	/** {@code EUR 12.99}, {@code €12.99} */
	private static final Pattern LEADING_CURRENCY = Pattern.compile("^" + CURRENCY_TOKENS + "\\s*(.+)$");

	/** {@code 12.99 EUR}, {@code 12.99€} */
	private static final Pattern ENDING_CURRENCY = Pattern.compile("^(.+?)\\s*" + CURRENCY_TOKENS + "$");

	/** {@code 12€99}, {@code 1 299 EUR 99} */
	private static final Pattern MIDDLE_CURRENCY = Pattern
			.compile("^(\\d[\\d ]*?)\\s*" + CURRENCY_TOKENS + "\\s*(\\d+)$");

	/** A number and its separators, spaces removed. */
	private static final Pattern NUMBER = Pattern.compile("^\\d+(?:[.,]\\d+)*$");

	/**
	 * The url is the url
	 */
	private String url;

	@NotNull
	private Long lastIndexationDate;

	// If true, is a brand related score, will be discarded before indexation
	private boolean brandFragment = false;


	@NotNull
	// TODO : Should remove, creation is computed at Product level
	private Long creationDate;


	@NotNull
	/**
	 * The merchant (website, or any) providing the offer
	 */
	private String datasourceName;

	/**
	 * The name of the datasource config file
	 */
	private String datasourceConfigName;

	/**
	 * Key of the feed the fragment was read from (GOU-4802): the datasource configuration name and the label of the
	 * feed URL, without its path nor query, so without any API key ({@code FeedKeys} of the feedservice). Several
	 * feeds can give the same {@link #datasourceName}. {@code null} for a fragment that comes from no feed (crawl,
	 * microdata, completion). Not the catalogue key of an affiliation network ({@code DataSourceProperties#getFeedKey()}).
	 */
	private String feedKey;

	/**
	 * Last import of the feed by its affiliation network (epoch ms), before the fragment was read from it (GOU-5190).
	 * {@code null} when unknown: only Awin gives it. A second date beside {@link #lastIndexationDate}, which alone makes
	 * an offer expire.
	 */
	private Long importedAt;

	/**
	 * Start of the read of the feed (epoch ms) when it was read outside a feed pass: by hand, or again between two passes
	 * (GOU-5438). {@code null} for a read of a pass, and for a fragment that comes from no feed. The offer of such a read
	 * replaces the one its feed gave before, instead of opening a new run of its merchant.
	 */
	private Long offPassReadStartedAt;

	/**
	 * Market of the source of the fragment (ADR 0025): never guessed from the offer itself.
	 */
	private Market market = Market.FR;

	/**
	 * Other markets the source of the fragment is declared for (GOU-5237), none by default.
	 */
	private List<SecondMarket> secondMarkets = List.of();

	/**
	 * Language of the feed of the fragment (ISO 639-1, GOU-5237), {@code null} outside a feed.
	 */
	private String language;


	/**
	 * The type of support of this datafragment
	 */
	@NotNull
	private ProviderSupportType providerSupportType;


	private Integer fragmentHashCode;

	/**
	 * The real merchant (website, or any) providing the offer, sometimes
	 * exposed by datasourceName
	 */
	private String merchantName;

	@NotNull
	private Set<String> names = new HashSet<>();

	private Price price;

	/**
	 * Product data productTags
	 */
	private String category;

	/** The different ratings **/
	private Set<Rating> ratings = new HashSet<>();

	/** The affiliated url, if any **/
	private String affiliatedUrl;

	/**
	 * The InStock, if this is a "seller" data
	 */
	private InStock inStock;

	/**
	 * The pros
	 */


	/**
	 * The list of alternate ids for this product
	 * It his built (or completed) at the ui level, when
	 * got matching with longest ids
	 */
	private Set<String> alternateIds = new HashSet<>();

	/**
	 * The unmapped / uncategorized attributes
	 */
	private Set<Attribute> attributes = new HashSet<>();

	@JsonIgnore
	// For performance. Not exposed, not indexed
	//TODO(gof) : check if exists in es
	private Map<String, Attribute> hashedAttributes = null;

	/**
	 * The referentiel attributes
	 */
	// @Field(index = false, datasourceName = true, type = FieldType.Keyword)
	private Map<ReferentielKey, String> referentielAttributes = new HashMap<>();

	/**
	 * If true, means that the referentiel attributes (eg. brandUid) are to be
	 * considered as the "graal".
	 */
	private Boolean referentielData = false;

	/**
	 * Structured external identifiers found in this fragment.
	 */
	private ExternalIds externalIds = new ExternalIds();

	/**
	 * The resources representation
	 */
	private Set<Resource> resources = new HashSet<>();

	/**
	 * Descriptions provided by datasources, keyed by datasource name.
	 */
	private Map<String, String> descriptionsByDatasource = new HashMap<>();

	private Integer quantityInStock;

	// warranty, in monthes
	private Integer warranty;

	// The shipping time, in days
	private Integer shippingTime;

	private Double shippingCost;

	/**
	 * The state of the product (new, occasion, ...)
	 */
	private ProductCondition productState;

	/**
	 * The price history
	 */
	private List<Price> priceHistory = new ArrayList<>();

	/**
	 * Adds or replaces a datasource description.
	 *
	 * @param datasourceName datasource name providing the description
	 * @param description    description content
	 */
	public void addDescription(final String datasourceName, final String description) {
		if (StringUtils.isEmpty(datasourceName) || StringUtils.isEmpty(description)) {
			return;
		}
		descriptionsByDatasource.put(datasourceName, description);
	}

	public Map<String, String> getDescriptionsByDatasource() {
		return descriptionsByDatasource;
	}

	public void setDescriptionsByDatasource(final Map<String, String> descriptionsByDatasource) {
		this.descriptionsByDatasource = descriptionsByDatasource;
	}

	@Override
	public boolean equals(final Object obj) {
		if (obj instanceof DataFragment) {
			return Objects.equals(((DataFragment)obj).getUrl(), url);
		}
		return false;
	}

	@Override
	public int hashCode() {
		return null == url ? 0 : url.hashCode();
	}


	//TODO(design,P3,0.25) : should be replaced by constructor
	/**
	 * Instanciate a new timestamped DataFragment
	 *
	 * @return
	 */
	public static DataFragment newOffer(final String url, final String provider) {
		final DataFragment o = new DataFragment();
		o.setUrl(url);
		o.setDatasourceName(provider);
		o.setLastIndexationDate(System.currentTimeMillis());
		return o;
	}

	/**
	 * Instanciate a new timestamped DataFragment
	 *
	 * @return
	 */
	public static DataFragment newOffer(final String url) {

		return newOffer(url,null);
	}

	@Override
	public Set<Standardisable> standardisableChildren() {
		final Set<Standardisable> ret = new HashSet<>();

		if (null != ratings) {
			ret.addAll(ratings);
		}
		if (null != price) {
			ret.add(price);
		}

		return ret;
	}

	@Override
	public void standardize(final StandardiserService standardiser,final Currency c) {
		for (final Standardisable s : standardisableChildren()) {
			s.standardize(standardiser,c);
		}
	}

	@Override
	public void validate() throws ValidationException {
		final Set<ValidationMessage> ret = new HashSet<>();

		if (StringUtils.isEmpty(url)) {
			ret.add(ValidationMessage.newValidationMessage("unknown", "NO_URL"));

		}

		//		if (null == providerType) {
		//			ret.add(ValidationMessage.newValidationMessage(url, "NO_DATATYPE"));
		//
		//		}

//		if (StringUtils.isEmpty(category)) {
//			ret.add(ValidationMessage.newValidationMessage(url, "NO_PRODUCTCATEGORY"));
//		}

		if (StringUtils.isEmpty(datasourceName)) {
			ret.add(ValidationMessage.newValidationMessage(url, "NO_SELLER"));
		}


		if (null == lastIndexationDate) {
			ret.add(ValidationMessage.newValidationMessage(url, "NO_DATE"));
		}

		if (null != ratings) {
			for (final Rating d : ratings) {
				try {
					d.validate();
				} catch (final ValidationException e) {
					ret.addAll(e.getResult());
				}
			}
		}
		if (null != resources) {
			for (final Resource d : resources) {
				try {
					d.validate();
				} catch (final ValidationException e) {
					ret.addAll(e.getResult());
				}
			}
		}

		if (null != price) {
			try {

				// When price is set, we enforce the need of inStock, product state, ...
				if (null == productState) {
					ret.add(ValidationMessage.newValidationMessage(url,"NO_PRODUCT_STATE"));
				}

				if (null == inStock) {
					ret.add(ValidationMessage.newValidationMessage(url,"NO_INSTOCK"));
				}


				price.validate();

			} catch (final ValidationException e) {
				ret.add(ValidationMessage.newValidationMessage(e.getMessage()));
			}
		}
		if (ret.size() != 0) {
			throw new ValidationException("validation failed", ret);
		}

	}

	/**
	 * Validate with given attributes (and price/names) rules
	 *
	 * @param fields
	 * @throws ValidationException
	 */
	public void validate(final Set<String> fields) throws ValidationException {
		final Set<ValidationMessage> ret = new HashSet<>();
		if (null == fields) {
			return;
		}


		try {
			this.validate();
		} catch (final ValidationException e) {
			ret.addAll(e.getResult());
		}

		for (final String field : fields) {

			switch (field.toLowerCase()) {

			case "names":
				if (null == names || 0 == names.size()) {
					ret.add(ValidationMessage.newValidationMessage(url, "NO_NAMES"));
				}
				break;


			case "rating":
				if (0 == ratings.size()) {
					ret.add(ValidationMessage.newValidationMessage(url, "NO_RATING"));
				} else {

					try {
						for (final Rating r : ratings) {
							r.validate();
						}
					} catch (final Exception e) {
						ret.add(ValidationMessage.newValidationMessage(url, "INVALID_RATING"));
					}
				}
				break;


			case "price":
				if (null == price) {
					ret.add(ValidationMessage.newValidationMessage(url, "NO_PRICE"));
				} else {

					try {
						price.validate();
					} catch (final Exception e) {
						ret.add(ValidationMessage.newValidationMessage(url, "INVALID_PRICE"));
					}
				}
				break;


			default:

				// Trying on attributes, with non empty

				try {
					final ReferentielKey refKey = ReferentielKey.valueOf(field.toUpperCase());
					// Fixed: Now using enum directly as map key
					if (!StringUtils.isEmpty(referentielAttributes.get(refKey))) {
						continue;
					}
				} catch (final IllegalArgumentException e) {
					// NOTE(gof) : Not nice, bu it handles the "no refkey" from
					// ReferentielKey values
				}

				// Trying on attributes, with non empty

				final Attribute a = getAttribute(field);

				if (null == a || StringUtils.isEmpty(a.getRawValue())) {
					ret.add(ValidationMessage.newValidationMessage(url, "NO_" + field));
					break;
				}
			}
		}

		if (ret.size() > 0) {
			throw new ValidationException("Validation failed", ret);
		}

	}

	@Override
	public String toString() {

		return StringUtils.join(getReferentielAttributes().entrySet(), "| ") + " url:" + getUrl();
	}


	public Double priceAsDouble () {
		return getPrice() != null ? getPrice().getPrice() : null;
	}

	public boolean hasPrice() {
		return getPrice() != null && getPrice().getPrice() != null && getPrice().getCurrency() != null;
	}


	/**
	 * Return the longest name for this offer
	 *
	 * @return
	 */
	public String longestName() {
		String ret = null;

		for (final String n : names) {
			if (null == ret || n.length() > ret.length()) {
				ret = n;
			}
		}

		return ret == null ? "" : ret;
	}




	/**
	 * Return the longest name for this offer
	 *
	 * @return
	 */
	public String shortestName() {
		String ret = null;

		for (final String n : names) {
			if (null == ret || n.length() < ret.length()) {
				ret = n;
			}
		}

		return ret == null ? "" : ret;
	}

	/////////////////////////////////////////////////////
	// Attributes adding method
	/////////////////////////////////////////////////////


	//	public void addAttribute(final ReferentielKey refKey, final String value, final String language) {
	//		return addAttribute(refKey.toString(), value, language, null);
	//	}

	/**
	 * Add referentiel attributes, with cleaning and alternae id's handling
	 * @param key
	 * @param value
	 */

	public void addReferentielAttribute(ReferentielKey key, String val) {
		addReferentielAttribute(key, val, ModelCandidateSource.DATASOURCE_REFERENTIAL);

	}

	/**
	 * Adds a referential attribute with source-aware model cleaning.
	 *
	 * @param key referential key
	 * @param val raw value
	 * @param modelSource evidence source used when {@code key} is {@link ReferentielKey#MODEL}
	 */
	public void addReferentielAttribute(ReferentielKey key, String val, ModelCandidateSource modelSource) {
		if (key == ReferentielKey.MODEL) {
			String cleaned = ProductModelCandidateHelper.cleanForStorage(val, modelSource);
			if (cleaned == null) {
				logger.debug("Cannot add noisy model referentiel attribute {} at {}", val, this.url);
				return;
			}
			referentielAttributes.put(key, cleaned);
			return;
		}
		referentielAttributes.put(key, val);

	}


	public void addReferentielAttribute(final String key, final String value) {
		if (StringUtils.isBlank(value)) {
			logger.debug("Cannot add empty referentiel attribute for {} at {}",key,this.url);
			return;
		}

		String val = StringUtils.normalizeSpace(value).toUpperCase();

		//		//TODO(conf, P3,0.25) : Number of spaces from configuration
		//		// If too many spaces, exit
		//		if (StringUtils.countMatches(val," ") > 2) {
		//			logger.warn("Cannot add referentiel attribute, having too many spaces for {}:{} at {}",key,val, this);
		//			return;
		//		}


		switch (key) {
		case "BRAND":
			getReferentielAttributes().put(ReferentielKey.BRAND,val );
			break;
		case "MODEL":
			final String cleaned = ProductModelCandidateHelper.cleanForStorage(val, ModelCandidateSource.DATASOURCE_REFERENTIAL);
			if (cleaned == null) {
				logger.debug("Cannot add noisy model referentiel attribute {} at {}", val, this.url);
				return;
			}
			getReferentielAttributes().put(ReferentielKey.MODEL, cleaned);
			if (!cleaned.equals(val)) {
				alternateIds.add(val.toUpperCase());
			}
			break;
		case "GTIN":
			if (NumberUtils.isDigits(val)) {
				getReferentielAttributes().put(ReferentielKey.GTIN,val);
			}else {

				// Searching for finishing by ".00", in a few providers

				int pos = val.indexOf(".");
				if (pos != - 1) {
					val = val.substring(0,pos);
				}

				if (NumberUtils.isDigits(val)) {
					getReferentielAttributes().put(ReferentielKey.GTIN,val);
				} else {
					logger.info("Cannot add non numeric GTIN, for {} at {}",val, this);
				}

			}
			break;
		default:
			logger.error("Cannot add because of unknown referentiel key {} at {}",val, this);
			break;



		}

	}


	/**
	 * Add an attribute
	 *
	 * @return
	 */
	public void addAttribute(final String name, final String value, final String language, String  categoryFeatureId ) {
		if (null == value || value.isBlank()) {
			logger.debug("Cannot add null or empty values for attribute " + name);
			return ;
		}

		// Evicting too big values
		// TODO(p3,conf) : From config
		if (value.length() > 10000) {
			logger.warn("Evicting a too big value for attribute {}:{}", name,value.substring(0, 100) + "...");
			return;
		}

		final Attribute attr = new Attribute();

		// Attributye name normalisation
		String sanitizedName = IdHelper.normalizeAttributeName(name);
		// TODO(p2,conf) : From conf, could have the =, ..
		if (sanitizedName.endsWith(":")) {
			sanitizedName = sanitizedName.substring(0, sanitizedName.length() -1).trim();
		}


		attr.setName(sanitizedName);
		attr.setLanguage(language);
		attr.setRawValue(value);

		try {
			if (null != categoryFeatureId) {
				attr.setIcecatFeatureId(Integer.valueOf(  categoryFeatureId));

			}
		} catch (NumberFormatException e) {
			logger.error("Error while converting icecatFeatureID : {}",categoryFeatureId);
		}

		try {
			attr.validate();
		} catch (final ValidationException e) {

			logger.info("Attribute validation failed : {}, {}",attr.getName(), e.getMessage());
		}

		attr.normalize();

		attributes.add(attr);


	}

	/**
	 * Add an attribute
	 *
	 * @param attr
	 * @return
	 */
	//	public void addAttribute(final Attribute attr) {
	//
	//		return addAttribute(attr, null);
	//	}


	public void addRating(final Rating rr) throws ValidationException {
		rr.validate();
		ratings.add(rr);
	}

	public void addExpertRating(final Rating rr) throws ValidationException {
		if (null == rr) {
			throw new ValidationException("Trying to add a null expert rating !");
		}

		rr.addTag(RatingType.TECHNICAL);
		addRating(rr);
	}

	public void addUserRating(final Rating rr) throws ValidationException {
		if (null == rr) {
			throw new ValidationException("Trying to add a null rating : " + this);
		}
		rr.addTag(RatingType.SITES);
		addRating(rr);
	}

	public void addRseRating(final Rating rr) throws ValidationException {
		if (null == rr) {
			throw new ValidationException("Trying to add a null rating : " + this);
		}
		rr.addTag(RatingType.RSE);
		addRating(rr);
	}

	public void addProductTags(final List<String> tags) {

		addProductTag(StringUtils.join(tags, " | ").toUpperCase().trim());
	}

	public void addProductTag(final String category) {
		if (StringUtils.isEmpty(category)) {
			return;
		}

		this.category = IdHelper.getCategoryName(category);


	}


	/**
	 * Attempts an auto detection
	 *
	 * @param url
	 * @throws ValidationException
	 */

	public void addResource( String url) throws ValidationException {
		if (StringUtils.isEmpty(url)) {
			return;
		}

		if (url.startsWith("//")) {
			url = "https:"+url;
		} else if (!url.startsWith("http") && url.startsWith("/")) {
			url = getBaseUrl() + url;
		}

		final Resource r = new Resource(url);

		// A resource is also a source, but not automatically marked
		r.setTimeStamp(System.currentTimeMillis());
	}


	/**
	 * Attempts an auto detection
	 *
	 * @param url
	 * @throws ValidationException
	 */

//	public void addResource(final String url, final String tag) throws ValidationException {
//		addResource(url,Sets.newHashSet(tag));
//	}


	public void addResource(String url, final Set<String> tags) throws ValidationException {

		if (StringUtils.isEmpty(url)) {
			return;
		}

		if (url.startsWith("//")) {
			url = "https:"+url;
		} else if (!url.startsWith("http") && url.startsWith("/")) {
			url = getBaseUrl() + url;
		}

		final Resource r = new Resource(url);

		// A resource is also a source, but not automatically marked
		r.setTimeStamp(System.currentTimeMillis());

		r.setTags(tags);


		addResource(r);
	}

	/**
	 * Return the base url, from a long url
	 *
	 * @return
	 */
	private String getBaseUrl() {

		return url.substring(0, url.indexOf('/', 8));
	}

	public void addResource(final Resource resource) throws ValidationException {


		if (null == resource) {
			return;
		}

		resource.validate();

		// Smart update, time consuming but necessary.
		// TODO : Involve on a map on the new model

			resources.remove(resource);
			resources.add(resource);

//
//		Resource existing = resources.stream().filter(e -> e.getUrl().equals(resource.getUrl()) ).findFirst().orElse(null);
//
//		if (null == existing) {
//			logger.info("Adding new resource : {}",resource);
//			resources.add(resource);
//		} else {
//			logger.info("Updating existing resource : {}",resource);
//			// Smart update
//			existing.setTags(resource.getTags());
//			existing.setHardTags(resource.getHardTags());
//			existing.setDatasourceName(resource.getDatasourceName());
//
//		}

	}

	public void addSubSeller(final String subSeller) throws ParseException {

		if (StringUtils.isEmpty(subSeller)) {
			return;
		}

		merchantName = subSeller;
	}

	public void addName(final String name) {

		if (StringUtils.isEmpty(name)) {
			return;
		}
		names.add(name);
	}

	/**
	 * Set the currency in the price object
	 *
	 * @param currency
	 * @return
	 * @throws ParseException
	 */
	public void setCurrency(final String currency) throws ParseException {

		if (StringUtils.isEmpty(currency)) {
			return ;
		}
		if (null == price) {
			price = new Price();

		}
		price.setCurrency(currency);
	}

	public void setPrice(final String price, final Locale locale) throws ParseException {
		if (StringUtils.isEmpty(price)) {
			//TODO(design,P3,0.25) : throw exception
			return;
		}

		if (null == this.price) {
			this.price = new Price();
		}
		this.price.setPriceValue(price, locale);

	}


	public void setPriceNumeric(final Double price) {
		final Price p = new Price();
		p.setPrice(price);
		this.price = p;
	}





	/**
	 * Return the affiliated url link for this page if availlable, the legacy link if not.
	 * @return
	 */
	public String affiliatedUrlIfPossible() {
		if (StringUtils.isEmpty(affiliatedUrl)) {
			return url;
		} else {
			return affiliatedUrl;
		}
	}

	/**
	 * Reads a price text and the currency it states, if any ({@code 99}, {@code 99 EUR}, {@code €12.99},
	 * {@code 12€99}, {@code 1 299,00 euros}).
	 *
	 * @param text   price text; nothing is set when empty
	 * @param locale locale of the number
	 * @throws ParseException when the text holds anything else; the currency may already be set
	 */
	public void setPriceAndCurrency(final String text, final Locale locale) throws ParseException {
		if (StringUtils.isEmpty(text)) {
			return;
		}

		String value = StringUtils.normalizeSpace(text.toUpperCase(Locale.ROOT).replace('\u202F', ' '));
		Matcher leading = LEADING_CURRENCY.matcher(value);
		Matcher ending = ENDING_CURRENCY.matcher(value);
		Matcher middle = MIDDLE_CURRENCY.matcher(value);
		if (leading.matches()) {
			setCurrency(leading.group(1));
			value = leading.group(2);
		} else if (ending.matches()) {
			setCurrency(ending.group(2));
			value = ending.group(1);
		} else if (middle.matches()) {
			setCurrency(middle.group(2));
			value = middle.group(1) + "." + middle.group(3);
		}

		value = value.replace(" ", "");
		if (!NUMBER.matcher(value).matches()) {
			throw new ParseException("Unable to parse price : " + text + " at " + url, 0);
		}
		setPrice(value, locale);
	}

	/**
	 * Return a rating by it's tag
	 *
	 * @return
	 * @throws ResourceNotFoundException
	 */
	public Rating rating(final String tag) {
		return ratings.stream().filter(e -> e.getTags().contains(tag)).findFirst().orElse(null);
	}

	public Rating rating(final RatingType tag) {
		return rating(tag.toString());
	}


	public List<Rating> ratings(final String tag) {
		final List<Rating> ret = ratings.stream().filter(e -> e.getTags().contains(tag))
				.collect(Collectors.toList());

		return ret;


	}

	//	public Set<Rating> expertSecondaryRating() {
	//		return ratings.stream().filter(e -> e.getType().equals(RatingType.TECHNICAL))
	//				.collect(Collectors.toSet());
	//	}
	//
	//	public Set<Rating>rseSecondaryRating() {
	//		return ratings.stream().filter(e -> e.getType().equals(RatingType.RSE))
	//				.collect(Collectors.toSet());
	//	}

	/**
	 * Remove an attribute
	 *
	 * @param a
	 */
	public void removeAttribute(final Attribute a) {
		attributes.remove(a);
		hashedAttributes.remove(a.getName());

	}

	/**
	 * Return an attribute by it's name
	 *
	 * @param attributeName
	 * @return
	 */
	public Attribute getAttribute(final String attributeName) {

		if (null == hashedAttributes || hashedAttributes.size() != attributes.size()) {
			hashedAttributes = new HashMap<>();
			for (final Attribute a : attributes) {
				hashedAttributes.put(a.getName(), a);
			}
		}
		return hashedAttributes.get(attributeName);
	}



	/**
	 *
	 * @return a "no dot" version for the stores
	 */
	public String shortStore() {

		final int dot = getDatasourceName().lastIndexOf('.');
		if (dot != -1) {
			return getDatasourceName().substring(0, dot);
		} else {
			return getDatasourceName();
		}
	}



	public String brandUid() {
		return referentielAttributes.get(ReferentielKey.MODEL);
	}

	public String gtin (){
		return referentielAttributes.get(ReferentielKey.GTIN);
	}

	public String brand() {
		return referentielAttributes.get(ReferentielKey.BRAND);
	}


	public boolean containsAttribute(String attributeName) {
		return getAttribute(attributeName) != null;
	}

	/**
	 *
	 * @return The hash for affiliation url if found, of classical one otherwhile
	 */
	public String hashedUrl() {
		return IdHelper.encrypt(affiliatedUrlIfPossible());
	}

	public String hashedStore() {
		return IdHelper.encrypt(datasourceName);
	}

	public boolean affiliated() {
		return !StringUtils.isBlank(affiliatedUrl);
	}



	/////////////////////////////////////////////////////////////////////////////////
	// Getter / Setter
	/////////////////////////////////////////////////////////////////////////////////

	public String getUrl() {
		return url;
	}

	public void setUrl(final String url) {
		this.url = url;
	}


	public Set<String> getNames() {
		return names;
	}

	public void setNames(final Set<String> names) {
		this.names = names;
	}

	public String getDatasourceName() {
		return datasourceName;
	}

	public void setDatasourceName(final String providerId) {
		datasourceName = providerId;
	}

	public Long getLastIndexationDate() {
		return lastIndexationDate;
	}

	public void setLastIndexationDate(final Long date) {
		lastIndexationDate = date;
	}

	public Set<Attribute> getAttributes() {
		return attributes;
	}

	public void setAttributes(final Set<Attribute> attributes) {
		this.attributes = attributes;
	}

	public Set<Resource> getResources() {
		return resources;
	}

	public void setResources(final Set<Resource> resources) {
		this.resources = resources;
	}

	public String getMerchantName() {
		return merchantName;
	}

	public void setMerchantName(final String subSeller) {
		merchantName = subSeller;
	}







	public Map<ReferentielKey, String> getReferentielAttributes() {
		return referentielAttributes;
	}

	public void setReferentielAttributes(Map<ReferentielKey, String> referentielAttributes) {
		this.referentielAttributes = referentielAttributes;
	}

	public Price getPrice() {
		return price;
	}

	public void setPrice(final Price price) {
		this.price = price;
	}

	public String getCategory() {
		return category;
	}

	public void setCategory(final String productTags) {
		category = productTags;
	}

	public Boolean getReferentielData() {
		return referentielData;
	}

	public void setReferentielData(final Boolean referentielData) {
		this.referentielData = referentielData;
	}

	public ExternalIds getExternalIds() {
		return externalIds;
	}

	public void setExternalIds(ExternalIds externalIds) {
		this.externalIds = externalIds;
	}

	public Set<Rating> getRatings() {
		return ratings;
	}

	public void setRatings(final Set<Rating> ratings) {
		this.ratings = ratings;
	}




	public InStock getInStock() {
		return inStock;
	}

	public void setInStock(final InStock inStock) {
		this.inStock = inStock;
	}


	public String getAffiliatedUrl() {
		return affiliatedUrl;
	}


	public void setAffiliatedUrl(final String affiliatedUrl) {
		this.affiliatedUrl = affiliatedUrl;
	}

	public Integer getQuantityInStock() {
		return quantityInStock;
	}

	public void setQuantityInStock(final Integer quantityInStock) {
		this.quantityInStock = quantityInStock;
	}

	public Integer getWarranty() {
		return warranty;
	}

	public void setWarranty(final Integer warranty) {
		this.warranty = warranty;
	}


	public Integer getShippingTime() {
		return shippingTime;
	}

	public void setShippingTime(final Integer shippingTime) {
		this.shippingTime = shippingTime;
	}

	public Double getShippingCost() {
		return shippingCost;
	}

	public void setShippingCost(final Double shippingCost) {
		this.shippingCost = shippingCost;
	}

	public ProductCondition getProductState() {
		return productState;
	}

	public void setProductState(final ProductCondition productState) {
		this.productState = productState;
	}


	public ProviderSupportType getProviderSupportType() {
		return providerSupportType;
	}

	public void setProviderSupportType(final ProviderSupportType providerSupportType) {
		this.providerSupportType = providerSupportType;
	}

	public String getDatasourceConfigName() {
		return datasourceConfigName;
	}

	public void setDatasourceConfigName(final String datasourceConfigName) {
		this.datasourceConfigName = datasourceConfigName;
	}

	/**
	 * @return the key of the feed the fragment was read from, {@code null} outside a feed (see {@link #feedKey})
	 */
	public String getFeedKey() {
		return feedKey;
	}

	public void setFeedKey(final String feedKey) {
		this.feedKey = feedKey;
	}

	/**
	 * @return the last import of the feed by its network (epoch ms), {@code null} when unknown (see {@link #importedAt})
	 */
	public Long getImportedAt() {
		return importedAt;
	}

	public void setImportedAt(final Long importedAt) {
		this.importedAt = importedAt;
	}

	/**
	 * @return the start of the read of the feed when it was outside a feed pass (epoch ms), {@code null} otherwise (see
	 *         {@link #offPassReadStartedAt})
	 */
	public Long getOffPassReadStartedAt() {
		return offPassReadStartedAt;
	}

	public void setOffPassReadStartedAt(final Long offPassReadStartedAt) {
		this.offPassReadStartedAt = offPassReadStartedAt;
	}

	/**
	 * @return the market of the source of the fragment, never {@code null}
	 */
	public Market getMarket() {
		return market;
	}

	public void setMarket(final Market market) {
		this.market = Market.orDefault(market);
	}


	/**
	 * @return the other markets the fragment also gives an offer on, never {@code null}
	 */
	public List<SecondMarket> getSecondMarkets() {
		return secondMarkets;
	}

	public void setSecondMarkets(final List<SecondMarket> secondMarkets) {
		this.secondMarkets = secondMarkets == null ? List.of() : secondMarkets;
	}

	/**
	 * @return the language of the feed of the fragment, {@code null} outside a feed
	 */
	public String getLanguage() {
		return language;
	}

	public void setLanguage(final String language) {
		this.language = language;
	}

	/**
	 * @return true when the texts of the fragment are in the main language of its market, or their language is unknown
	 */
	public boolean inMainLanguage() {
		return language == null || language.equals(market.languages().getFirst());
	}

	public Long getCreationDate() {
		return creationDate;
	}

	public void setCreationDate(Long creationDate) {
		this.creationDate = creationDate;
	}

	public boolean isBrandFragment() {
		return brandFragment;
	}

	public void setBrandFragment(boolean brandFragment) {
		this.brandFragment = brandFragment;
	}

	public Integer getFragmentHashCode() {
		return fragmentHashCode;
	}

	public void setFragmentHashCode(Integer fragmentHashCode) {
		this.fragmentHashCode = fragmentHashCode;
	}

	public Set<String> getAlternateIds() {
		return alternateIds;
	}

	public void setAlternateIds(Set<String> alternateIds) {
		this.alternateIds = alternateIds;
	}



}
