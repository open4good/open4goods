package org.open4goods.api.config.yml;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.open4goods.api.services.completion.EprelCuratedMatchTable;
import org.open4goods.services.eprelservice.service.EprelSearchService;

/**
 * Switches of the EPREL matching rules of {@code EprelCompletionService} (GOU-3278 to GOU-3283, GOU-3639,
 * GOU-3640), bound under {@code eprel-matching} in {@code application.yml}. Each precision rule can be turned off
 * without a revert; the regression set of 70 controlled matches ({@code EprelMatchingRegressionTest}) is replayed
 * with each switch.
 */
public class EprelMatchingProperties {

	/**
	 * When true, an EPREL model that only contains the product model as a whole word (evidence score 1) needs a
	 * product model of at least 7 compact characters, as the compact containment already does. A short reference
	 * such as {@code 14S44} no longer proves a model such as {@code 966565 SBI 14S44 D SAD929C}.
	 */
	private boolean shortWordEvidenceGuard = true;

	/**
	 * When true, the EPREL model replaces the product model ({@code promoteModel}) only on strong evidence: a GTIN
	 * match or an equal model (evidence score 3). A weaker match still attaches the EPREL record.
	 */
	private boolean promoteModelOnStrongEvidenceOnly = true;

	/**
	 * When true, a model match is replaced by a longer sibling EPREL model of the same brand that the offer titles
	 * name ({@code Blade10} → {@code Blade10 Ultra Energy}); the match is rejected when the titles name several
	 * such siblings.
	 */
	private boolean preferTitledSibling = true;

	/**
	 * When true, a purely numeric model or MPN of at least 5 digits ({@code 01928}) is searched as an exact EPREL
	 * model when the other candidates give no match, and is kept only if the EPREL supplier is the catalogue brand
	 * (GOU-3281). Such references are otherwise dropped as order numbers.
	 */
	private boolean sameBrandNumericModel = true;

	/**
	 * When true, the EPREL model that a Cecotec-style reference embeds after a short prefix
	 * ({@code A01_EU01_117901} gives {@code EU01_117901}) is added to the model candidates (GOU-3281).
	 */
	private boolean embeddedReferenceModel = true;

	/**
	 * When true, a catalogue brand other than the EPREL supplier is accepted on an equal model (evidence score 3)
	 * when both brands are equivalent (GOU-3280): equal once spaces, apostrophes and case are removed
	 * ({@code De'Longhi} / {@code DELONGHI}), the same brand through the vertical {@code brandsAlias} ({@code AEG} →
	 * {@code Electrolux}), members of one {@link #brandGroups brand group}, or a catalogue brand that is a
	 * {@link #placeholderBrands placeholder} (marketplace seller, "OEM").
	 */
	private boolean brandEquivalenceOnEqualModel = true;

	/**
	 * Brands registered in EPREL under one another (industrial groups and alias), compared in compact form. A
	 * supplier made of several brands ({@code HOTPOINT/ARISTON}) belongs to the group of each of them.
	 */
	private List<List<String>> brandGroups = new ArrayList<>(List.of(
			List.of("AEG", "Electrolux"),
			List.of("Bosch", "Siemens", "Balay", "Gaggenau", "Neff"),
			List.of("Whirlpool", "Hotpoint", "Ariston", "Indesit"),
			List.of("Candy", "Hoover", "Rosieres"),
			List.of("Brandt", "Fagor", "De Dietrich", "Sauter"),
			List.of("Smart Tech", "Smartek"),
			List.of("Linarie", "LeCepage"),
			List.of("Koenig", "H.Koenig", "Les Petits Champs", "Maison Cavist"),
			List.of("Climadiff", "Avintage"),
			// The catalogue files most Redmi and POCO phones under XIAOMI, EPREL under Redmi and POCO (GOU-4694).
			List.of("Xiaomi", "Redmi", "POCO")));

