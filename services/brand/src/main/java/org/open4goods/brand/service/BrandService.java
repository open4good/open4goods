package org.open4goods.brand.service;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.model.BrandManufacturer;
import org.open4goods.brand.model.BrandNews;
import org.open4goods.brand.model.BrandReferential;
import org.open4goods.brand.model.BrandReferentialEntry;
import org.open4goods.brand.model.BrandSourceEvidence;
import org.open4goods.brand.model.BrandSuggestion;
import org.open4goods.brand.model.Company;
import org.open4goods.brand.model.ManufacturerResolution;
import org.open4goods.brand.model.ManufacturingSite;
import org.open4goods.brand.model.ServiceBarometerEdition;
import org.open4goods.brand.model.ServiceBarometerRating;
import org.open4goods.brand.model.SiteConfidence;
import org.open4goods.brand.model.SourcedReference;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService.ContentReader;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.scheduling.annotation.Scheduled;

import tools.jackson.core.type.TypeReference;

/**
 * Service responsible for resolving brands and associating them with companies.
 *
 * <p>The referential is read at startup, then by {@link #reloadReferential()}. Everything read from it lives in one
 * {@link BrandIndex}, built apart and published by a single write of {@link #index}: a public method reads that field
 * once, so that it never sees a half-built index nor two referentials.
 */
