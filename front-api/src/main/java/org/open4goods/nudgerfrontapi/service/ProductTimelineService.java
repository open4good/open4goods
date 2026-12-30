package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Map;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineEventDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineEventSource;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineEventType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Builds lifecycle timelines for {@link Product} instances by combining price history and
 * EPREL metadata.
 */
@Service
public class ProductTimelineService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductTimelineService.class);
    private static final long EPOCH_SECOND_THRESHOLD = 10_000_000_000L;
    private static final int FAR_FUTURE_YEARS = 10;

    /**
     * Map a domain product to its timeline representation.
     *
     * @param product source product
     * @param market  market of the edition: its offers and price history give the price events
     * @param vConfig vertical of the product, {@code null} without one: a support duration it declares as an attribute
     *                gives an event only when the product kept that attribute
     * @return populated timeline or {@code null} when no events are available
     */
    public ProductTimelineDto mapTimeline(Product product, Market market, VerticalConfig vConfig) {
        if (product == null) {
            return null;
        }
        List<ProductTimelineEventDto> events = new ArrayList<>();
        appendProductImportEvent(product, events);
        appendPriceHistoryEvents(product, market, events);
        appendEprelEvents(product, vConfig, events);
        if (events.isEmpty()) {
            return null;
        }
        events.sort(Comparator.comparing(ProductTimelineEventDto::timestamp));
        return new ProductTimelineDto(List.copyOf(events));
    }

    private void appendPriceHistoryEvents(Product product, Market market, List<ProductTimelineEventDto> events) {
        if (product.getPrice() == null) {
            return;
        }
        AggregatedPrices prices = product.getPrice().forMarket(market);
        addPriceEvent(prices, ProductTimelineEventType.PRICE_FIRST_SEEN_NEW, ProductCondition.NEW, true, events);
        addPriceEvent(prices, ProductTimelineEventType.PRICE_LAST_SEEN_NEW, ProductCondition.NEW, false, events);
        addPriceEvent(prices, ProductTimelineEventType.PRICE_FIRST_SEEN_OCCASION, ProductCondition.OCCASION, true, events);
        addPriceEvent(prices, ProductTimelineEventType.PRICE_LAST_SEEN_OCCASION, ProductCondition.OCCASION, false, events);
    }

    private void addPriceEvent(AggregatedPrices prices, ProductTimelineEventType type, ProductCondition condition,
            boolean earliest, List<ProductTimelineEventDto> events) {
        TimelinePriceCandidate candidate = earliest
                ? resolveEarliestCandidate(prices, condition)
                : resolveLatestCandidate(prices, condition);
        if (candidate == null || candidate.timestamp() == null) {
            return;
        }
        events.add(new ProductTimelineEventDto(candidate.timestamp(), type, ProductTimelineEventSource.PRICE_HISTORY, condition,
                candidate.price()));
    }

    private TimelinePriceCandidate resolveEarliestCandidate(AggregatedPrices prices, ProductCondition condition) {
        TimelinePriceCandidate fromHistory = earliestFromHistory(prices.getHistory(condition));
        if (fromHistory != null) {
            return fromHistory;
        }
        return earliestFromOffers(prices.sortedBucketOffers(condition));
    }

    private TimelinePriceCandidate resolveLatestCandidate(AggregatedPrices prices, ProductCondition condition) {
        TimelinePriceCandidate fromOffers = latestFromOffers(prices.sortedBucketOffers(condition));
        if (fromOffers != null) {
            return fromOffers;
        }
        TimelinePriceCandidate fromHistory = latestFromHistory(prices.getHistory(condition));
        // Offers already dropped: the history only records price changes, the api keeps when an offer was last
        // seen (GOU-1699).
        Long lastSeen = normaliseTimestamp(prices.lastOfferSeenInBucket(condition));
        if (fromHistory != null && lastSeen != null && lastSeen > fromHistory.timestamp()) {
            return new TimelinePriceCandidate(lastSeen, fromHistory.price());
        }
        return fromHistory;
    }

    private TimelinePriceCandidate earliestFromHistory(List<PriceHistory> history) {
        if (history == null || history.isEmpty()) {
            return null;
        }
        Optional<TimelinePriceCandidate> candidate = history.stream()
                .filter(Objects::nonNull)
                .map(entry -> buildCandidate(entry.getTimestamp(), entry.getPrice()))
                .filter(Objects::nonNull)
                .min(Comparator.comparing(TimelinePriceCandidate::timestamp));
        return candidate.orElse(null);
    }

    private TimelinePriceCandidate latestFromHistory(List<PriceHistory> history) {
        if (history == null || history.isEmpty()) {
            return null;
        }
        Optional<TimelinePriceCandidate> candidate = history.stream()
                .filter(Objects::nonNull)
                .map(entry -> buildCandidate(entry.getTimestamp(), entry.getPrice()))
                .filter(Objects::nonNull)
                .max(Comparator.comparing(TimelinePriceCandidate::timestamp));
        return candidate.orElse(null);
    }

    private TimelinePriceCandidate earliestFromOffers(List<AggregatedPrice> offers) {
        if (offers == null || offers.isEmpty()) {
            return null;
        }
        Optional<TimelinePriceCandidate> candidate = offers.stream()
                .filter(Objects::nonNull)
                .map(offer -> buildCandidate(offer.getTimeStamp(), offer.getPrice()))
                .filter(Objects::nonNull)
                .min(Comparator.comparing(TimelinePriceCandidate::timestamp));
        return candidate.orElse(null);
    }

    private TimelinePriceCandidate latestFromOffers(List<AggregatedPrice> offers) {
        if (offers == null || offers.isEmpty()) {
            return null;
        }
        Optional<TimelinePriceCandidate> candidate = offers.stream()
                .filter(Objects::nonNull)
                .map(offer -> buildCandidate(offer.getTimeStamp(), offer.getPrice()))
                .filter(Objects::nonNull)
                .max(Comparator.comparing(TimelinePriceCandidate::timestamp));
        return candidate.orElse(null);
    }

    private void appendEprelEvents(Product product, VerticalConfig vConfig, List<ProductTimelineEventDto> events) {
        EprelProduct eprel = product.getEprelDatas();
        if (eprel == null) {
            return;
        }
        addEprelEvent(events, ProductTimelineEventType.EPREL_ON_MARKET_START, eprel.getOnMarketStartDateTs(),
                eprel.getOnMarketStartDate());
        addEprelEvent(events, ProductTimelineEventType.EPREL_ON_MARKET_END, eprel.getOnMarketEndDateTs(),
                eprel.getOnMarketEndDate());
        addEprelEvent(events, ProductTimelineEventType.EPREL_ON_MARKET_FIRST_START, eprel.getOnMarketFirstStartDateTs(),
                eprel.getOnMarketFirstStartDate());
        addEprelEvent(events, ProductTimelineEventType.EPREL_EXPORT, eprel.getExportDateTs(), null);
        if (eprel.getOrganisation() != null) {
            addEprelEvent(events, ProductTimelineEventType.EPREL_ORGANISATION_CLOSED,
                    eprel.getOrganisation().getCloseDate(), null);
        }
        appendEprelSupportEvents(product, eprel, vConfig, events);
    }

    private void addEprelEvent(List<ProductTimelineEventDto> events, ProductTimelineEventType type, Long preferred,
            Long fallback) {
        Long timestamp = normaliseTimestamp(preferred != null ? preferred : fallback);
        if (timestamp == null) {
            return;
        }
        events.add(new ProductTimelineEventDto(timestamp, type, ProductTimelineEventSource.EPREL, null, null));
    }

    private void appendProductImportEvent(Product product, List<ProductTimelineEventDto> events) {
        Long creationDate = normaliseTimestamp(product.getCreationDate());
        if (creationDate == null) {
            return;
        }
        events.add(new ProductTimelineEventDto(creationDate, ProductTimelineEventType.EPREL_IMPORTED,
                ProductTimelineEventSource.PRICE_HISTORY, null, null));
    }

    private TimelinePriceCandidate buildCandidate(Long rawTimestamp, Double price) {
        Long timestamp = normaliseTimestamp(rawTimestamp);
        if (timestamp == null) {
            return null;
        }
        return new TimelinePriceCandidate(timestamp, price);
    }

    private Long normaliseTimestamp(Long timestamp) {
        if (timestamp == null || timestamp <= 0) {
            return null;
        }
        if (timestamp < 0) {
            LOGGER.debug("Ignoring negative timestamp {}", timestamp);
            return null;
        }
        if (timestamp < EPOCH_SECOND_THRESHOLD) {
            return timestamp * 1000;
        }
        return timestamp;
    }

    /**
     * Adds computed after-sales support events derived from EPREL duration attributes. A duration the ImpactScore
     * leaves out gives no event (GOU-5757): see {@link #isLeftOut(Product, VerticalConfig, String)}.
     *
     * @param product product the attributes are read from
     * @param eprel   EPREL payload to inspect
     * @param vConfig vertical of the product, may be {@code null}
     * @param events  event collector to enrich
     */
    private void appendEprelSupportEvents(Product product, EprelProduct eprel, VerticalConfig vConfig,
            List<ProductTimelineEventDto> events) {
        Long baseTimestamp = normaliseTimestamp(
                eprel.getOnMarketEndDateTs() != null ? eprel.getOnMarketEndDateTs() : eprel.getOnMarketEndDate());
        if (baseTimestamp == null) {
            return;
        }
        LocalDate baseDate = Instant.ofEpochMilli(baseTimestamp).atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate farFutureLimit = LocalDate.now(ZoneOffset.UTC).plusYears(FAR_FUTURE_YEARS);
        if (baseDate.isAfter(farFutureLimit)) {
            return;
        }
        Map<String, Object> attributes = eprel.getCategorySpecificAttributes();
        if (!isLeftOut(product, vConfig, "MINAVAILABILITYSPAREPARTSYEARS")) {
            addEprelSupportEvent(attributes, "minAvailabilitySparePartsYears", baseDate,
                    ProductTimelineEventType.EPREL_SPARE_PARTS_END, events);
        }
        if (!isLeftOut(product, vConfig, "MINAVAILABILITYSOFTWAREUPDATESYEARS")) {
            addEprelSupportEvent(attributes, "minAvailabilitySoftwareUpdatesYears", baseDate,
                    ProductTimelineEventType.EPREL_SOFTWARE_SUPPORT_END, events);
        }
        if (!isLeftOut(product, vConfig, "MINGUARANTEEDSUPPORTYEARS")) {
            addEprelSupportEvent(attributes, "minGuaranteedSupportYears", baseDate,
                    ProductTimelineEventType.EPREL_SUPPORT_END, events);
        }
    }

    /**
     * Whether the vertical declares an attribute the product did not keep: the aggregation left its value out, as
     * implausible for instance, so the timeline must not state it either.
     *
     * @param product      product to inspect
     * @param vConfig      vertical of the product, may be {@code null}
     * @param attributeKey key of the indexed attribute
     * @return {@code false} when the vertical does not declare the attribute
     */
    private boolean isLeftOut(Product product, VerticalConfig vConfig, String attributeKey) {
        return vConfig != null
                && vConfig.getAttributesConfig() != null
                && vConfig.getAttributesConfig().getAttributeConfigByKey(attributeKey) != null
                && !product.getAttributes().getIndexed().containsKey(attributeKey);
    }

    /**
     * Adds a single EPREL support event if the duration attribute is present.
     *
     * @param attributes   EPREL category-specific attributes
     * @param attributeKey attribute to look up
     * @param baseDate     on-market end date used as baseline
     * @param type         timeline event type
     * @param events       event collector to enrich
     */
    private void addEprelSupportEvent(Map<String, Object> attributes, String attributeKey, LocalDate baseDate,
            ProductTimelineEventType type, List<ProductTimelineEventDto> events) {
        Integer years = extractPositiveInt(attributes, attributeKey);
        if (years == null) {
            return;
        }
        LocalDate targetDate = baseDate.plusYears(years);
        long timestamp = targetDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        events.add(new ProductTimelineEventDto(timestamp, type, ProductTimelineEventSource.EPREL, null, null));
    }

    /**
     * Extracts a positive integer from EPREL attributes.
     *
     * @param attributes   EPREL category-specific attributes
     * @param attributeKey attribute to resolve
     * @return integer value or {@code null} when missing/invalid
     */
    private Integer extractPositiveInt(Map<String, Object> attributes, String attributeKey) {
        if (attributes == null || attributeKey == null) {
            return null;
        }
        Object rawValue = attributes.get(attributeKey);
        if (rawValue == null) {
            return null;
        }
        if (rawValue instanceof Number number) {
            int value = number.intValue();
            return value > 0 ? value : null;
        }
        if (rawValue instanceof String text) {
            try {
                int value = Integer.parseInt(text.trim());
                return value > 0 ? value : null;
            } catch (NumberFormatException ex) {
                LOGGER.debug("Unable to parse EPREL support years for {}: {}", attributeKey, text);
                return null;
            }
        }
        return null;
    }

    private record TimelinePriceCandidate(Long timestamp, Double price) {
    }
}