	/**
	 * Catalogue brands that name no manufacturer (marketplace sellers, placeholders), compared in compact form; a
	 * trailing {@code *} matches a prefix ({@code SUPERMERCHANT*} covers {@code SUPERMERCHANTPL}).
	 */
	private List<String> placeholderBrands = new ArrayList<>(List.of("SUPERMERCHANT*", "NON RENSEIGNE", "OEM"));

	/**
	 * When true, the records of a split system ({@code INDOOR / OUTDOOR}, {@code A+B}) in the
	 * {@link #splitSystemGroups} are matched part by part (GOU-3279): every product reference equal to a part of a
	 * candidate must be a part of the selected record; without such a part, two tied split records are rejected
	 * instead of picked; an indoor or outdoor unit sold alone (offer titles) is not matched to a system record.
	 */
	private boolean splitSystemReferences = true;

	/** EPREL product groups whose records describe split systems, read by {@link #splitSystemReferences}. */
	private List<String> splitSystemGroups = new ArrayList<>(List.of("airconditioners"));

	/**
	 * When true, a product left without match is matched once the colour, market or finish suffixes of the
	 * {@link #brandReferenceSuffixes closed list of its brand} are removed (GOU-3282): {@code SM-F966BZSBEUE} gives
	 * {@code SM-F966B} and matches {@code SM-F966B/DS}, {@code 85T8D} matches {@code 85T8DX1}. The record must be of
	 * the catalogue brand, without brand group, and equal to a product reference once both suffixes are removed; the
	 * product model is not replaced.
	 */
	private boolean referenceSuffixes = true;

	/**
	 * When true, among records of one model that differ by an EPREL suffix of the {@link #brandReferenceSuffixes
	 * closed list}, the suffix listed first is preferred to the version order (GOU-3282): {@code -FR} before
	 * {@code -IT} at Sharp, {@code X1} before {@code X7} at TCL.
	 */
	private boolean marketSuffixPreference = true;

	/**
	 * When true, the {@link BrandReferenceSuffixes#getProductCodes() product codes} of the closed list are removed
	 * as suffixes in the fallback of {@link #referenceSuffixes} (GOU-3639): EPREL {@code TW 621 SILENCE FR
	 * 859991737740} (Whirlpool 12NC) is found for {@code TW621SILENCEFR}, {@code L6TB62K 913123504} (AEG PNC) for
	 * {@code L6TB62K}. A code is no part of the model: a record equal to a product reference once it is removed may
	 * be of an equivalent brand ({@link #brandEquivalenceOnEqualModel}).
	 */
	private boolean productCodeSuffixes = true;

	/**
	 * When true, a product left without match is searched again with a dot and parentheses as separators too
	 * (GOU-3640): INDESIT {@code BTWPD61253FR} finds {@code BTW P D61253 (FR)}, the Bomann {@code KG320-3} without
	 * colour finds {@code KG 320.3}. A dot between two digits needs a separator of the reference at the same place
	 * ({@code XG245F} does not find {@code XG 24.5F}).
	 */
	private boolean dotAndParenthesisSeparators = true;

	/**
	 * When true, a product of a brand with EPREL suffixes in the {@link #brandReferenceSuffixes closed list}, left
	 * without match, is searched again as its model followed by a separated block (GOU-3640): Sharp
	 * {@code QWNI15I47D34X} finds {@code QW-NI15I47D34X-FR}, Teka {@code RVU10020} finds {@code RVU 10020 GBK }. The
	 * block must be an EPREL suffix of the brand, under the rules of {@link #referenceSuffixes}.
	 */
	private boolean suffixedRecordSearch = true;

