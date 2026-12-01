package org.open4goods.mcpserver.service;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.IndexedAttribute;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;

/**
 * Groups the variants of one model in a product list: front-api has one product per GTIN, so a phone sold in three
 * colours is three products with the same brand, model and score, and an agent saw it three times.
 *
 * <p>Two products are variants of one model when they have the same category, the same brand and model once
 * normalized ({@link #normalized}: case, accents, spaces and punctuation ignored, so {@code CORE-X5} and
 * {@code CORE X5 } match) and, in a category with a capacity ({@link #CAPACITY_KEYS}), the same capacity: a 128 GB and a
 * 256 GB phone stay two lines, two colours of one capacity are one. A product without brand or model is never grouped.
 * A product without capacity in a category that has one joins its model when the list holds that model in one capacity
 * only: on beta, a CORE-X5 whose storage no source gives was listed next to the 128 GB one (GOU-3207). When the list
 * holds the model in several capacities, or in none, it stays alone: on beta, Apple's model {@code A3094} is every
 * iPhone 15 Plus, whatever its storage, and nothing tells which one it is.</p>
 *
 * <p>The list keeps its order: the first product of a group in that order stands for the group, and lists the GTINs
 * of the others in {@link ProductSummary#variantGtins()}, in the same order. Only the products of the list are grouped:
 * a variant that the filters left out, or that was not read, is not listed.</p>
 */
final class ModelVariants {

    /**
     * Attribute that tells the variants of a model apart, per category: the size of {@link ProductViewMapper#CAPACITIES},
     * the storage of a smartphone included. That storage is shown as {@code capacity} in GB, and
     * {@code find_better_alternatives} keeps the same storage only.
     */
    static final Map<String, String> CAPACITY_KEYS = capacityKeys();

    private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private ModelVariants() {
    }

    /**
     * A product line of a list, with the key of its model.
     *
     * @param summary the line as shown
     * @param key     the model key, {@code null} when the product is never grouped (no brand or model)
     */
    record Line(ProductSummary summary, @Nullable Key key) {
    }

    /**
     * @param category category identifier, possibly {@code null}
     * @param brand    normalized brand
     * @param model    normalized model
     * @param capacity capacity as a plain number, {@code null} when the category has none or the product does not
     *                 fill it in
     */
    record Key(@Nullable String category, String brand, String model, @Nullable String capacity) {

        /**
         * @return whether the category has a capacity that the product does not fill in
         */
        boolean unsized() {
            return capacity == null && category != null && CAPACITY_KEYS.containsKey(category);
        }

        /**
         * @return the key of the model whatever its capacity
         */
        Key anySize() {
            return capacity == null ? this : new Key(category, brand, model, null);
        }

        /**
         * @param sizes capacities of the model in the list
         * @return the key this product groups under: an unsized product takes the only capacity of its model,
         *         {@code null} when there are several or none
         */
        @Nullable Key in(Map<Key, Set<String>> sizes) {
            if (!unsized()) {
                return this;
            }
            Set<String> known = sizes.get(this);
            return known == null || known.size() != 1 ? null
                    : new Key(category, brand, model, known.iterator().next());
        }
    }

    /**
     * @param product front-api product
     * @param summary the product line mapped from it
     * @return the line with the key of its model
     */
    static Line line(Product product, ProductSummary summary) {
        return new Line(summary, key(product));
    }

    /**
     * @param product front-api product
     * @return the key of its model, {@code null} without brand or model; its capacity is {@code null} when the
     *         product does not fill it in ({@link Key#unsized()})
     */
    static @Nullable Key key(Product product) {
        String brand = product.identity() == null ? null : normalized(product.identity().brand());
        String model = product.identity() == null ? null : normalized(product.identity().model());
        if (brand == null || model == null) {
            return null;
        }
        String category = EcoProductService.vertical(product);
        return new Key(category, brand, model, capacity(product, category));
    }

