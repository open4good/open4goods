package org.open4goods.nudgerfrontapi.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.model.Company;
import org.open4goods.brand.model.ManufacturerResolution;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.brand.BrandCompanyDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandRankingDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandRankingEntryDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandVerticalDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandVerticalScoreDto;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Brand pages (GOU-3433, lot 1, card D): builds the {@code /brands} responses from the brand score per vertical
 * ({@link BrandScoreService}) and the real manufacturer per vertical ({@link BrandService#manufacturer}).
 *
 * <p>Rules (document {@code cadrage-lot1} of GOU-3433):</p>
 * <ul>
 * <li>only enabled verticals are read;</li>
 * <li>a brand exists for these endpoints when it has at least one rated product in an enabled vertical; its name is
 * the canonical name given by {@link BrandService#resolve(String)} (the referential's when the brand is known);</li>
 * <li>the slug is derived from that canonical name only ({@link #slug(String)}): it never depends on a
 * {@code company-id};</li>
 * <li>below {@link BrandScoreService#MIN_RATED_PRODUCTS} rated products, the score is {@code null} and only the number
 * of products is given.</li>
 * </ul>
 */
@Service
public class BrandPageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandPageService.class);

    private final BrandScoreService brandScoreService;
    private final BrandService brandService;
    private final VerticalsConfigService verticalsConfigService;

    public BrandPageService(BrandScoreService brandScoreService, BrandService brandService,
            VerticalsConfigService verticalsConfigService) {
        this.brandScoreService = brandScoreService;
        this.brandService = brandService;
        this.verticalsConfigService = verticalsConfigService;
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
     * Brand page of a slug.
     *
     * <p>The enabled verticals are read in their display order. When two canonical names give the same slug (never
     * seen in the referential), the first one in alphabetical order wins and the collision is logged.</p>
     *
     * @param slug           brand slug, as given by {@link #slug(String)}
     * @param domainLanguage language of the vertical names and paths
     * @return the brand and its verticals, empty when no brand with a rated product in an enabled vertical has this
     *         slug
     */
    public Optional<BrandDto> brand(String slug, DomainLanguage domainLanguage) {
        if (StringUtils.isBlank(slug)) {
            return Optional.empty();
        }
        List<VerticalConfig> verticals = verticalsConfigService.getConfigsWithoutDefault(true);
        List<VerticalBrandScores> allScores = new ArrayList<>(verticals.size());
        TreeSet<String> names = new TreeSet<>();
        for (VerticalConfig vertical : verticals) {
            VerticalBrandScores scores = brandScoreService.scores(vertical.getId()).orElse(null);
            allScores.add(scores);
            if (scores != null) {
                scores.brands().stream().map(BrandScore::brandName).filter(name -> slug.equals(slug(name)))
                        .forEach(names::add);
            }
        }
        if (names.isEmpty()) {
            return Optional.empty();
        }
        if (names.size() > 1) {
            LOGGER.warn("Brand slug {} matches several canonical names {}: {} is served", slug, names, names.first());
        }
        String name = names.first();

        List<BrandVerticalDto> brandVerticals = new ArrayList<>();
        for (int i = 0; i < verticals.size(); i++) {
            VerticalBrandScores scores = allScores.get(i);
            if (scores == null) {
                continue;
            }
            VerticalConfig vertical = verticals.get(i);
            scores.brand(name).ifPresent(score -> brandVerticals.add(verticalDto(vertical, scores, score, name,
                    domainLanguage)));
        }
        return Optional.of(new BrandDto(slug, name, List.copyOf(brandVerticals)));
    }

    /**
     * Ranking of the brands of a vertical.
     *
     * @param verticalId     vertical identifier
     * @param domainLanguage language of the vertical name and path
     * @return the brands holding a score by rank, empty when the vertical is unknown or disabled
     */
    public Optional<BrandRankingDto> ranking(String verticalId, DomainLanguage domainLanguage) {
        VerticalConfig vertical = StringUtils.isBlank(verticalId) ? null
                : verticalsConfigService.getConfigById(verticalId);
        if (vertical == null || !vertical.isEnabled()) {
            return Optional.empty();
        }
        return brandScoreService.scores(vertical.getId()).map(scores -> new BrandRankingDto(
                vertical.getId(),
                verticalName(vertical, domainLanguage),
                ProductCanonicalUrl.verticalHomeUrl(vertical, domainLanguage),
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
     * @param name           canonical brand name
     * @param domainLanguage language of the vertical name and path
     * @return the vertical entry, with the manufacturer resolved for this vertical
     */
    private BrandVerticalDto verticalDto(VerticalConfig vertical, VerticalBrandScores scores, BrandScore score,
            String name, DomainLanguage domainLanguage) {
        Optional<ManufacturerResolution> resolution = brandService.manufacturer(name, vertical.getId());
        BrandVerticalScoreDto scoreDto = score.rank() == null || score.average() == null ? null
                : new BrandVerticalScoreDto(score.average(), score.productCount(), score.rank(),
                        scores.rankedBrandCount());
        return new BrandVerticalDto(
                vertical.getId(),
                verticalName(vertical, domainLanguage),
                ProductCanonicalUrl.verticalHomeUrl(vertical, domainLanguage),
                resolution.map(r -> company(r.manufacturer())).orElse(null),
                resolution.map(r -> company(r.group())).orElse(null),
                score.productCount(),
                score.brandValues(),
                scoreDto,
                scores.verticalAverage(),
                BrandScoreService.MIN_RATED_PRODUCTS);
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
     * @param domainLanguage requested language
     * @return the localised vertical home title, the {@code default} one otherwise, or {@code null}
     */
    private static String verticalName(VerticalConfig vertical, DomainLanguage domainLanguage) {
        if (vertical.getI18n() == null) {
            return null;
        }
        ProductI18nElements i18n = vertical.i18n(domainLanguage.name());
        return i18n == null ? null : StringUtils.trimToNull(i18n.getVerticalHomeTitle());
    }
}
