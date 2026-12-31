package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineEventDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductTimelineEventType;

class ProductTimelineServiceTest {

    private final ProductTimelineService service = new ProductTimelineService();

    @Test
    void mapTimelineReturnsNullWhenNoEvents() {
        Product product = new Product(1L);

        assertThat(service.mapTimeline(product, Market.FR, null)).isNull();
    }

    @Test
    void mapTimelineReturnsNullWhenProductIsNull() {
        assertThat(service.mapTimeline(null, Market.FR, null)).isNull();
    }

    @Test
    void mapTimelineIncludesPriceHistoryEvents() {
        Product product = new Product(2L);
        AggregatedPrices prices = new AggregatedPrices();
        prices.setNewPricehistory(List.of(
                new PriceHistory(1_700_000_000_000L, 499.0, null),
                new PriceHistory(1_701_000_000_000L, 450.0, null)));
        prices.setOccasionPricehistory(List.of(new PriceHistory(1_702_000_000_000L, 320.0, null)));
        product.setPrice(prices);

        ProductTimelineDto dto = service.mapTimeline(product, Market.FR, null);

        assertThat(dto).isNotNull();
        assertThat(dto.events())
                .extracting(ProductTimelineEventDto::type)
                .containsExactlyInAnyOrder(
                        ProductTimelineEventType.PRICE_FIRST_SEEN_NEW,
                        ProductTimelineEventType.PRICE_LAST_SEEN_NEW,
                        ProductTimelineEventType.PRICE_FIRST_SEEN_OCCASION,
                        ProductTimelineEventType.PRICE_LAST_SEEN_OCCASION);
        assertThat(dto.events())
                .isSortedAccordingTo(Comparator.comparing(ProductTimelineEventDto::timestamp));
        assertThat(dto.events())
                .filteredOn(event -> ProductTimelineEventType.PRICE_LAST_SEEN_NEW.equals(event.type()))
                .allSatisfy(event -> {
                    assertThat(event.condition()).isEqualTo(ProductCondition.NEW);
                    assertThat(event.price()).isEqualTo(450.0);
                });
    }