	/**
	 * When true, a product left without match is matched to the EPREL model of its brand that the offer titles name
	 * (GOU-3283): {@code G7} in "OUKITEL G7 Téléphone Portable…", {@code FIDCP X625 LIT} in "Candy Idea FIDCP X625 LIT
	 * 70 L". The model must be the only model of the brand named, by a strict majority of the titles or by a long
	 * catalogue model that is not a title; the record must be of the catalogue brand, without brand group. The
	 * titles are compared to the EPREL model without its EPREL suffix of the {@link #brandReferenceSuffixes closed
	 * list}, when {@link #referenceSuffixes} is on (GOU-5622): "HP E24 G4" names {@code E24 G4 HSD-0054-W}. The
	 * product model is not replaced.
	 */
	private boolean titleReferences = true;

	/**
	 * EPREL suppliers of a catalogue brand that differ from it in compact form, read by {@link #titleReferences} as
	 * the brand itself (GOU-5622): HP registers its monitors as {@code HP, Inc.}. Keys and names are compared in
	 * compact form. The YAML map is merged into this default: a brand erased from the YAML only stays active.
	 */
	private Map<String, List<String>> brandSuppliers = new LinkedHashMap<>(Map.of("HP", List.of("HP, Inc.")));

	/** Compact length up to which a model ({@code G7}) must appear with its own words beside the brand in a title. */
	private int titleReferenceShortModelLength = 4;

	/**
	 * Records of a brand read at most per search; a brand with more records is left to the other rules. From 1 to
	 * {@link EprelSearchService#MAX_SUPPLIER_MODEL_LIMIT} (9 999): the search reads one record more, within the
	 * Elasticsearch {@code index.max_result_window} of 10 000.
	 */
	private int titleReferenceBrandModelLimit = EprelSearchService.MAX_SUPPLIER_MODEL_LIMIT;

	/** Hours a list of brand models is kept in memory before it is read again. */
	private int titleReferenceCacheHours = 12;

	/**
	 * When true, a smartphone left without match, in the {@link #smartphoneReferenceGroup}, is matched by the
	 * deterministic references of GOU-4047 (lever 9, without web search): the Samsung code read in its labels
	 * ({@code SM-F966BDBBEUE}, {@code SM-S948}) for the {@code SM-F966B/DS} record, or the commercial name that the
	 * offer titles put right after a brand of the {@link #commercialNameBrands} ({@code Note 56 Plus}). The catalogue
	 * brand must name the EPREL supplier; several models named give no match. The product model is not replaced.
	 */
	private boolean smartphoneReferences = true;

	/** EPREL product group of the smartphones, the only one {@link #smartphoneReferences} reads. */
	private String smartphoneReferenceGroup = "smartphonestablets20231669";

	/** Brands registering the commercial name as EPREL model identifier (GOU-4025 §4). */
	private List<String> commercialNameBrands = new ArrayList<>(List.of("Ulefone", "Doogee", "Cubot"));

	/**
	 * When true, a record found by a model reference (not by the GTIN) is in conflict when another code of the product
	 * (model, alternate model or MPN, split at commas) is the exact model of an EPREL record of another model and of a
	 * compatible brand (GOU-4178): a Redmi Note 15 Pro+ carrying {@code 2510ERA8BG} and a wrong merchant code
	 * {@code 24115RA8EG} (Note 14 Pro+). The record of the model named by the most offer titles is then matched
	 * (GOU-5939). On a tie, or when no title names one, only the curated table can settle it.
	 */
	private boolean conflictingCodeGuard = true;

	/**
	 * When true, a product code that several EPREL models of the catalogue brand carry after different texts proves
	 * no model (GOU-4943): {@code W566C} ends {@code 978931 WF 714 A W566C} and {@code 10012651 WD 12814 A/E W566C}.
	 * The offer titles then name the model, without its leading article number; none or several give no match, and a
	 * model an earlier match taught the product is forgotten when the titles do not name it.
	 */
	private boolean sharedCodeGuard = true;

