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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.type.TypeReference;

/**
 * Service responsible for resolving brands and associating them with companies.
 */
public class BrandService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandService.class);
    private static final int SUPPORTED_VERSION = 3;
    private static final Set<String> SUGGESTION_STOP_WORDS = Set.of(
            "FOR SAMSUNG", "OEM", "NO BRAND", "SANS MARQUE", "WITHOUT BRAND", "UNBRANDED", "GENERIC");

    private final SerialisationService serialisationService;
    private final BrandReferentialLoader referentialLoader;
    private final CompanyLoader companyLoader;

    private final Map<String, Long> missCounter = new ConcurrentHashMap<>();
    private final Map<String, Brand> brandsByName = new ConcurrentHashMap<>();
    private final Map<String, String> canonicalByIndexedName = new ConcurrentHashMap<>();
    private final Map<String, List<BrandSourceEvidence>> evidenceByCanonicalName = new ConcurrentHashMap<>();
    private final Map<String, Company> companiesById = new ConcurrentHashMap<>();
    private final Map<String, List<CategoryManufacturer>> manufacturersByCanonicalName = new ConcurrentHashMap<>();
    private final Map<String, Company> groupsById = new ConcurrentHashMap<>();
    private final Map<String, List<ManufacturingSite>> displayedSitesByBrandAndVertical = new ConcurrentHashMap<>();
    private final Map<String, List<ServiceBarometerRating>> serviceBarometerByCanonicalName = new ConcurrentHashMap<>();
    private Map<String, String> brandsAlias = new HashMap<>();
    private BrandReferential referential = new BrandReferential();

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService)
            throws Exception {
        this(remoteFileCachingService, serialisationService, new BrandServiceProperties());
    }

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandServiceProperties properties) throws Exception {
        this(remoteFileCachingService, serialisationService,
                () -> loadCached(remoteFileCachingService, properties.getReferentialUrl(), properties.getRefreshInDays()),
                companyId -> loadCached(remoteFileCachingService, properties.companyUrl(companyId),
                        properties.getRefreshInDays()));
    }

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandReferentialLoader referentialLoader) throws Exception {
        this(remoteFileCachingService, serialisationService, referentialLoader,
                companyId -> { throw new UnsupportedOperationException("No company loader provided"); });
    }

    public BrandService(RemoteFileCachingService remoteFileCachingService, SerialisationService serialisationService,
            BrandReferentialLoader referentialLoader, CompanyLoader companyLoader) throws Exception {
        this.serialisationService = serialisationService;
        this.referentialLoader = referentialLoader;
        this.companyLoader = companyLoader;
        loadBrandMappings();
    }

    /**
     * Reads a remote resource through the on-disk cache so a transient remote
     * outage does not break startup.
     *
     * @param rfc the caching service
     * @param url the resource URL
     * @param refreshInDays cache freshness window
     * @return the resource content as a string
     */
    private static String loadCached(RemoteFileCachingService rfc, String url, int refreshInDays) throws Exception {
        File file = rfc.getResource(url, refreshInDays);
        return Files.readString(file.toPath());
    }

    /**
     * Loads the v3 remote referential. The in-memory index always resolves
     * canonical names and synonyms to the same {@link Brand} instance.
     */
    protected void loadBrandMappings() throws Exception {
        try {
            String mappingsStr = referentialLoader.load();
            BrandReferential loaded = parseReferential(mappingsStr);
            indexReferential(loaded);
        } catch (Exception e) {
            LOGGER.error("Error while loading brand mappings", e);
            throw e;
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
        String input = sanitizeBrand(brandName);
        if (StringUtils.isBlank(input)) {
            return new Brand("");
        }

        String alias = resolveLegacyAlias(brandName, input, legacyAliases);
        if (StringUtils.isNotBlank(alias)) {
            input = sanitizeBrand(alias);
        }

        String canonicalName = canonicalByIndexedName.get(input);
        Brand resolved = canonicalName == null ? null : brandsByName.get(canonicalName);
        if (resolved == null) {
            resolved = new Brand(input);
            incrementUnknown(input);
            LOGGER.debug("Brand not found in companies mapping: {}", resolved);
        } else {
            LOGGER.debug("Brand found in companies mapping: {}", resolved);
        }
        return resolved;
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
        String normalized = sanitizeBrand(brandName);
        if (StringUtils.isBlank(normalized)) {
            return Optional.empty();
        }
        return Optional.ofNullable(canonicalByIndexedName.get(normalized));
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
        Brand brand = resolve(rawName);
        String canonical = brand.getBrandName();
        if (StringUtils.isBlank(canonical)) {
            return;
        }
        evidenceByCanonicalName.computeIfAbsent(canonical, ignored -> new ArrayList<>())
                .add(new BrandSourceEvidence(source, sourceId, rawName, count));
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

    public Map<String, List<BrandSourceEvidence>> getEvidenceByCanonicalName() {
        return evidenceByCanonicalName;
    }

    public BrandReferential getReferential() {
        return referential;
    }

    /**
     * @param companyId the company identifier
     * @return the enriched company, if present in the referential
     */
    public Optional<Company> getCompany(String companyId) {
        if (StringUtils.isBlank(companyId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(companiesById.get(companyId));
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
        Optional<ManufacturerResolution> resolution = manufacturer(brandName, verticalId);
        if (resolution.isEmpty()) {
            return List.of();
        }
        String key = resolve(brandName).getBrandName() + '\u0000' + StringUtils.defaultString(verticalId);
        return displayedSitesByBrandAndVertical.computeIfAbsent(key,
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
     * {@code parentCompanyId}, loaded once through the {@link CompanyLoader}.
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
        Brand brand = resolve(brandName);
        List<CategoryManufacturer> scoped = manufacturersByCanonicalName.getOrDefault(brand.getBrandName(), List.of());
        for (CategoryManufacturer candidate : scoped) {
            if (candidate.declaration().appliesTo(verticalId)) {
                return Optional.of(new ManufacturerResolution(candidate.company(), groupOf(candidate.company()), true,
                        candidate.declaration().getSources()));
            }
        }
        Company company = brand.getCompany();
        if (company == null) {
            return Optional.empty();
        }
        return Optional.of(new ManufacturerResolution(company, groupOf(company), false, List.of()));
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
        return serviceBarometerByCanonicalName.getOrDefault(resolve(brandName).getBrandName(), List.of());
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
        Brand brand = resolve(brandName);
        if (brand.getCompany() == null || !brandsByName.containsKey(brand.getBrandName())) {
            return List.of();
        }
        return brand.getCompany().getNews().stream()
                .filter(article -> reviewedCanonicalName(article.getBrand())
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
        String canonical = resolve(brandName).getBrandName();
        return referential.getServiceBarometerEditions().stream()
                .flatMap(edition -> edition.getPublisherBrands().stream())
                .anyMatch(publisher -> sanitizeBrand(publisher).equals(raw)
                        || reviewedCanonicalName(publisher).orElse(sanitizeBrand(publisher)).equals(canonical));
    }

    public Map<String, Company> getCompaniesById() {
        return Map.copyOf(companiesById);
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

    private void indexReferential(BrandReferential loaded) {
        referential = loaded;
        brandsByName.clear();
        canonicalByIndexedName.clear();
        evidenceByCanonicalName.clear();
        companiesById.clear();
        manufacturersByCanonicalName.clear();
        groupsById.clear();
        displayedSitesByBrandAndVertical.clear();
        serviceBarometerByCanonicalName.clear();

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
                try {
                    brand.setCompany(readCompany(entry.getCompanyId()));
                } catch (Exception e) {
                    LOGGER.warn("Failed to load company details for: {}, fallback to basic company details", entry.getCompanyId());
                    Company fallbackCompany = new Company(entry.getCompanyId(), entry.getCompanyName());
                    brand.setCompany(fallbackCompany);
                }
                Company resolvedCompany = brand.getCompany();
                if (resolvedCompany != null) {
                    if (resolvedCompany.getId() == null || resolvedCompany.getId().isBlank()) {
                        resolvedCompany.setId(entry.getCompanyId());
                    }
                    companiesById.put(resolvedCompany.getId(), resolvedCompany);
                }
            } else if (entry.getCompanyName() != null && !entry.getCompanyName().isBlank()) {
                Company basicCompany = new Company(null, entry.getCompanyName());
                brand.setCompany(basicCompany);
            }

            indexManufacturers(canonical, entry);
            indexServiceBarometer(canonical, entry, loaded);
            brandsByName.put(canonical, brand);
            indexName(canonical, canonical);
            indexName(entry.getCanonicalName(), canonical);
            indexName(entry.getNormalizedName(), canonical);
            entry.getSynonyms().forEach(synonym -> indexName(synonym, canonical));
            if (!entry.getSources().isEmpty()) {
                evidenceByCanonicalName.put(canonical, new ArrayList<>(entry.getSources()));
            }
        }
        LOGGER.info("Loaded {} reviewed brand mappings and {} suggestions",
                brandsByName.size(), loaded.getSuggestions().size());
    }

    /**
     * Loads the companies of the category-scoped {@code manufacturers} entries.
     * Entries without a {@code company-id} or a category are skipped.
     */
    private void indexManufacturers(String canonical, BrandReferentialEntry entry) {
        List<CategoryManufacturer> scoped = new ArrayList<>();
        for (BrandManufacturer declaration : entry.getManufacturers()) {
            if (declaration == null || StringUtils.isBlank(declaration.getCompanyId())
                    || declaration.getCategories().isEmpty()) {
                LOGGER.warn("Ignoring incomplete manufacturers entry for brand {}", canonical);
                continue;
            }
            scoped.add(new CategoryManufacturer(declaration, loadManufacturer(declaration.getCompanyId())));
        }
        if (!scoped.isEmpty()) {
            manufacturersByCanonicalName.put(canonical, List.copyOf(scoped));
        }
    }

    /**
     * Indexes the Baromètre SAV notes of a brand. A note of an edition or a
     * family that the referential does not declare is kept and logged: it
     * never prevents the brand from loading.
     */
    private void indexServiceBarometer(String canonical, BrandReferentialEntry entry, BrandReferential loaded) {
        if (entry.getServiceBarometer().isEmpty()) {
            return;
        }
        for (ServiceBarometerRating rating : entry.getServiceBarometer()) {
            Optional<ServiceBarometerEdition> edition = loaded.serviceBarometerEdition(rating.getEdition());
            if (edition.isEmpty()) {
                LOGGER.warn("Baromètre SAV note of brand {} references unknown edition {}", canonical,
                        rating.getEdition());
            } else if (edition.get().family(rating.getFamily()).isEmpty()) {
                LOGGER.warn("Baromètre SAV note of brand {} references unknown family {} of edition {}", canonical,
                        rating.getFamily(), rating.getEdition());
            }
        }
        serviceBarometerByCanonicalName.put(canonical, List.copyOf(entry.getServiceBarometer()));
    }

    private Company loadManufacturer(String companyId) {
        Company known = companiesById.get(companyId);
        if (known != null) {
            return known;
        }
        Company company = loadCompanyOrIdOnly(companyId);
        companiesById.put(companyId, company);
        return company;
    }

    private Company groupOf(Company manufacturer) {
        String parentId = manufacturer.getParentCompanyId();
        if (StringUtils.isBlank(parentId)) {
            return null;
        }
        Company known = companiesById.get(parentId);
        if (known != null) {
            return known;
        }
        return groupsById.computeIfAbsent(parentId, this::loadCompanyOrIdOnly);
    }

    private Company loadCompanyOrIdOnly(String companyId) {
        try {
            Company company = readCompany(companyId);
            if (StringUtils.isBlank(company.getId())) {
                company.setId(companyId);
            }
            return company;
        } catch (Exception e) {
            LOGGER.warn("Failed to load company details for: {}, keeping its id only", companyId);
            return new Company(companyId, null);
        }
    }

    private Company readCompany(String companyId) throws Exception {
        String companyJson = companyLoader.loadCompany(companyId);
        return serialisationService.jsonMapper().readValue(companyJson, Company.class);
    }

    private void indexName(String name, String canonicalName) {
        String normalized = sanitizeBrand(name);
        if (StringUtils.isNotBlank(normalized)) {
            canonicalByIndexedName.put(normalized, canonicalName);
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
        return Map.copyOf(brandsByName);
    }

    /**
     * A {@code manufacturers} entry with its loaded company.
     */
    private record CategoryManufacturer(BrandManufacturer declaration, Company company) {
    }
}