    @Test
    void lastSeenEventUsesTheRecordedLastOfferDateOnceOffersAreDropped() {
        Product product = new Product(6L);
        AggregatedPrices prices = new AggregatedPrices();
        long priceChanged = 1_793_508_857_451L;
        long lastOfferSeen = 1_793_683_753_986L;
        prices.setNewPricehistory(List.of(
                new PriceHistory(1_791_325_627_079L, 449.99, null),
                new PriceHistory(priceChanged, 849.99, null)));
        prices.getLastOfferSeen().put(ProductCondition.NEW, lastOfferSeen);
        product.setPrice(prices);

        ProductTimelineDto dto = service.mapTimeline(product, Market.FR, null);

        assertThat(dto.events())
                .filteredOn(event -> ProductTimelineEventType.PRICE_LAST_SEEN_NEW.equals(event.type()))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.timestamp()).isEqualTo(lastOfferSeen);
                    assertThat(event.price()).isEqualTo(849.99);
                });
    }

    @Test
    void mapTimelineIncludesEprelEvents() {
        Product product = new Product(3L);
        EprelProduct eprel = new EprelProduct();
        eprel.setOnMarketStartDateTs(1_600_000_000_000L);
        eprel.setOnMarketEndDateTs(1_700_000_000_000L);
        eprel.setFirstPublicationDateTs(1_650_000_000_000L);
        eprel.setPublishedOnDateTs(1_750_000_000_000L);
        eprel.setExportDateTs(1_760_000_000_000L);
        eprel.setImportedOn(1_770_000_000_000L);
        EprelProduct.Organisation organisation = new EprelProduct.Organisation();
        organisation.setCloseDate(1_780_000_000_000L);
        eprel.setOrganisation(organisation);
        product.setEprelDatas(eprel);

        ProductTimelineDto dto = service.mapTimeline(product, Market.FR, null);

        assertThat(dto).isNotNull();
        assertThat(dto.events())
                .extracting(ProductTimelineEventDto::type)
                .contains(
                        ProductTimelineEventType.EPREL_ON_MARKET_START,
                        ProductTimelineEventType.EPREL_ON_MARKET_END,
                        ProductTimelineEventType.EPREL_EXPORT,
                        ProductTimelineEventType.EPREL_ORGANISATION_CLOSED);
        assertThat(dto.events())
                .isSortedAccordingTo(Comparator.comparing(ProductTimelineEventDto::timestamp));
    }

    @Test
    void mapTimelineFallsBackToEpochSecondDatesWhenTimestampsMissing() {
        Product product = new Product(4L);
        EprelProduct eprel = new EprelProduct();
        eprel.setOnMarketStartDate(1_600_000_000L);
        product.setEprelDatas(eprel);

        ProductTimelineDto dto = service.mapTimeline(product, Market.FR, null);

        assertThat(dto).isNotNull();
        assertThat(dto.events())
                .hasSize(1)
                .first()
                .satisfies(event -> {
                    assertThat(event.type()).isEqualTo(ProductTimelineEventType.EPREL_ON_MARKET_START);
                    assertThat(event.timestamp()).isEqualTo(1_600_000_000_000L);
                });
    }

    @Test
    void mapTimelineAddsEprelSupportEventsBasedOnOnMarketEndDate() {
        Product product = new Product(5L);
        EprelProduct eprel = new EprelProduct();
        LocalDate onMarketEnd = LocalDate.of(2020, 1, 1);
        long baseTimestamp = onMarketEnd.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        eprel.setOnMarketEndDateTs(baseTimestamp);
        eprel.setCategorySpecificAttributes(Map.of(
                "minAvailabilitySparePartsYears", 7,
                "minAvailabilitySoftwareUpdatesYears", 8,
                "minGuaranteedSupportYears", 10));
        product.setEprelDatas(eprel);

        ProductTimelineDto dto = service.mapTimeline(product, Market.FR, null);

        assertThat(dto).isNotNull();
        assertThat(dto.events())
                .extracting(ProductTimelineEventDto::type)
                .contains(
                        ProductTimelineEventType.EPREL_SPARE_PARTS_END,
                        ProductTimelineEventType.EPREL_SOFTWARE_SUPPORT_END,
                        ProductTimelineEventType.EPREL_SUPPORT_END);
        assertThat(dto.events())
                .filteredOn(event -> event.type() == ProductTimelineEventType.EPREL_SPARE_PARTS_END)
                .first()
                .extracting(ProductTimelineEventDto::timestamp)
                .isEqualTo(onMarketEnd.plusYears(7).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
    }

    /** GOU-5757: a duration the vertical declares, but that the product did not keep, places no end on the timeline. */
    @ParameterizedTest(name = "{0}: declared {2}, kept {3} -> event {4}")
    @CsvSource({
            "MINGUARANTEEDSUPPORTYEARS, EPREL_SUPPORT_END, true, true, true",
            "MINGUARANTEEDSUPPORTYEARS, EPREL_SUPPORT_END, true, false, false",
            "MINGUARANTEEDSUPPORTYEARS, EPREL_SUPPORT_END, false, false, true",
            "MINAVAILABILITYSPAREPARTSYEARS, EPREL_SPARE_PARTS_END, true, true, true",
            "MINAVAILABILITYSPAREPARTSYEARS, EPREL_SPARE_PARTS_END, true, false, false",
            "MINAVAILABILITYSPAREPARTSYEARS, EPREL_SPARE_PARTS_END, false, false, true",
            "MINAVAILABILITYSOFTWAREUPDATESYEARS, EPREL_SOFTWARE_SUPPORT_END, true, true, true",
            "MINAVAILABILITYSOFTWAREUPDATESYEARS, EPREL_SOFTWARE_SUPPORT_END, true, false, false",
            "MINAVAILABILITYSOFTWAREUPDATESYEARS, EPREL_SOFTWARE_SUPPORT_END, false, false, true" })
    void supportEndFollowsTheAttributeKeptByTheProduct(String attributeKey, ProductTimelineEventType type,
            boolean declared, boolean kept, boolean expected) {
        Product product = new Product(7L);
        EprelProduct eprel = new EprelProduct();
        eprel.setOnMarketEndDateTs(LocalDate.of(2026, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        eprel.setCategorySpecificAttributes(Map.of(
                "minAvailabilitySparePartsYears", 15,
                "minAvailabilitySoftwareUpdatesYears", 15,
                "minGuaranteedSupportYears", 15));
        product.setEprelDatas(eprel);
        if (kept) {
            product.getAttributes().getIndexed().put(attributeKey, new IndexedAttribute());
        }
        AttributeConfig attribute = new AttributeConfig();
        attribute.setKey(attributeKey);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setAttributesConfig(new AttributesConfig(declared ? List.of(attribute) : List.of()));

        ProductTimelineDto dto = service.mapTimeline(product, Market.FR, vertical);

        // The two other durations are not declared: they always keep their event
        assertThat(dto.events())
                .extracting(ProductTimelineEventDto::type)
                .hasSize(expected ? 4 : 3)
                .contains(ProductTimelineEventType.EPREL_ON_MARKET_END);
        assertThat(dto.events().stream().anyMatch(event -> event.type() == type)).isEqualTo(expected);
    }
}
