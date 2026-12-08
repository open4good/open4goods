package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.TitleColorSuffixProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * In-memory index of the products whose page title label is shared by another product of their vertical (colour
 * variants of a same model, GOU-4033).
 * <p>
 * The page title label is computed at request time ({@link ProductSeoMetaService#titleLabel}), not indexed: for each
 * vertical of {@code front.title-color-suffix.enabled-verticals}, this service reads the products of the vertical
 * (only the fields of the label: {@link #SOURCE_FIELDS}), computes their label, normalises it (case, spaces) and
 * keeps the GTINs of the labels shared by at least two products. {@link ProductSeoMetaService} then adds the colour
 * to the page title and meta title of these products only.
 * </p>
 * <p>
 * Computed one minute after startup, then every {@code front.title-color-suffix.refresh-interval}. Until a vertical is
 * computed, or when its first computation fails, no product of it is reported: titles stay unchanged and the page
 * never fails. A later failure keeps the previous result of the vertical. A product whose label fails is left out of
 * the comparison and counted in one warning per vertical.
 * </p>
 */
@Service
public class ProductTitleCollisionService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductTitleCollisionService.class);

    /** Source fields read for the label: GTIN, brand and model, aliases, offer names, capacity and colour. */
    static final String[] SOURCE_FIELDS = { "id", "akaModels", "offerNames", "attributes.referentielAttributes",
            "attributes.indexed.STORAGE_CAPACITY", "attributes.indexed.COLOR" };

    /** Products per Elasticsearch page of the scan. */
    static final int PAGE_SIZE = 1000;

    private final TitleColorSuffixProperties properties;
    private final ProductRepository repository;
    private final VerticalsConfigService verticalsConfigService;
    private final ObjectProvider<ProductSeoMetaService> seoMetaService;

    /** GTINs sharing their page title label, by vertical id; a vertical not computed yet is absent. */
    private volatile Map<String, Set<Long>> sharedTitles = Map.of();

    /**
     * @param properties             enabled verticals and excluded brands
     * @param repository             product index
     * @param verticalsConfigService vertical configurations
     * @param seoMetaService         label builder, resolved at refresh time ({@link ProductSeoMetaService} depends on
     *                               this service)
     */
    public ProductTitleCollisionService(TitleColorSuffixProperties properties, ProductRepository repository,
            VerticalsConfigService verticalsConfigService, ObjectProvider<ProductSeoMetaService> seoMetaService) {
        this.properties = properties;
        this.repository = repository;
        this.verticalsConfigService = verticalsConfigService;
        this.seoMetaService = seoMetaService;
    }

    /**
     * Tell whether the page title of the product must be told apart by its colour.
     *
     * @param product product being mapped, may be {@code null}
     * @param vConfig its vertical configuration, may be {@code null}
     * @return {@code true} when the vertical is enabled, the brand is not excluded and the product's label is shared
     *         by another product of the vertical at the last computation
     */
    public boolean isSharedTitle(Product product, VerticalConfig vConfig) {
        if (product == null || product.getId() == null || vConfig == null || vConfig.getId() == null
                || !properties.getEnabledVerticals().contains(vConfig.getId()) || isExcludedBrand(product.brand())) {
            return false;
        }
        Set<Long> gtins = sharedTitles.get(vConfig.getId());
        return gtins != null && gtins.contains(product.getId());
    }

    /**
     * Recompute the shared labels of every enabled vertical. Never throws: a failing vertical is logged and keeps its
     * previous result, if any. Without enabled vertical, no request is sent.
     */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "${front.title-color-suffix.refresh-interval:PT6H}")
    public void refresh() {
        Map<String, Set<Long>> previous = sharedTitles;
        Map<String, Set<Long>> next = new HashMap<>();
        for (String vertical : properties.getEnabledVerticals()) {
            try {
                next.put(vertical, scan(vertical));
            } catch (RuntimeException e) {
                LOGGER.warn("Shared page titles of vertical {} not computed, previous result kept", vertical, e);
                if (previous.containsKey(vertical)) {
                    next.put(vertical, previous.get(vertical));
                }
            }
        }
        sharedTitles = Map.copyOf(next);
    }

    /**
     * Read the products of a vertical and return the GTINs whose normalised label is shared by at least two of them.
     */
    private Set<Long> scan(String vertical) {
        VerticalConfig vConfig = verticalsConfigService.getConfigById(vertical);
        if (vConfig == null) {
            LOGGER.warn("Unknown vertical {} in front.title-color-suffix.enabled-verticals", vertical);
            return Set.of();
        }
        ProductSeoMetaService labels = seoMetaService.getObject();
        long start = System.nanoTime();
        AtomicInteger read = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        AtomicReference<RuntimeException> firstFailure = new AtomicReference<>();
        Map<String, List<Long>> gtinsByLabel = new HashMap<>();
        try (Stream<Product> products = repository.exportAllInVerticals(List.of(vertical), SOURCE_FIELDS, PAGE_SIZE)) {
            products.forEach(product -> {
                read.incrementAndGet();
                String key;
                try {
                    key = normalise(labels.titleLabel(product, vConfig));
                } catch (RuntimeException e) {
                    // A product whose label fails is left out; the others of the vertical are still compared
                    failed.incrementAndGet();
                    firstFailure.compareAndSet(null, e);
                    return;
                }
                if (key != null && product.getId() != null) {
                    gtinsByLabel.computeIfAbsent(key, k -> new ArrayList<>(2)).add(product.getId());
                }
            });
        }
        if (failed.get() > 0) {
            LOGGER.warn("Shared page titles of vertical {}: label of {} products not computed, left out; first error:",
                    vertical, failed.get(), firstFailure.get());
        }
        Set<Long> shared = gtinsByLabel.values().stream()
                .filter(gtins -> gtins.size() >= 2)
                .flatMap(List::stream)
                .collect(Collectors.toUnmodifiableSet());
        LOGGER.info("Shared page titles of vertical {}: {} products read, {} share their label, {} ms", vertical,
                read.get(), shared.size(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        return shared;
    }

    private boolean isExcludedBrand(String brand) {
        String trimmed = brand == null ? null : brand.trim();
        return StringUtils.hasText(trimmed) && properties.getExcludedBrands().stream()
                .anyMatch(listed -> listed != null && listed.trim().equalsIgnoreCase(trimmed));
    }

    /** Label compared between products: lower case, single spaces; {@code null} when blank. */
    static String normalise(String label) {
        return StringUtils.hasText(label) ? label.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT) : null;
    }
}
