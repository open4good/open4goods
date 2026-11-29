package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.core.SearchHit;

/**
 * GOU-2956: the adaptive read halves a page above the response buffer and reads it again from the same cursor,
 * then skips a product alone above it, without losing or repeating any other product.
 */
class AdaptiveExportReaderTest {

    /**
     * Fake index of {@code count} products in id order, the id being the cursor. A page whose summed weight is above
     * {@code buffer} fails like the client of production (GOU-2898).
     */
    private static final class FakeIndex implements AdaptiveExportReader.PageSource {

        private final long count;
        private final Set<Long> heavy;
        private final int heavyWeight;
        private final int buffer;
        final List<Integer> sizes = new ArrayList<>();

        FakeIndex(long count, Set<Long> heavy, int heavyWeight, int buffer) {
            this.count = count;
            this.heavy = heavy;
            this.heavyWeight = heavyWeight;
            this.buffer = buffer;
        }

        @Override
        public List<SearchHit<Product>> page(List<Object> after, int size, boolean idOnly) {
            sizes.add(size);
            long first = after == null ? 0 : (Long) after.getFirst() + 1;
            List<Long> ids = LongStream.range(first, Math.min(count, first + size)).boxed().toList();
            long weight = ids.stream().mapToLong(id -> heavy.contains(id) ? heavyWeight : 1).sum();
            if (!idOnly && weight > buffer) {
                throw new DataAccessResourceFailureException("entity content is too long [" + weight
                        + "] for the configured buffer limit [" + buffer + "]");
            }
            return ids.stream().map(FakeIndex::hit).toList();
        }

        private static SearchHit<Product> hit(long id) {
            return new SearchHit<>("products", String.valueOf(id), null, 1f, new Object[] { id }, null, null, null,
                    null, null, new Product(id));
        }
    }

    private static List<Long> readAll(AdaptiveExportReader reader) {
        List<Long> ids = new ArrayList<>();
        reader.forEachRemaining(product -> ids.add(product.getId()));
        return ids;
    }

    @Test
    void halvesAPageAboveTheBufferThenReadsOnWithoutDuplicateNorLoss() {
        // Product 25 weighs 15: a page of 20 or 10 holding it is above the buffer of 20, a page of 5 is not
        FakeIndex index = new FakeIndex(100, Set.of(25L), 15, 20);
        ExportReadReport report = new ExportReadReport();

        List<Long> ids = readAll(new AdaptiveExportReader(index, 20, report));

        assertThat(ids).isEqualTo(LongStream.range(0, 100).boxed().toList());
        assertThat(report.pageReductions()).isEqualTo(3);
        assertThat(report.skippedProducts()).isZero();
        // 0-19, 20-39 and 20-29 fail, 20-24, 25-34 fails, 25-29, then back up to the nominal size
        assertThat(index.sizes).startsWith(20, 20, 10, 5, 10, 5, 10, 20);
    }

    @Test
    void skipsAndCountsAProductAloneAboveTheBuffer() {
        FakeIndex index = new FakeIndex(50, Set.of(10L, 11L), 1000, 20);
        ExportReadReport report = new ExportReadReport();

        List<Long> ids = readAll(new AdaptiveExportReader(index, 8, report));

        List<Long> expected = LongStream.range(0, 50).filter(id -> id != 10 && id != 11).boxed().toList();
        assertThat(ids).isEqualTo(expected);
        assertThat(report.skippedProducts()).isEqualTo(2);
        assertThat(report.skippedIds()).containsExactly("10", "11");
    }

    @Test
    void readsAnEmptyIndex() {
        assertThat(readAll(new AdaptiveExportReader(new FakeIndex(0, Set.of(), 1, 1), 10, new ExportReadReport())))
                .isEmpty();
    }

    @Test
    void propagatesAnyOtherFailure() {
        AdaptiveExportReader reader = new AdaptiveExportReader((after, size, idOnly) -> {
            throw new DataAccessResourceFailureException("Connection refused");
        }, 10, new ExportReadReport());

        assertThatThrownBy(reader::hasNext).hasMessage("Connection refused");
    }

    @Test
    void recognizesTheBufferOverflowWhateverItsWrapping() {
        class ContentTooLongException extends RuntimeException {
        }
        assertThat(AdaptiveExportReader.exceedsResponseBuffer(
                new RuntimeException("wrapped", new ContentTooLongException()))).isTrue();
        assertThat(AdaptiveExportReader.exceedsResponseBuffer(new IllegalStateException(
                new java.io.IOException("entity content is too long [104864986] for the configured buffer limit "
                        + "[104857600]")))).isTrue();
        assertThat(AdaptiveExportReader.exceedsResponseBuffer(new IllegalStateException("ES down"))).isFalse();
    }

    @Test
    void projectionLeavesFetchSourceUnsetSoThatTheIncludesApply() {
        var filter = ProductRepository.projectionSourceFilter(new String[] { "id", "offerNames" });

        assertThat(filter.fetchSource()).isNull();
        assertThat(filter.getIncludes()).containsExactly("id", "offerNames");
        assertThatThrownBy(() -> ProductRepository.projectionSourceFilter(new String[0]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
