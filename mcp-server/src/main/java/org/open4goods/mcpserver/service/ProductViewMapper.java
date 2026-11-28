package org.open4goods.mcpserver.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.Offers;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Price;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.PriceHistory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.PriceTrend;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Score;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStatus;
import org.open4goods.mcpserver.dto.ToolResults.CriterionView;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;
import org.open4goods.mcpserver.dto.ToolResults.OfferView;
import org.open4goods.mcpserver.dto.ToolResults.PriceTrendView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.springframework.stereotype.Service;

/**
 * Maps front-api products to the views returned to agents.
 *
 * <p>The ImpactScore is {@code scores.ECOSCORE.value}, out of 20, as on the product page. A product
 * is {@link ImpactScoreView#rated() rated} only when it has that value and its V2 status is not
 * {@code NOT_RATED}; outside the covered categories it is never rated.</p>
 */
@Service
public class ProductViewMapper {

    /** Key of the ImpactScore in {@code scores.scores}. */
    public static final String IMPACT_SCORE_KEY = "ECOSCORE";

    /** Condition values of front-api offers. */
    public static final String NEW = "NEW";
    public static final String OCCASION = "OCCASION";

    private static final Set<String> NOT_CRITERIA = Set.of(IMPACT_SCORE_KEY, "DATA_QUALITY");
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private final LinkService linkService;

    /**
     * @param linkService public link builder
     */
    public ProductViewMapper(LinkService linkService) {
        this.linkService = linkService;
    }

    /**
     * @param product         front-api product
     * @param categoryCovered whether the product category is an enabled Nudger category
     * @param condition       {@link #NEW}, {@link #OCCASION} or {@code null} (best offer of any condition)
     * @param channel         MCP client channel for the offer link
     * @return the product line
     */
    public ProductSummary summary(Product product, boolean categoryCovered, String condition, String channel) {
        Offers offers = product.offers();
        Price best = offers == null ? null : switch (condition == null ? "" : condition) {
            case NEW -> offers.bestNewOffer();
            case OCCASION -> offers.bestOccasionOffer();
            default -> offers.bestPrice();
        };
        return new ProductSummary(
                product.gtin(),
                name(product),
                product.identity() == null ? null : product.identity().brand(),
                product.identity() == null ? null : product.identity().model(),
                product.base() == null ? null : product.base().vertical(),
                categoryCovered,
                impactScore(product, categoryCovered),
                offers == null ? null : offers.offersCount(),
                offers != null && Boolean.TRUE.equals(offers.hasOccasions()),
                offer(best, channel),
                linkService.productUrl(product.fullSlug()));
    }

    /**
     * @param product         front-api product
     * @param categoryCovered whether the product category is an enabled Nudger category
     * @return the ImpactScore view, never {@code null}
     */
    public ImpactScoreView impactScore(Product product, boolean categoryCovered) {
        if (!categoryCovered) {
            return new ImpactScoreView(false, null, null, null, null, null, "CATEGORY_NOT_COVERED", null);
        }
        ImpactScoreStatus status = product.scores() == null ? null : product.scores().impactScore();
        Double value = impactScoreValue(product);
        Integer methodology = status == null ? null : status.currentMethodologyVersion();
        if (status != null && "NOT_RATED".equals(status.status())) {
            return new ImpactScoreView(false, null, null, null, null, null,
                    status.notRatedReason() == null ? "NOT_SCORED" : status.notRatedReason(), methodology);
        }
        if (value == null) {
            return new ImpactScoreView(false, null, null, null, null, null, "NOT_SCORED", methodology);
        }
        boolean v2 = status != null && methodology != null && methodology >= 2;
        return new ImpactScoreView(true, round(value), v2 ? status.position() : null, v2 ? status.ratedCount() : null,
                v2 ? status.betterThanPercent() : null, v2 ? status.level() : null, null, methodology);
    }