	/**
	 * When true, a record not given by the GTIN is kept only when the product is, or is not, its "+" model (GOU-5914):
	 * {@code Tab A9} and {@code Tab A9+} are equal for the other rules, which do not read the "+". The offer titles
	 * decide, else a reference written with the "+"; the record of the other model is taken when they name it, and none
	 * when nothing tells two registered models apart. A final {@code A+} to {@code A+++} is an energy class, but in
	 * {@link #getSmartphoneReferenceGroup()}, and a name no label holds refuses no record (GOU-5957).
	 */
	private boolean plusSignGuard = true;

	/**
	 * When true, a product left without match by the other rules is matched by the manufacturer reference written in
	 * its GTIN, after a company prefix of {@link #gtinReferencePrefixes} (GOU-5071): Cecotec {@code 8435484021425}
	 * holds {@code 02142}, its EPREL model. The record must register exactly that model under the catalogue brand, and
	 * no label of the product may name another numeric model of the brand. The reference becomes the model of a
	 * product that has none. Turned off, the next search of such a product removes the match and that model. Off by
	 * default, on in {@code application.yml} since the beta proof of GOU-5134.
	 */
	private boolean gtinReferences = false;

	/**
	 * GTIN prefixes per catalogue brand, in 13-digit form, whose next digits, check digit left out, are the
	 * manufacturer reference registered in EPREL. A brand enters the list only once this is measured. The YAML map is
	 * merged into this default: a brand erased from the YAML only stays active.
	 */
	private Map<String, List<String>> gtinReferencePrefixes = new LinkedHashMap<>(
			Map.of("Cecotec", List.of("8435484")));

	/**
	 * When true, a product left without match by every other rule is matched by the curated table of lever 9
	 * (GOU-4048, {@code EprelCuratedMatchTable}): its GTIN, or its catalogue brand and model, gives a verified EPREL
	 * registration number. The match keeps its source in the product; turned off, the next search of such a product
	 * removes it, and leaves the other matches alone. Off by default, on in beta ({@code application-beta.yml}): the
	 * removal path is new, prod turns it on by its own PR after the beta proof (CTO, GOU-4063).
	 */
	private boolean curatedMatches = false;

	/**
	 * When true, a product left without match by every other rule, curated table included, is matched by the EPREL
	 * registration number a merchant gives ({@link #merchantCodeAttributes}), else by the manufacturer model number it
	 * gives ({@link #merchantModelAttributes}), on a record of the catalogue brand (GOU-5915). The match keeps its
	 * source in the product; turned off, the next search of such a product removes it. Off by default, on in beta
	 * ({@code application-beta.yml}); prod by its own PR after the beta proof.
	 */
	private boolean merchantReferences = false;

	/** Raw attributes holding an EPREL registration number (Rakuten). */
	private List<String> merchantCodeAttributes = new ArrayList<>(List.of("EPREL CERTIFICATION CODE"));

	/** Raw attributes holding the model number of the manufacturer, as registered in EPREL (Rakuten). */
	private List<String> merchantModelAttributes = new ArrayList<>(List.of("NUMERO DE MODELE DU FABRICANT"));

	/**
	 * Raw attributes holding the screen size. A merchant reference to a record of another size is refused when none of
	 * them gives the size of the record.
	 */
	private List<String> merchantScreenSizeAttributes = new ArrayList<>(
			List.of("DIAGONALE_POUCES", "DIAGONALE", "TAILLE DE L'ECRAN"));

	/** Spring resource location of the curated table, in format 2 ({@link EprelCuratedMatchTable#COLUMNS}). */
	private String curatedMatchesLocation = EprelCuratedMatchTable.DEFAULT_LOCATION;

