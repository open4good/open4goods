package org.open4goods.nudgerfrontapi.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.category.CategoryNavigationDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalConfigFullDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.nudgerfrontapi.service.ProductDtoFixtures;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchHit;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchResult;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchVerticalGroup;
import org.openjdk.jol.info.GraphLayout;
import org.openjdk.jol.vm.VM;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

class CacheValueWeigherTest {

    private static final int PAYLOAD_BYTES = 100_000;
    /** Latin-1, so one byte per character. */
    private static final String PAYLOAD = "x".repeat(PAYLOAD_BYTES);

    private final CacheValueWeigher weigher = new CacheValueWeigher();

    private record Leaf(String text, double score) {
    }

    private record Tree(Map<ProductCondition, Leaf> byCondition, List<Leaf> leaves) {
    }

    /**
     * GOU-4626: every cacheable shape holding 100 KB weighs at least 100 KB. JOL could not read a record or a
     * lambda, nor, with the production launch options, an {@link EnumMap} on JDK 25.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("cacheableValues")
    void cacheableValueIsMeasured(final String name, final Object value) {
        assertThat(weigher.weigh("k", value)).isBetween(PAYLOAD_BYTES, 3 * PAYLOAD_BYTES);
    }

    static Stream<Arguments> cacheableValues() {
        final Leaf leaf = new Leaf(PAYLOAD, 1.0);
        final Supplier<String> lambda = PAYLOAD::trim;
        // Real listing DTO of a television: about 160 KB on the heap, offers by condition in an EnumMap.
        final ProductDto product = ProductDtoFixtures.tvListingProduct();
        return Stream.of(
                Arguments.of("nested record", new Tree(Map.of(), List.of(leaf))),
                Arguments.of("record with an EnumMap",
                        new Tree(new EnumMap<>(Map.of(ProductCondition.NEW, leaf)), List.of())),
                Arguments.of("ListN of records", List.of(leaf, new Leaf("b", 2.0), new Leaf("c", 3.0))),
                Arguments.of("lambda", lambda),
                Arguments.of("ProductSearchResponseDto",
                        new ProductSearchResponseDto(new PageDto<>(null, List.of(product)), List.of())),
                Arguments.of("GlobalSearchResult", new GlobalSearchResult(
                        List.of(new GlobalSearchVerticalGroup("tv", List.of(new GlobalSearchHit("tv", product, 1.0)))),
                        List.of(), 0, 0, 0, 0, null)),
                Arguments.of("CategoryNavigationDto", new CategoryNavigationDto(null, List.of(), List.of(), List.of(),
                        List.of(), List.of(product), List.of())),
                Arguments.of("VerticalConfigFullDto", ProductDtoFixtures.MAPPER.readValue("""
                        {"id": "%s", "enabled": true, "popular": true, "forceNameGeneration": true}
                        """.formatted(PAYLOAD), VerticalConfigFullDto.class)));
    }

    /** Same result as JOL's own walk, which is slower and follows {@link Class} objects. */
    @Test
    void weightIsTheSizeOfTheWholeGraph() {
        final Leaf shared = new Leaf("shared", 1.0);
        final Object value = List.of(new Tree(new HashMap<>(Map.of(ProductCondition.NEW, shared)), List.of(shared)),
                new Object[] {new int[7], "text", null}, (Supplier<String>) shared::text);

        assertThat(weigher.weigh("k", value)).isEqualTo((int) GraphLayout.parseInstance(value).totalSize());
    }

    /** An EnumMap holds its key class: the reflection caches behind it belong to the JVM, not to the cached value. */
    @Test
    void jvmMetadataIsNotCounted() {
        ProductCondition.class.getDeclaredMethods();

        assertThat(weigher.weigh("k", new EnumMap<>(Map.of(ProductCondition.NEW, 1)))).isLessThan(400);
    }

    @Test
    void valueJolCannotReadIsUnmeasurable() {
        try (MockedStatic<VM> vm = mockStatic(VM.class)) {
            vm.when(VM::current).thenThrow(new IllegalStateException("Cannot get the field offset"));

            assertThat(weigher.weigh("k", "hello")).isEqualTo(CacheValueWeigher.UNMEASURABLE);
        }
    }

    @Test
    void nullValueWeighsMinimum() {
        assertThat(weigher.weigh("k", null)).isEqualTo(CacheValueWeigher.MIN_WEIGHT_BYTES);
    }

    @Test
    void smallStringWeighsMoreThanMinimum() {
        int weight = weigher.weigh("k", "hello");
        assertThat(weight).isGreaterThan(CacheValueWeigher.MIN_WEIGHT_BYTES);
    }

    @Test
    void largerListWeighsMoreThanSmallerList() {
        List<String> small = new ArrayList<>();
        small.add("a");
        List<String> large = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            large.add("entry-" + i);
        }

        int smallWeight = weigher.weigh("k", small);
        int largeWeight = weigher.weigh("k", large);

        assertThat(largeWeight).isGreaterThan(smallWeight);
    }

    @Test
    void responseEntityIsUnwrappedToItsBody() {
        List<String> body = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            body.add("payload-entry-" + i);
        }
        int bodyWeight = weigher.weigh("k", body);
        int entityWeight = weigher.weigh("k", ResponseEntity.ok(body));

        // Within an order of magnitude (entity adds a small wrapper)
        assertThat(entityWeight).isBetween(bodyWeight - 1024, bodyWeight + 4096);
    }
}
