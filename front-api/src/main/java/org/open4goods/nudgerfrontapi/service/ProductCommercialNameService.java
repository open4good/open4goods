package org.open4goods.nudgerfrontapi.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.open4goods.model.eprel.EprelModelAlias;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Deduces the commercial name of a product whose model is a technical reference (GOU-3016).
 * <p>
 * Many smartphones carry a reference as model ({@code SAMSUNG SM-A175F/DSB}, {@code XIAOMI RN17PRO5G6256N},
 * {@code CROSSCALL SPX1.BO.NN000}) while their offers name the product ({@code Samsung Galaxy A17 128 Go Noir}).
 * For the verticals listed in {@code front.commercial-name.enabled-verticals} only, this service returns the
 * commercial name, without brand nor capacity ({@code Galaxy A17}); {@link ProductSeoMetaService} builds the label
 * {@code Brand Name Capacity}. The rules are conservative: when in doubt, it returns {@code null} and the current
 * name is kept.
 * </p>
 * <ol>
 * <li>The model is technical when it is empty or appears, as words, in at most half of the distinct offer
 * names.</li>
 * <li>A brand alias table of the vertical ({@code eprel-model-aliases/{vertical}/*.yml}, e.g. the Apple part
 * number base {@code MU123} for the iPhone 15 Plus) is read first, on the part numbers of the product alone, then
 * with the offer names; its first name wins, without its leading brand ({@code realme 14 5G} gives {@code 14 5G}).</li>
 * <li>Otherwise each offer name gives its head: the words after the leading brand and generic words, up to the
 * first brand, colour, capacity, network, dimension, generic word or punctuation. The longest head prefix shared
 * by at least two distinct offers and half of them is the commercial name, unless another candidate as frequent
 * contradicts it, most of its offers go on with different words, or it is a single word without digit. Words
 * only written in lower case take a capital ({@code 400 smart} gives {@code 400 Smart}).</li>
 * <li>The network ({@code 4G}, {@code 5G}) is added to that name when at least two offers and three quarters of the
 * offers naming a single network agree on it, so that the 4G and 5G variants of a model get distinct labels
 * ({@code Galaxy A17 4G}, {@code Galaxy A17 5G}, GOU-3024). Otherwise no network is shown.</li>
 * </ol>
 */
@Service
public class ProductCommercialNameService {

    /** Offers needed at least to agree on a name. */
    private static final int MIN_SUPPORTING_OFFERS = 2;

    /** Shortest compact reference removed from the offer names ({@code galaxya17noir}). */
    private static final int MIN_REFERENCE_LENGTH = 6;

    /** Head words kept at most from one offer name. */
    private static final int MAX_HEAD_TOKENS = 6;

    /** Share of the offers naming a network that must agree on it: three quarters. */
    private static final int NETWORK_AGREEMENT_NUMERATOR = 3;
    private static final int NETWORK_AGREEMENT_DENOMINATOR = 4;

    /** Mobile network written as a word of an offer name ({@code 4G}, {@code 5g}), not a memory ({@code 4G RAM}). */
    private static final Pattern NETWORK = Pattern.compile(
            "(?<![\\p{L}\\d])([45])g(?![\\p{L}\\d])(?!\\s*(?:ram|rom)(?![\\p{L}\\d]))", Pattern.CASE_INSENSITIVE);

    /** Specifications removed from offer names before reading their head; each becomes a break. */
    private static final List<Pattern> SPECIFICATIONS = List.of(
            // Screen and body dimensions: 17 cm, 6,7", 6.7'', 6,7 pouces
            Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:cm|mm|\"|''|”|″|pouces?|inch(?:es)?|po)(?![\\p{L}\\d])",
                    Pattern.CASE_INSENSITIVE),
            // Memory: 8/128 Go, 8+256GB, 4 Go RAM, 128go, 1 To
            Pattern.compile("\\d+\\s*(?:go|gb|to|tb)?\\s*[/+]\\s*\\d+\\s*(?:go|gb|to|tb)(?![\\p{L}\\d])",
                    Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\d+\\s*/\\s*\\d+(?![\\p{L}\\d])"),
            Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:go|gb|to|tb|mo|mb)(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE),
            // Battery, camera, refresh rate, charging power
            Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:mah|mpx?|hz|w)(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE),
            // Network and connectivity: 4G, 5G, LTE
            Pattern.compile("(?<![\\p{L}\\d])(?:[2345]g|lte|nfc)(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE),
            // Release year and decimal numbers left (screen size without unit)
            Pattern.compile("\\(\\s*(?:19|20)\\d{2}\\s*\\)"),
            Pattern.compile("(?<![\\p{L}\\d])(?:19|20)\\d{2}(?![\\p{L}\\d])"),
            Pattern.compile("\\d+[.,]\\d+"));

    /** A word of an offer name: letters and digits, optionally followed by {@code +} ({@code Pro+}). */
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+\\+*");

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

    /** Splits glued letters and digits ({@code fold7} gives {@code fold 7}) to compare words. */
    private static final Pattern LETTER_DIGIT_BOUNDARY = Pattern.compile("(?<=\\p{L})(?=\\p{N})|(?<=\\p{N})(?=\\p{L})");

    /**
     * Words that are not part of a commercial name: product type, condition, SIM, system, selling words. Offer names
     * mix the languages of every merchant, so the list holds French, English and German words (GOU-4418).
     */
    private static final Set<String> GENERIC_WORDS = Set.of("smartphone", "smartphones", "telephone", "telephones",
            "mobile", "mobiles", "portable", "cellulaire", "gsm", "debloque", "debloquee", "unlocked", "version",
            "internationale", "international", "francaise", "france", "fr", "eu", "europe", "reconditionne",
            "reconditionnee", "renewed", "refurbished", "occasion", "neuf", "new", "dual", "double", "sim", "dualsim",
            "nano", "esim", "hybride", "android", "ios", "ram", "rom", "go", "gb", "to", "tb", "stockage", "memoire",
            "ecran", "display", "batterie", "battery", "camera", "appareil", "photo", "processeur", "octa", "usb",
            "type", "wifi", "wi", "fi", "bluetooth", "pack", "coque", "avec", "with", "et", "and", "de", "du", "des",
            "pour", "for", "en", "le", "la", "les", "un", "une", "excellent", "etat", "tres", "bon", "garantie",
            "grade", "durci", "robuste", "rugged", "outdoor", "etanche", "incassable", "militaire", "senior",
            "pliable", "pliant", "debut", "gamme", "ai", "ia",
            "handy", "handys", "telefon", "mobiltelefon", "entsperrt", "ohne", "vertrag", "simlock", "generaluberholt",
            "gebraucht", "neu", "neuware", "mit", "und", "fur", "speicher", "akku", "kamera", "zustand", "sehr");

    /** First words of colours, in French, English and German: a colour ends the commercial name. */
    private static final Set<String> COLOUR_WORDS = Set.of("noir", "noire", "blanc", "blanche", "bleu", "bleue",
            "rouge", "vert", "verte", "gris", "grise", "argent", "argente", "or", "dore", "rose", "violet", "violette",
            "jaune", "orange", "titane", "beige", "marron", "brun", "creme", "sable", "lavande", "menthe", "turquoise",
            "corail", "bordeaux", "marine", "nuit", "minuit", "lumiere", "graphite", "black", "white", "blue", "red",
            "green", "gray", "grey", "silver", "gold", "pink", "purple", "yellow", "titanium", "cream", "mint",
            "lavender", "midnight", "starlight", "navy", "sky", "ice", "coral", "teal", "sage", "obsidian", "onyx",
            "phantom", "awesome", "cosmic", "space", "sidereal", "natural", "naturel", "desert",
            "schwarz", "weiss", "blau", "rot", "grun", "grau", "silber", "rosa", "lila", "gelb", "violett", "braun",
            "turkis", "mitternacht", "polarstern");

    private final CommercialNameProperties properties;

    /**
     * @param properties verticals where the commercial name is deduced
     */
    public ProductCommercialNameService(CommercialNameProperties properties) {
        this.properties = properties;
    }

    /**
     * Tell whether the commercial name is deduced for the vertical.
     *
     * @param vConfig vertical configuration, may be {@code null}
     * @return {@code true} when the vertical id is listed in {@code front.commercial-name.enabled-verticals}
     */
    public boolean isEnabled(VerticalConfig vConfig) {
        return vConfig != null && vConfig.getId() != null
                && properties.getEnabledVerticals().contains(vConfig.getId());
    }

    /**
     * Deduce the commercial name of a product whose model is a technical reference.
     *
     * @param product product being mapped
     * @param vConfig vertical configuration of the product, may be {@code null}
     * @return the commercial name without brand nor capacity ({@code Galaxy A17}), or {@code null} when the vertical
     *         is not enabled, the product has no brand, its model is already commercial or the offers do not agree
     */
    public String commercialName(Product product, VerticalConfig vConfig) {
        CommercialName name = resolve(product, vConfig);
        return name == null ? null : name.name();
    }

    /**
     * Deduce the commercial name of a product whose model is a technical reference, and tell where it comes from.
     *
     * @param product product being mapped
     * @param vConfig vertical configuration of the product, may be {@code null}
     * @return the commercial name, or {@code null} as for {@link #commercialName}
     */
    public CommercialName resolve(Product product, VerticalConfig vConfig) {
        if (product == null || !isEnabled(vConfig)) {
            return null;
        }
        String brand = trimToNull(product.brand());
        if (brand == null) {
            return null;
        }
        List<String> offers = distinctOfferNames(product.getOfferNames());
        if (offers.isEmpty()) {
            return null;
        }
        String model = trimToNull(product.model());
        if (!isTechnicalModel(model, offers)) {
            return null;
        }
        String aliasName = aliasName(brand, model, product.getAkaModels(), offers, vConfig);
        if (aliasName != null) {
            return new CommercialName(aliasName, false);
        }
        Set<String> references = new LinkedHashSet<>();
        addCompact(references, model);
        if (product.getAkaModels() != null) {
            product.getAkaModels().forEach(aka -> addCompact(references, aka));
        }
        String consensusName = consensusName(brand, references, offers);
        return consensusName == null ? null : new CommercialName(consensusName, true);
    }

    /**
     * Tell whether the page title and meta title of the brand keep the reference after the commercial name
     * (GOU-3792).
     *
     * @param brand brand of the product, may be {@code null}
     * @return {@code true} when the brand is listed, case-insensitive, in
     *         {@code front.commercial-name.reference-suffix-brands}
     */
    public boolean keepsReference(String brand) {
        String trimmed = trimToNull(brand);
        return trimmed != null && properties.getReferenceSuffixBrands().stream()
                .anyMatch(listed -> listed != null && listed.trim().equalsIgnoreCase(trimmed));
    }

    /**
     * Tell whether the model is a technical reference: empty, or written as words in at most half of the offers.
     *
     * @param model  model of the product, may be {@code null}
     * @param offers distinct offer names
     * @return {@code true} when the model is technical
     */
    static boolean isTechnicalModel(String model, List<String> offers) {
        String modelWords = words(model);
        if (modelWords == null) {
            return true;
        }
        String padded = " " + modelWords + " ";
        long naming = offers.stream()
                .map(ProductCommercialNameService::words)
                .filter(offer -> offer != null && (" " + offer + " ").contains(padded))
                .count();
        return naming * 2 <= offers.size();
    }

    /**
     * Read the commercial name in the brand alias tables of the vertical (Apple part numbers, GOU-2986). The part
     * numbers of the product (model and alternate models) are read alone first: an offer feed that attaches other
     * models to the GTIN must not outvote them (GOU-4032). Without an answer, they vote with the offer names.
     */
    private static String aliasName(String brand, String model, Collection<String> akaModels, List<String> offers,
            VerticalConfig vConfig) {
        if (vConfig.getEprelModelAliases() == null) {
            return null;
        }
        List<String> references = new ArrayList<>();
        if (model != null) {
            references.add(model);
        }
        if (akaModels != null) {
            // Indexed products can hold a null alternate model ("akaModels": [null], GOU-4054): a TreeSet refuses it
            references.addAll(akaModels.stream()
                    .filter(StringUtils::hasText)
                    .collect(Collectors.toCollection(TreeSet::new)));
        }
        String referenceName = aliasName(brand, references, vConfig);
        if (referenceName != null) {
            return referenceName;
        }
        List<String> labels = new ArrayList<>(offers);
        labels.addAll(references);
        return aliasName(brand, labels, vConfig);
    }

    /**
     * First name of the model that the labels resolve to in the brand alias tables, or {@code null}.
     */
    private static String aliasName(String brand, List<String> labels, VerticalConfig vConfig) {
        if (labels.isEmpty()) {
            return null;
        }
        for (EprelModelAliasTable table : vConfig.getEprelModelAliases()) {
            Optional<String> eprelModel = table.resolveEprelModel(brand, labels);
            if (eprelModel.isEmpty()) {
                continue;
            }
            Optional<String> name = table.getModels().stream()
                    .filter(alias -> eprelModel.get().equals(alias.eprelModel()))
                    .map(EprelModelAlias::names)
                    .filter(names -> !names.isEmpty())
                    .map(names -> names.getFirst())
                    .findFirst();
            if (name.isPresent()) {
                return Candidate.capitalizeLowerCaseWords(withoutLeadingBrand(brand, name.get()));
            }
        }
        return null;
    }

    /**
     * Remove the brand at the start of an alias table name: some names keep it to be read safely in offers
     * ({@code Xiaomi 15}, {@code realme 14 5G}), and the label adds the brand itself (GOU-4694).
     */
    private static String withoutLeadingBrand(String brand, String name) {
        Set<String> brandWords = brandWords(brand);
        List<String> words = Arrays.asList(name.split(" "));
        int start = 0;
        while (start < words.size() - 1
                && brandWords.contains(ProductModelCandidateHelper.normalizePhrase(words.get(start)))) {
            start++;
        }
        return String.join(" ", words.subList(start, words.size()));
    }

    /**
     * Words of the brand, and the brand in one word ({@code xiaomi}, {@code redmi}, {@code xiaomiredmi}).
     */
    private static Set<String> brandWords(String brand) {
        Set<String> brandWords = new LinkedHashSet<>();
        String normalizedBrand = ProductModelCandidateHelper.normalizePhrase(brand);
        if (normalizedBrand != null) {
            brandWords.addAll(Arrays.asList(normalizedBrand.split(" ")));
            brandWords.add(normalizedBrand.replace(" ", ""));
        }
        return brandWords;
    }

    /**
     * Find the name that the offers agree on.
     *
     * @param brand      product brand, removed from the offer names
     * @param references compact model and alternate models, removed from the offer names
     * @param offers     distinct offer names
     * @return the commercial name or {@code null} without consensus
     */
    static String consensusName(String brand, Set<String> references, List<String> offers) {
        Set<String> brandWords = brandWords(brand);
        Map<String, Candidate> candidates = new LinkedHashMap<>();
        List<List<Token>> heads = new ArrayList<>();
        for (int offer = 0; offer < offers.size(); offer++) {
            List<Token> head = head(offers.get(offer), brandWords, references);
            heads.add(head);
            String key = "";
            for (int length = 1; length <= head.size(); length++) {
                key += head.get(length - 1).key();
                Candidate candidate = candidates.computeIfAbsent(key, Candidate::new);
                candidate.offers.putIfAbsent(offer, length);
                candidate.surfaces.merge(surface(head.subList(0, length)), 1, Integer::sum);
            }
        }
        int threshold = Math.max(MIN_SUPPORTING_OFFERS, (offers.size() + 1) / 2);
        List<Candidate> frequent = candidates.values().stream()
                .filter(candidate -> candidate.offers.size() >= threshold)
                .toList();
        Candidate best = frequent.stream()
                .max((a, b) -> a.key.length() != b.key.length() ? Integer.compare(a.key.length(), b.key.length())
                        : a.offers.size() != b.offers.size() ? Integer.compare(a.offers.size(), b.offers.size())
                        : b.key.compareTo(a.key))
                .orElse(null);
        if (best == null) {
            return null;
        }
        // Another frequent candidate that is not a beginning of the best one contradicts it (A16 and A17)
        if (frequent.stream().anyMatch(other -> !best.key.startsWith(other.key))) {
            return null;
        }
        // Most offers go on with words that do not agree (Galaxy A15, Galaxy A16, Galaxy A17 under "Galaxy")
        long longer = best.offers.entrySet().stream()
                .filter(offer -> heads.get(offer.getKey()).size() > offer.getValue())
                .count();
        if (longer * 2 > best.offers.size()) {
            return null;
        }
        String name = best.bestSurface();
        boolean hasDigit = name.chars().anyMatch(Character::isDigit);
        if (!hasDigit && !name.contains(" ") && !name.contains("-")) {
            return null;
        }
        String network = consensusNetwork(offers);
        return network == null ? name : name + " " + network;
    }

    /**
     * Find the network that the offers agree on (GOU-3024).
     *
     * @param offers distinct offer names
     * @return {@code 4G} or {@code 5G} when at least two offers and three quarters of the offers naming a single
     *         network name it, or {@code null}
     */
    static String consensusNetwork(List<String> offers) {
        Map<String, Integer> counts = new HashMap<>();
        for (String offer : offers) {
            Set<String> networks = new LinkedHashSet<>();
            Matcher matcher = NETWORK.matcher(offer);
            while (matcher.find()) {
                networks.add(matcher.group(1) + "G");
            }
            // An offer naming both networks (5G, compatible 4G) tells nothing
            if (networks.size() == 1) {
                counts.merge(networks.iterator().next(), 1, Integer::sum);
            }
        }
        int naming = counts.values().stream().mapToInt(Integer::intValue).sum();
        return counts.entrySet().stream()
                .filter(network -> network.getValue() >= MIN_SUPPORTING_OFFERS
                        && network.getValue() * NETWORK_AGREEMENT_DENOMINATOR >= naming * NETWORK_AGREEMENT_NUMERATOR)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(null);
    }

    /**
     * Head of an offer name: the words after the leading brand and generic words, up to the first break.
     */
    private static List<Token> head(String offer, Set<String> brandWords, Set<String> references) {
        String cleaned = offer;
        for (Pattern specification : SPECIFICATIONS) {
            cleaned = specification.matcher(cleaned).replaceAll(" | ");
        }
        List<Token> head = new ArrayList<>();
        Matcher matcher = WORD.matcher(cleaned);
        int previousEnd = -1;
        while (matcher.find() && head.size() < MAX_HEAD_TOKENS) {
            String surface = matcher.group();
            String key = key(surface);
            String gap = previousEnd < 0 ? "" : cleaned.substring(previousEnd, matcher.start());
            previousEnd = matcher.end();
            boolean noise = key.isEmpty() || brandWords.contains(key) || GENERIC_WORDS.contains(key)
                    || COLOUR_WORDS.contains(key) || references.contains(key);
            if (head.isEmpty()) {
                if (!noise) {
                    head.add(new Token(surface, key, false));
                }
                continue;
            }
            boolean glued = gap.equals("-");
            if (noise || !(glued || gap.isBlank())) {
                break;
            }
            head.add(new Token(surface, key, glued));
        }
        return head;
    }

    /**
     * Original spelling of head words, joined by a space or by the hyphen they had ({@code Spider-X1}).
     */
    private static String surface(List<Token> tokens) {
        StringBuilder surface = new StringBuilder();
        for (Token token : tokens) {
            if (!surface.isEmpty()) {
                surface.append(token.glued() ? "-" : " ");
            }
            surface.append(token.surface());
        }
        return surface.toString();
    }

    /**
     * Distinct offer names, compared without case nor extra spaces, in a stable order.
     */
    static List<String> distinctOfferNames(Collection<String> offerNames) {
        if (offerNames == null) {
            return List.of();
        }
        Map<String, String> distinct = new LinkedHashMap<>();
        offerNames.stream()
                .filter(StringUtils::hasText)
                .map(name -> name.trim().replaceAll("\\s+", " "))
                .sorted()
                .forEach(name -> distinct.putIfAbsent(name.toLowerCase(Locale.ROOT), name));
        return List.copyOf(distinct.values());
    }

    /**
     * Lower-case ASCII words with letters and digits split, or {@code null} for a blank value.
     */
    static String words(String value) {
        String normalized = ProductModelCandidateHelper.normalizePhrase(value);
        return normalized == null ? null
                : LETTER_DIGIT_BOUNDARY.matcher(normalized).replaceAll(" ").replaceAll(" +", " ");
    }

    private static String key(String word) {
        // The German sharp s has no decomposition: Weiß is weiss
        String ascii = DIACRITICS.matcher(Normalizer.normalize(word.replace("ß", "ss"), Normalizer.Form.NFD))
                .replaceAll("");
        return ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+]", "");
    }

    private static void addCompact(Set<String> references, String model) {
        String compact = model == null ? null : key(model).replace("+", "");
        // A short alternate model (A17) can be a word of the commercial name: only long references are removed
        if (compact != null && compact.length() >= MIN_REFERENCE_LENGTH) {
            references.add(compact);
        }
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /** A head word: original spelling, comparison key, joined to the previous word by a hyphen. */
    /**
     * Commercial name deduced for a product.
     *
     * @param name       commercial name without brand nor capacity ({@code Galaxy A17})
     * @param fromOffers {@code true} when the offers agree on it, {@code false} when it comes from an alias table
     */
    public record CommercialName(String name, boolean fromOffers) {
    }

    private record Token(String surface, String key, boolean glued) {
    }

    /** A head prefix shared by some offers, with the spellings seen. */
    private static final class Candidate {

        private final String key;
        /** Offer index to the number of head words that spell this candidate. */
        private final Map<Integer, Integer> offers = new LinkedHashMap<>();
        private final Map<String, Integer> surfaces = new HashMap<>();

        private Candidate(String key) {
            this.key = key;
        }

        /**
         * The most frequent spelling, preferring one not written in capitals ({@code Galaxy A17} rather than
         * {@code GALAXY A17}); a name only seen in capitals is title-cased ({@code SPIDER-X1} gives
         * {@code Spider-X1}). A word only written in lower case takes a capital ({@code 400 smart} gives
         * {@code 400 Smart}, {@code moto g06} gives {@code Moto G06}).
         */
        private String bestSurface() {
            String best = surfaces.entrySet().stream()
                    .sorted((a, b) -> {
                        int shouted = Boolean.compare(isShouted(a.getKey()), isShouted(b.getKey()));
                        if (shouted != 0) {
                            return shouted;
                        }
                        int count = Integer.compare(b.getValue(), a.getValue());
                        return count != 0 ? count : a.getKey().compareTo(b.getKey());
                    })
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow();
            return capitalizeLowerCaseWords(isShouted(best) ? titleCase(best) : best);
        }

        private static String capitalizeLowerCaseWords(String surface) {
            return Arrays.stream(surface.split(" "))
                    .map(word -> Arrays.stream(word.split("-", -1))
                            .map(part -> !part.isEmpty() && Character.isLowerCase(part.charAt(0))
                                    && part.equals(part.toLowerCase(Locale.ROOT))
                                    ? part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1)
                                    : part)
                            .collect(Collectors.joining("-")))
                    .collect(Collectors.joining(" "));
        }

        private static boolean isShouted(String surface) {
            return surface.chars().anyMatch(Character::isLetter) && surface.equals(surface.toUpperCase(Locale.ROOT));
        }

        private static String titleCase(String surface) {
            return Arrays.stream(surface.split(" "))
                    .map(word -> Arrays.stream(word.split("-", -1))
                            .map(part -> part.length() >= 4 && part.chars().allMatch(Character::isLetter)
                                    ? part.charAt(0) + part.substring(1).toLowerCase(Locale.ROOT)
                                    : part)
                            .collect(Collectors.joining("-")))
                    .collect(Collectors.joining(" "));
        }
    }
}