	/**
	 * Closed list of reference suffixes per brand, read by {@link #referenceSuffixes} and
	 * {@link #marketSuffixPreference}. Sources: GOU-3271 annex {@code analyse-echantillons} and GOU-3413 (02/12).
	 * Setting the list in {@code application.yml} replaces these defaults entirely.
	 */
	private List<BrandReferenceSuffixes> brandReferenceSuffixes = new ArrayList<>(List.of(
			// SM-F966BZSBEUE (colour then region) for the SM-F966B/DS record.
			new BrandReferenceSuffixes(List.of("Samsung"), List.of("(?<=^SM[- ]?[A-Z]\\d{3}[A-Z])[A-Z]{6}"),
					List.of("/DS")),
			// 85T8DX1, 98X11KX7: X1 is the variant of the French offers (75C6KX1).
			new BrandReferenceSuffixes(List.of("TCL"), List.of(), List.of("X1", "X2", "X7", "XB", "XC")),
			// SBS7367-INOX, KS7254-BLANC for the SBS 7367 and KS 7254 records.
			new BrandReferenceSuffixes(List.of("Bomann"), List.of("[- ]?(?:INOX|BLANC|NOIR|BEIGE|SILVER)"),
					List.of()),
			// QW-NI15I47D34X-FR, ES-NFA714BWNNA-IT: the French market first.
			new BrandReferenceSuffixes(List.of("Sharp"), List.of(),
					List.of("-FR", "-(?:BE|DE|EE|ES|IT|NL|PL|PT|UK)")),
			// CFE12EW80/W-FR, CFE12EW80/W-UK (eprel-products, 05/12).
			new BrandReferenceSuffixes(List.of("Comfee"), List.of(), List.of("-FR", "-UK")),
			// RVU 10020 GBK (glass black) for RVU10020 (eprel-products, 05/12).
			new BrandReferenceSuffixes(List.of("Teka"), List.of(), List.of("GBK")),
			// WPGBI 7473-20 (index) for WPgbi 7473_994866651 (article number).
			new BrandReferenceSuffixes(List.of("Liebherr"), List.of("-2\\d"), List.of("_\\d{8,10}")),
			// KWT 6722 IGS-1 OBSW (finish) for KWT 6722 iGS-1.
			new BrandReferenceSuffixes(List.of("Miele"), List.of("[- ]?OBSW"), List.of()),
			// L6TB62K 913123504, ABB660F1AS 922691688: PNC of 9 digits from 91 to 94 (eprel-products, 05/12).
			new BrandReferenceSuffixes(List.of("AEG", "Electrolux"), List.of(), List.of(),
					List.of("\\s9[1-4]\\d{7}")),
			// TW 621 SILENCE FR 859991737740, TW621DSFCPL 859991738710: 12NC (eprel-products, 05/12).
			new BrandReferenceSuffixes(List.of("Whirlpool"), List.of(), List.of(), List.of("\\s859\\d{9}")),
			// E24 G4 HSD-0054-W, HP Z22n G2(HSTND-9641-L): regulatory model after the commercial name (GOU-5622).
			new BrandReferenceSuffixes(List.of("HP"), List.of(), List.of("[ ]?\\(?HST?N?D-[0-9A-Z]+(?:-[0-9A-Z]+)?\\)?")),
			// L27-45(A24270FL0), T34w-30(A21340WT0): machine type in parentheses (GOU-5622).
			new BrandReferenceSuffixes(List.of("Lenovo"), List.of(), List.of("[ ]?\\([A-Z0-9]+\\)"))));

	public boolean isShortWordEvidenceGuard() {
		return shortWordEvidenceGuard;
	}

	public void setShortWordEvidenceGuard(boolean shortWordEvidenceGuard) {
		this.shortWordEvidenceGuard = shortWordEvidenceGuard;
	}

	public boolean isPromoteModelOnStrongEvidenceOnly() {
		return promoteModelOnStrongEvidenceOnly;
	}

	public void setPromoteModelOnStrongEvidenceOnly(boolean promoteModelOnStrongEvidenceOnly) {
		this.promoteModelOnStrongEvidenceOnly = promoteModelOnStrongEvidenceOnly;
	}

