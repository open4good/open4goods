package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Attributes;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Base;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Eprel;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStatus;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.IndexedAttribute;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Offers;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Price;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Score;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Scores;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;

/**
 * Rules of the product views that the fixtures of {@link EcoProductServiceTest} do not reach.
 */
class ProductViewMapperTest {

    private final ProductViewMapper mapper = new ProductViewMapper(new LinkService(new McpServerProperties()));

    @Test
    void aRatedProductWithoutPositionSaysWhy() {
        // Air conditioners still use methodology 1: the server shows no rank for it.
        ImpactScoreView v1 = mapper.impactScore(product("air-conditioner",
                new ImpactScoreStatus("RATED", null, 1, 1, 12, 81, 85, null)), true);
        assertThat(v1.rated()).isTrue();
        assertThat(v1.position()).isNull();
        assertThat(v1.rankedAmong()).isNull();
        assertThat(v1.noPositionReason()).isEqualTo("METHODOLOGY_V1");

        // No offer at the last scoring run: the product keeps its score, not its rank.
        ImpactScoreView unranked = mapper.impactScore(product("dishwasher",
                new ImpactScoreStatus("RATED", null, 2, 2, null, null, null, null)), true);
        assertThat(unranked.rated()).isTrue();
        assertThat(unranked.noPositionReason()).isEqualTo("NOT_IN_LAST_RANKING");

        ImpactScoreView ranked = mapper.impactScore(product("dishwasher",
                new ImpactScoreStatus("RATED", null, 2, 2, 17, 949, 98, "excellent")), true);
        assertThat(ranked.position()).isEqualTo(17);
        assertThat(ranked.rankedAmong()).isEqualTo(949);
        assertThat(ranked.noPositionReason()).isNull();
    }

    @Test
    void theEnergyClassIsTheLabelTheSiteShows() {
        assertThat(ProductViewMapper.energyClass(energy(null, "AP"))).isEqualTo("A+");
        assertThat(ProductViewMapper.energyClass(energy(null, "APPP"))).isEqualTo("A+++");
        assertThat(ProductViewMapper.energyClass(energy(null, "d"))).isEqualTo("D");
        assertThat(ProductViewMapper.energyClass(energy("A+", "AP"))).isEqualTo("A+");
        assertThat(ProductViewMapper.energyClass(energy(null, null))).isNull();
    }

    @Test
    void offersOfEqualPriceAlwaysComeInTheSameOrder() {
        List<Price> offers = new ArrayList<>(List.of(
                price("fnac.com", "NEW", 549.0), price("darty.com", "NEW", 549.0), price("Cdiscount.com", "NEW", 549.0),
                price("backmarket.fr", "OCCASION", 549.0), price("but.fr", "NEW", 499.0), price("amazon.fr", "NEW", null)));
        List<String> first = null;
        for (int round = 0; round < 20; round++) {
            Collections.shuffle(offers);
            List<String> order = offers.stream().sorted(ProductViewMapper.OFFER_ORDER).map(Price::datasourceName).toList();
            if (first == null) {
                first = order;
            }
            assertThat(order).isEqualTo(first);
        }
        assertThat(first).containsExactly("but.fr", "backmarket.fr", "Cdiscount.com", "darty.com", "fnac.com", "amazon.fr");
    }

    @Test
    void theBestOfferNoLongerDependsOnFrontApiOrder() {
        Price fnac = price("fnac.com", "NEW", 549.0);
        Price darty = price("darty.com", "NEW", 549.0);
        Offers frontApiSaysFnac = new Offers(2, false, fnac, fnac, null, Map.of("NEW", List.of(fnac, darty)), null, null,
                null, null);
        Offers frontApiSaysDarty = new Offers(2, false, darty, darty, null, Map.of("NEW", List.of(darty, fnac)), null,
                null, null, null);

        assertThat(mapper.summary(withOffers(frontApiSaysFnac), true, null, "claude").bestOffer().merchant())
                .isEqualTo("darty.com");
        assertThat(mapper.summary(withOffers(frontApiSaysDarty), true, null, "claude").bestOffer().merchant())
                .isEqualTo("darty.com");
    }

    @Test
    void theMedianNeedsThreeRecordsAndIgnoresASpike() {
        assertThat(ProductViewMapper.median(List.of(549.0, 599.0))).isNull();
        assertThat(ProductViewMapper.median(List.of(340.0, 1278.99, 399.99))).isEqualTo(399.99);
        assertThat(ProductViewMapper.median(List.of(340.0, 400.0, 1031.34, 399.0))).isEqualTo(399.5);
    }

    @Test
    void capacityKeepsItsUnitAndDropsUselessDecimals() {
        assertThat(mapper.capacity(sized("dishwasher", "PLACE_SETTINGS", "3", 3.0))).isEqualTo("3 couverts");
        assertThat(mapper.capacity(sized("washing-machine", "WASHING_CAPACITY", "8.5", 8.5))).isEqualTo("8.5 kg");
        assertThat(mapper.capacity(sized("tv", "DIAGONALE_POUCES", "65", 65.0))).isEqualTo("65 pouces");
        assertThat(mapper.capacity(sized("smartphones", "STORAGE_CAPACITY", "128", 128.0))).isNull();
        assertThat(mapper.capacity(sized("refrigerator", "WIDTH", "60", 60.0))).isNull();
    }

    private static Product product(String vertical, ImpactScoreStatus status) {
        return new Product(1L, null, new Base(vertical, null), null, null,
                new Scores(Map.of("ECOSCORE", new Score("ECOSCORE", null, null, 14.0, null, null)), status), null, null,
                null);
    }

    private static Product energy(String attribute, String eprel) {
        Attributes attributes = attribute == null ? null
                : new Attributes(Map.of("CLASSE_ENERGY", new IndexedAttribute("Classe énergétique", attribute, null)));
        return new Product(1L, null, new Base("dishwasher", null), null, null, null, new Eprel(eprel), null, attributes);
    }

    private static Product sized(String vertical, String key, String value, Double numeric) {
        return new Product(1L, null, new Base(vertical, null), null, null, null, null, null,
                new Attributes(Map.of(key, new IndexedAttribute(key, value, numeric))));
    }

    private static Product withOffers(Offers offers) {
        return new Product(1L, null, new Base("dishwasher", null), null, null, null, null, offers, null);
    }

    private static Price price(String merchant, String condition, Double price) {
        return new Price(merchant, condition, "token-" + merchant, null, price, "EUR");
    }
}
