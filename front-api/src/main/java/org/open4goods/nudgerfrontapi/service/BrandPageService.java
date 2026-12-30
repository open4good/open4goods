package org.open4goods.nudgerfrontapi.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.model.BrandNews;
import org.open4goods.brand.model.Company;
import org.open4goods.brand.model.CompanyCommitment;
import org.open4goods.brand.model.ManufacturerResolution;
import org.open4goods.brand.model.ManufacturingSite;
import org.open4goods.brand.model.ProductRecall;
import org.open4goods.brand.model.ServiceBarometerEdition;
import org.open4goods.brand.model.ServiceBarometerFamily;
import org.open4goods.brand.model.ServiceBarometerRating;
import org.open4goods.brand.model.SiteConfidence;
import org.open4goods.brand.model.SiteType;
import org.open4goods.brand.model.SourcedReference;
import org.open4goods.brand.service.BrandRecallService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.dto.brand.BrandCommitmentDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandCompanyDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandManufacturingSiteDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandNewsDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandRankingDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandRankingEntryDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandRecallDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandServiceBarometerDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandSlugDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandSourceDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandTopProductDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandVerticalDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandVerticalScoreDto;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Brand pages (GOU-3433, lot 1, card D): builds the {@code /brands} responses from the brand score per vertical
 * ({@link BrandScoreService}) and the real manufacturer per vertical ({@link BrandService#manufacturer}). Since lot 2
 * (GOU-3732), the brand page also lists the public commitments of these manufacturers and groups and the product
 * recalls of the brand ({@link BrandRecallService}); both are information only and never enter a score. Since GOU-4000,
 * it also gives the brand's Fnac Darty Baromètre SAV notes ({@link BrandService#serviceBarometer(String)}), display
 * only as well. Since GOU-4412, each vertical gives the manufacturing sites of
 * {@link BrandService#displayedManufacturingSites(String, String)}, display only and without coordinates. Since
 * GOU-4438, each vertical gives the brand part of its ImpactScore ({@link ImpactScoreBrandSourceService}) while a
 * brand criterion is active there; the brand score stays the mean ImpactScore of the brand's rated products. Since
 * GOU-4474 (lot 4), the page gives the press articles about the brand validated by a human ({@link BrandService#news}),
 * display only as well.
 *
 * <p>Rules (document {@code cadrage-lot1} of GOU-3433):</p>
 * <ul>
 * <li>only enabled verticals are read;</li>
 * <li>a brand exists for these endpoints when it has at least one rated product in an enabled vertical; its name is
 * the canonical name given by {@link BrandService#resolve(String)} (the referential's when the brand is known);</li>
 * <li>{@link #brandSlugs} lists exactly the brands {@link #brand} serves, from the same {@link #servedBrands()}
 * (GOU-4660), and {@link #servedSlug(String)} gives the slug of a product's brand only when {@link #brand} serves it
 * (GOU-4661);</li>
 * <li>the slug is derived from that canonical name only ({@link #slug(String)}): it never depends on a
 * {@code company-id};</li>
 * <li>below {@link BrandScoreService#MIN_RATED_PRODUCTS} rated products, the score is {@code null} and only the number
 * of products is given;</li>
 * <li>commitments: those of the manufacturer and of the group ({@code parentCompanyId} of the manufacturer) of each
 * vertical of the page, each company once;</li>
 * <li>recalls: the {@link BrandsProperties#getMaxRecalls()} most recent, with their total; a failing recall source
 * gives an empty list, never an error;</li>
 * <li>Baromètre SAV: one entry per edition and family, most recent edition first, the three notes kept separately and
 * {@code null} when not published; no aggregated note and no link with the brand score;</li>
 * <li>manufacturing: the sites of the manufacturer for the vertical, otherwise of its group, each with its licensed
 * sources; an empty list means unknown. A site whose country is not an ISO 3166-1 alpha-2 code is dropped, never
 * guessed.</li>
 * <li>news: the articles of {@link BrandService#news(String)} that still pass {@link BrandNews#rejectionReason()} and
 * have an {@code https} URL, seen in the last {@link #NEWS_WINDOW_MONTHS} months, most recent first, at most
 * {@link #MAX_NEWS}; only title, URL, domain and collection date are served, never the review. Never a controversy,
 * never part of a score.</li>
 * </ul>
 */
@Service
public class BrandPageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandPageService.class);

    /** Most press articles served per brand (decision of Goulven of 18/12, GOU-3727). */
    public static final int MAX_NEWS = 5;

    /** Press articles older than this number of months, counted back from now on {@code seenAt}, are not served. */
    public static final int NEWS_WINDOW_MONTHS = 12;

    /** ISO 3166-1 alpha-2 country code, upper case. */
    private static final Pattern COUNTRY_CODE = Pattern.compile("[A-Z]{2}");

    /** Most recent edition first (publication date, then number, then id), then family. */
    private static final Comparator<BrandServiceBarometerDto> SERVICE_BAROMETER_ORDER = Comparator
            .comparing(BrandServiceBarometerDto::publishedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(BrandServiceBarometerDto::editionNumber, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(BrandServiceBarometerDto::edition, Comparator.reverseOrder())
            .thenComparing(BrandServiceBarometerDto::family);

    private final BrandScoreService brandScoreService;
    private final BrandService brandService;
    private final VerticalsConfigService verticalsConfigService;
    private final BrandRecallService brandRecallService;
    private final BrandsProperties properties;
    private final ImpactScoreBrandSourceService impactScoreBrandSourceService;
    private final BrandTopProductsService brandTopProductsService;
    private final Clock clock;

    /** Last {@link #servedBrands()}, reused while the cached brand scores it was built from are the same instances. */
    private volatile ServedBrands lastServedBrands;

    @Autowired
    public BrandPageService(BrandScoreService brandScoreService, BrandService brandService,
            VerticalsConfigService verticalsConfigService, BrandRecallService brandRecallService,
            BrandsProperties properties, ImpactScoreBrandSourceService impactScoreBrandSourceService,
            BrandTopProductsService brandTopProductsService) {
        this(brandScoreService, brandService, verticalsConfigService, brandRecallService, properties,
                impactScoreBrandSourceService, brandTopProductsService, Clock.systemUTC());
    }

    /**
     * @param brandScoreService             brand score per vertical
     * @param brandService                  the brand referential
     * @param verticalsConfigService        vertical configurations
     * @param brandRecallService            product recalls
     * @param properties                    brand pages settings
     * @param impactScoreBrandSourceService brand part of the ImpactScore per vertical
     * @param brandTopProductsService       best rated products of a brand per vertical
     * @param clock                         clock of the 12-month window of the press articles
     */
    public BrandPageService(BrandScoreService brandScoreService, BrandService brandService,
            VerticalsConfigService verticalsConfigService, BrandRecallService brandRecallService,
            BrandsProperties properties, ImpactScoreBrandSourceService impactScoreBrandSourceService,
            BrandTopProductsService brandTopProductsService, Clock clock) {
        this.clock = clock;
        this.brandScoreService = brandScoreService;
        this.brandService = brandService;
        this.verticalsConfigService = verticalsConfigService;
        this.brandRecallService = brandRecallService;
        this.properties = properties;
        this.impactScoreBrandSourceService = impactScoreBrandSourceService;
        this.brandTopProductsService = brandTopProductsService;
    }

    /**
     * Stable slug of a canonical brand name: accents removed, lower case, every run of characters other than
     * {@code a-z} and {@code 0-9} replaced by one hyphen, without leading or trailing hyphen
     * ({@code "CONTINENTAL EDISON"} gives {@code continental-edison}, {@code "HOTPOINT/ARISTON"} gives
     * {@code hotpoint-ariston}).
     *
     * @param canonicalName canonical brand name
     * @return the slug, empty for a blank name or a name without letter or digit
     */
    public static String slug(String canonicalName) {
        if (StringUtils.isBlank(canonicalName)) {
            return "";
        }
        String ascii = Normalizer.normalize(canonicalName, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    /**
     * Brands served by {@link #brand(String, Edition)}, for the sitemap and the links (GOU-4660): one entry per
     * slug, with the canonical name served for that slug. Same computation as the brand page ({@link #servedBrands()},
     * cached brand scores of the enabled verticals): a slug is listed if and only if its brand page answers.
     *
     * @param edition requested language (the list does not depend on it)
     * @return the served brands, sorted by slug; empty when no enabled vertical has a rated product
     */
    public List<BrandSlugDto> brandSlugs(Edition edition) {
        return servedBrands().namesBySlug().entrySet().stream()
                .map(entry -> new BrandSlugDto(entry.getKey(), entry.getValue().first()))
                .toList();
    }

    /**
     * Slug of the brand page of a product's brand (GOU-4661), for the link of the product page: the raw brand goes
     * through {@link BrandService#resolve(String)} as in {@link BrandScoreService}, so that {@code Samsung} and
     * {@code SAMSUNG} give the same slug. Same served brands as {@link #brand}, built from
     * {@link BrandScoreService#cachedScores(String)}: reads the cache only and never computes, so a product page never
     * runs nor waits for an aggregation; a vertical whose scores are not cached gives no slug (never a link to a 404).
     *
     * @param brandName raw brand of the product
     * @return the slug, only when {@link #brand} serves it; empty otherwise
     */
    public Optional<String> servedSlug(String brandName) {
        if (StringUtils.isBlank(brandName)) {
            return Optional.empty();
        }
        Brand brand = brandService.resolve(brandName);
        String slug = brand == null ? "" : slug(brand.getBrandName());
        if (slug.isEmpty()) {
            return Optional.empty();
        }
        return servedBrands(brandScoreService::cachedScores).namesBySlug().containsKey(slug) ? Optional.of(slug)
                : Optional.empty();
    }

    /**
     * Brand page of a slug.
     *
     * <p>The enabled verticals are read in their display order. When two canonical names give the same slug (never
     * seen in the referential), the first one in alphabetical order wins and the collision is logged.</p>
     *
     * <p>The requested slug is normalized by {@link #slug(String)} before the lookup, so the case, accents and
     * separators of the URL do not matter ({@code LG}, {@code Lg} and {@code lg} give the same page, GOU-4747); the
     * returned {@link BrandDto#slug()} is always the canonical slug, which the frontend redirects to.</p>
     *
     * @param requestedSlug  brand slug as requested, normalized by {@link #slug(String)}
     * @param edition language of the vertical names and paths
     * @return the brand and its verticals, empty when no brand with a rated product in an enabled vertical has this
     *         slug
     */
    public Optional<BrandDto> brand(String requestedSlug, Edition edition) {
        String slug = slug(requestedSlug);
        if (slug.isEmpty()) {
            return Optional.empty();
        }
        ServedBrands served = servedBrands();
        List<VerticalConfig> verticals = served.verticals();
        List<VerticalBrandScores> allScores = served.scores();
        TreeSet<String> names = served.namesBySlug().get(slug);
        if (names == null) {
            return Optional.empty();
        }
        if (names.size() > 1) {
            LOGGER.warn("Brand slug {} matches several canonical names {}: {} is served", slug, names, names.first());
        }
        String name = names.first();

        List<BrandVerticalDto> brandVerticals = new ArrayList<>();
        // Manufacturers and groups of the page's verticals, each company once, in the order they appear.
        LinkedHashMap<String, Company> companies = new LinkedHashMap<>();
        for (int i = 0; i < verticals.size(); i++) {
            VerticalBrandScores scores = allScores.get(i);
            if (scores == null) {
                continue;
            }
            VerticalConfig vertical = verticals.get(i);
            Optional<BrandScore> score = scores.brand(name);
            if (score.isEmpty()) {
                continue;
            }
            Optional<ManufacturerResolution> resolution = brandService.manufacturer(name, vertical.getId());
            resolution.ifPresent(r -> {
                addCompany(companies, r.manufacturer());
                addCompany(companies, r.group());
            });
            brandVerticals.add(verticalDto(vertical, scores, score.get(), resolution,
                    manufacturing(name, vertical.getId()),
                    brandTopProductsService.topProducts(vertical, name, score.get().brandValues(), edition), edition));
        }
        List<ProductRecall> recalls = recalls(name);
        int maxRecalls = Math.max(0, properties.getMaxRecalls());
        return Optional.of(new BrandDto(slug, name, List.copyOf(brandVerticals), commitments(companies.values()),
                recalls.stream().limit(maxRecalls).map(BrandPageService::recall).toList(), recalls.size(),
                serviceBarometer(name), brandService.isServiceBarometerPublisherBrand(name), news(name)));
    }

    /**
     * Brands of the brand pages: the cached brand scores ({@link BrandScoreService#scores(String)}) of the enabled
     * verticals, and the canonical names of their brands by slug. The single source of {@link #brand},
     * {@link #brandSlugs} and {@link #servedSlug(String)}; a name whose slug is empty is never served.
     *
     * @return the enabled verticals in display order, their scores at the same index ({@code null} when a vertical has
     *         none), and the canonical names by slug, both sorted
     */
    private ServedBrands servedBrands() {
        return servedBrands(brandScoreService::scores);
    }

    /**
     * Brands of the brand pages from the given scores of the enabled verticals. The last result is reused while the
     * enabled verticals and their scores are the same instances, so that a product page only reads the score cache.
     *
     * @param scoresOf scores of a vertical: {@link BrandScoreService#scores(String)}, or
     *                 {@link BrandScoreService#cachedScores(String)} for the product page
     * @return see {@link #servedBrands()}
     */
    private ServedBrands servedBrands(Function<String, Optional<VerticalBrandScores>> scoresOf) {
        List<VerticalConfig> verticals = verticalsConfigService.getConfigsWithoutDefault(true);
        List<VerticalBrandScores> allScores = new ArrayList<>(verticals.size());
        for (VerticalConfig vertical : verticals) {
            allScores.add(scoresOf.apply(vertical.getId()).orElse(null));
        }
        ServedBrands last = lastServedBrands;
        if (last != null && sameInstances(last.verticals(), verticals) && sameInstances(last.scores(), allScores)) {
            return last;
        }
        TreeMap<String, TreeSet<String>> namesBySlug = new TreeMap<>();
        for (VerticalBrandScores scores : allScores) {
            if (scores == null) {
                continue;
            }
            for (BrandScore score : scores.brands()) {
                String slug = slug(score.brandName());
                if (!slug.isEmpty()) {
                    namesBySlug.computeIfAbsent(slug, key -> new TreeSet<>()).add(score.brandName());
                }
            }
        }
        ServedBrands served = new ServedBrands(verticals, allScores, namesBySlug);
        lastServedBrands = served;
        return served;
    }

    /**
     * @param a first list
     * @param b second list
     * @return true when both lists hold the same instances in the same order
     */
    private static boolean sameInstances(List<?> a, List<?> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * @param verticals   enabled verticals, in display order
     * @param scores      brand scores of each vertical, at the same index; {@code null} when it has none
     * @param namesBySlug canonical names of the brands with a rated product, by slug
     */
    private record ServedBrands(List<VerticalConfig> verticals, List<VerticalBrandScores> scores,
            TreeMap<String, TreeSet<String>> namesBySlug) {
    }

    /**
     * Press articles of a brand page. {@link BrandService#news(String)} already keeps the validated articles only;
     * the rules are checked again here, with the {@code https} URL, so that no article without a complete review
     * is ever served.
     *
     * @param name canonical brand name
     * @return the articles seen in the last {@link #NEWS_WINDOW_MONTHS} months (and not after now), most recent first,
     *         at most {@link #MAX_NEWS}; empty when none
     */
    private List<BrandNewsDto> news(String name) {
        Instant now = clock.instant();
        Instant since = now.atZone(ZoneOffset.UTC).minusMonths(NEWS_WINDOW_MONTHS).toInstant();
        List<BrandNewsDto> news = new ArrayList<>();
        for (BrandNews article : brandService.news(name)) {
            if (article == null) {
                continue;
            }
            Optional<String> reason = article.rejectionReason();
            if (reason.isPresent()) {
                LOGGER.warn("Press article {} of brand {} not served: {}",
                        StringUtils.abbreviate(StringUtils.normalizeSpace(article.getUrl()), 200), name, reason.get());
                continue;
            }
            if (!isHttpsUrl(article.getUrl())) {
                LOGGER.warn("Press article of brand {} not served: url is not https", name);
                continue;
            }
            Instant seenAt = article.seenAtInstant().orElse(null);
            if (seenAt == null || seenAt.isBefore(since) || seenAt.isAfter(now)) {
                continue;
            }
            news.add(new BrandNewsDto(article.getTitle(), article.getUrl(), article.getDomain(), seenAt));
        }
        return news.stream()
                .sorted(Comparator.comparing(BrandNewsDto::seenAt).reversed())
                .limit(MAX_NEWS)
                .toList();
    }

    /**
     * @param url candidate URL
     * @return true for an absolute {@code https} URL with a host
     */
    private static boolean isHttpsUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && StringUtils.isNotBlank(uri.getHost());
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * Baromètre SAV notes of a brand, with the edition and the verticals of their family when the referential
     * describes them. The referential already drops the entries without edition, family or URL and the notes out of
     * bounds.
     *
     * @param name canonical brand name
     * @return the notes, most recent edition first then by family; empty when the brand has none
     */
    private List<BrandServiceBarometerDto> serviceBarometer(String name) {
        List<BrandServiceBarometerDto> notes = new ArrayList<>();
        for (ServiceBarometerRating rating : brandService.serviceBarometer(name)) {
            if (rating == null || !rating.isUsable()) {
                continue;
            }
            Optional<ServiceBarometerEdition> edition = brandService.getReferential()
                    .serviceBarometerEdition(rating.getEdition());
            List<String> verticalIds = edition.flatMap(e -> e.family(rating.getFamily()))
                    .map(ServiceBarometerFamily::getVerticalIds).orElse(List.of())
                    .stream().filter(StringUtils::isNotBlank).map(String::trim).toList();
            notes.add(new BrandServiceBarometerDto(
                    rating.getEdition().trim(),
                    edition.map(ServiceBarometerEdition::getNumber).orElse(null),
                    edition.map(e -> isoDate(e.getPublishedAt())).orElse(null),
                    rating.getFamily().trim(),
                    verticalIds,
                    rating.getReliability(),
                    rating.getRepairability(),
                    rating.getDurability(),
                    rating.getUrl().trim(),
                    isoDate(rating.getRetrievedAt())));
        }
        notes.sort(SERVICE_BAROMETER_ORDER);
        return List.copyOf(notes);
    }

    /**
     * Ranking of the brands of a vertical.
     *
     * @param verticalId     vertical identifier
     * @param edition language of the vertical name and path
     * @return the brands holding a score by rank, empty when the vertical is unknown or disabled
     */
    public Optional<BrandRankingDto> ranking(String verticalId, Edition edition) {
        VerticalConfig vertical = StringUtils.isBlank(verticalId) ? null
                : verticalsConfigService.getConfigById(verticalId);
        if (vertical == null || !vertical.isEnabled()) {
            return Optional.empty();
        }
        return brandScoreService.scores(vertical.getId()).map(scores -> new BrandRankingDto(
                vertical.getId(),
                verticalName(vertical, edition),
                ProductCanonicalUrl.verticalHomeUrl(vertical, edition),
                scores.ratedProductCount(),
                scores.verticalAverage(),
                BrandScoreService.MIN_RATED_PRODUCTS,
                scores.brands().stream()
                        .filter(score -> score.rank() != null)
                        .map(score -> new BrandRankingEntryDto(slug(score.brandName()), score.brandName(),
                                score.average(), score.productCount(), score.rank()))
                        .toList()));
    }

    /**
     * Vertical entry of a brand page.
     *
     * @param vertical       vertical configuration
     * @param scores         brand scores of the vertical
     * @param score          the brand's entry in these scores
     * @param resolution     manufacturer and group of the brand for this vertical
     * @param manufacturing  manufacturing sites to display for this vertical
     * @param topProducts    best rated products of the brand to link in this vertical
     * @param edition language of the vertical name and path
     * @return the vertical entry
     */
    private BrandVerticalDto verticalDto(VerticalConfig vertical, VerticalBrandScores scores, BrandScore score,
            Optional<ManufacturerResolution> resolution, List<BrandManufacturingSiteDto> manufacturing,
            List<BrandTopProductDto> topProducts, Edition edition) {
        BrandVerticalScoreDto scoreDto = score.rank() == null || score.average() == null ? null
                : new BrandVerticalScoreDto(score.average(), score.productCount(), score.rank(),
                        scores.rankedBrandCount());
        return new BrandVerticalDto(
                vertical.getId(),
                verticalName(vertical, edition),
                ProductCanonicalUrl.verticalHomeUrl(vertical, edition),
                resolution.map(r -> company(r.manufacturer())).orElse(null),
                resolution.map(r -> company(r.group())).orElse(null),
                score.productCount(),
                score.brandValues(),
                scoreDto,
                scores.verticalAverage(),
                BrandScoreService.MIN_RATED_PRODUCTS,
                manufacturing,
                impactScoreBrandSourceService.sources(vertical),
                topProducts == null ? List.of() : topProducts);
    }

    /**
     * Manufacturing sites of a brand in a vertical. {@link BrandService#displayedManufacturingSites(String, String)}
     * already keeps only the sites with a licensed source and a known confidence, and strips the city and operator of
     * a {@code merchant_declared_country} site; the coordinates are never given.
     *
     * @param name       canonical brand name
     * @param verticalId vertical identifier
     * @return the sites in the referential's order, empty when none is known
     */
    private List<BrandManufacturingSiteDto> manufacturing(String name, String verticalId) {
        List<BrandManufacturingSiteDto> sites = new ArrayList<>();
        for (ManufacturingSite site : brandService.displayedManufacturingSites(name, verticalId)) {
            String country = StringUtils.upperCase(StringUtils.trimToNull(site.getCountry()), Locale.ROOT);
            if (country == null || !COUNTRY_CODE.matcher(country).matches()) {
                LOGGER.warn("Manufacturing site of brand {} in vertical {} not served: invalid country {}", name,
                        verticalId, site.getCountry());
                continue;
            }
            if (site.getConfidence() == null || site.getConfidence() == SiteConfidence.UNKNOWN) {
                LOGGER.warn("Manufacturing site {} of brand {} in vertical {} not served: unknown confidence", country,
                        name, verticalId);
                continue;
            }
            sites.add(new BrandManufacturingSiteDto(
                    country,
                    StringUtils.trimToNull(site.getCity()),
                    (site.getType() == null ? SiteType.UNKNOWN : site.getType()).jsonValue(),
                    site.getConfidence().jsonValue(),
                    StringUtils.trimToNull(site.getOperator()),
                    site.getSources().stream().map(BrandPageService::source).toList()));
        }
        return List.copyOf(sites);
    }

    /**
     * @param source licensed source of the referential (url and license set)
     * @return its DTO
     */
    private static BrandSourceDto source(SourcedReference source) {
        return new BrandSourceDto(
                StringUtils.trimToNull(source.getLabel()),
                source.getUrl().trim(),
                source.getLicense().trim(),
                StringUtils.trimToNull(source.getLicenseUrl()),
                isoDate(source.getRetrievedAt()));
    }

    /**
     * Adds a company to the companies of a brand page, once: by id, or by name when it has no id.
     *
     * @param companies companies already found, by key
     * @param company   company of the referential, may be {@code null}
     */
    private static void addCompany(LinkedHashMap<String, Company> companies, Company company) {
        if (company == null) {
            return;
        }
        String key = StringUtils.isNotBlank(company.getId()) ? "id:" + company.getId().trim()
                : StringUtils.isNotBlank(company.getName()) ? "name:" + company.getName().trim() : null;
        if (key != null) {
            companies.putIfAbsent(key, company);
        }
    }

    /**
     * Commitments of the companies of a brand page. The referential already drops the entries of unknown type or
     * without URL; an entry repeated by a company is given once.
     *
     * @param companies companies of the page, in order
     * @return their commitments, company by company, in the referential's order
     */
    private static List<BrandCommitmentDto> commitments(Iterable<Company> companies) {
        LinkedHashSet<BrandCommitmentDto> commitments = new LinkedHashSet<>();
        for (Company company : companies) {
            if (company.getCommitments() == null) {
                continue;
            }
            for (CompanyCommitment commitment : company.getCommitments()) {
                if (commitment == null || !commitment.isUsable()) {
                    continue;
                }
                commitments.add(new BrandCommitmentDto(
                        StringUtils.trimToNull(company.getId()),
                        StringUtils.trimToNull(company.getName()),
                        commitment.getType().jsonValue(),
                        commitment.getValue(),
                        StringUtils.trimToNull(commitment.getDetail()),
                        commitment.getUrl().trim(),
                        isoDate(commitment.getRetrievedAt()),
                        isoDate(commitment.getValidUntil())));
            }
        }
        return List.copyOf(commitments);
    }

    /**
     * Recalls of a brand. {@link BrandRecallService} never throws by contract; any failure is still caught here so that
     * an unavailable recall source never turns the brand page into an error.
     *
     * @param name canonical brand name
     * @return the recalls, most recent first; empty when none is known or on failure
     */
    private List<ProductRecall> recalls(String name) {
        try {
            List<ProductRecall> recalls = brandRecallService.recallsForBrand(name);
            return recalls == null ? List.of() : recalls;
        } catch (RuntimeException e) {
            LOGGER.warn("Product recalls of brand {} unavailable, served without recalls: {}", name, e.toString());
            return List.of();
        }
    }

    /**
     * @param recall product recall of the brand
     * @return its DTO
     */
    private static BrandRecallDto recall(ProductRecall recall) {
        return new BrandRecallDto(
                recall.source() == null ? null : recall.source().name(),
                recall.reference(),
                recall.date(),
                recall.productLabel(),
                StringUtils.trimToNull(recall.productCategory()),
                StringUtils.trimToNull(recall.risk()),
                recall.url());
    }

    /**
     * @param value ISO date ({@code yyyy-MM-dd}) of the referential, may be {@code null}
     * @return the date, {@code null} when blank or invalid
     */
    private static LocalDate isoDate(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            LOGGER.warn("Invalid date {} in the brand referential, served as null", value);
            return null;
        }
    }

    /**
     * @param company company of the referential, may be {@code null}
     * @return its DTO, {@code null} for a missing company or a company without id and name
     */
    private static BrandCompanyDto company(Company company) {
        if (company == null || (StringUtils.isBlank(company.getId()) && StringUtils.isBlank(company.getName()))) {
            return null;
        }
        return new BrandCompanyDto(StringUtils.trimToNull(company.getId()), StringUtils.trimToNull(company.getName()));
    }

    /**
     * @param vertical       vertical configuration
     * @param edition edition of the site
     * @return the vertical home title in the edition, or {@code null}
     */
    private static String verticalName(VerticalConfig vertical, Edition edition) {
        ProductI18nElements i18n = edition.localise(vertical.getI18n());
        return i18n == null ? null : StringUtils.trimToNull(i18n.getVerticalHomeTitle());
    }
}