	public boolean isPreferTitledSibling() {
		return preferTitledSibling;
	}

	public void setPreferTitledSibling(boolean preferTitledSibling) {
		this.preferTitledSibling = preferTitledSibling;
	}

	public boolean isSameBrandNumericModel() {
		return sameBrandNumericModel;
	}

	public void setSameBrandNumericModel(boolean sameBrandNumericModel) {
		this.sameBrandNumericModel = sameBrandNumericModel;
	}

	public boolean isEmbeddedReferenceModel() {
		return embeddedReferenceModel;
	}

	public void setEmbeddedReferenceModel(boolean embeddedReferenceModel) {
		this.embeddedReferenceModel = embeddedReferenceModel;
	}

	public boolean isBrandEquivalenceOnEqualModel() {
		return brandEquivalenceOnEqualModel;
	}

	public void setBrandEquivalenceOnEqualModel(boolean brandEquivalenceOnEqualModel) {
		this.brandEquivalenceOnEqualModel = brandEquivalenceOnEqualModel;
	}

	public List<List<String>> getBrandGroups() {
		return brandGroups;
	}

	public void setBrandGroups(List<List<String>> brandGroups) {
		this.brandGroups = brandGroups == null ? new ArrayList<>() : brandGroups;
	}

	public List<String> getPlaceholderBrands() {
		return placeholderBrands;
	}

	public void setPlaceholderBrands(List<String> placeholderBrands) {
		this.placeholderBrands = placeholderBrands == null ? new ArrayList<>() : placeholderBrands;
	}

	public boolean isSplitSystemReferences() {
		return splitSystemReferences;
	}

	public void setSplitSystemReferences(boolean splitSystemReferences) {
		this.splitSystemReferences = splitSystemReferences;
	}

	public List<String> getSplitSystemGroups() {
		return splitSystemGroups;
	}

	public void setSplitSystemGroups(List<String> splitSystemGroups) {
		this.splitSystemGroups = splitSystemGroups;
	}

	public boolean isReferenceSuffixes() {
		return referenceSuffixes;
	}

	public void setReferenceSuffixes(boolean referenceSuffixes) {
		this.referenceSuffixes = referenceSuffixes;
	}

	public boolean isTitleReferences() {
		return titleReferences;
	}

	public void setTitleReferences(boolean titleReferences) {
		this.titleReferences = titleReferences;
	}

	public Map<String, List<String>> getBrandSuppliers() {
		return brandSuppliers;
	}

	public void setBrandSuppliers(Map<String, List<String>> brandSuppliers) {
		this.brandSuppliers = brandSuppliers == null ? new LinkedHashMap<>() : brandSuppliers;
	}

	public int getTitleReferenceShortModelLength() {
		return titleReferenceShortModelLength;
	}

	public void setTitleReferenceShortModelLength(int titleReferenceShortModelLength) {
		this.titleReferenceShortModelLength = titleReferenceShortModelLength;
	}

	public int getTitleReferenceBrandModelLimit() {
		return titleReferenceBrandModelLimit;
	}

	public void setTitleReferenceBrandModelLimit(int titleReferenceBrandModelLimit) {
		if (titleReferenceBrandModelLimit < 1 || titleReferenceBrandModelLimit > EprelSearchService.MAX_SUPPLIER_MODEL_LIMIT) {
			throw new IllegalArgumentException("eprel-matching.title-reference-brand-model-limit must be between 1 and "
					+ EprelSearchService.MAX_SUPPLIER_MODEL_LIMIT + ": " + titleReferenceBrandModelLimit);
		}
		this.titleReferenceBrandModelLimit = titleReferenceBrandModelLimit;
	}

	public int getTitleReferenceCacheHours() {
		return titleReferenceCacheHours;
	}

	public void setTitleReferenceCacheHours(int titleReferenceCacheHours) {
		this.titleReferenceCacheHours = titleReferenceCacheHours;
	}