    /**
     * @param product front-api product
     * @return the ImpactScore criteria scored out of 20, best first
     */
    public List<CriterionView> criteria(Product product) {
        if (product.scores() == null || product.scores().scores() == null) {
            return List.of();
        }
        List<CriterionView> criteria = new ArrayList<>();
        for (Map.Entry<String, Score> entry : product.scores().scores().entrySet()) {
            Score score = entry.getValue();
            if (NOT_CRITERIA.contains(entry.getKey()) || score == null || score.on20() == null) {
                continue;
            }
            criteria.add(new CriterionView(entry.getKey(), score.name(), round(score.on20())));
        }
        criteria.sort(Comparator.comparing(CriterionView::scoreOn20).reversed());
        return criteria;
    }

    /**
     * @param product   front-api product
     * @param condition {@link #NEW} or {@link #OCCASION}
     * @param limit     maximum offers
     * @param channel   MCP client channel
     * @return the cheapest offers of that condition, cheapest first
     */
    public List<OfferView> offers(Product product, String condition, int limit, String channel) {
        if (product.offers() == null || product.offers().offersByCondition() == null) {
            return List.of();
        }
        List<Price> prices = product.offers().offersByCondition().getOrDefault(condition, List.of());
        return prices.stream()
                .filter(Objects::nonNull)
                .filter(price -> price.price() != null)
                .sorted(Comparator.comparing(Price::price))
                .limit(limit)
                .map(price -> offer(price, channel))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * @param trend   trend of one condition
     * @param history history summary of the same condition
     * @return the price facts, {@code null} when front-api has none
     */
    public PriceTrendView prices(PriceTrend trend, PriceHistory history) {
        if (trend == null && history == null) {
            return null;
        }
        Double lowest = trend != null && trend.historicalLowestPrice() != null ? trend.historicalLowestPrice()
                : history != null && history.lowest() != null ? history.lowest().price() : null;
        LocalDate lowestDate = history != null && history.lowest() != null && history.lowest().timestamp() != null
                ? Instant.ofEpochMilli(history.lowest().timestamp()).atZone(PARIS).toLocalDate()
                : null;
        return new PriceTrendView(
                trend == null ? null : trend.actualPrice(),
                trend == null ? null : trendLabel(trend.trend()),
                trend == null ? null : round(trend.variation()),
                round(lowest),
                lowestDate,
                history == null ? null : round(history.average()),
                history == null || history.highest() == null ? null : history.highest().price());
    }

    /**
     * @param product front-api product
     * @return the display name used on the site
     */
    public String name(Product product) {
        if (product.names() != null && product.names().displayName() != null) {
            return product.names().displayName();
        }
        if (product.identity() != null && product.identity().bestName() != null) {
            return product.identity().bestName();
        }
        return product.base() == null ? null : product.base().bestName();
    }

    /**
     * @param product front-api product
     * @return the ImpactScore out of 20, clamped as on the site, or {@code null}
     */
    public static Double impactScoreValue(Product product) {
        if (product.scores() == null || product.scores().scores() == null) {
            return null;
        }
        Score score = product.scores().scores().get(IMPACT_SCORE_KEY);
        if (score == null || score.value() == null || !Double.isFinite(score.value())) {
            return null;
        }
        return Math.max(0, Math.min(score.value(), 20));
    }

    private OfferView offer(Price price, String channel) {
        if (price == null) {
            return null;
        }
        String link = linkService.offerLink(price.affiliationToken(), price.url(), channel);
        if (link == null) {
            return null;
        }
        return new OfferView(price.datasourceName(), conditionLabel(price.condition()), price.price(), link);
    }

    private static String conditionLabel(String condition) {
        return OCCASION.equals(condition) ? "occasion" : "neuf";
    }

    private static String trendLabel(String trend) {
        if (trend == null) {
            return null;
        }
        return switch (trend) {
            case "PRICE_DECREASE" -> "baisse";
            case "PRICE_INCREASE" -> "hausse";
            case "PRICE_STABLE" -> "stable";
            default -> null;
        };
    }

    static Double round(Double value) {
        return value == null ? null : Math.round(value * 10) / 10.0;
    }
}