    /**
     * Groups the variants of the lines, in their order.
     *
     * @param lines product lines, in the order of the list
     * @return one product per model, the first of each group in that order, with the GTINs of the others
     */
    static List<ProductSummary> group(List<Line> lines) {
        Map<Key, Set<String>> sizes = new HashMap<>();
        lines.forEach(line -> sized(line.key(), sizes));
        Map<Object, List<Line>> groups = new LinkedHashMap<>();
        for (Line line : lines) {
            Key key = line.key() == null ? null : line.key().in(sizes);
            // A line without key is a group of its own: the line itself is a unique key.
            groups.computeIfAbsent(key == null ? line : key, ignored -> new ArrayList<>()).add(line);
        }
        List<ProductSummary> products = new ArrayList<>(groups.size());
        for (List<Line> group : groups.values()) {
            ProductSummary first = group.getFirst().summary();
            products.add(group.size() == 1 ? first
                    : first.withVariantGtins(group.subList(1, group.size()).stream()
                            .map(line -> line.summary().gtin())
                            .toList()));
        }
        return products;
    }

    /**
     * Counts the models of a list as it grows, as {@link #group} would group it, so that a reader stops once it holds
     * enough distinct models. A second capacity of a model may split its unsized lines from it: the count then grows
     * by more than one, and the reader cuts the grouped list to its size.
     */
    static final class Counter {

        private final Set<Key> keys = new HashSet<>();
        private final Map<Key, Set<String>> sizes = new HashMap<>();
        private final Map<Key, Integer> unsized = new HashMap<>();
        private int alone;

        /**
         * @param line line added to the list
         * @return whether the list holds more models with it
         */
        boolean add(Line line) {
            int before = models();
            Key key = line.key();
            if (key == null) {
                alone++;
            }
            else if (key.unsized()) {
                unsized.merge(key, 1, Integer::sum);
            }
            else {
                keys.add(key);
                sized(key, sizes);
            }
            return models() > before;
        }

        /**
         * @param key model key, possibly {@code null}
         * @return whether a line with this key would join a model already added
         */
        boolean has(@Nullable Key key) {
            Key grouped = key == null ? null : key.in(sizes);
            return grouped != null && keys.contains(grouped);
        }

        /**
         * @return the number of distinct models added
         */
        int models() {
            // An unsized line is a model of its own unless its model has exactly one capacity.
            int models = alone + keys.size();
            for (Map.Entry<Key, Integer> entry : unsized.entrySet()) {
                Set<String> known = sizes.get(entry.getKey());
                if (known == null || known.size() != 1) {
                    models += entry.getValue();
                }
            }
            return models;
        }
    }

    /**
     * Records the capacity of a sized key under the key of its model.
     */
    private static void sized(@Nullable Key key, Map<Key, Set<String>> sizes) {
        if (key != null && key.capacity() != null) {
            sizes.computeIfAbsent(key.anySize(), ignored -> new HashSet<>()).add(key.capacity());
        }
    }

    /**
     * @param value brand or model as front-api gives it
     * @return the value in upper case, without accents, spaces or punctuation; {@code null} when nothing is left
     */
    static @Nullable String normalized(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String plain = MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("");
        String key = NOT_ALPHANUMERIC.matcher(plain).replaceAll("").toUpperCase(Locale.ROOT);
        return key.isEmpty() ? null : key;
    }

    /**
     * @return the capacity of the product as a plain number, {@code null} when its category has none or it does not
     *         fill it in; the plausibility bounds of {@link ProductViewMapper#capacityValue} apply to the sizes
     */
    private static @Nullable String capacity(Product product, @Nullable String category) {
        String key = category == null ? null : CAPACITY_KEYS.get(category);
        if (key == null) {
            return null;
        }
        Double value;
        if (ProductViewMapper.capacityOf(category) != null) {
            value = ProductViewMapper.capacityValue(product);
        }
        else {
            IndexedAttribute attribute = product.attributes() == null || product.attributes().indexedAttributes() == null
                    ? null
                    : product.attributes().indexedAttributes().get(key);
            value = attribute == null ? null
                    : attribute.numericValue() != null ? attribute.numericValue()
                            : CategoryCatalogService.number(attribute.value());
            if (value != null && (!Double.isFinite(value) || value <= 0)) {
                value = null;
            }
        }
        return value == null ? null : BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static Map<String, String> capacityKeys() {
        Map<String, String> keys = new LinkedHashMap<>();
        ProductViewMapper.CAPACITIES.forEach((category, capacity) -> keys.put(category, capacity.key()));
        keys.put("smartphones", "STORAGE_CAPACITY");
        return Map.copyOf(keys);
    }
}
