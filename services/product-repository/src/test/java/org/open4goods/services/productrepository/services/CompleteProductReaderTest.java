package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.LongStream;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.SearchHitsImpl;
import org.springframework.data.elasticsearch.core.SearchShardStatistics;
import org.springframework.data.elasticsearch.core.TotalHitsRelation;

/**
 * GOU-3417: the read of a vertical never returns part of it. A page with a failed shard, which Elasticsearch answers
 * with HTTP 200 and fewer products, is read again from the same cursor, then fails the read; the read also fails when
 * it ends with fewer products than the total of the point in time.
 */
class CompleteProductReaderTest {

    /**
     * Fake index of {@code count} products in id order, the id being the cursor. A page read from a cursor listed in
     * {@code failingReads} loses the products of one shard (every other product) and reports it, as many times as the
     * value given. The first page reports {@code reportedTotal}.
     */
    private static final class FakeIndex implements CompleteProductReader.PageSource {

        private final long count;
        private final Map<Long, Integer> failingReads;
        private final long reportedTotal;
        private final TotalHitsRelation relation;
        final List<Long> cursors = new ArrayList<>();

        FakeIndex(long count, Map<Long, Integer> failingReads, long reportedTotal, TotalHitsRelation relation) {
            this.count = count;
            this.failingReads = new HashMap<>(failingReads);
            this.reportedTotal = reportedTotal;
            this.relation = relation;
        }

        @Override
        public SearchHits<Product> page(List<Object> after, int size, boolean first) {
            long from = after == null ? 0 : (Long) after.getFirst() + 1;
            cursors.add(from);
            List<Long> ids = LongStream.range(from, Math.min(count, from + size)).boxed().toList();
            SearchShardStatistics shards = SearchShardStatistics.of(0, 2, 2, 0, List.of());
            if (failingReads.getOrDefault(from, 0) > 0) {
                failingReads.merge(from, -1, Integer::sum);
                ids = ids.stream().filter(id -> id % 2 == 0).toList();
                shards = SearchShardStatistics.of(1, 1, 2, 0, List.of(SearchShardStatistics.Failure.of("products",
                        "node", "429", 1, null, null)));
            }
            List<SearchHit<Product>> hits = ids.stream().map(FakeIndex::hit).toList();
            return new SearchHitsImpl<>(first ? reportedTotal : 0, first ? relation : TotalHitsRelation.OFF, 1f,
                    Duration.ZERO, null, "pit", hits, null, null, shards);
        }

        private static SearchHit<Product> hit(long id) {
            return new SearchHit<>("products", String.valueOf(id), null, 1f, new Object[] { id }, null, null, null,
                    null, null, new Product(id));
        }
    }

    private static List<Long> readAll(CompleteProductReader reader) {
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(reader, Spliterator.ORDERED), false)
                .map(Product::getId).toList();
    }

    private static CompleteProductReader reader(FakeIndex index, int pageSize) {
        return new CompleteProductReader(index, pageSize, Duration.ZERO, "vertical tv");
    }

    @Test
    void readsEveryProductOnceInPages() {
        FakeIndex index = new FakeIndex(23, Map.of(), 23, TotalHitsRelation.EQUAL_TO);

        assertThat(readAll(reader(index, 5))).containsExactlyElementsOf(LongStream.range(0, 23).boxed().toList());
        assertThat(index.cursors).containsExactly(0L, 5L, 10L, 15L, 20L, 23L);
    }

    @Test
    void readsAgainFromTheSameCursorAPageWhoseShardFailed() {
        // The first page is complete, the second loses a shard twice, then is read in full
        FakeIndex index = new FakeIndex(12, Map.of(5L, 2), 12, TotalHitsRelation.EQUAL_TO);

        assertThat(readAll(reader(index, 5))).containsExactlyElementsOf(LongStream.range(0, 12).boxed().toList());
        assertThat(index.cursors).containsExactly(0L, 5L, 5L, 5L, 10L, 12L);
    }

    @Test
    void failsWhenAShardStillFailsAfterTheLastAttempt() {
        FakeIndex index = new FakeIndex(12, Map.of(0L, CompleteProductReader.ATTEMPTS), 12, TotalHitsRelation.EQUAL_TO);

        assertThatThrownBy(() -> readAll(reader(index, 5)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vertical tv")
                .hasMessageContaining("1 of 2 shards")
                .hasMessageContaining("shard 1 (429)");
        assertThat(index.cursors).containsExactly(0L, 0L, 0L);
    }

    @Test
    void failsWhenFewerProductsAreReadThanThePointInTimeHolds() {
        FakeIndex index = new FakeIndex(12, Map.of(), 20, TotalHitsRelation.EQUAL_TO);

        assertThatThrownBy(() -> readAll(reader(index, 5)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("12 products read for 20 in the point in time");
    }

    @Test
    void failsWhenTheFirstPageDoesNotCountTheExactTotal() {
        FakeIndex index = new FakeIndex(12, Map.of(), 10_000, TotalHitsRelation.GREATER_THAN_OR_EQUAL_TO);

        assertThatThrownBy(() -> readAll(reader(index, 5)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exact total");
    }

    @Test
    void readsAnEmptyVertical() {
        FakeIndex index = new FakeIndex(0, Map.of(), 0, TotalHitsRelation.EQUAL_TO);

        assertThat(readAll(reader(index, 5))).isEmpty();
    }
}