public class BrandService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandService.class);
    private static final int SUPPORTED_VERSION = 3;
    private static final Set<String> SUGGESTION_STOP_WORDS = Set.of(
            "FOR SAMSUNG", "OEM", "NO BRAND", "SANS MARQUE", "WITHOUT BRAND", "UNBRANDED", "GENERIC");

    private final SerialisationService serialisationService;
    private final ReferentialSource reloadReferentialSource;
    private final CompanySource reloadCompanySource;

    /** Unknown brands since startup, kept by a reload. */
    private final Map<String, Long> missCounter = new ConcurrentHashMap<>();
    /** Evidence added by {@link #addSourceEvidence}, on top of the sources of the referential; kept by a reload. */
    private final Queue<BrandSourceEvidence> addedEvidence = new ConcurrentLinkedQueue<>();
    private Map<String, String> brandsAlias = new HashMap<>();
    private volatile BrandIndex index;

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService)
            throws Exception {
        this(remoteFileCachingService, serialisationService, new BrandServiceProperties());
    }

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandServiceProperties properties) throws Exception {
        this(serialisationService,
                // A referential without any brand is refused here, not from a loader (local profile)
                reader -> readAtStartup(remoteFileCachingService, properties.getReferentialUrl(),
                        properties.getRefreshInDays(), Level.ERROR, content -> requireBrands(reader.read(content))),
                (companyId, reader) -> readAtStartup(remoteFileCachingService, properties.companyUrl(companyId),
                        properties.getRefreshInDays(), Level.WARN, reader),
                // Whatever the age of the cached copy: at 23 h 59 it would still be fresh, and served one more day
                reader -> remoteFileCachingService.refresh(properties.getReferentialUrl(), reader),
                (companyId, reader) -> remoteFileCachingService.refresh(properties.companyUrl(companyId), reader));
    }

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandReferentialLoader referentialLoader) throws Exception {
        this(remoteFileCachingService, serialisationService, referentialLoader,
                companyId -> { throw new UnsupportedOperationException("No company loader provided"); });
    }

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandReferentialLoader referentialLoader, CompanyLoader companyLoader) throws Exception {
        this(serialisationService, reader -> reader.read(referentialLoader.load()),
                (companyId, reader) -> reader.read(companyLoader.loadCompany(companyId)),
                reader -> reader.read(referentialLoader.load()),
                (companyId, reader) -> reader.read(companyLoader.loadCompany(companyId)));
    }

    /**
     * @param startupReferentialSource reads the referential at startup
     * @param startupCompanySource     reads a company at startup
     * @param reloadReferentialSource  reads the referential in {@link #reloadReferential()}
     * @param reloadCompanySource      reads a company in {@link #reloadReferential()}
     */
    private BrandService(SerialisationService serialisationService, ReferentialSource startupReferentialSource,
            CompanySource startupCompanySource, ReferentialSource reloadReferentialSource,
            CompanySource reloadCompanySource) throws Exception {
        this.serialisationService = serialisationService;
        this.reloadReferentialSource = reloadReferentialSource;
        this.reloadCompanySource = reloadCompanySource;
        try {
            this.index = startupReferentialSource.load(
                    content -> buildIndex(parseReferential(content), startupCompanySource, null));
        } catch (Exception e) {
            LOGGER.error("Error while loading brand mappings", e);
            throw e;
        }
    }

    /**
     * Reads a remote file at startup (GOU-4979). A cached copy younger than {@code refreshInDays} is read without any
     * download. Otherwise the file is downloaded, and replaces its copy only once {@code reader} has accepted it: when
     * it cannot be downloaded or is refused, the outdated copy is read and left as it is for the next startup. A recent
     * copy that {@code reader} refuses is downloaded again.
     *
     * @param cache         the caching service
     * @param url           the file URL
     * @param refreshInDays age above which the cached copy is downloaded again
     * @param fallbackLevel level of the log written when the outdated copy is used
     * @param reader        reads the content, or throws to refuse it; called again on the copy after a refusal
     * @return what {@code reader} returned
     * @throws Exception when neither the remote file nor its copy can be used
     */
    private static <T> T readAtStartup(RemoteFileCachingService cache, String url, int refreshInDays,
            Level fallbackLevel, ContentReader<T> reader) throws Exception {
        File copy = cache.cachedCopy(url);
        if (!copy.exists()) {
            return cache.refresh(url, reader);
        }
        if (System.currentTimeMillis() - copy.lastModified() <= TimeUnit.DAYS.toMillis(refreshInDays)) {
            try {
                return reader.read(Files.readString(copy.toPath()));
            } catch (Exception e) {
                LOGGER.warn("Recent cached copy of {} refused, downloading it again", url, e);
                return cache.refresh(url, reader);
            }
        }
        try {
            return cache.refresh(url, reader);
        } catch (Exception e) {
            T read;
            try {
                read = reader.read(Files.readString(copy.toPath()));
            } catch (Exception copyFailure) {
                e.addSuppressed(copyFailure);
                throw e;
            }
            LOGGER.atLevel(fallbackLevel).setCause(e)
                    .log("{} cannot be downloaded or is refused, starting on its cached copy", url);
            return read;
        }
    }

    private static BrandIndex requireBrands(BrandIndex built) {
        if (built.brandsByName().isEmpty()) {
            throw new IllegalStateException("The brand referential has no brand");
        }
        return built;
    }

    /**
     * Downloads the referential again and puts it into service, without a restart (GOU-4967). Readers keep the
     * previous one until the new one is complete. It also stays in service, with an error logged, when the new one
     * cannot be read, is not supported or has no brand left. A company that cannot be read keeps its previous details.
     * A refused file never replaces its cached copy, which a restart may read. Never throws.
     *
     * <p>Scheduled only where {@code brand.reload-cron} is set (api and front-api, see their {@code application.yml}).
     */
    @Scheduled(cron = "${brand.reload-cron:-}")
    public void reloadReferential() {
        BrandIndex previous = index;
        try {
            index = reloadReferentialSource.load(content -> {
                BrandIndex reloaded = buildIndex(parseReferential(content), reloadCompanySource, previous);
                return previous.brandsByName().isEmpty() ? reloaded : requireBrands(reloaded);
            });
        } catch (Exception e) {
            LOGGER.error("Brand referential not reloaded, the previous one ({} brands) stays in service",
                    previous.brandsByName().size(), e);
        }
    }

    /**
     * Resolves a raw brand name to the reviewed canonical brand, including known
     * synonyms.
     *
     * @param brandName raw brand text from a product or external referential
     * @return canonical brand, or an unknown brand carrying the normalized name
     */
    public Brand resolve(String brandName) {
        return resolve(brandName, brandsAlias);
    }

    /**
     * Resolves a brand using legacy vertical aliases before the central synonym
     * index. This keeps existing YAML overrides operational while centralising
     * final brand canonicalisation.
     *
     * @param brandName raw brand text
     * @param legacyAliases vertical-specific alias map
     * @return canonical brand, or an unknown brand carrying the normalized name
     */
    public Brand resolve(String brandName, Map<String, String> legacyAliases) {
        return resolve(index, brandName, legacyAliases);
    }

    private Brand resolve(BrandIndex current, String brandName, Map<String, String> legacyAliases) {
        String input = lookupName(brandName, legacyAliases);
        if (StringUtils.isBlank(input)) {
            return new Brand("");
        }

        Brand resolved = current.brand(input);
        if (resolved == null) {
            resolved = new Brand(input);
            incrementUnknown(input);
            LOGGER.debug("Brand not found in companies mapping: {}", resolved);
        } else {
            LOGGER.debug("Brand found in companies mapping: {}", resolved);
        }
        return resolved;
    }

    /** Normalized name to look up in the index, once the vertical alias is applied; empty for a blank name. */
    private String lookupName(String brandName, Map<String, String> legacyAliases) {
        String input = sanitizeBrand(brandName);
        String alias = StringUtils.isBlank(input) ? null : resolveLegacyAlias(brandName, input, legacyAliases);
        return StringUtils.isBlank(alias) ? input : sanitizeBrand(alias);
    }

    /**
     * Looks up a raw brand name among the reviewed brands and their synonyms,
     * without fuzzy matching and without counting a miss: for external sources
     * whose unknown brands must not feed the suggestions.
     *
     * @param brandName raw brand text
     * @return canonical name of the reviewed brand, or empty when unknown
     */
    public Optional<String> reviewedCanonicalName(String brandName) {
        return reviewedCanonicalName(index, brandName);
    }

    private Optional<String> reviewedCanonicalName(BrandIndex current, String brandName) {
        String normalized = sanitizeBrand(brandName);
        if (StringUtils.isBlank(normalized)) {
            return Optional.empty();
        }
        return Optional.ofNullable(current.canonicalByIndexedName().get(normalized));
    }

    /**
     * Normalizes a brand name for lookups and durable storage.
     *
     * @param name raw brand text
     * @return uppercase, accent-free, whitespace-normalized brand name
     */
    public String sanitizeBrand(String name) {
        if (StringUtils.isEmpty(name)) {
            return "";
        }
        return StringUtils.stripAccents(StringUtils.normalizeSpace(name).toUpperCase()).trim();
    }

    public void incrementUnknown(String brand) {
        String normalized = sanitizeBrand(brand);
        if (StringUtils.isNotBlank(normalized)) {
            missCounter.merge(normalized, 1L, Long::sum);
        }
    }

    /**
     * Adds external evidence for diagnostics and suggestion generation.
     *
     * @param rawName raw source brand name
     * @param source evidence source name
     * @param sourceId source-specific identifier
     */
    public void addSourceEvidence(String rawName, String source, String sourceId) {
        addSourceEvidence(rawName, source, sourceId, 1L);
    }

    /**
     * Adds counted external evidence for diagnostics and suggestion generation.
     *
     * @param rawName raw source brand name
     * @param source evidence source name
     * @param sourceId source-specific identifier
     * @param count number of matching source observations
     */
    public void addSourceEvidence(String rawName, String source, String sourceId, long count) {
        if (StringUtils.isBlank(resolve(rawName).getBrandName())) {
            return;
        }
        addedEvidence.add(new BrandSourceEvidence(source, sourceId, rawName, count));
    }

    /**
     * Generates review candidates from unresolved names and source evidence.
     * No candidate returned here is automatically applied as a synonym.
     *
     * @return sorted review suggestions
     */
    public List<BrandSuggestion> generateSuggestions() {
        List<BrandSuggestion> suggestions = new ArrayList<>();
        missCounter.forEach((name, count) -> {
            if (!isNoisySuggestion(name)) {
                BrandSuggestion suggestion = new BrandSuggestion();
                suggestion.setRawName(name);
                suggestion.setNormalizedName(sanitizeBrand(name));
                suggestion.setSource("miss-counter");
                suggestion.setEvidenceCount(count);
                suggestion.setConfidence(0.2d);
                suggestion.setReason("Unresolved brand observed in product data; review before adding as synonym.");
                suggestions.add(suggestion);
            }
        });
        return suggestions.stream()
                .sorted(Comparator.comparingLong(BrandSuggestion::getEvidenceCount).reversed())
                .toList();
    }

    public boolean hasLogo(String upperCase) {
        return false;
    }

    public void setBrandsAlias(Map<String, String> brandsAlias) {
        this.brandsAlias = brandsAlias;
    }

    public InputStream getLogo(String upperCase) {
        return null;
    }

    public Map<String, Long> getMissCounter() {
        return missCounter;
    }

    /**
     * @return a copy of the evidence by canonical name: the sources of the referential in service, then those added by
     *         {@link #addSourceEvidence}, attached to the brand their raw name resolves to in that referential
     */
    public Map<String, List<BrandSourceEvidence>> getEvidenceByCanonicalName() {
        BrandIndex current = index;
        Map<String, List<BrandSourceEvidence>> evidence = new HashMap<>();
        current.evidenceByCanonicalName()
                .forEach((canonical, sources) -> evidence.put(canonical, new ArrayList<>(sources)));
        for (BrandSourceEvidence added : addedEvidence) {
            String name = lookupName(added.getRawName(), brandsAlias);
            evidence.computeIfAbsent(current.canonicalByIndexedName().getOrDefault(name, name),
                    ignored -> new ArrayList<>()).add(added);
        }
        return evidence;
    }

    public BrandReferential getReferential() {
        return index.referential();
    }

    /**
     * @param companyId the company identifier
     * @return the enriched company, if present in the referential
     */
    public Optional<Company> getCompany(String companyId) {
        if (StringUtils.isBlank(companyId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(index.companiesById().get(companyId));
    }

    /**
     * Returns the manufacturing sites relevant to a product category for the
     * real manufacturer of the given brand in that category (see
     * {@link #manufacturer(String, String)}).
     *
     * @param brandName raw brand text
     * @param verticalId open4goods vertical id (may be {@code null} for all categories)
     * @return matching manufacturing sites, never {@code null}
     */
    public List<ManufacturingSite> manufacturingSites(String brandName, String verticalId) {
        return manufacturer(brandName, verticalId)
                .map(resolution -> resolution.manufacturer().manufacturingFor(verticalId))
                .orElse(List.of());
    }

    /**
     * Manufacturing sites to display for a brand in one vertical, display only
     * (never part of the ImpactScore).
     *
     * <p>Sites are taken, in this order, from the first company that has at least
     * one displayable site applying to {@code verticalId}:
     * <ol>
     * <li>the real manufacturer of the brand in that vertical (see
     * {@link #manufacturer(String, String)});</li>
     * <li>its group ({@code parentCompanyId});</li>
     * </ol>
     * otherwise the list is empty (the page shows the manufacturing as unknown).
     *
     * <p>A site is displayable when it has at least one source with an
     * {@code url} and a {@code license} ({@link SourcedReference#isLicensed()}),
     * and a confidence other than {@code unknown}. Only its licensed sources are
     * kept. A {@code merchant_declared_country} site keeps its country but loses
     * its city, coordinates and operator, a precision the merchant never gave.
     * Each discarded site is logged once per brand and vertical, with a warning.
     *
     * @param brandName raw brand text
     * @param verticalId open4goods vertical id (may be {@code null}, which only
     *        matches the brand-wide company and the sites without categories)
     * @return the displayable sites, copies of the referential ones, never {@code null}
     */
    public List<ManufacturingSite> displayedManufacturingSites(String brandName, String verticalId) {
        BrandIndex current = index;
        Brand brand = resolve(current, brandName, brandsAlias);
        Optional<ManufacturerResolution> resolution = manufacturer(current, brand, verticalId);
        if (resolution.isEmpty()) {
            return List.of();
        }
        String key = brand.getBrandName() + '\u0000' + StringUtils.defaultString(verticalId);
        return current.displayedSitesByBrandAndVertical().computeIfAbsent(key,
                ignored -> displayedSites(resolution.get(), verticalId));
    }

    private List<ManufacturingSite> displayedSites(ManufacturerResolution resolution, String verticalId) {
        List<ManufacturingSite> sites = displayableSites(resolution.manufacturer(), verticalId);
        if (sites.isEmpty() && resolution.group() != null) {
            sites = displayableSites(resolution.group(), verticalId);
        }
        return List.copyOf(sites);
    }

    private List<ManufacturingSite> displayableSites(Company company, String verticalId) {
        List<ManufacturingSite> displayable = new ArrayList<>();
        for (ManufacturingSite site : company.manufacturingFor(verticalId)) {
            List<SourcedReference> licensed = site.getSources().stream()
                    .filter(source -> source != null && source.isLicensed())
                    .toList();
            if (licensed.isEmpty()) {
                LOGGER.warn("Manufacturing site {} of company {} not displayed for vertical {}: no source with url and license",
                        describe(site), company.getId(), verticalId);
            } else if (site.getConfidence() == SiteConfidence.UNKNOWN) {
                LOGGER.warn("Manufacturing site {} of company {} not displayed for vertical {}: unknown confidence",
                        describe(site), company.getId(), verticalId);
            } else if (site.getConfidence() == SiteConfidence.MERCHANT_DECLARED_COUNTRY) {
                displayable.add(site.countryOnly(licensed));
            } else {
                displayable.add(site.withSources(licensed));
            }
        }
        return displayable;
    }

    private static String describe(ManufacturingSite site) {
        return StringUtils.isBlank(site.getCity()) ? site.getCountry() : site.getCountry() + " (" + site.getCity() + ")";
    }

    /**
     * Resolves the real manufacturer of a brand for one vertical, and its group.
     *
     * <p>Resolution order:
     * <ol>
     * <li>the first {@code manufacturers} entry of the brand whose
     * {@code categories} contains {@code verticalId};</li>
     * <li>otherwise the brand-wide company from {@code company-id} (or, when the
     * referential only gives {@code companyName}, a company with a {@code null}
     * id).</li>
     * </ol>
     * The group is the company referenced by the manufacturer's
     * {@code parentCompanyId}, loaded with the referential.
     * An unknown {@code company-id} or {@code parentCompanyId} never throws: the
     * company is then only known by its id.
     *
     * @param brandName raw brand text, resolved through {@link #resolve(String)}
     * @param verticalId open4goods vertical id (may be {@code null}, which only
     *        matches the brand-wide company)
     * @return the manufacturer and group, or empty when the brand is unknown or
     *         has no company
     */
    public Optional<ManufacturerResolution> manufacturer(String brandName, String verticalId) {
        BrandIndex current = index;
        return manufacturer(current, resolve(current, brandName, brandsAlias), verticalId);
    }

    private static Optional<ManufacturerResolution> manufacturer(BrandIndex current, Brand brand, String verticalId) {
        List<CategoryManufacturer> scoped = current.manufacturersByCanonicalName()
                .getOrDefault(brand.getBrandName(), List.of());
        for (CategoryManufacturer candidate : scoped) {
            if (candidate.declaration().appliesTo(verticalId)) {
                return Optional.of(new ManufacturerResolution(candidate.company(),
                        current.groupOf(candidate.company()), true, candidate.declaration().getSources()));
            }
        }
        Company company = brand.getCompany();
        if (company == null) {
            return Optional.empty();
        }
        return Optional.of(new ManufacturerResolution(company, current.groupOf(company), false, List.of()));
    }

    /**
     * Baromètre SAV notes of a commercial brand, per edition and family, as
     * published (the api reads the reliability note for {@code BRAND_RELIABILITY}). Ratings whose
     * edition or family is not declared in {@code serviceBarometerEditions} are
     * kept: they only lack a vertical. No product is routed here.
     *
     * @param brandName raw brand text, resolved through {@link #resolve(String)}
     * @return the notes of the brand, empty when it has none or is unknown
     */
    public List<ServiceBarometerRating> serviceBarometer(String brandName) {
        BrandIndex current = index;
        return current.serviceBarometerByCanonicalName()
                .getOrDefault(resolve(current, brandName, brandsAlias).getBrandName(), List.of());
    }

    /**
     * Press articles about a commercial brand, validated by a human: those of
     * the {@code news} array of its company ({@code company-id}) whose
     * {@code brand} resolves to the same reviewed brand. Display only: an
     * article is never a controversy and never enters the ImpactScore nor
     * {@code BRAND_RELIABILITY}. No date window nor limit is applied here.
     *
     * @param brandName raw brand text, resolved through {@link #resolve(String)}
     * @return the articles in file order, empty when the brand has none or is
     *         unknown
     */
    public List<BrandNews> news(String brandName) {
        BrandIndex current = index;
        Brand brand = resolve(current, brandName, brandsAlias);
        if (brand.getCompany() == null || !current.brandsByName().containsKey(brand.getBrandName())) {
            return List.of();
        }
        return brand.getCompany().getNews().stream()
                .filter(article -> reviewedCanonicalName(current, article.getBrand())
                        .filter(brand.getBrandName()::equals)
                        .isPresent())
                .toList();
    }

    /**
     * @param brandName raw brand text, resolved through {@link #resolve(String)}
     * @return true when the brand is listed in the {@code publisherBrands} of a
     *         Baromètre SAV edition: a brand of the distributor that publishes
     *         the barometer (e.g. Darty's Proline), on either side through the
     *         reviewed synonyms
     */
    public boolean isServiceBarometerPublisherBrand(String brandName) {
        String raw = sanitizeBrand(brandName);
        if (StringUtils.isBlank(raw)) {
            return false;
        }
        BrandIndex current = index;
        String canonical = resolve(current, brandName, brandsAlias).getBrandName();
        return current.referential().getServiceBarometerEditions().stream()
                .flatMap(edition -> edition.getPublisherBrands().stream())
                .anyMatch(publisher -> sanitizeBrand(publisher).equals(raw)
                        || reviewedCanonicalName(current, publisher).orElse(sanitizeBrand(publisher)).equals(canonical));
    }

    public Map<String, Company> getCompaniesById() {
        return Map.copyOf(index.companiesById());
    }

    private BrandReferential parseReferential(String mappingsStr) throws Exception {
        Map<String, Object> raw = serialisationService.fromJsonTypeRef(mappingsStr,
                new TypeReference<Map<String, Object>>() {
                });
        if (!raw.containsKey("brands")) {
            throw new IllegalArgumentException("Brand referential must use the v3 schema with a top-level brands array");
        }

        BrandReferential parsed = serialisationService.jsonMapper().readValue(mappingsStr, BrandReferential.class);
        if (parsed.getVersion() != SUPPORTED_VERSION) {
            throw new IllegalArgumentException("Unsupported brand referential version: " + parsed.getVersion()
                    + " (expected v" + SUPPORTED_VERSION + ")");
        }
        return parsed;
    }

    /**
     * Builds the index of a referential, with its companies and their groups, without touching the one in service.
     *
     * @param loaded        the referential
     * @param companySource reads the companies
     * @param previous      the index in service, whose companies replace those that cannot be read; {@code null} at startup
     */
    private BrandIndex buildIndex(BrandReferential loaded, CompanySource companySource, BrandIndex previous) {
        BrandIndex built = new BrandIndex(loaded);
        CompanyReader companies = new CompanyReader(companySource, previous);

        for (BrandReferentialEntry entry : loaded.getBrands()) {
            String canonical = sanitizeBrand(StringUtils.defaultIfBlank(entry.getCanonicalName(), entry.getNormalizedName()));
            if (StringUtils.isBlank(canonical)) {
                continue;
            }
            entry.setNormalizedName(sanitizeBrand(StringUtils.defaultIfBlank(entry.getNormalizedName(), canonical)));

            Brand brand = new Brand(canonical);
            brand.setCompanyName(entry.getCompanyName());
            brand.setOfficialDomains(entry.getOfficialDomains());

            if (entry.getCompanyId() != null && !entry.getCompanyId().isBlank()) {
                Company company = companies.read(entry.getCompanyId())
                        .orElseGet(() -> new Company(entry.getCompanyId(), entry.getCompanyName()));
                brand.setCompany(company);
                built.companiesById().put(company.getId(), company);
            } else if (entry.getCompanyName() != null && !entry.getCompanyName().isBlank()) {
                Company basicCompany = new Company(null, entry.getCompanyName());
                brand.setCompany(basicCompany);
            }

            indexManufacturers(built, companies, canonical, entry);
            indexServiceBarometer(built, canonical, entry);
            built.brandsByName().put(canonical, brand);
            indexName(built, canonical, canonical);
            indexName(built, entry.getCanonicalName(), canonical);
            indexName(built, entry.getNormalizedName(), canonical);
            entry.getSynonyms().forEach(synonym -> indexName(built, synonym, canonical));
            if (!entry.getSources().isEmpty()) {
                built.evidenceByCanonicalName().put(canonical, entry.getSources());
            }
        }
        for (Company company : built.companiesById().values()) {
            String groupId = company.getParentCompanyId();
            if (StringUtils.isNotBlank(groupId) && !built.companiesById().containsKey(groupId)) {
                built.groupsById().computeIfAbsent(groupId, companies::readOrIdOnly);
            }
        }
        LOGGER.info("Loaded {} reviewed brand mappings and {} suggestions",
                built.brandsByName().size(), loaded.getSuggestions().size());
        return built;
    }

    /**
     * Loads the companies of the category-scoped {@code manufacturers} entries.
     * Entries without a {@code company-id} or a category are skipped.
     */
    private void indexManufacturers(BrandIndex built, CompanyReader companies, String canonical,
            BrandReferentialEntry entry) {
        List<CategoryManufacturer> scoped = new ArrayList<>();
        for (BrandManufacturer declaration : entry.getManufacturers()) {
            if (declaration == null || StringUtils.isBlank(declaration.getCompanyId())
                    || declaration.getCategories().isEmpty()) {
                LOGGER.warn("Ignoring incomplete manufacturers entry for brand {}", canonical);
                continue;
            }
            scoped.add(new CategoryManufacturer(declaration, built.companiesById()
                    .computeIfAbsent(declaration.getCompanyId(), companies::readOrIdOnly)));
        }
        if (!scoped.isEmpty()) {
            built.manufacturersByCanonicalName().put(canonical, List.copyOf(scoped));
        }
    }

    /**
     * Indexes the Baromètre SAV notes of a brand. A note of an edition or a
     * family that the referential does not declare is kept and logged: it
     * never prevents the brand from loading.
     */
    private void indexServiceBarometer(BrandIndex built, String canonical, BrandReferentialEntry entry) {
        if (entry.getServiceBarometer().isEmpty()) {
            return;
        }
        for (ServiceBarometerRating rating : entry.getServiceBarometer()) {
            Optional<ServiceBarometerEdition> edition = built.referential().serviceBarometerEdition(rating.getEdition());
            if (edition.isEmpty()) {
                LOGGER.warn("Baromètre SAV note of brand {} references unknown edition {}", canonical,
                        rating.getEdition());
            } else if (edition.get().family(rating.getFamily()).isEmpty()) {
                LOGGER.warn("Baromètre SAV note of brand {} references unknown family {} of edition {}", canonical,
                        rating.getFamily(), rating.getEdition());
            }
        }
        built.serviceBarometerByCanonicalName().put(canonical, List.copyOf(entry.getServiceBarometer()));
    }

    private void indexName(BrandIndex built, String name, String canonicalName) {
        String normalized = sanitizeBrand(name);
        if (StringUtils.isNotBlank(normalized)) {
            built.canonicalByIndexedName().put(normalized, canonicalName);
        }
    }

    private String resolveLegacyAlias(String rawInput, String normalizedInput, Map<String, String> legacyAliases) {
        if (legacyAliases == null || legacyAliases.isEmpty()) {
            return null;
        }
        Map<String, String> normalizedAliases = normalizeAliasMap(legacyAliases);
        String rawAlias = rawInput == null ? null : legacyAliases.get(rawInput);
        return StringUtils.defaultIfBlank(rawAlias, normalizedAliases.get(normalizedInput));
    }

    private Map<String, String> normalizeAliasMap(Map<String, String> aliases) {
        Map<String, String> normalized = new LinkedHashMap<>();
        aliases.forEach((key, value) -> normalized.put(sanitizeBrand(key), value));
        return normalized;
    }

    private boolean isNoisySuggestion(String normalizedName) {
        String normalized = sanitizeBrand(normalizedName);
        return SUGGESTION_STOP_WORDS.contains(normalized) || normalized.startsWith("FOR ");
    }

    public Map<String, Brand> getBrandsByName() {
        return Map.copyOf(index.brandsByName());
    }

    /**
     * A {@code manufacturers} entry with its loaded company.
     */
    private record CategoryManufacturer(BrandManufacturer declaration, Company company) {
    }

    /**
     * Reads the companies of one load of the referential, each file once.
     */
    private final class CompanyReader {

        private final CompanySource source;
        private final BrandIndex previous;
        private final Map<String, Optional<Company>> read = new HashMap<>();

        CompanyReader(CompanySource source, BrandIndex previous) {
            this.source = source;
            this.previous = previous;
        }

        /**
         * @return the company, that of the index in service when its file cannot be read, empty when there is none
         */
        Optional<Company> read(String companyId) {
            return read.computeIfAbsent(companyId, this::load);
        }

        Company readOrIdOnly(String companyId) {
            return read(companyId).orElseGet(() -> new Company(companyId, null));
        }

        private Optional<Company> load(String companyId) {
            try {
                return Optional.of(source.load(companyId, content -> parse(companyId, content)));
            } catch (Exception e) {
                Optional<Company> known = Optional.ofNullable(previous).map(current -> current.company(companyId));
                LOGGER.warn("Failed to load company details for: {}, {}", companyId,
                        known.isPresent() ? "keeping the previous ones" : "fallback to basic company details");
                return known;
            }
        }

        private Company parse(String companyId, String content) {
            Company company = serialisationService.jsonMapper().readValue(content, Company.class);
            if (company == null) {
                throw new IllegalArgumentException("Empty company file");
            }
            if (StringUtils.isBlank(company.getId())) {
                company.setId(companyId);
            }
            return company;
        }
    }

    /**
     * Reads the referential, at startup or in a reload. The cached copy of the file, if any, is replaced once
     * {@code reader} returns: the whole index is built by then.
     */
    @FunctionalInterface
    private interface ReferentialSource {

        BrandIndex load(ContentReader<BrandIndex> reader) throws Exception;
    }

    /** Reads a company; the cached copy of the file, if any, is replaced once {@code reader} returns. */
    @FunctionalInterface
    private interface CompanySource {

        Company load(String companyId, ContentReader<Company> reader) throws Exception;
    }

    /**
     * Everything read from one version of the referential. Filled by {@link #buildIndex} before it is published, then
     * only read, except {@code displayedSitesByBrandAndVertical}, a cache computed on demand from the rest.
     */
    private record BrandIndex(BrandReferential referential, Map<String, Brand> brandsByName,
            Map<String, String> canonicalByIndexedName, Map<String, List<BrandSourceEvidence>> evidenceByCanonicalName,
            Map<String, Company> companiesById, Map<String, Company> groupsById,
            Map<String, List<CategoryManufacturer>> manufacturersByCanonicalName,
            Map<String, List<ServiceBarometerRating>> serviceBarometerByCanonicalName,
            Map<String, List<ManufacturingSite>> displayedSitesByBrandAndVertical) {

        BrandIndex(BrandReferential referential) {
            this(referential, new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(),
                    new HashMap<>(), new HashMap<>(), new ConcurrentHashMap<>());
        }

        /** @return the reviewed brand of a normalized name or synonym, {@code null} when unknown */
        Brand brand(String normalizedName) {
            String canonical = canonicalByIndexedName.get(normalizedName);
            return canonical == null ? null : brandsByName.get(canonical);
        }

        /** @return the company of a brand or a group, {@code null} when unknown */
        Company company(String companyId) {
            Company company = companiesById.get(companyId);
            return company == null ? groupsById.get(companyId) : company;
        }

        Company groupOf(Company manufacturer) {
            String parentId = manufacturer.getParentCompanyId();
            return StringUtils.isBlank(parentId) ? null : company(parentId);
        }
    }
}
