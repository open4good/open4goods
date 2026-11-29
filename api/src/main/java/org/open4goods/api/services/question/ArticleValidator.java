package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.open4goods.api.services.question.CatalogLookup.Category;
import org.open4goods.api.services.question.CatalogLookup.ProductFacts;

import tools.jackson.databind.JsonNode;

/**
 * Validates the JSON of an article run before an editor sees it (ADR 0023, section 4).
 *
 * <p>Checks: the schema (keys, types, bounds), dated figures with their MCP tool, each GTIN exists with an active
 * offer and a rated ImpactScore, ranking by ImpactScore or price only (ADR 0022), no URL in the text, no merchant
 * source, no amount in euros in the text, links to existing categories and sub-categories only. Errors name the
 * field and never repeat the article text, so they can go back into a prompt.
 */
public class ArticleValidator {

    /** MCP tools that may produce a Nudger figure. */
    static final Set<String> NUDGER_TOOLS = Set.of("list_categories", "search_products", "get_category_stats",
            "list_category_filters", "get_product", "compare_products", "find_used_alternatives", "price_advice",
            "explain_impact_score", "find_better_alternatives");

    private static final Set<String> ROOT_KEYS = Set.of("title", "slug", "situation", "leadAnswer", "sections", "figures",
            "rankingCriterion", "recommendedProducts", "categoryLinks", "sources");
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final Pattern GTIN = Pattern.compile("\\d{8,14}");
    private static final Pattern URL_IN_TEXT = Pattern.compile(
            "(?i)(https?:|ftp:|www\\.|\\b[a-z0-9-]+\\.(com|fr|net|org|eu|io|co|shop|store|de|uk)\\b|href\\s*=|\\]\\()");
    private static final Pattern PRICE = Pattern.compile(
            "(?i)(\\d\\s*(€|eur\\b|euros?\\b|\\$|usd\\b|dollars?\\b|£)|[€$£]\\s*\\d)");

    private final CatalogLookup catalog;
    private final List<String> merchantHosts;

    /**
     * @param catalog       catalog lookup
     * @param merchantHosts host fragments of merchants, lower case
     */
    public ArticleValidator(CatalogLookup catalog, List<String> merchantHosts) {
        this.catalog = catalog;
        this.merchantHosts = merchantHosts.stream().map(h -> h.toLowerCase(Locale.ROOT)).toList();
    }

    /**
     * @param article the article JSON
     * @param today   date of the check, a figure may not be dated after it
     * @return the errors, empty when the article is valid
     */
    public List<String> validate(JsonNode article, LocalDate today) {
        List<String> errors = new ArrayList<>();
        if (article == null || !article.isObject()) {
            return List.of("L'article doit être un objet JSON.");
        }
        for (Map.Entry<String, JsonNode> entry : article.properties()) {
            if (!ROOT_KEYS.contains(entry.getKey())) {
                errors.add("Champ inconnu à la racine : " + entry.getKey());
            }
        }
        text(article, "title", 120, errors, true);
        String slug = text(article, "slug", 80, errors, false);
        if (slug != null && !SLUG.matcher(slug).matches()) {
            errors.add("slug : minuscules, chiffres et tirets seulement.");
        }
        text(article, "situation", 600, errors, true);
        text(article, "leadAnswer", 800, errors, true);
        sections(article, errors);
        figures(article, today, errors);
        String criterion = text(article, "rankingCriterion", 20, errors, false);
        if (criterion != null && !criterion.equals("impact_score") && !criterion.equals("price")) {
            errors.add("rankingCriterion : impact_score ou price.");
        }
        products(article, criterion, errors);
        links(article, errors);
        sources(article, errors);
        return errors;
    }

    private void sections(JsonNode article, List<String> errors) {
        JsonNode sections = array(article, "sections", 1, 8, errors);
        for (int i = 0; sections != null && i < sections.size(); i++) {
            JsonNode section = sections.get(i);
            text(section, "heading", 120, "sections[" + i + "].heading", errors, true);
            text(section, "body", 2500, "sections[" + i + "].body", errors, true);
        }
    }

    private void figures(JsonNode article, LocalDate today, List<String> errors) {
        JsonNode figures = array(article, "figures", 0, 12, errors);
        for (int i = 0; figures != null && i < figures.size(); i++) {
            JsonNode figure = figures.get(i);
            String at = "figures[" + i + "]";
            text(figure, "label", 160, at + ".label", errors, true);
            String value = text(figure, "value", 80, at + ".value", errors, false);
            if (value != null && URL_IN_TEXT.matcher(value).find()) {
                errors.add(at + ".value : pas de lien.");
            }
            String asOf = text(figure, "asOf", 10, at + ".asOf", errors, false);
            if (asOf == null) {
                errors.add(at + " : chiffre sans date.");
            } else {
                try {
                    if (LocalDate.parse(asOf).isAfter(today)) {
                        errors.add(at + ".asOf : date dans le futur.");
                    }
                } catch (DateTimeParseException e) {
                    errors.add(at + ".asOf : format AAAA-MM-JJ attendu.");
                }
            }
            String tool = text(figure, "tool", 60, at + ".tool", errors, false);
            if (tool == null || !NUDGER_TOOLS.contains(tool)) {
                errors.add(at + ".tool : outil MCP Nudger attendu parmi " + String.join(", ", new java.util.TreeSet<>(NUDGER_TOOLS)) + ".");
            }
        }
    }