	public boolean isSmartphoneReferences() {
		return smartphoneReferences;
	}

	public void setSmartphoneReferences(boolean smartphoneReferences) {
		this.smartphoneReferences = smartphoneReferences;
	}

	public String getSmartphoneReferenceGroup() {
		return smartphoneReferenceGroup;
	}

	public void setSmartphoneReferenceGroup(String smartphoneReferenceGroup) {
		this.smartphoneReferenceGroup = smartphoneReferenceGroup;
	}

	public List<String> getCommercialNameBrands() {
		return commercialNameBrands;
	}

	public void setCommercialNameBrands(List<String> commercialNameBrands) {
		this.commercialNameBrands = commercialNameBrands == null ? new ArrayList<>() : commercialNameBrands;
	}

	public boolean isConflictingCodeGuard() {
		return conflictingCodeGuard;
	}

	public void setConflictingCodeGuard(boolean conflictingCodeGuard) {
		this.conflictingCodeGuard = conflictingCodeGuard;
	}

	public boolean isSharedCodeGuard() {
		return sharedCodeGuard;
	}

	public void setSharedCodeGuard(boolean sharedCodeGuard) {
		this.sharedCodeGuard = sharedCodeGuard;
	}

	public boolean isPlusSignGuard() {
		return plusSignGuard;
	}

	public void setPlusSignGuard(boolean plusSignGuard) {
		this.plusSignGuard = plusSignGuard;
	}

	public boolean isGtinReferences() {
		return gtinReferences;
	}

	public void setGtinReferences(boolean gtinReferences) {
		this.gtinReferences = gtinReferences;
	}

	public Map<String, List<String>> getGtinReferencePrefixes() {
		return gtinReferencePrefixes;
	}

	public void setGtinReferencePrefixes(Map<String, List<String>> gtinReferencePrefixes) {
		this.gtinReferencePrefixes = gtinReferencePrefixes == null ? new LinkedHashMap<>() : gtinReferencePrefixes;
	}

	public boolean isCuratedMatches() {
		return curatedMatches;
	}

	public void setCuratedMatches(boolean curatedMatches) {
		this.curatedMatches = curatedMatches;
	}

	public boolean isMerchantReferences() {
		return merchantReferences;
	}

	public void setMerchantReferences(boolean merchantReferences) {
		this.merchantReferences = merchantReferences;
	}

	public List<String> getMerchantCodeAttributes() {
		return merchantCodeAttributes;
	}

	public void setMerchantCodeAttributes(List<String> merchantCodeAttributes) {
		this.merchantCodeAttributes = merchantCodeAttributes == null ? new ArrayList<>() : merchantCodeAttributes;
	}

	public List<String> getMerchantModelAttributes() {
		return merchantModelAttributes;
	}

	public void setMerchantModelAttributes(List<String> merchantModelAttributes) {
		this.merchantModelAttributes = merchantModelAttributes == null ? new ArrayList<>() : merchantModelAttributes;
	}

	public List<String> getMerchantScreenSizeAttributes() {
		return merchantScreenSizeAttributes;
	}

	public void setMerchantScreenSizeAttributes(List<String> merchantScreenSizeAttributes) {
		this.merchantScreenSizeAttributes = merchantScreenSizeAttributes == null ? new ArrayList<>() : merchantScreenSizeAttributes;
	}

	public String getCuratedMatchesLocation() {
		return curatedMatchesLocation;
	}

	public void setCuratedMatchesLocation(String curatedMatchesLocation) {
		this.curatedMatchesLocation = curatedMatchesLocation;
	}

	public boolean isMarketSuffixPreference() {
		return marketSuffixPreference;
	}

	public void setMarketSuffixPreference(boolean marketSuffixPreference) {
		this.marketSuffixPreference = marketSuffixPreference;
	}

	public boolean isProductCodeSuffixes() {
		return productCodeSuffixes;
	}

