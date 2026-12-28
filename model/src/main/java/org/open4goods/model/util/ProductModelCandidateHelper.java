package org.open4goods.model.util;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.model.product.Product;

/**
 * Shared helpers for deriving and filtering product model identifiers.
 */
public final class ProductModelCandidateHelper {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{Alnum}]+");
    private static final int MAX_PERSISTED_MODEL_LENGTH = 48;
    private static final int MAX_PERSISTED_MODEL_SPACES = 4;
    private static final Pattern STORAGE_VARIANT_PATTERN = Pattern.compile(
            "(?i).*\\b\\d+\\s*(?:GO|GB|TO|TB)(?:\\s*/\\s*\\d+\\s*(?:GO|GB|TO|TB))*\\b.*");
    private static final Pattern CATEGORY_TITLE_PATTERN = Pattern.compile(
            "(?i).*(?:SMARTPHONE|TELEVISEUR|\\bTV|REFRIGERATEUR|CONGELATEUR|LAVE\\s*-?\\s*LINGE|LAVE\\s*-?\\s*VAISSELLE|CLIMATISEUR|FOUR|CUISINIERE|ORDINATEUR|ULTRABOOK)\\b.*");
    /**
     * Leading computer category words that merchant titles put before the reference (GOU-4328): {@code PC PORTABLE},
     * {@code ORDINATEUR PORTABLE T460}, {@code ULTRABOOK}, {@code PORTABLE-15.6}. They are never part of a model:
     * {@link #cleanForStorage(String, ModelCandidateSource)} removes them and keeps the reference that follows, if
     * any. Only a leading position is refused, so named models such as {@code Surface Laptop 7} stay valid.
     */
    private static final Pattern CATEGORY_WORD_PREFIX_PATTERN = Pattern.compile(
            "(?i)^(?:(?:PC|ORDINATEURS?|PORTABLES?|ULTRABOOKS?|NOTEBOOKS?|LAPTOPS?)(?:[\\s\\-_/.,:]+|$))+");
    /**
     * Shop or seller name read as a model (GOU-4328): digits glued to a long word, such as {@code 123CONSOMMABLES}.
     * {@link ManufacturerPartNumbers} refuses the same names by their lowercase run, which stored models no longer
     * have once upper-cased.
     */
    private static final Pattern SHOP_NAME_PATTERN = Pattern.compile("(?i)^\\d{1,4}[A-Z]{7,}$");
    private static final String DIMENSION_UNIT_SUFFIX = "(?i:MM|CM|DM|M|KG|G|ML|CL|L|WH|W|V|HZ|GO|GB|TO|TB|MO|MB|PX|P|IN|I)?";
    /**
     * Bare numbers and dimensions ({@code 55X32}, {@code 1920X1080}, {@code 568X500X430MM}, {@code L60XP60XH85CM}).
     * A dimension only ends with a unit (GOU-4335): {@code 21X0000TFR} is a Lenovo reference, not {@code 21 x 0000}
     * followed by three letters.
     */
    private static final Pattern DEGENERATE_MODEL_PATTERN = Pattern.compile(
            "^\\d+$|^\\d+(?:[xX]\\d+){1,3}" + DIMENSION_UNIT_SUFFIX
                    + "$|^[lL]?\\d+[xX][pP]?\\d+(?:[xX][hH]?\\d+)?" + DIMENSION_UNIT_SUFFIX + "$");
    /**
     * A measure anywhere in the candidate ({@code 2M}, {@code 5KG}, {@code 55 POUCES}). The number of a hyphenated
     * reference whose first part ends with a letter and two digits or more is not a measure (GOU-4335):
     * {@code A515-58M} is an Acer model, not 58 metres; {@code I3-2328M} stays rejected.
     */
    private static final Pattern DIMENSION_OR_SPEC_PATTERN = Pattern.compile(
            "(?i).*(?<![A-Z]\\d{2,6}-)\\b\\d+(?:[,.]\\d+)?\\s*(?:MM|CM|M|KG|G|L|W|HZ|KWH|MP|POUCES?|INCH|INCHES)\\b.*");
    /**
     * Technical specification tokens that offer titles carry next to the model and that are never a model, whatever
     * the vertical (GOU-4316): memory ({@code DDR5-SDRAM}, {@code LPDDR5X}, {@code 16GBDDR4}, {@code PC4-25600},
     * {@code 8192MO}), Wi-Fi ({@code 802.11AX}, {@code WIFI6E}), storage ({@code SSD512GO}, {@code 256SSD},
     * {@code 1000GO}), processor ({@code I5-6300U}, {@code CORE I7-1255U}, {@code RYZEN 7 7730U},
     * {@code R5-5500U}, {@code 7840HS},
     * {@code 1135G7}, {@code N4020}, {@code 4800MQ}, {@code I3-N305}, {@code U5-226V}, {@code 7-7840HS},
     * {@code X1P-26}, GOU-4881, {@code RYZEN3 3200U 2}, {@code X2P-42-100/4}, GOU-5026),
     * screen ({@code FHD-16}, {@code 15.6IPS}), battery ({@code PRO-5000MAH}), graphics ({@code RTX4060}, {@code GTX1650}, {@code UHD620}), connectors
     * ({@code HDMI2.1}, {@code USB3.2}, {@code BT5.3}), frequency ({@code 4.7GHZ}), cores and threads
     * ({@code 14C/20T}) and operating system ({@code WIN11PRO}, {@code W11-PRO}). The whole candidate must match: a
     * model that only contains such a token is kept. See also {@link #TECHNICAL_SPEC_PREFIX_PATTERN}.
     */
    private static final Pattern TECHNICAL_SPEC_TOKEN_PATTERN = Pattern.compile("(?i)"
            // memory
            + "S?DRAM(?:[- ]?\\d+)?|RAM[- ]?\\d+(?:GO|GB|MO|MB)?|\\d{3,5}\\s?(?:MO|MB)"
            + "|(?:RAM|STOCKAGE|EXTENSIBLE)[- ]?(?:DDR\\d-)?\\d+(?:GO|GB|TO|TB)|\\d{1,4}\\s?(?:GO|GB|TO|TB)"
            + "|\\d{1,3}\\s?(?:GO|GB)[- ]?(?:(?:LP)?DDR\\d[A-Z]?|S?DRAM|RAM)\\S*|PC[2-5]L?[- ]?\\d{4,5}[A-Z]?"
            // Wi-Fi and storage
            + "|WI-?FI[- ]?\\d[A-Z]?|(?:HDD|EMMC|NVME)[- ]?\\d+(?:[.,]\\d+)?\\s?(?:GO|GB|TO|TB)?"
            + "|\\d+(?:[.,]\\d+)?\\s?(?:GO|GB|TO|TB)?[- ]?(?:SSD|HDD|EMMC|NVME)"
            // processor
            + "|(?:INTEL[- ]?)?(?:CORE[- ]?)?I[3579][- ]?(?:\\d{4,5}[A-Z]{0,2}\\d?|\\d[A-Z]\\d{2}|GEN\\d{1,2}|\\d{1,2}E)"
            + "|(?:INTEL[- ]?)?CORE[- ]?I[3579]|M[357]-\\d{4}Y\\d*"
            + "|(?:INTEL[- ]?)?(?:CORE[- ]?)?ULTRA[- ]?[579][- ]?\\d{3}[A-Z]{1,2}"
            + "|(?:AMD[- ]?)?RYZEN[- ]?[3579](?:[- ]?(?:PRO[- ]?)?\\d{4}(?:[A-Z]{0,2}|[A-Z]{1,2} \\d))?"
            + "|R[3579][- ]\\d{4}[A-Z]{0,2}|\\d{4,5}(?:HX|HS|HK|HQ|H|U|P)|\\d{4}G[1-7]"
            // older mobile suffixes, Core i3 N series, short Core and Core Ultra names, truncated Ryzen and Snapdragon
            + "|\\d{4}(?:MQ|QM|MX|XM|GE)|\\d{3}XM|(?:INTEL[- ]?)?(?:CORE[- ]?)?I3[- ]?N\\d{3}"
            + "|(?:U|C|CORE[- ]?)[3579][- ]\\d{3}(?:HX|H|U|V)|[3579]-\\d{4}(?:HX|HS|H|U)"
            + "|PRO-(?:\\d{3}[HUV]|\\d{4}U)|A\\d{1,2}-\\d{4}MX?|M[357]-\\dY\\d{2}|X[57]-[EZ]\\d{4}|E-2\\d{3}M"
            + "|X[12][EP]-\\d{2}(?:-\\d{3}(?:/\\d{1,2})?)?|MTK?[68]\\d{3}|SNAPDRAGON[- ]?\\d{3}"
            + "|CORE2DUO|INTEL\\d{4}[UY]|\\d{1,4}-CORE"
            + "|N\\d{2,4}-(?:\\d{1,2}GO|WINDOWS\\d*)|N[3-5]\\d{3}(?:\\d{1,2}GO|/N\\d{4})|J\\d{4}/\\S+"
            + "|N1\\d{2}N\\d{2}N\\d{4}|LAKE-N\\d{2,3}"
            + "|N\\d{4}RAM|N\\d{2,3}-NVIDIA|I[3579](?:\\d{1,2}GO|-GEN|-LM\\d{3})|HX\\d{3}/\\d"
            + "|R[3579]-\\d{4}[HU]\\d{1,2}G[BO]"
            + "|N\\d{4}[A-Z]?|N(?:95|97|100|150|200|250|300|305|350|355)(?:/N\\d{3,4})*"
            + "|(?:INTEL[- ]?)?(?:CELERON|PENTIUM)(?:[- ]?(?:SILVER|GOLD))?[- ]?[A-Z]?\\d{3,4}[A-Z]{0,2}"
            + "|(?:AMD[- ]?)?ATHLON(?:[- ]?(?:SILVER|GOLD))?[- ]?\\d{3,4}[A-Z]{0,2}"
            // graphics
            + "|(?:NVIDIA[- ]?)?(?:GEFORCE[- ]?)?(?:RTX|GTX)[- ]?A?\\d{3,4}(?:[- ]?(?:TI|SUPER))?(?:[- ]?MAX-?Q)?"
            + "|\\d{4}[- ]?(?:TI|SUPER|XT)"
            + "|MX[1-5]\\d0|MX(?:1[135]|2[35]|3[35]|45|5[57])0-(?:\\d{1,2}|RAM)|[2-5]0[5-9]0-G?DDR\\d"
            + "|(?:INTEL[- ]?)?(?:UHD|IRIS(?:[- ]?XE)?)[- ]?(?:GRAPHICS[- ]?)?[5-6]\\d{2}"
            + "|(?:AMD[- ]?)?RADEON[- ]?(?:RX[- ]?)?\\d{3,4}[A-Z]{0,2}(?:[- ]?XT)?|RX[- ]?[5-9]\\d{3}[MS]?(?:[- ]?XT)?"
            // connectors
            + "|HDMI[- ]?\\d(?:\\.\\d)?[A-Z]?|USB[- ]?(?:\\d(?:\\.\\d)?|[AC])(?:[- ]?(?:GEN[- ]?\\d(?:X\\d)?|[AC]))?"
            + "|(?:BT|BLUETOOTH)[- ]?\\d(?:\\.\\d)?|THUNDERBOLT[- ]?\\d|RJ[- ]?45"
            // screen and battery
            + "|(?:FHD|QHD|WUXGA)[- ]?\\d{1,4}(?:GO|GB)?|1[0-8](?:[.,]?\\d)?-?(?:IPS|INTEL|AMD|NVIDIA)(?:-\\S+)?"
            + "|1[0-8][.,]\\d(?:PC|HD)|1080P-\\d{2}|1200(?:IPS|FHD)|(?:PRO-|EXTENSIBLE-)?\\d{4,5}MAH(?:-WINDOWS|X\\d)?"
            + "|1[0-8][.,]\\d\"\\s?(?:FHD|QHD|WUXGA)"
            // title fragments: "cœurs/16" (the "œ" splits the token), "Zen3 8C-16T jusqu'a", "BT5 WiFi5 USB3.2",
            // "pas cher 24Go" (GOU-5026)
            + "|URS(?:/\\d{1,2}|-(?:12|16))|ZEN[1-5]\\d{1,2}C-\\d{1,2}T(?:JUSQU)?|BT\\dWIFI\\dE?USB\\d\\.\\d|CHER\\d{1,3}GO"
            // frequency, cores and threads, operating system
            + "|\\d+(?:[.,]\\d+)?\\s?[GM]HZ|\\d{1,2}C/\\d{1,2}T"
            + "|WIN(?:DOWS)?[- ]?(?:1[01]|[78])(?:[- ]?[A-Z]{1,8})?"
            // W11 PRO is also a HOTWAV smartphone: the short form needs a hyphen or a glued edition
            + "|W(?:1[01]|[78])(?:-[A-Z]{1,8}|PRO|HOME|FAMILLE|FAMILY)");
    /**
     * Prefixes of technical specifications (GOU-4316): a candidate that starts with a memory, Wi-Fi or storage
     * prefix ({@code DDR}, {@code LPDDR}, {@code GDDR}, {@code 802.11}, {@code SSD}) is never a model, whatever
     * follows ({@code DDR4-3200MHZ}, {@code LPDDR5X-8533MT/S}, {@code 802.11AX/BT5.2}, {@code SSD-M.2}). Neither is a
     * title fragment glued to a processor, cores and threads, frequency, battery, laptop screen or operating system
     * token ({@code I7-6600U-NVIDIA}, {@code 14C/20TJUSQU}, {@code 1.6GHZCORE}, {@code 64.98WH},
     * {@code 15.6FHD-INTEL}, {@code 11PRO-RJ45-ORDINATEUR}, {@code WIN10PRO64}),
     * nor a connector, Wi-Fi, storage or processor token glued to another word ({@code HDMI/USB3.2/JACK3.5},
     * {@code WIFI5-WINDOWS}, {@code 256SSDW11}, {@code 6500Y-8GO}, GOU-4881).
     */
    private static final Pattern TECHNICAL_SPEC_PREFIX_PATTERN = Pattern.compile("(?i)(?:LP|G)?DDR|802[.\\- ]?11|SSD"
            + "|I[3579][-/]\\d|\\d{1,2}C[/-]\\d{1,2}T|\\d+(?:[.,]\\d+)?\\s?[GM]HZ|\\d+[.,]\\d+\\s?WH"
            + "|1[1-8][.,]?\\d?\\s?(?:FHD|QHD|WUXGA)|\\d{0,2}PRO-RJ45|RJ45|WIN(?:DOWS)?-?1[01](?:PRO|\\d{4}MAH)"
            + "|(?:MX)?\\d{3}-(?:WINDOWS|CLAVIER|LECTEUR|PROCESSEUR|INTEL|MICREAR)|M\\.2-(?:CLAVIER|PROCESSEUR)"
            + "|GO/\\d|GHZ\\d"
            + "|(?:PRO-)?HDMI/|WI-?FI[4-7]?E?/|WI-?FI[4-7]E?-|USB\\d\\.\\dBT|\\d?BT\\d\\.\\d|\\d\\.\\d-?(?:WI-?FI|RJ45)"
            + "|1[01]PRO-?(?:AZERTY|SOURIS|TOUCH|WI?FI|BT\\d)|\\d{1,4}(?:GO|GB|TO|TB)?/?SSD"
            + "|\\d{2,4}GO(?:CORE|WIFI|ROM)|\\d{0,3}OCTA-CORE|2-(?:EN|IN)-1(?:-|$)|FHD-I[3579]-"
            + "|M[357]-\\d{4}Y-|\\d{4}[HUY][-/](?:\\d{1,3}(?:GO)?(?:/|$)|WINDOWS|DDR|\\d{4}[UY]/)"
            + "|(?:PRO|GAMER|PORTABLE)-?1[0-8]\\.\\d|GAMER-1\\d{1,2}(?:FHD|-INTEL)");
    private static final Pattern NAMED_MODEL_PATTERN = Pattern.compile(
            "(?=.*\\p{L})[\\p{Alnum}][\\p{Alnum} ./_-]{3,31}");
    private static final Pattern URL_MODEL_TOKEN_PATTERN = Pattern.compile(
            "\\b(?:[A-Za-z]{1,10}\\d[A-Za-z0-9]{2,}(?:[-_/][A-Za-z0-9]{1,10}){0,3}|\\d+[A-Za-z]{1,10}[A-Za-z0-9]{2,}(?:[-_/][A-Za-z0-9]{1,10}){0,3})\\b");
    /**
     * Broad separator-aware token finder for offer titles. Captures whole tokens
     * including alpha-only prefixes (e.g. {@code SM-G991B}, {@code TX-25QUE},
     * {@code HG32EJ690WE}). These prefixes are required for correct EPREL compact matching.
     */
    private static final Pattern TITLE_MODEL_TOKEN_PATTERN =
            Pattern.compile("(?i)(?<![A-Z0-9])[A-Z0-9][A-Z0-9._/\\-]{3,}[A-Z0-9](?![A-Z0-9])");
    private static final Pattern TITLE_MEASURE_UNIT_PATTERN = Pattern.compile("^(\\d{2,5})([A-Z]{1,10})$");
    private static final Pattern TITLE_RESOLUTION_PATTERN   = Pattern.compile(".*\\d{3,4}X\\d{3,4}.*");
    private static final Pattern TITLE_SEPARATOR_PATTERN    = Pattern.compile("[._/\\-]");
    private static final Pattern TITLE_EDGE_PUNCTUATION_PATTERN =
            Pattern.compile("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$");
    private static final Pattern TITLE_NON_ALPHANUMERIC_PATTERN = Pattern.compile("[^A-Z0-9]");
    private static final Set<String> TITLE_MEASURE_SUFFIXES = Set.of(
            "POUCE", "POUCES", "INCH", "INCHES", "CM", "MM", "HZ", "W", "KW",
            "V", "AH", "MAH", "GB", "TB", "MB", "MP", "FPS", "NITS", "LUMENS", "K");
    private static final Set<String> GENERIC_MODEL_WORDS = Set.of("refrigerateur", "fridge", "glaciere",
            "dishwasher", "lave vaisselle", "lave", "vaisselle", "seche", "linge", "washing", "machine",
            "smartphone", "telephone", "mobile", "encastrable", "portable", "compact", "mini", "unknown");

    private ProductModelCandidateHelper() {
    }

    /**
     * Evidence source used when cleaning and ranking model candidates.
     */
    public enum ModelCandidateSource {
        /** EPREL model identifier or GTIN-authoritative EPREL evidence. */
        EPREL,
        /** Manufacturer metadata such as JSON-LD, itemprop, MPN, SKU, or model. */
        OFFICIAL_METADATA,
        /** Manufacturer page text explicitly labelling a model, MPN, SKU, or reference. */
        OFFICIAL_TEXT,
        /** Manufacturer URL or resource token that is also confirmed in official content. */
        OFFICIAL_URL_CONFIRMED,
        /** Structured catalogue identifiers such as Icecat, Amazon MPN, SKU, or brand part code. */
        STRUCTURED_DATA,
        /** Referential model from regular datasource ingestion. */
        DATASOURCE_REFERENTIAL,
        /** Candidate inferred from an offer or merchant title. */
        TITLE_INFERRED,
        /** Unknown or weak evidence. */
        WEAK
    }

    /**
     * Ranked, cleaned model candidate with its evidence source and score.
     *
     * @param value cleaned model value
     * @param source evidence source
     * @param score deterministic ranking score
     */
    public record RankedModelCandidate(String value, ModelCandidateSource source, int score) {
    }

    /**
     * Returns product model labels with common separator variants.
     *
     * @param product source product
     * @return ordered model candidates
     */
    public static List<String> expandedCandidates(Product product) {
        Set<String> candidates = new LinkedHashSet<>(hardenedCandidates(product));

        List<String> baseCandidates = new ArrayList<>(candidates);
        for (String base : baseCandidates) {
            String hyphenated = base.replace(' ', '-').replaceAll("-+", "-");
            if (!hyphenated.equalsIgnoreCase(base)) {
                candidates.add(hyphenated);
            }
            String spaced = NON_ALNUM.matcher(base).replaceAll(" ").replaceAll(" +", " ").trim();
            if (!spaced.equalsIgnoreCase(base) && !spaced.isEmpty()) {
                candidates.add(spaced);
            }
            String compact = NON_ALNUM.matcher(base).replaceAll("");
            if (!compact.equalsIgnoreCase(base) && !compact.isEmpty()) {
                candidates.add(compact);
            }
        }
        return new ArrayList<>(candidates);
    }

    /**
     * Sanitises model candidates for exact/reference searches.
     *
     * @param models candidate labels
     * @param maxSpaces maximum allowed whitespace count
     * @param minAlnum minimum alphanumeric character count
     * @return filtered candidates, longest first
     */
    public static List<String> sanitise(Collection<String> models, int maxSpaces, int minAlnum) {
        if (models == null) {
            return List.of();
        }
        return models.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(candidate -> !candidate.isEmpty())
                .filter(candidate -> !shouldExcludeCandidate(candidate, maxSpaces, minAlnum))
                .distinct()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .toList();
    }

    /**
     * Sanitises a model candidate for persistent storage as a canonical model or
     * alternate model.
     *
     * @param candidate raw model candidate
     * @return normalised storage form, or {@code null} when the candidate is too
     *         noisy or too weak
     */
    public static String cleanForStorage(String candidate) {
        return cleanForStorage(candidate, ModelCandidateSource.DATASOURCE_REFERENTIAL);
    }

    /**
     * Sanitises a model candidate for persistent storage using the evidence source.
     * Code-like identifiers are accepted from normal datasource ingestion; named
     * models require stronger evidence such as EPREL or official manufacturer data.
     *
     * @param candidate raw model candidate
     * @param source evidence source
     * @return normalised storage form, or {@code null} when the candidate is too
     *         noisy or too weak for its source
     */
    public static String cleanForStorage(String candidate, ModelCandidateSource source) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        String cleaned = candidate.trim()
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "");
        if (cleaned.isBlank()) {
            return null;
        }
        String withoutCategory = stripCategoryWords(cleaned);
        if (withoutCategory == null) {
            return null;
        }
        cleaned = withoutCategory;
        String code = cleaned.toUpperCase(Locale.ROOT);
        if (isPersistableModelCandidate(code)) {
            return code;
        }
        if (isStrongSource(source) && isNamedModel(cleaned)) {
            return cleaned;
        }
        return null;
    }

    /**
     * Cleans the model identifier of the EPREL record attached to a product (GOU-4248). EPREL registers the model as
     * the manufacturer names it, and some identifiers fail {@link #cleanForStorage(String, ModelCandidateSource)},
     * written for noisy title tokens: short codes ({@code C69}, {@code G6}), a network generation read as a mass
     * ({@code CONSTRUCTION 3 5G}) or a numeric reference ({@code 02428}). This form only trims, collapses spaces,
     * strips edge punctuation and upper-cases; it keeps the length and spacing limits of stored models and asks for
     * two letters or digits.
     *
     * <p>Only for the record attached to the product: a candidate found by searching EPREL, or any other source,
     * goes through {@link #cleanForStorage(String, ModelCandidateSource)}. The value is not a search key: the
     * candidate lists of {@link #hardenedCandidates(Product)} still clean the stored model with the strict rules.</p>
     *
     * @param identifier {@code modelIdentifier} of the attached EPREL record
     * <p>A technical specification token ({@link #isTechnicalSpecToken(String)}) is refused here too: the aggregation
     * would remove it again at each pass (GOU-4316), and so is a category word or shop name
     * ({@link #isCategoryOrShopName(String)}, GOU-4328).</p>
     *
     * @return the storage form, or {@code null} when blank, longer than a stored model, with fewer than two letters
     *         or digits, or a technical specification token
     */
    public static String cleanEprelRecordModel(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return null;
        }
        String cleaned = identifier.trim()
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "");
        if (cleaned.length() > MAX_PERSISTED_MODEL_LENGTH
                || cleaned.chars().filter(Character::isWhitespace).count() > MAX_PERSISTED_MODEL_SPACES
                || cleaned.chars().filter(Character::isLetterOrDigit).count() < 2
                || isTechnicalSpecToken(cleaned)
                || isCategoryOrShopName(cleaned)) {
            return null;
        }
        return cleaned.toUpperCase(Locale.ROOT);
    }

    /**
     * Returns whether a candidate is precise enough to persist on a product.
     *
     * @param candidate normalised or raw candidate
     * @return {@code true} when the candidate looks like a manufacturer model code
     */
    public static boolean isPersistableModelCandidate(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        if (trimmed.length() > MAX_PERSISTED_MODEL_LENGTH) {
            return false;
        }
        if (trimmed.chars().filter(Character::isWhitespace).count() > MAX_PERSISTED_MODEL_SPACES) {
            return false;
        }
        long alnum = trimmed.chars().filter(Character::isLetterOrDigit).count();
        if (alnum < 4) {
            return false;
        }
        String ascii = DIACRITICS.matcher(Normalizer.normalize(trimmed, Normalizer.Form.NFD)).replaceAll("");
        if (DEGENERATE_MODEL_PATTERN.matcher(trimmed).matches()
                || isTechnicalSpecToken(trimmed)
                || isCategoryOrShopName(trimmed)
                || STORAGE_VARIANT_PATTERN.matcher(trimmed).matches()
                || CATEGORY_TITLE_PATTERN.matcher(ascii).matches()
                || DIMENSION_OR_SPEC_PATTERN.matcher(ascii).matches()) {
            return false;
        }
        String compact = compactModel(trimmed);
        if (compact == null || compact.length() < 4) {
            return false;
        }
        boolean hasLetter = compact.chars().anyMatch(Character::isLetter);
        boolean hasDigit = compact.chars().anyMatch(Character::isDigit);
        return hasLetter && hasDigit;
    }

    /**
     * Returns whether a candidate is a technical specification token (memory, Wi-Fi, storage, processor, graphics,
     * connectors, frequency, cores, operating system) rather than a model (GOU-4316): the whole candidate is such a
     * token ({@link #TECHNICAL_SPEC_TOKEN_PATTERN}), or it starts with a memory, Wi-Fi or storage prefix
     * ({@link #TECHNICAL_SPEC_PREFIX_PATTERN}).
     *
     * @param candidate raw or normalised candidate
     * @return {@code true} when the candidate is such a token
     */
    public static boolean isTechnicalSpecToken(String candidate) {
        if (candidate == null) {
            return false;
        }
        String trimmed = candidate.trim();
        return TECHNICAL_SPEC_PREFIX_PATTERN.matcher(trimmed).lookingAt()
                || TECHNICAL_SPEC_TOKEN_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Returns whether a candidate starts with a computer category word ({@code PC PORTABLE}, {@code ORDINATEUR
     * PORTABLE T460}, {@code ULTRABOOK}) or is a shop name ({@code 123CONSOMMABLES}) rather than a model (GOU-4328).
     *
     * @param candidate raw or normalised candidate
     * @return {@code true} when the candidate is not a model as it stands
     */
    public static boolean isCategoryOrShopName(String candidate) {
        if (candidate == null) {
            return false;
        }
        String trimmed = candidate.trim();
        return CATEGORY_WORD_PREFIX_PATTERN.matcher(trimmed).lookingAt()
                || SHOP_NAME_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Removes the leading computer category words of a cleaned candidate (GOU-4328).
     *
     * @param cleaned trimmed candidate
     * @return the candidate without its leading category words and edge punctuation, the candidate itself when it
     *         has none, or {@code null} when nothing is left
     */
    private static String stripCategoryWords(String cleaned) {
        Matcher prefix = CATEGORY_WORD_PREFIX_PATTERN.matcher(cleaned);
        if (!prefix.lookingAt()) {
            return cleaned;
        }
        String rest = cleaned.substring(prefix.end()).replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "");
        return rest.isBlank() ? null : rest;
    }

    /**
     * Checks whether a candidate is a readable named model instead of a compact
     * manufacturer code.
     *
     * @param candidate raw candidate
     * @return true when the value looks like a concise named model
     */
    public static boolean isNamedModel(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim()
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ");
        String normalized = normalizePhrase(trimmed);
        if (normalized == null || GENERIC_MODEL_WORDS.contains(normalized)) {
            return false;
        }
        String ascii = DIACRITICS.matcher(Normalizer.normalize(trimmed, Normalizer.Form.NFD)).replaceAll("");
        return NAMED_MODEL_PATTERN.matcher(trimmed).matches()
                && trimmed.chars().filter(Character::isWhitespace).count() <= 3
                && !isCodeLikeModel(trimmed)
                && !isTechnicalSpecToken(trimmed)
                && !isCategoryOrShopName(trimmed)
                && !STORAGE_VARIANT_PATTERN.matcher(trimmed).matches()
                && !CATEGORY_TITLE_PATTERN.matcher(ascii).matches()
                && !DIMENSION_OR_SPEC_PATTERN.matcher(ascii).matches()
                && !DEGENERATE_MODEL_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Returns whether source evidence is strong enough to persist named models.
     *
     * @param source evidence source
     * @return true for authoritative model sources
     */
    public static boolean isStrongSource(ModelCandidateSource source) {
        return source == ModelCandidateSource.EPREL
                || source == ModelCandidateSource.OFFICIAL_METADATA
                || source == ModelCandidateSource.OFFICIAL_TEXT
                || source == ModelCandidateSource.OFFICIAL_URL_CONFIRMED
                || source == ModelCandidateSource.STRUCTURED_DATA;
    }

    /**
     * Cleans and deduplicates model candidates for storage.
     *
     * @param models raw candidates
     * @return ordered clean candidates
     */
    public static List<String> cleanForStorage(Collection<String> models) {
        if (models == null) {
            return List.of();
        }
        return models.stream()
                .map(ProductModelCandidateHelper::cleanForStorage)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * Ranks cleaned storage candidates by evidence source and candidate quality.
     *
     * @param candidates raw candidates keyed by source
     * @return cleaned, deduplicated candidates ordered from strongest to weakest
     */
    public static List<RankedModelCandidate> rankedStorageCandidates(Map<String, ModelCandidateSource> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Map<String, RankedModelCandidate> deduped = new LinkedHashMap<>();
        for (Map.Entry<String, ModelCandidateSource> entry : candidates.entrySet()) {
            ModelCandidateSource source = entry.getValue() == null ? ModelCandidateSource.WEAK : entry.getValue();
            String cleaned = cleanForStorage(entry.getKey(), source);
            if (cleaned == null) {
                continue;
            }
            int score = modelScore(cleaned, source);
            String key = compactModel(cleaned);
            RankedModelCandidate ranked = new RankedModelCandidate(cleaned, source, score);
            RankedModelCandidate existing = deduped.get(key);
            if (existing == null || ranked.score() > existing.score()) {
                deduped.put(key, ranked);
            }
        }
        return deduped.values().stream()
                .sorted(Comparator.comparingInt(RankedModelCandidate::score).reversed()
                        .thenComparing(candidate -> candidate.value().length())
                        .thenComparing(RankedModelCandidate::value))
                .toList();
    }

    /**
     * Elects the best canonical model from ranked candidates.
     *
     * @param candidates raw candidates keyed by source
     * @return best cleaned candidate
     */
    public static Optional<String> electCanonicalModel(Map<String, ModelCandidateSource> candidates) {
        return rankedStorageCandidates(candidates).stream()
                .findFirst()
                .map(RankedModelCandidate::value);
    }

    /**
     * Builds ranked model candidates for pre-fetch searches and validation.
     * Conflicting sibling drift alternates are suppressed unless they are the
     * canonical value; this prevents broad searches for neighbouring variants.
     *
     * @param product source product
     * @return cleaned candidates ordered by confidence
     */
    public static List<String> hardenedCandidates(Product product) {
        if (product == null) {
            return List.of();
        }
        List<String> candidates = new ArrayList<>();
        String canonical = cleanForStorage(product.provenModel(), ModelCandidateSource.DATASOURCE_REFERENTIAL);
        if (canonical != null) {
            candidates.add(canonical);
        }
        if (product.getAkaModels() != null) {
            product.getAkaModels().stream()
                    .map(value -> cleanForStorage(value, ModelCandidateSource.DATASOURCE_REFERENTIAL))
                    .filter(Objects::nonNull)
                    .forEach(candidates::add);
        }
        if (product.getExternalIds() != null) {
            if (product.getExternalIds().getMpn() != null) {
                product.getExternalIds().getMpn().stream()
                        .map(value -> cleanForStorage(value, ModelCandidateSource.STRUCTURED_DATA))
                        .filter(Objects::nonNull)
                        .forEach(candidates::add);
            }
            if (product.getExternalIds().getSku() != null) {
                product.getExternalIds().getSku().stream()
                        .map(value -> cleanForStorage(value, ModelCandidateSource.STRUCTURED_DATA))
                        .filter(Objects::nonNull)
                        .forEach(candidates::add);
            }
        }
        List<String> deduped = candidates.stream()
                .collect(java.util.stream.Collectors.toMap(
                        ProductModelCandidateHelper::compactModel,
                        value -> value,
                        (left, right) -> left,
                        LinkedHashMap::new))
                .values().stream()
                .toList();
        if (canonical == null) {
            return rejectAmbiguousSiblingFamilies(deduped);
        }
        return deduped.stream()
                .filter(candidate -> candidate.equals(canonical) || !isSiblingDrift(candidate, canonical))
                .toList();
    }

    /**
     * Checks if two candidates look like sibling variants from the same family.
     *
     * @param left first candidate
     * @param right second candidate
     * @return true when the values share a family prefix but differ in terminal
     *         numeric variant
     */
    public static boolean isSiblingDrift(String left, String right) {
        String leftNormalized = normalizePhrase(left);
        String rightNormalized = normalizePhrase(right);
        if (leftNormalized == null || rightNormalized == null || leftNormalized.equals(rightNormalized)) {
            return false;
        }
        String[] leftParts = leftNormalized.split(" ");
        String[] rightParts = rightNormalized.split(" ");
        if (leftParts.length == 0 || rightParts.length == 0) {
            return false;
        }
        String leftLast = leftParts[leftParts.length - 1];
        String rightLast = rightParts[rightParts.length - 1];
        if (!leftLast.matches("\\d{2,5}") || !rightLast.matches("\\d{2,5}") || leftLast.equals(rightLast)) {
            return false;
        }
        String leftPrefix = leftNormalized.substring(0, leftNormalized.length() - leftLast.length()).trim();
        String rightPrefix = rightNormalized.substring(0, rightNormalized.length() - rightLast.length()).trim();
        return !leftPrefix.isBlank() && leftPrefix.equals(rightPrefix);
    }

    /**
     * Normalises a phrase to lowercase alphanumeric words.
     *
     * @param value raw value
     * @return normalised phrase, or {@code null} when empty
     */
    public static String normalizePhrase(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String ascii = DIACRITICS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("");
        String normalized = NON_ALNUM.matcher(ascii.toLowerCase()).replaceAll(" ").trim();
        return normalized.isEmpty() ? null : normalized;
    }

    /**
     * Returns a compact alphanumeric model label.
     *
     * @param value raw value
     * @return compact label, or {@code null} when empty
     */
    public static String compactModel(String value) {
        String normalized = normalizePhrase(value);
        if (normalized == null) {
            return null;
        }
        String compact = normalized.replace(" ", "");
        return compact.isEmpty() ? null : compact;
    }

    /**
     * Normalises a value for compact URL/resource matching.
     *
     * @param value raw value
     * @return lowercase alphanumeric value, or an empty string
     */
    public static String normalizeForUrlMatching(String value) {
        String compact = compactModel(value);
        return compact == null ? "" : compact;
    }

    /**
     * Frequency-aware result of title-based model extraction.
     *
     * @param best   highest-confidence candidate, or {@code null} when none qualify
     * @param ranked all qualifying candidates ordered best-first (best is element 0)
     */
    public record TitleModelExtraction(String best, List<String> ranked) {
        /** Returns {@code true} when no qualifying candidate was found. */
        public boolean isEmpty() {
            return best == null;
        }
    }

    /**
     * Extracts safe, frequency-ranked manufacturer-like model candidates from offer
     * titles.
     *
     * <p>Candidates are uppercased and validated against the union of two guard
     * families:
     * <ul>
     *   <li>Alpha-digit transition-density heuristics (rejects measure/unit tokens
     *       such as {@code 144HZ}, {@code 55POUCES}, resolutions like
     *       {@code 1920x1080}, and pure-numeric codes).</li>
     *   <li>{@link #isPersistableModelCandidate} guards (rejects storage variants
     *       {@code 256GO}, category words, degenerate dimension codes).</li>
     * </ul>
     * Candidates are then ranked by frequency, then shortest (post-separator-strip),
     * then lexical order.
     *
     * <p>The broad {@link #TITLE_MODEL_TOKEN_PATTERN} is used rather than
     * {@link #URL_MODEL_TOKEN_PATTERN} in order to preserve alpha-only prefixes such
     * as {@code SM-} in {@code SM-G991B}, which are required for correct EPREL compact
     * matching.
     *
     * @param offerNames raw offer/merchant titles
     * @return elected best candidate and ordered alternates (never {@code null})
     */
    public static TitleModelExtraction extractModelsFromTitles(Collection<String> offerNames) {
        if (offerNames == null || offerNames.isEmpty()) {
            return new TitleModelExtraction(null, List.of());
        }
        Map<String, Integer> freq = new java.util.HashMap<>();
        for (String offerName : offerNames) {
            if (offerName == null || offerName.isBlank()) {
                continue;
            }
            TITLE_MODEL_TOKEN_PATTERN.matcher(offerName).results()
                    .map(m -> trimTitleEdgePunct(m.group()))
                    .filter(raw -> !raw.isEmpty())
                    .map(raw -> raw.toUpperCase(Locale.ROOT))
                    .filter(upper -> isLikelyTitleModel(upper) && isPersistableModelCandidate(upper))
                    .forEach(upper -> freq.merge(upper, 1, Integer::sum));
        }
        if (freq.isEmpty()) {
            return new TitleModelExtraction(null, List.of());
        }
        List<String> ranked = freq.entrySet().stream()
                .sorted(java.util.Comparator
                        .<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                        .thenComparingInt(e -> TITLE_SEPARATOR_PATTERN.matcher(e.getKey()).replaceAll("").length())
                        .thenComparing(Map.Entry::getKey))
                .map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toList());
        return new TitleModelExtraction(ranked.get(0), ranked);
    }

    /**
     * Checks whether a candidate is useful for broad user-facing web searches.
     *
     * @param candidate model candidate
     * @return true when the value is not a bare internal numeric reference
     */
    public static boolean isHumanSearchCandidate(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        long alnum = trimmed.chars().filter(Character::isLetterOrDigit).count();
        return alnum >= 3 && !DEGENERATE_MODEL_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Indicates if a model candidate is likely an internal reference or dimensions.
     *
     * @param candidate candidate to inspect
     * @param maxSpaces maximum allowed whitespace count
     * @param minAlnum minimum alphanumeric character count
     * @return true when the candidate should be excluded
     */
    public static boolean shouldExcludeCandidate(String candidate, int maxSpaces, int minAlnum) {
        long spaceCount = candidate.chars().filter(Character::isWhitespace).count();
        if (spaceCount > maxSpaces) {
            return true;
        }
        long alnumCount = candidate.chars().filter(Character::isLetterOrDigit).count();
        if (alnumCount < minAlnum) {
            return true;
        }
        return DEGENERATE_MODEL_PATTERN.matcher(candidate).matches();
    }

    private static int modelScore(String candidate, ModelCandidateSource source) {
        int score = switch (source == null ? ModelCandidateSource.WEAK : source) {
            case EPREL -> 700;
            case OFFICIAL_METADATA, OFFICIAL_TEXT -> 600;
            case OFFICIAL_URL_CONFIRMED -> 520;
            case STRUCTURED_DATA -> 450;
            case DATASOURCE_REFERENTIAL -> 300;
            case TITLE_INFERRED -> 160;
            case WEAK -> 80;
        };
        if (isCodeLikeModel(candidate)) {
            score += 80;
        }
        if (isNamedModel(candidate)) {
            score += 40;
        }
        String compact = compactModel(candidate);
        if (compact != null) {
            score += Math.min(40, compact.length());
        }
        if (STORAGE_VARIANT_PATTERN.matcher(candidate).matches() || DIMENSION_OR_SPEC_PATTERN.matcher(candidate).matches()) {
            score -= 120;
        }
        score -= Math.max(0, candidate.length() - 32);
        return score;
    }

    private static boolean isCodeLikeModel(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.length() >= 4
                && trimmed.length() <= 32
                && trimmed.matches("(?=.*[A-Za-z])(?=.*\\d)[A-Za-z0-9/_\\-. ]+")
                && trimmed.chars().filter(Character::isWhitespace).count() <= 2;
    }

    private static boolean isStrongModelToken(String token) {
        if (token == null || token.isBlank() || token.length() < 4) {
            return false;
        }
        boolean hasLetter = token.chars().anyMatch(Character::isLetter);
        boolean hasDigit = token.chars().anyMatch(Character::isDigit);
        return (hasLetter && hasDigit) || (hasDigit && token.length() >= 5);
    }

    private static boolean containsWholePhrase(String container, String contained) {
        return contained != null && (" " + container + " ").contains(" " + contained + " ");
    }

    /**
     * Conservative validator for manufacturer-like model tokens extracted from offer
     * titles. Guards against measure/unit tokens, resolutions, and density-too-low
     * codes. Mirrors the logic previously in
     * {@code AttributeRealtimeAggregationService.isLikelyManufacturerModel}.
     *
     * @param upper uppercased candidate (no leading/trailing punctuation)
     * @return {@code true} when the token looks like a manufacturer model code
     */
    private static boolean isLikelyTitleModel(String upper) {
        if (TITLE_RESOLUTION_PATTERN.matcher(upper).matches()) {
            return false;
        }
        String alnum = TITLE_NON_ALPHANUMERIC_PATTERN.matcher(upper).replaceAll("");
        if (alnum.length() < 5) {
            return false;
        }
        int letters = 0;
        int digits = 0;
        for (int i = 0; i < alnum.length(); i++) {
            char c = alnum.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                letters++;
            } else if (c >= '0' && c <= '9') {
                digits++;
            }
        }
        if (letters == 0) {
            return digits >= 5;
        }
        if (digits == 0) {
            return false;
        }
        if (isTitleMeasureOrUnit(alnum)) {
            return false;
        }
        boolean hasSeparator = TITLE_SEPARATOR_PATTERN.matcher(upper).find();
        int transitions = countTitleAlphaDigitTransitions(alnum);
        if (transitions >= 2) {
            return true;
        }
        if (letters >= 2 && digits >= 3 && alnum.length() >= 6) {
            return true;
        }
        return hasSeparator && letters >= 2 && digits >= 2 && alnum.length() >= 5;
    }

    /** Returns {@code true} when the alnum string looks like digits + a unit suffix. */
    private static boolean isTitleMeasureOrUnit(String alnum) {
        java.util.regex.Matcher m = TITLE_MEASURE_UNIT_PATTERN.matcher(alnum);
        if (!m.matches()) {
            return false;
        }
        String suffix = m.group(2);
        if (TITLE_MEASURE_SUFFIXES.contains(suffix)) {
            return true;
        }
        return suffix.startsWith("POUC") || suffix.startsWith("INCH");
    }

    private static int countTitleAlphaDigitTransitions(String alnum) {
        int transitions = 0;
        boolean prevIsDigit = Character.isDigit(alnum.charAt(0));
        for (int i = 1; i < alnum.length(); i++) {
            boolean isDigit = Character.isDigit(alnum.charAt(i));
            if (isDigit != prevIsDigit) {
                transitions++;
            }
            prevIsDigit = isDigit;
        }
        return transitions;
    }

    private static String trimTitleEdgePunct(String s) {
        return TITLE_EDGE_PUNCTUATION_PATTERN.matcher(s).replaceAll("");
    }

    private static List<String> rejectAmbiguousSiblingFamilies(List<String> candidates) {
        List<String> retained = new ArrayList<>();
        for (String candidate : candidates) {
            boolean conflicts = candidates.stream()
                    .anyMatch(other -> !candidate.equals(other) && isSiblingDrift(candidate, other));
            if (!conflicts) {
                retained.add(candidate);
            }
        }
        return retained;
    }

}
