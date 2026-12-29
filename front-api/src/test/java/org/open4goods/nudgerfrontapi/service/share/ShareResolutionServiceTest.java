package org.open4goods.nudgerfrontapi.service.share;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.config.properties.ShareResolutionProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.share.ShareCandidateDto;
import org.open4goods.nudgerfrontapi.dto.share.ShareExtractionDto;
import org.open4goods.nudgerfrontapi.dto.share.ShareResolutionRequestDto;
import org.open4goods.nudgerfrontapi.dto.share.ShareResolutionResponseDto;
import org.open4goods.nudgerfrontapi.dto.share.ShareResolutionStatus;
import org.open4goods.nudgerfrontapi.service.ProductMappingService;
import org.open4goods.nudgerfrontapi.service.SearchService;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchHit;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchResult;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchVerticalGroup;
import org.springframework.data.domain.Sort;

/**
 * Candidates of a share resolution found by search (GOU-4631).
 *
 * <p>The search hits carry the raw Elasticsearch {@code _score} (87.5 for "Lave-linge Electrolux" on beta, 19/12/2026),
 * which is not a probability: it must order the candidates and never be exposed as their {@code confidence}. The search
 * is mocked because the defect lies in the mapping of the hits, not in the query.</p>
 */
class ShareResolutionServiceTest {

    private static final String QUERY = "lave-linge electrolux";

    private static final String SHARED_URL =
            "https://www.darty.com/nav/recherche?text=lave-linge%20electrolux";

    private ShareExtractionService extractionService;

    private SearchService searchService;

    private ShareResolutionService service;

    @BeforeEach
    void setUp() {
        extractionService = mock(ShareExtractionService.class);
        searchService = mock(SearchService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-19T20:48:00Z"), ZoneOffset.UTC);
        // Same-thread executor: the resolution is stored before createResolution returns.
        service = new ShareResolutionService(extractionService, searchService, mock(ProductMappingService.class),
                new InMemoryShareResolutionStore(clock), new ShareResolutionProperties(), clock, Runnable::run);
    }

    @Test
    void searchCandidatesKeepTheScoreOrderButCarryNoConfidence() {
        when(extractionService.extract(SHARED_URL, "Lave-linge Electrolux", null))
                .thenReturn(Optional.of(new ShareExtractionDto(null, QUERY)));
        GlobalSearchResult result = new GlobalSearchResult(
                List.of(new GlobalSearchVerticalGroup("washing-machine", List.of(
                        hit("washing-machine", 1L, "low", 12.0),
                        hit("washing-machine", 2L, "best", 87.5),
                        hit("washing-machine", 3L, "middle", 50.0)))),
                List.of(hit(null, 4L, "no-vertical", 230.0)),
                1, 1, 0, 20, null);
        when(searchService.globalSearch(eq(QUERY), eq(Edition.FR_FR), isNull(), any(Sort.class), isNull(), anyBoolean()))
                .thenReturn(result);

        ShareResolutionResponseDto pending = service.createResolution(
                new ShareResolutionRequestDto(SHARED_URL, "Lave-linge Electrolux", null), Edition.FR_FR);
        ShareResolutionResponseDto resolved = service.getResolution(pending.token()).orElseThrow();

        assertThat(resolved.status()).isEqualTo(ShareResolutionStatus.RESOLVED);
        // Vertical group by descending score, then the hits without vertical: the order is unchanged.
        assertThat(resolved.candidates()).extracting(ShareCandidateDto::productId)
                .containsExactly("best", "middle", "low", "no-vertical");
        assertThat(resolved.candidates()).extracting(ShareCandidateDto::confidence)
                .containsOnlyNulls();
    }

    private static GlobalSearchHit hit(String verticalId, long gtin, String slug, double score) {
        ProductDto product = new ProductDto(gtin, slug, null, null, null, null, null, null, null, null, null, null,
                null);
        return new GlobalSearchHit(verticalId, product, score);
    }
}