    private void products(JsonNode article, String criterion, List<String> errors) {
        JsonNode products = array(article, "recommendedProducts", 1, 5, errors);
        if (products == null) {
            return;
        }
        Set<String> seen = new HashSet<>();
        Double lastScore = null;
        BigDecimal lastPrice = null;
        for (int i = 0; i < products.size(); i++) {
            JsonNode product = products.get(i);
            String at = "recommendedProducts[" + i + "]";
            text(product, "why", 400, at + ".why", errors, true);
            String gtin = text(product, "gtin", 14, at + ".gtin", errors, false);
            if (gtin == null || !GTIN.matcher(gtin).matches()) {
                errors.add(at + ".gtin : GTIN de 8 à 14 chiffres attendu.");
                continue;
            }
            if (!seen.add(gtin)) {
                errors.add(at + ".gtin : GTIN en double " + gtin + ".");
                continue;
            }
            Optional<ProductFacts> facts = catalog.product(gtin);
            if (facts.isEmpty()) {
                errors.add(at + ".gtin : le GTIN " + gtin + " n'existe pas.");
                continue;
            }
            ProductFacts f = facts.get();
            if (!f.activeOffer()) {
                errors.add(at + ".gtin : le GTIN " + gtin + " n'a pas d'offre active.");
            }
            if (!f.rated()) {
                errors.add(at + ".gtin : le GTIN " + gtin + " n'a pas d'ImpactScore noté.");
            }
            if ("impact_score".equals(criterion) && f.rated()) {
                if (lastScore != null && f.impactScore() > lastScore) {
                    errors.add(at + " : classement non conforme, ImpactScore décroissant attendu.");
                }
                lastScore = f.impactScore();
            } else if ("price".equals(criterion)) {
                if (f.bestPrice() == null) {
                    errors.add(at + ".gtin : le GTIN " + gtin + " n'a pas de prix pour un classement par prix.");
                } else {
                    if (lastPrice != null && f.bestPrice().compareTo(lastPrice) < 0) {
                        errors.add(at + " : classement non conforme, prix croissant attendu.");
                    }
                    lastPrice = f.bestPrice();
                }
            }
        }
    }

    private void links(JsonNode article, List<String> errors) {
        JsonNode links = array(article, "categoryLinks", 1, 6, errors);
        if (links == null) {
            return;
        }
        List<Category> categories = catalog.categories();
        for (int i = 0; i < links.size(); i++) {
            JsonNode link = links.get(i);
            String at = "categoryLinks[" + i + "]";
            String categoryId = text(link, "categoryId", 80, at + ".categoryId", errors, false);
            Optional<Category> category = categories.stream().filter(c -> c.id().equals(categoryId)).findFirst();
            if (category.isEmpty()) {
                errors.add(at + ".categoryId : catégorie inconnue.");
                continue;
            }
            JsonNode sub = link.get("subcategoryId");
            if (sub != null && !sub.isNull()
                    && (!sub.isString() || !category.get().subcategoryIds().contains(sub.asString()))) {
                errors.add(at + ".subcategoryId : sous-catégorie inconnue dans " + categoryId + ".");
            }
        }
    }

    private void sources(JsonNode article, List<String> errors) {
        JsonNode sources = array(article, "sources", 1, 12, errors);
        for (int i = 0; sources != null && i < sources.size(); i++) {
            JsonNode source = sources.get(i);
            String at = "sources[" + i + "]";
            text(source, "title", 160, at + ".title", errors, true);
            String url = text(source, "url", 500, at + ".url", errors, false);
            if (url == null) {
                continue;
            }
            String host = hostOf(url);
            if (host == null) {
                errors.add(at + ".url : URL http(s) valide attendue.");
            } else if (merchantHosts.stream().anyMatch(host::contains) || url.toLowerCase(Locale.ROOT).contains("/contrib/")) {
                errors.add(at + ".url : URL marchande interdite.");
            }
        }
    }

    private static String hostOf(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                return null;
            }
            return uri.getHost().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String text(JsonNode parent, String key, int max, List<String> errors, boolean prose) {
        return text(parent, key, max, key, errors, prose);
    }

    /** Reads a bounded string. {@code prose} fields carry the no-URL and no-amount rules. */
    private String text(JsonNode parent, String key, int max, String path, List<String> errors, boolean prose) {
        JsonNode node = parent == null ? null : parent.get(key);
        if (node == null || !node.isString() || node.asString().isBlank()) {
            errors.add(path + " : texte requis.");
            return null;
        }
        String value = node.asString();
        if (value.length() > max) {
            errors.add(path + " : " + max + " caractères au plus.");
        }
        if (prose) {
            if (URL_IN_TEXT.matcher(value).find()) {
                errors.add(path + " : aucun lien ni URL dans le texte.");
            }
            if (PRICE.matcher(value).find()) {
                errors.add(path + " : aucun montant en euros dans le texte.");
            }
        }
        return value;
    }

    private static JsonNode array(JsonNode parent, String key, int min, int max, List<String> errors) {
        JsonNode node = parent.get(key);
        if (node == null || !node.isArray()) {
            errors.add(key + " : liste requise.");
            return null;
        }
        if (node.size() < min || node.size() > max) {
            errors.add(key + " : entre " + min + " et " + max + " éléments.");
        }
        return node.size() > max ? null : node;
    }
}