	public void setProductCodeSuffixes(boolean productCodeSuffixes) {
		this.productCodeSuffixes = productCodeSuffixes;
	}

	public boolean isDotAndParenthesisSeparators() {
		return dotAndParenthesisSeparators;
	}

	public void setDotAndParenthesisSeparators(boolean dotAndParenthesisSeparators) {
		this.dotAndParenthesisSeparators = dotAndParenthesisSeparators;
	}

	public boolean isSuffixedRecordSearch() {
		return suffixedRecordSearch;
	}

	public void setSuffixedRecordSearch(boolean suffixedRecordSearch) {
		this.suffixedRecordSearch = suffixedRecordSearch;
	}

	public List<BrandReferenceSuffixes> getBrandReferenceSuffixes() {
		return brandReferenceSuffixes;
	}

	public void setBrandReferenceSuffixes(List<BrandReferenceSuffixes> brandReferenceSuffixes) {
		this.brandReferenceSuffixes = brandReferenceSuffixes == null ? new ArrayList<>() : brandReferenceSuffixes;
	}

	/**
	 * Reference suffixes of some brands, as regular expressions matched case-insensitively at the end of a trimmed
	 * reference. One suffix is removed, and only when the rest is still a model code (letters and digits).
	 */
	public static class BrandReferenceSuffixes {

		/** Brands of the entry, compared as whole words to the catalogue brand or the EPREL supplier. */
		private List<String> brands = new ArrayList<>();

		/** Suffixes of the catalogue references (colour, finish, index) that EPREL does not register. */
		private List<String> catalogue = new ArrayList<>();

		/** Suffixes that EPREL appends to the model (market, article number), the preferred one first. */
		private List<String> eprel = new ArrayList<>();

		/**
		 * Product codes of the manufacturer (PNC, 12NC) appended to the model on either side, read by
		 * {@link EprelMatchingProperties#productCodeSuffixes}.
		 */
		private List<String> productCodes = new ArrayList<>();

		public BrandReferenceSuffixes() {
		}

		public BrandReferenceSuffixes(List<String> brands, List<String> catalogue, List<String> eprel) {
			this(brands, catalogue, eprel, List.of());
		}

		public BrandReferenceSuffixes(List<String> brands, List<String> catalogue, List<String> eprel,
				List<String> productCodes) {
			this.brands = new ArrayList<>(brands);
			this.catalogue = validSuffixes(catalogue);
			this.eprel = validSuffixes(eprel);
			this.productCodes = validSuffixes(productCodes);
		}

		public List<String> getBrands() {
			return brands;
		}

		public void setBrands(List<String> brands) {
			this.brands = brands == null ? new ArrayList<>() : brands;
		}

		public List<String> getCatalogue() {
			return catalogue;
		}

		public void setCatalogue(List<String> catalogue) {
			this.catalogue = validSuffixes(catalogue);
		}

		public List<String> getEprel() {
			return eprel;
		}

		public void setEprel(List<String> eprel) {
			this.eprel = validSuffixes(eprel);
		}

		public List<String> getProductCodes() {
			return productCodes;
		}

		public void setProductCodes(List<String> productCodes) {
			this.productCodes = validSuffixes(productCodes);
		}

		/**
		 * Fails the binding on a suffix that is not a regular expression on its own: a broken entry such as
		 * {@code a)|(b} would otherwise escape the end anchor, or fail on every product.
		 */
		private static List<String> validSuffixes(List<String> suffixes) {
			List<String> valid = new ArrayList<>();
			for (String suffix : suffixes == null ? List.<String>of() : suffixes) {
				try {
					Pattern.compile(suffix);
				} catch (PatternSyntaxException | NullPointerException e) {
					throw new IllegalArgumentException("Invalid EPREL reference suffix: " + suffix, e);
				}
				valid.add(suffix);
			}
			return valid;
		}
	}
}
