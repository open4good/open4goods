package org.open4goods.services.brandsites.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.open4goods.services.brandsites.model.BrandImageFailures;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.BrandReadReport;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.open4goods.services.brandsites.model.BrandSitemap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The store of the brand readers on disk (ADR 0028, section 4): {@code <folder>/<brand>/<reference>.json} for
 * each product page, plus {@code _state.json}, {@code _sitemap-<site>.json}, {@code _images.json} and
 * {@code _report.json}. Every
 * file is written atomically: a stop of the api never leaves a half-written file.
 */
public class BrandSiteStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandSiteStore.class);

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9-]+");

    private final Path folder;
    private final JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    /**
     * @param folder the root of the store, {@code <root-folder>/brand-sites}
     */
    public BrandSiteStore(Path folder) {
        this.folder = folder;
    }

    /** @return the root of the store */
    public Path folder() {
        return folder;
    }

    /**
     * @param brand a brand
     * @param reference a normalized reference
     * @return the stored page, or empty when the page was never read or its file is unreadable
     */
    public Optional<BrandPageRecord> page(String brand, String reference) {
        return read(file(brand, reference), BrandPageRecord.class);
    }

    /**
     * @param brand a brand
     * @param page the page to store
     */
    public void save(String brand, BrandPageRecord page) {
        write(file(brand, page.reference()), page);
    }

    /**
     * @param brand a brand
     * @param unreadable receives the reference of each page whose file cannot be read: such a page is not a page gone
     * @return the stored pages of the brand, in no order
     */
    public Stream<BrandPageRecord> pages(String brand, Consumer<String> unreadable) {
        Path dir = folder.resolve(safe(brand));
        if (!Files.isDirectory(dir)) {
            return Stream.empty();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().endsWith(".json"))
                    .filter(f -> !f.getFileName().toString().startsWith("_")).toList().stream()
                    .flatMap(f -> {
                        Optional<BrandPageRecord> page = read(f, BrandPageRecord.class);
                        if (page.isEmpty()) {
                            unreadable.accept(f.getFileName().toString().replaceFirst("\\.json$", ""));
                        }
                        return page.stream();
                    });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @param brand a brand
     * @return the state of the reader, a new state when there is none
     */
    public BrandSiteState state(String brand) {
        return read(folder.resolve(safe(brand)).resolve("_state.json"), BrandSiteState.class).orElseGet(BrandSiteState::new);
    }

    /**
     * @param brand a brand
     * @param state the state to store
     */
    public void save(String brand, BrandSiteState state) {
        write(folder.resolve(safe(brand)).resolve("_state.json"), state);
    }

    /**
     * @param brand a brand
     * @param site a site identifier
     * @return the stored sitemap of the site
     */
    public Optional<BrandSitemap> sitemap(String brand, String site) {
        return read(folder.resolve(safe(brand)).resolve("_sitemap-" + safe(site) + ".json"), BrandSitemap.class);
    }

    /**
     * @param brand a brand
     * @param site a site identifier
     * @param sitemap the sitemap to store
     */
    public void save(String brand, String site, BrandSitemap sitemap) {
        write(folder.resolve(safe(brand)).resolve("_sitemap-" + safe(site) + ".json"), sitemap);
    }

    /**
     * @param brand a brand
     * @return the images that gave no usable file, none when there is no file
     */
    public BrandImageFailures imageFailures(String brand) {
        return read(folder.resolve(safe(brand)).resolve("_images.json"), BrandImageFailures.class)
                .orElseGet(() -> new BrandImageFailures(Map.of(), Set.of()));
    }

    /**
     * @param brand a brand
     * @param failures the images that gave no usable file, stored as {@code <brand>/_images.json}
     */
    public void save(String brand, BrandImageFailures failures) {
        write(folder.resolve(safe(brand)).resolve("_images.json"), failures);
    }

    /**
     * @param report the report of a session, stored as {@code <brand>/_report.json}
     */
    public void save(BrandReadReport report) {
        write(folder.resolve(safe(report.getBrand())).resolve("_report.json"), report);
    }

    /**
     * @param brand a brand
     * @return the report of the last session, as JSON
     */
    public Optional<JsonNode> report(String brand) {
        return read(folder.resolve(safe(brand)).resolve("_report.json"), JsonNode.class);
    }

    private Path file(String brand, String reference) {
        return folder.resolve(safe(brand)).resolve(safe(reference) + ".json");
    }

    private static String safe(String name) {
        if (name == null || !SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid store name: " + name);
        }
        return name;
    }

    private <T> Optional<T> read(Path file, Class<T> type) {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(file.toFile(), type));
        } catch (JacksonException e) {
            LOGGER.warn("Unreadable file {} in the store of the brand sites, ignored: {}", file, e.getOriginalMessage());
            return Optional.empty();
        }
    }

    private void write(Path target, Object value) {
        try {
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
            try {
                mapper.writeValue(tmp.toFile(), value);
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | JacksonException e) {
            throw new IllegalStateException("Cannot write " + target, e);
        }
    }
}
